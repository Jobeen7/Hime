package com.jobeen.hime.base.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.jobeen.hime.base.net.HttpClientFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import timber.log.Timber
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * App 自更新：从 GitHub Release 直链下载正式版 APK 并调起系统安装，
 * 不再跳转浏览器到 Release 页。
 *
 * 下载落 cacheDir/update/（FileProvider 已授权该路径）；下载后校验
 * 文件大小与 GitHub 登记摘要，防止下错/下坏的文件被送进安装器。
 */
object AppUpdateManager {

    // 这些客户端只访问写死的 HTTPS 地址：禁止 https↔http 重定向，
    // 避免全局放开明文后被降级（明文仅供 WebDAV 在用户显式开启后使用）
    // 总时长上限（B-L10）：readTimeout 只约束两次读之间的间隔，慢速
    // 涓流能让整次下载无限拖长；30 分钟封顶仍容得下慢速网络下几十 MB
    // 的 APK，涓流挂起不再无界。
    private val client = HttpClientFactory.noSslDowngrade()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.MINUTES)
        .build()

    /** 供单测断言总时长上限存在（B-L10 回归守门）。 */
    internal val clientCallTimeoutMs: Long get() = client.callTimeoutMillis.toLong()

    @Volatile
    private var activeCall: Call? = null

    /**
     * 取消标志：只取消已创建的 call 会丢取消——取消发生在 onCall
     * 赋值前时下载照常跑完并报完成。故取消先立标志，onCall 赋值时
     * 若已取消立即取消（见 [downloadApk]）；新一路下载开始时清掉。
     */
    @Volatile
    private var downloadCancelled = false

    /**
     * 进程内下载互斥（B-M4）：同一时间只允许一路 downloadApk 在跑。
     * 此前只有 @Volatile 的 activeCall：两路并发时后一路覆盖前一路，
     * 先结束者的 finally 再把 activeCall 置空，后一路仍在下载时
     * cancelDownload() 成空操作。tryLock 抢不到即直接返回 null
     * （调用方按失败处理，UI 层已有 downloading 守门，正常路径
     * 不会并发到这里）。
     */
    private val downloadMutex = Mutex()

    fun updateDir(context: Context): File =
        File(context.cacheDir, "update").apply { mkdirs() }

    fun targetFile(context: Context, apkName: String): File =
        // 资产名来自远端 Release 元数据，只取 basename 拼接，防路径穿越写出更新目录
        File(updateDir(context), File(apkName).name.ifBlank { "hime-update.apk" })

    /** 取消标志/activeCall/互斥抢占的共用锁。 */
    private val stateLock = Any()

    fun cancelDownload() {
        synchronized(stateLock) {
            downloadCancelled = true
            activeCall?.cancel()
        }
    }

    /**
     * 登记在途调用（供 [downloadApk] 的 onCall 用）：赋值时若已取消
     * （取消发生在赋值前）立即取消，关掉取消竞态窗口。
     */
    internal fun trackDownloadCall(call: Call) {
        synchronized(stateLock) {
            activeCall = call
            if (downloadCancelled) call.cancel()
        }
    }

    internal fun resetCancelStateForTest() {
        synchronized(stateLock) {
            downloadCancelled = false
            activeCall = null
        }
    }

    /**
     * 下载 APK 到目标文件。[onProgress] 回调 (已下载字节, 总字节)，
     * 总字节未知时为发布资产声明的 [expectedSize]。
     * 成功返回文件；失败返回 null；协程取消以 CancellationException
     * 穿透，由调用方按取消处理。
     *
     * 下载走唯一实现 [ResumableDownload]（强 ETag + 检查点 + Range
     * 续传 + 完成 SHA）：此前无续传、断点即重下；现半成品与检查点
     * 留在更新目录的 `<目标名>.resume/` 暂存区内供下次续传，失败/
     * 取消不再删半成品。大小双关卡（B-M5：服务端 Content-Length
     * 与资产 expectedSize 任一对不上即拒）与登记 SHA-256 校验由
     * 共享实现承担；摘要格式非法时直接拒收（旧口径：失配即拒，
     * 不降级放行）。登记摘要或登记大小任一缺失即拒应用内下载
     * （P2-3：只剩一道关卡时不把包送进安装器，调用方退回打开
     * Release 页）。互斥、HTTPS 门、取消仍在本函数。
     */
    suspend fun downloadApk(
        context: Context,
        url: String,
        apkName: String,
        expectedSize: Long,
        expectedSha256: String = "",
        onProgress: (downloaded: Long, total: Long) -> Unit,
    ): File? = withContext(Dispatchers.IO) {
        // 下载地址来自远端 Release 元数据：只接受 HTTPS（全局已放开明文，不能依赖系统拦截）
        if (!url.startsWith("https://", ignoreCase = true)) {
            Timber.w("App update URL rejected: not https")
            return@withContext null
        }
        val target = targetFile(context, apkName)
        var call: Call? = null
        var locked = false
        try {
            // 先抢互斥再复位取消标志，且与 cancelDownload 同锁：
            // 并发第二路抢不到锁直接拒绝，不得清掉第一路的取消
            // 标志；抢到锁后复位与取消互斥，窗口内取消要么在
            // 复位前（属上一路，作废）要么在复位后立标志，
            // 注册侧 trackDownloadCall 见标志即取消调用。
            val acquired = synchronized(stateLock) {
                if (downloadMutex.tryLock()) {
                    downloadCancelled = false
                    true
                } else {
                    false
                }
            }
            if (!acquired) {
                Timber.w("App update download already running, ignoring duplicate call")
                return@withContext null
            }
            locked = true
            downloadApkTo(
                target, url, expectedSize, expectedSha256, onProgress,
                onCall = { call = it; trackDownloadCall(it) },
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "App update download failed")
            null
        } finally {
            // 只清自己的 call（B-M4 的另一半：无条件置空会清掉后一路
            // 的 call）；互斥锁随本次下载结束释放（未抢到锁时不解）。
            if (call != null && activeCall === call) activeCall = null
            if (locked) downloadMutex.unlock()
        }
    }

    /**
     * APK 下载的传输一步（供单测注入伪造服务端；生产经 [downloadApk]）：
     * 唯一实现 [ResumableDownload] 下载到暂存区，成功后改名落盘到
     * [target]。失败返回 null；取消以 CancellationException 穿透。
     * 半成品与检查点保留供下次续传，不再像旧实现那样失败即删；
     * 旧格式 `<目标名>.part` 已无读取方，入口处顺手清掉。
     */
    internal suspend fun downloadApkTo(
        target: File,
        url: String,
        expectedSize: Long,
        expectedSha256: String = "",
        onProgress: (downloaded: Long, total: Long) -> Unit = { _, _ -> },
        client: OkHttpClient = this.client,
        onCall: (Call) -> Unit = {},
    ): File? {
        // expectedSize <= 0 视为缺失（旧 sizeCheckPassed 同口径：只验 >0 的一道）。
        val size = expectedSize.takeIf { it > 0 } ?: 0L
        val expected = expectedSha256.trim().lowercase()
        if (expected.isNotEmpty() && !expected.matches(Regex("[0-9a-f]{64}"))) {
            Timber.w("App update SHA-256 malformed, refusing download")
            return null
        }
        // P2-3：登记摘要或登记大小任一缺失即拒应用内下载——
        // 只有大小校验或只有摘要校验时不把包送进安装器。
        if (expected.isEmpty() || size <= 0L) {
            Timber.w("App update refused: missing registered SHA-256 or size")
            return null
        }
        File(target.path + ".part").delete()
        return try {
            var downloaded = 0L
            val ok = DownloadToFile.download(
                client,
                url,
                target,
                assetSize = size,
                expectedSha256 = expected.ifEmpty { null },
                onProgress = { downloadedBytes, total -> onProgress(downloadedBytes, total) },
                onCall = onCall,
                // 落盘 rename 失败后走 copyTo 兜底，预留须含等体积发布量。
                publishByCopy = true,
                // 先删旧目标再 rename 的时序窗口：rename 失败时不能把「已删旧
                // 包 + 只有暂存件」当成功返回——走 copyTo 兜底并显式校验目标
                // 长度（校验仍在调用方，见下）。
                finalize = { part, file ->
                    downloaded = part.length()
                    if (file.exists()) file.delete()
                    if (!part.renameTo(file)) {
                        part.copyTo(file, overwrite = true)
                    }
                    true
                },
            )
            if (!ok) return null
            if (!target.exists() || target.length() != downloaded) {
                Timber.w("App update finalize failed: target missing or size changed")
                return null
            }
            target
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "App update download failed")
            null
        }
    }


    // 安装前不再本地读包验签（Q12 已拆）：下载环节已做大小＋登记
    // 摘要校验，系统安装器对签名不一致的覆盖安装本身就拒绝，这道
    // 前置比对纯属重复劳动、还多一个误拒点

    /** 是否还缺「安装未知应用」授权（API 26 起按应用单独授权，低版本无此门） */
    fun needsInstallPermission(context: Context): Boolean =
        Build.VERSION.SDK_INT >= 26 && !context.packageManager.canRequestPackageInstalls()

    /** 打开本应用的「安装未知应用」系统设置页 */
    fun openInstallPermissionSettings(context: Context) {
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    /**
     * APK 安装 Intent 共用构造器（D 批 B-C5）：与
     * ApkDownloadService.installIntent 同款 FileProvider 安装
     * Intent（ACTION_VIEW＋APK mime＋读授权＋NEW_TASK），只留一份；
     * 通知点按（PendingIntent）与直接安装（startActivity）共用。
     */
    internal fun buildApkInstallIntent(context: Context, file: File): Intent {
        val uri = FileProvider.getUriForFile(
            context, "${context.packageName}.fileprovider", file,
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    /** 调起系统安装器安装已下载的 APK */
    fun installApk(context: Context, file: File) {
        context.startActivity(buildApkInstallIntent(context, file))
    }
}
