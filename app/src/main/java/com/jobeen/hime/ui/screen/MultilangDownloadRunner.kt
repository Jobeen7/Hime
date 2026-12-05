// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import android.content.Context
import com.jobeen.hime.base.net.HttpClientFactory
import com.jobeen.hime.base.ngram.UpdateImportGate
import com.jobeen.hime.data.manager.DeployAwaitResult
import com.jobeen.hime.data.manager.ImportFailure
import com.jobeen.hime.data.manager.ImportOutcome
import com.jobeen.hime.data.manager.MAX_IMPORT_ZIP_BYTES
import com.jobeen.hime.data.manager.SchemeDirs
import com.jobeen.hime.data.manager.SchemeDownload
import com.jobeen.hime.data.manager.SchemeEnabled
import com.jobeen.hime.data.manager.SchemaManager
import com.jobeen.hime.data.manager.SchemePackageImport
import com.jobeen.hime.data.merge.MultilangInstall
import com.jobeen.hime.data.merge.MultilangSchemes
import com.jobeen.hime.engine.EngineFactory
import com.jobeen.hime.engine.RimeEngine
import com.jobeen.hime.engine.rime.data.CrossProcessUserDataLock
import com.jobeen.hime.engine.rime.data.DataManager
import com.jobeen.hime.base.update.DownloadHttpException
import com.jobeen.hime.base.update.DownloadIncompleteException
import com.jobeen.hime.base.update.DownloadToFile
import com.jobeen.hime.base.update.DownloadTooLargeException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.zip.ZipFile

/** 粤语方案下载安装结果：成功带新目录名与新方案 id；失败带稳定错误码，不抛异常。 */
sealed interface MultilangDownloadOutcome {
    data class Success(val dirName: String, val schemaIds: List<String>) : MultilangDownloadOutcome
    data class Failed(val code: String) : MultilangDownloadOutcome
}

/**
 * F04 粤语方案下载安装执行层（调用方在 IO 协程调，不在输入热路径）：
 * 下载规划（仅 HTTPS，见 [MultilangInstall.planDownload]）→ 断点续传
 * 下载到暂存 zip（[DownloadToFile]，256MiB 上限，与方案页导入同口径）→ 根级包校验
 * （须含 `jyutping.schema.yaml`，否则 `verify_failed`、不安装）→
 * 既有方案包导入事务（[SchemePackageImport.importPackageTransaction]：
 * 解压/规划/落盘/注入/切指针/写镜像/部署/选方案）→ 失败按导入种类
 * 诚实报码，部署失败/超时时指针＋镜像回滚到导入前。
 *
 * 与方案页 runImport 同口径：全程持交叉闸 + 跨进程文件锁，抢不到报
 * `busy`；暂存 zip 用后即删；请求头不记日志（本文件无任何日志）。
 * 不预设 URL、不做一键下载：地址由用户在设置页输入。
 */
object MultilangDownloadRunner {
    private const val TMP_ZIP_PREFIX = "multilang-jyutping-"
    private const val TMP_ZIP_SUFFIX = ".zip"

    /** runner 内互斥：页面级布尔守门在切页／重组即失效，两路并发会共写同一暂存。 */
    private val downloadMutex = Mutex()

    private val client: OkHttpClient by lazy {
        HttpClientFactory.noSslDowngrade()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            // 无 callTimeout：256 MiB 慢速下载可能超 300 秒被掐断（方案更新侧
            // 已为整包下载去掉总时长上限）；单次读停滞仍由 readTimeout 兜底。
            .build()
    }

    suspend fun downloadAndInstall(
        context: Context,
        url: String,
        onProgress: (downloaded: Long, total: Long) -> Unit = { _, _ -> },
    ): MultilangDownloadOutcome =
        downloadMutex.withLock { downloadAndInstallLocked(context, url, onProgress) }

    private suspend fun downloadAndInstallLocked(
        context: Context,
        url: String,
        onProgress: (downloaded: Long, total: Long) -> Unit = { _, _ -> },
    ): MultilangDownloadOutcome {
        val plan = MultilangInstall.planDownload(MultilangSchemes.JYUTPING_ID, url)
        if (plan is MultilangInstall.DownloadPlan.NotConnected) {
            return MultilangDownloadOutcome.Failed("not_connected")
        }
        if (plan is MultilangInstall.DownloadPlan.InvalidUrl) {
            return MultilangDownloadOutcome.Failed("invalid_url")
        }
        val ready = plan as MultilangInstall.DownloadPlan.Ready
        val appContext = context.applicationContext
        // 每次唯一暂存名：固定名下两路并发会共写同一 content.part。
        val tmpZip = File(appContext.cacheDir, "$TMP_ZIP_PREFIX${System.nanoTime()}$TMP_ZIP_SUFFIX")
        try {
            val downloadError = withContext(Dispatchers.IO) {
                downloadToFile(ready.url, tmpZip, onProgress)
            }
            if (downloadError != null) return MultilangDownloadOutcome.Failed(downloadError)
            // 根级包校验：不是粤语方案包不进导入事务。
            val packageOk = withContext(Dispatchers.IO) {
                runCatching {
                    ZipFile(tmpZip).use { zip ->
                        val names = zip.entries().toList().map { it.name }
                        MultilangInstall.packageHasScheme(names, MultilangSchemes.JYUTPING_ID)
                    }
                }.getOrDefault(false)
            }
            if (!packageOk) return MultilangDownloadOutcome.Failed("verify_failed")
            return runImport(appContext, tmpZip)
        } finally {
            runCatching { tmpZip.delete() }
        }
    }

    /**
     * 断点续传下载到目标文件（见 [DownloadToFile]，与方案更新同口径）：
     * 失败返回稳定错误码，成功返回 null；取消以 CancellationException
     * 穿透，不吞成失败码。客户端沿用本文件定义（含 followSslRedirects(false)，
     * https→http 跳转以 3xx 回到此处、按 redirect_downgrade 报）。
     * 旧口径变化：网络层抛错（原直接上抛）现按 network 报码。
     */
    private suspend fun downloadToFile(
        url: String,
        target: File,
        onProgress: (Long, Long) -> Unit,
    ): String? {
        return try {
            val ok = DownloadToFile.download(
                client,
                url,
                target,
                maxBytes = MAX_IMPORT_ZIP_BYTES,
                onProgress = onProgress,
            )
            if (ok) null else "network"
        } catch (e: CancellationException) {
            throw e
        } catch (e: DownloadHttpException) {
            when (SchemeDownload.errorKindForHttp(e.code)) {
                SchemeDownload.DownloadErrorKind.REDIRECT_DOWNGRADE -> "redirect_downgrade"
                SchemeDownload.DownloadErrorKind.HTTP_STATUS -> "http_${e.code}"
                else -> "network"
            }
        } catch (e: DownloadTooLargeException) {
            "too_large"
        } catch (e: DownloadIncompleteException) {
            "incomplete"
        } catch (e: Exception) {
            "network"
        }
    }

    private suspend fun runImport(appContext: Context, zipFile: File): MultilangDownloadOutcome {
        val gateToken = UpdateImportGate.tryAcquire()
            ?: return MultilangDownloadOutcome.Failed("busy")
        when (CrossProcessUserDataLock.tryAcquire(DataManager.userDataDir)) {
            CrossProcessUserDataLock.AcquireResult.BUSY -> {
                UpdateImportGate.release(gateToken)
                return MultilangDownloadOutcome.Failed("busy")
            }
            CrossProcessUserDataLock.AcquireResult.FAILED -> {
                UpdateImportGate.release(gateToken)
                return MultilangDownloadOutcome.Failed("io_error")
            }
            CrossProcessUserDataLock.AcquireResult.ACQUIRED -> Unit
        }
        val prefs = appContext.getSharedPreferences(
            SchemaManager.PREFS_NAME,
            Context.MODE_PRIVATE,
        )
        // P2-6：多语言下载与手动导入同一检查——开关在部署/运行期直接
        // 读偏好（不走设置页 UI 态），经事务内硬检查整单拒绝含脚本包。
        val luaScriptsDisabled = appContext.getSharedPreferences(
            SchemePackageImport.PREFS_NAME,
            Context.MODE_PRIVATE,
        ).getBoolean(
            SchemePackageImport.KEY_DISABLE_LUA_SCRIPTS,
            SchemePackageImport.DEFAULT_DISABLE_LUA_SCRIPTS,
        )
        // P2-10 接线：粤语包经 URL 下载，登记来源记 URL；读出已持久化
        // 的登记传入版本门控，成功后回传的登记写回同一偏好。
        val importPrefs = appContext.getSharedPreferences(
            SchemePackageImport.PREFS_NAME,
            Context.MODE_PRIVATE,
        )
        val registry = SchemePackageImport.decodeRegistry(
            importPrefs.getString(SchemePackageImport.KEY_PACKAGE_REGISTRY, null),
        )
        val prevDir = runCatching { SchemeDirs.currentDirName(appContext) }.getOrNull()
        val prevOrder = runCatching {
            prefs.getString(SchemaManager.KEY_ENABLED_IDS, "").orEmpty()
                .split(",").map { it.trim() }.filter { it.isNotEmpty() }
        }.getOrDefault(emptyList())
        try {
            val outcome = SchemePackageImport.importPackageTransaction(
                zipFile = zipFile,
                fallbackName = MultilangSchemes.JYUTPING_ID,
                schemeDirsRoot = DataManager.schemeDirsRoot,
                sharedDir = DataManager.sharedDataDir,
                cacheDir = appContext.cacheDir,
                writeMirror = { ids -> SchemeEnabled.writeEnabledMirror(prefs, ids) },
                setCurrentDir = { dir -> SchemeDirs.setCurrentDirName(appContext, dir) },
                deploy = { timeout ->
                    (EngineFactory.current() as? RimeEngine)
                        ?.deployAndAwait(timeout, acquireUpdateImportGate = false)
                        ?: DeployAwaitResult.FAILED
                },
                selectSchema = { id -> EngineFactory.current()?.selectSchema(id) },
                luaScriptsDisabled = luaScriptsDisabled,
                registry = registry,
                packageSource = SchemePackageImport.PackageSource.URL,
                onRegistryUpdated = { updated ->
                    importPrefs.edit()
                        .putString(
                            SchemePackageImport.KEY_PACKAGE_REGISTRY,
                            SchemePackageImport.encodeRegistry(updated),
                        )
                        .apply()
                },
            )
            return when (outcome) {
                is ImportOutcome.Success -> MultilangDownloadOutcome.Success(
                    outcome.dirName,
                    outcome.newSchemaIds,
                )
                is ImportOutcome.Failed -> {
                    if (outcome.failure == ImportFailure.DEPLOY_FAILED ||
                        outcome.failure == ImportFailure.DEPLOY_TIMEOUT
                    ) {
                        // 部署失败/超时：指针＋镜像回滚到导入前（与方案页切换失败同口径）。
                        runCatching {
                            if (prevDir != null) SchemeDirs.setCurrentDirName(appContext, prevDir)
                            SchemeEnabled.writeEnabledMirror(prefs, prevOrder)
                        }
                    }
                    MultilangDownloadOutcome.Failed(
                        when (outcome.failure) {
                            ImportFailure.NOT_ZIP -> "not_zip"
                            ImportFailure.TOO_LARGE -> "too_large"
                            ImportFailure.NO_SCHEMA -> "verify_failed"
                            ImportFailure.BAD_PACKAGE -> "bad_package"
                            ImportFailure.IO_ERROR -> "io_error"
                            ImportFailure.DEPLOY_FAILED -> "deploy_failed"
                            ImportFailure.DEPLOY_TIMEOUT -> "deploy_timeout"
                            ImportFailure.LUA_DISABLED -> "lua_disabled"
                        },
                    )
                }
            }
        } finally {
            CrossProcessUserDataLock.release()
            UpdateImportGate.release(gateToken)
        }
    }
}
