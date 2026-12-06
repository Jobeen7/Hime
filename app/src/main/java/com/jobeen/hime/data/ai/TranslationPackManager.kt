// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.ai

import android.content.Context
import io.github.yinvoker.foxlet.LocalModel
import io.github.yinvoker.foxlet.LanguagePair
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** 已安装的翻译包（方向＋版本＋大小；只认磁盘上真实存在的包）。 */
data class InstalledPack(
    val source: String,
    val target: String,
    val version: String,
    val bytes: Long,
)

/** 下载后校验失败（文件损坏／sha256 不符）：损坏包绝不静默装机。 */
class PackCorruptException(message: String) : Exception(message)

/** 翻译包后端（可注入假实现做单测；生产走 Foxlet 的公开 `ModelManager`）。 */
interface TranslationPackBackend {
    /** 已安装包列表（只列磁盘上真实存在的包）。 */
    suspend fun installed(): List<InstalledPack>

    /**
     * 下载一个方向的包：走 Mozilla 官方 CDN（注册表地址），下载后校验；
     * 校验失败抛 [PackCorruptException]（调用方删除残包并诚实报错），
     * 其余失败抛异常（调用方转下载失败）。
     */
    suspend fun download(
        model: FoxletModelRegistry.Model,
        onProgress: (downloaded: Long, total: Long) -> Unit,
    ): InstalledPack

    /** 删除已安装包；成功返回 true（包不存在也返回 true）。 */
    suspend fun delete(pack: InstalledPack): Boolean

    /** 取已安装包的翻译模型（供引擎用）；未安装返回 null。 */
    suspend fun modelFor(source: String, target: String): LocalModel?
}

/** 包下载结果：成功带包；失败带稳定错误码，不抛异常。 */
sealed interface PackDownloadResult {
    data class Success(val pack: InstalledPack) : PackDownloadResult
    data class Failed(val code: String, val message: String) : PackDownloadResult
}

/**
 * F12b 翻译包管理状态机（纯流程，不碰 Foxlet 原生库）：
 * 下载（按路由逐包下载，跳过已安装）→ 校验（失败删残包、报 `pack_corrupt`）
 * → 已安装列表／删除。下载是用户主动触发的包安装，不是热路径联网；
 * 校验失败的包绝不进已安装列表。
 */
class TranslationPackManager(
    private val backend: TranslationPackBackend,
    private val registry: List<FoxletModelRegistry.Model>,
) {
    suspend fun installed(): List<InstalledPack> = backend.installed()

    /** 当前方向的路由（直达／经英文中转）；无路由返回空表。 */
    suspend fun routeFor(source: String, target: String): List<OfflineTranslationCatalog.Pack> =
        OfflineTranslationCatalog.route(
            installed().map { OfflineTranslationCatalog.Pack(it.source, it.target) },
            source,
            target,
        )

    /**
     * 按路由下载缺失的包：已安装的跳过；注册表无此方向报 `pack_not_found`；
     * 校验失败报 `pack_corrupt`（残包已删）；其余失败报 `pack_download_failed`。
     * 任一包失败即整体失败（不留半截方向）。
     */
    suspend fun downloadRoute(
        route: List<OfflineTranslationCatalog.Pack>,
        onProgress: (downloaded: Long, total: Long) -> Unit = { _, _ -> },
    ): PackDownloadResult {
        val installedNow = installed()
        val missing = route.filter { pack ->
            installedNow.none { it.source == pack.source && it.target == pack.target }
        }
        if (missing.isEmpty()) {
            // 路由上的包已齐：返回路由首包的已安装记录。
            val first = route.firstOrNull()?.let { pack ->
                installedNow.firstOrNull { it.source == pack.source && it.target == pack.target }
            }
            return first?.let { PackDownloadResult.Success(it) }
                ?: PackDownloadResult.Failed("pack_not_found", "该方向没有可下载的语言包")
        }
        val models = missing.map { pack ->
            FoxletModelRegistry.find(registry, pack.source, pack.target)
                ?: return PackDownloadResult.Failed(
                    "pack_not_found",
                    "没有 ${pack.source} → ${pack.target} 的语言包",
                )
        }
        val total = models.sumOf { it.sizeBytes }
        var base = 0L
        var last: InstalledPack? = null
        for (model in models) {
            try {
                last = backend.download(model) { downloaded, _ ->
                    onProgress(base + downloaded, total)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: PackCorruptException) {
                return PackDownloadResult.Failed("pack_corrupt", "语言包校验失败（文件损坏），已删除残包，请重试")
            } catch (e: Exception) {
                return PackDownloadResult.Failed(
                    "pack_download_failed",
                    "语言包下载失败：${e.message.orEmpty()}",
                )
            }
            base += model.sizeBytes
        }
        onProgress(total, total)
        return last?.let { PackDownloadResult.Success(it) }
            ?: PackDownloadResult.Failed("pack_download_failed", "语言包下载失败")
    }

    /** 删除已安装包；成功返回 true。 */
    suspend fun delete(pack: InstalledPack): Boolean = backend.delete(pack)
}

/**
 * 生产后端：Foxlet 的公开 [ModelManager]（经进程内唯一的 Foxlet 实例，
 * 见 [FoxletInstance]；`Catalog` 是库内 internal，宿主不可直接用）。
 * 模型文件落盘根为 [modelsDir]（`model/translation/`）；下载描述符按
 * Hime 的注册表快照（[FoxletModelRegistry]）构造——地址与 sha256 一律
 * 取快照，不信任表外地址；下载后带校验重列复核。
 */
class FoxletPackBackend(
    context: Context,
    private val modelsDir: File = com.jobeen.hime.data.App.translationPackDir,
) : TranslationPackBackend {
    private val appContext = context.applicationContext

    /** 注册表快照（惰性读盘一次；只在 IO 线程首次访问）。 */
    private val registry: List<FoxletModelRegistry.Model> by lazy {
        FoxletModelRegistry.load(appContext)
    }

    private suspend fun models(): io.github.yinvoker.foxlet.ModelManager =
        FoxletInstance.get(appContext, modelsDir).models

    override suspend fun installed(): List<InstalledPack> = withContext(Dispatchers.IO) {
        val manager = models()
        registry.flatMap { model ->
            // 先验后装：带校验重列，损坏包不进“已装”列表（Skip 会让损坏包仍显已装，
            // 直到使用时才由 Check 重列＋删包）。
            manager.listInstalled(
                LanguagePair(model.from, model.to),
                io.github.yinvoker.foxlet.VerificationMode.Check,
            ).map {
                InstalledPack(it.pair.source, it.pair.target, it.version, it.sizeBytes)
            }
        }
    }

    override suspend fun download(
        model: FoxletModelRegistry.Model,
        onProgress: (downloaded: Long, total: Long) -> Unit,
    ): InstalledPack = withContext(Dispatchers.IO) {
        val manager = models()
        // 描述符按 Hime 注册表快照构造（与库内嵌 TSV 逐项核对过一致）。
        val descriptor = io.github.yinvoker.foxlet.ModelDescriptor(
            LanguagePair(model.from, model.to),
            model.version,
            model.files.map {
                io.github.yinvoker.foxlet.ModelAsset(it.name, it.size, it.sha256, it.url)
            },
        )
        try {
            manager.download(descriptor, io.github.yinvoker.foxlet.DownloadOptions()) { progress ->
                onProgress(progress.downloadedBytes, progress.totalBytes)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (looksLikeChecksumFailure(e)) throw PackCorruptException(e.message.orEmpty())
            throw e
        }
        // 下载后复核：该方向必须出现在带校验的已安装列表里，否则视为
        // 损坏包——删残包并报 pack_corrupt，绝不静默装机。
        val verified = manager.listInstalled(
            LanguagePair(model.from, model.to),
            io.github.yinvoker.foxlet.VerificationMode.Check,
        ).firstOrNull()
        if (verified == null) {
            runCatching { manager.deleteAll(LanguagePair(model.from, model.to)) }
            throw PackCorruptException("${model.from} → ${model.to} 校验失败")
        }
        InstalledPack(verified.pair.source, verified.pair.target, verified.version, verified.sizeBytes)
    }

    override suspend fun delete(pack: InstalledPack): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            models().deleteAll(LanguagePair(pack.source, pack.target))
        }.isSuccess
    }

    override suspend fun modelFor(source: String, target: String): LocalModel? =
        withContext(Dispatchers.IO) {
            runCatching {
                models().findUsable(LanguagePair(source, target))
            }.getOrNull()
        }

    /** 校验类失败的启发式判定：库内校验抛出的异常文案带校验关键词。 */
    private fun looksLikeChecksumFailure(e: Exception): Boolean {
        val text = (e.message.orEmpty() + " " + e.javaClass.simpleName).lowercase()
        return text.contains("sha256") || text.contains("checksum") ||
            text.contains("verif") || text.contains("digest") ||
            text.contains("corrupt")
    }
}
