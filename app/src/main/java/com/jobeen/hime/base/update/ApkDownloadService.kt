// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.base.update

import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.IBinder
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.jobeen.hime.R
import com.jobeen.hime.base.notify.NotificationChannels
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import timber.log.Timber
import java.io.File

/**
 * 应用内更新下载状态（进程内共享，供关于页行内卡片同步进度）。
 *
 * [runId] 区分多次下载：关于页只认本次启动的那一路完成事件，
 * 旧一路的 Completed 不会把新一路的卡片误标成“可安装”。
 */
sealed interface ApkDownloadState {
    data object Idle : ApkDownloadState
    data class Running(
        val runId: Long,
        val version: String,
        val percent: Int,
        val downloaded: Long,
        val total: Long,
    ) : ApkDownloadState

    data class Completed(val runId: Long, val version: String, val file: File) : ApkDownloadState
    data class Failed(val runId: Long, val version: String, val reason: String) : ApkDownloadState
    data class Cancelled(val runId: Long, val version: String) : ApkDownloadState
}

/**
 * 应用自更新 APK 前台下载服务（D07）。
 *
 * 此前下载跑在关于页的组合协程里：离开关于页即取消，几十 MB 的包
 * 几乎下不完。本服务只包一层前台壳，下载本身仍走 [AppUpdateManager]
 *（HTTPS 直链、大小双关卡 + 登记 SHA-256 校验、互斥、半成品清理），
 * 不另写传输逻辑：
 * - 前台 dataSync，通知 ID 1003，渠道 app_update（IMPORTANCE_LOW）；
 * - 进度通知带取消动作；完成通知点按即安装（缺“安装未知应用”
 *   授权时点按先进系统设置页）；失败通知诚实报失败，不静默；
 * - 一次性任务，被系统杀掉后不重启重下（START_NOT_STICKY）；
 * - 下载失败/取消时半成品与检查点保留在更新目录暂存区内，
 *   下次下载断点续传（见 [AppUpdateManager]）；本服务只清通知与共享状态。
 */
class ApkDownloadService : Service() {

    companion object {
        private const val ACTION_START_DOWNLOAD =
            "com.jobeen.hime.action.APK_DOWNLOAD_START"
        private const val ACTION_CANCEL =
            "com.jobeen.hime.action.APK_DOWNLOAD_CANCEL"

        private const val EXTRA_URL = "url"
        private const val EXTRA_APK_NAME = "apk_name"
        private const val EXTRA_EXPECTED_SIZE = "expected_size"
        private const val EXTRA_EXPECTED_SHA256 = "expected_sha256"
        private const val EXTRA_VERSION = "version"

        private val _state =
            MutableStateFlow<ApkDownloadState>(ApkDownloadState.Idle)

        /** 进程内下载状态：关于页订阅它同步行内进度/完成/失败。 */
        val state: StateFlow<ApkDownloadState> = _state.asStateFlow()

        /**
         * 启动下载。调用方须已确认有新版且拿到直链（见 AboutScreen）；
         * 正在下载时重复调用直接忽略（服务内另有 isDownloading 守门，
         * AppUpdateManager 的互斥是第二道）。
         */
        fun startDownload(
            context: Context,
            url: String,
            apkName: String,
            expectedSize: Long,
            expectedSha256: String,
            version: String,
        ) {
            val intent = Intent(context, ApkDownloadService::class.java).apply {
                action = ACTION_START_DOWNLOAD
                putExtra(EXTRA_URL, url)
                putExtra(EXTRA_APK_NAME, apkName)
                putExtra(EXTRA_EXPECTED_SIZE, expectedSize)
                putExtra(EXTRA_EXPECTED_SHA256, expectedSha256)
                putExtra(EXTRA_VERSION, version)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        /** 取消在途下载（关于页取消按钮与通知取消动作共用）。 */
        fun cancelDownload(context: Context) {
            val intent = Intent(context, ApkDownloadService::class.java).apply {
                action = ACTION_CANCEL
            }
            runCatching { context.startService(intent) }
        }

        /** 下载进度百分比（纯函数，供单测）：总量未知时报 0，不谎报。 */
        internal fun progressPercent(downloaded: Long, total: Long): Int {
            if (total <= 0 || downloaded <= 0) return 0
            return ((downloaded * 100) / total).toInt().coerceIn(0, 100)
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var notificationManager: NotificationManager

    @Volatile
    private var isDownloading = false

    @Volatile
    private var activeRunId: Long = 0L

    @Volatile
    private var activeVersion: String = ""

    @Volatile
    private var lastNotifiedPercent: Int = -1

    /** 在途下载协程：取消动作须同时断 Call 与 Job（见 [cancelActiveDownload]）。 */
    @Volatile
    private var downloadJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        notificationManager = getSystemService(NotificationManager::class.java)
        NotificationChannels.ensureChannels(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_DOWNLOAD -> {
                val url = intent.getStringExtra(EXTRA_URL).orEmpty()
                val apkName = intent.getStringExtra(EXTRA_APK_NAME).orEmpty()
                val version = intent.getStringExtra(EXTRA_VERSION).orEmpty()
                val expectedSize = intent.getLongExtra(EXTRA_EXPECTED_SIZE, 0L)
                val expectedSha256 = intent.getStringExtra(EXTRA_EXPECTED_SHA256).orEmpty()
                if (url.isBlank() || apkName.isBlank() || version.isBlank() || isDownloading) {
                    if (isDownloading) {
                        Timber.d("ApkDownloadService: download already running, ignoring")
                    } else {
                        Timber.w("ApkDownloadService: bad start intent")
                    }
                    stopSelf(startId)
                    return START_NOT_STICKY
                }
                isDownloading = true
                activeRunId = System.currentTimeMillis()
                activeVersion = version
                lastNotifiedPercent = -1
                _state.value = ApkDownloadState.Running(
                    runId = activeRunId,
                    version = version,
                    percent = 0,
                    downloaded = 0L,
                    total = expectedSize,
                )
                startForeground(
                    NotificationChannels.APP_UPDATE_NOTIFICATION_ID,
                    preparingNotification(),
                )
                scope.launch {
                    runDownload(url, apkName, expectedSize, expectedSha256, version)
                    downloadJob = null
                    stopSelf(startId)
                }.also { downloadJob = it }
            }
            ACTION_CANCEL -> {
                cancelActiveDownload()
                stopSelf(startId)
            }
            else -> stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        scope.cancel()
        isDownloading = false
        super.onDestroy()
    }

    private suspend fun runDownload(
        url: String,
        apkName: String,
        expectedSize: Long,
        expectedSha256: String,
        version: String,
    ) {
        val runId = activeRunId
        try {
            val file = AppUpdateManager.downloadApk(
                this, url, apkName, expectedSize, expectedSha256,
            ) { downloaded, total ->
                val percent = progressPercent(downloaded, total)
                _state.value = ApkDownloadState.Running(
                    runId = runId,
                    version = version,
                    percent = percent,
                    downloaded = downloaded,
                    total = total,
                )
                // 通知按百分比节流：同一下百分比不重复刷通知。
                if (percent != lastNotifiedPercent) {
                    lastNotifiedPercent = percent
                    notificationManager.notify(
                        NotificationChannels.APP_UPDATE_NOTIFICATION_ID,
                        progressNotification(version, percent, downloaded, total),
                    )
                }
            }
            isDownloading = false
            if (file == null) {
                // 大小/SHA 校验失败、HTTP 失败、URL 非 HTTPS 均落这里：
                // 不冒充成功，诚实报失败（原因只给通用文案，不记 URL）。
                val reason = getString(R.string.update_download_failed)
                _state.value = ApkDownloadState.Failed(runId, version, reason)
                showFailedNotification(reason)
                Timber.w("ApkDownloadService: download failed (version=$version)")
            } else {
                _state.value = ApkDownloadState.Completed(runId, version, file)
                showCompleteNotification(file)
                Timber.d("ApkDownloadService: download completed (version=$version)")
            }
        } catch (e: CancellationException) {
            isDownloading = false
            _state.value = ApkDownloadState.Cancelled(runId, version)
            notificationManager.cancel(NotificationChannels.APP_UPDATE_NOTIFICATION_ID)
            Timber.d("ApkDownloadService: download cancelled (version=$version)")
            // 不重抛：调用方在 runDownload 返回后 stopSelf；重抛会跳过
            // stopSelf 让服务空挂（CancellationException 在 launch 里
            // 不算崩溃，但会中断后续流程）。
        } catch (e: Exception) {
            isDownloading = false
            val reason = getString(R.string.update_download_failed)
            _state.value = ApkDownloadState.Failed(runId, version, reason)
            showFailedNotification(reason)
            Timber.w(e, "ApkDownloadService: download error (version=$version)")
        } finally {
            runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        }
    }

    private fun cancelActiveDownload() {
        if (!isDownloading) {
            notificationManager.cancel(NotificationChannels.APP_UPDATE_NOTIFICATION_ID)
            return
        }
        // Call + Job 双中断：只断 Call 时下载协程收尾仍可能把状态写成失败/
        // 完成；断 Job 让 runDownload 走 CancellationException 分支落“已取消”。
        // 取消发生在 onCall 赋值前的窗口由 AppUpdateManager 的 cancelled
        // 标志兜底（赋值时已取消立即取消）。
        AppUpdateManager.cancelDownload()
        downloadJob?.cancel()
        // downloadApk 的取消走 CancellationException 分支落状态；
        // 这里先清通知，状态由协程收尾时写（避免两路写状态打架）。
        notificationManager.cancel(NotificationChannels.APP_UPDATE_NOTIFICATION_ID)
    }

    private fun preparingNotification(): android.app.Notification =
        NotificationCompat.Builder(this, NotificationChannels.APP_UPDATE)
            .setContentTitle(getString(R.string.apk_download_notification_title))
            .setContentText(getString(R.string.apk_download_preparing))
            .setSmallIcon(R.drawable.ic_notification)
            .setOngoing(true)
            .setProgress(100, 0, true)
            .addAction(0, getString(R.string.update_cancel_download), cancelPendingIntent())
            .build()

    private fun progressNotification(
        version: String,
        percent: Int,
        downloaded: Long,
        total: Long,
    ): android.app.Notification {
        val downloadedMb = downloaded / (1024 * 1024)
        val totalMb = total / (1024 * 1024)
        return NotificationCompat.Builder(this, NotificationChannels.APP_UPDATE)
            .setContentTitle(getString(R.string.apk_download_notification_title))
            .setContentText(
                getString(R.string.apk_download_progress, percent, downloadedMb, totalMb),
            )
            .setSmallIcon(R.drawable.ic_notification)
            .setOngoing(true)
            .setProgress(100, percent, false)
            .addAction(0, getString(R.string.update_cancel_download), cancelPendingIntent())
            .build()
    }

    /** 完成通知：点按即安装；缺授权时点按先进系统设置页（文件留着）。 */
    private fun showCompleteNotification(file: File) {
        if (!NotificationChannels.isPostNotificationsGranted(this)) return
        val pending = if (AppUpdateManager.needsInstallPermission(this)) {
            PendingIntent.getActivity(
                this,
                1,
                Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:$packageName"),
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        } else {
            PendingIntent.getActivity(
                this,
                0,
                installIntent(file),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
        val text = if (AppUpdateManager.needsInstallPermission(this)) {
            getString(R.string.apk_install_permission_required_message)
        } else {
            getString(R.string.apk_download_complete_click_to_install)
        }
        val notification = NotificationCompat.Builder(this, NotificationChannels.APP_UPDATE)
            .setContentTitle(getString(R.string.apk_download_notification_title))
            .setContentText(text)
            .setSmallIcon(R.drawable.ic_notification)
            .setOngoing(false)
            .setAutoCancel(true)
            .setContentIntent(pending)
            .build()
        notificationManager.notify(NotificationChannels.APP_UPDATE_NOTIFICATION_ID, notification)
    }

    private fun showFailedNotification(reason: String) {
        if (!NotificationChannels.isPostNotificationsGranted(this)) return
        val notification = NotificationCompat.Builder(this, NotificationChannels.APP_UPDATE)
            .setContentTitle(getString(R.string.apk_download_notification_title))
            .setContentText(getString(R.string.apk_download_failed_with_reason, reason))
            .setSmallIcon(R.drawable.ic_notification)
            .setOngoing(false)
            .setAutoCancel(true)
            .build()
        notificationManager.notify(NotificationChannels.APP_UPDATE_NOTIFICATION_ID, notification)
    }

    private fun installIntent(file: File): Intent {
        val uri = androidx.core.content.FileProvider.getUriForFile(
            this, "$packageName.fileprovider", file,
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    private fun cancelPendingIntent(): PendingIntent =
        PendingIntent.getService(
            this,
            0,
            Intent(this, ApkDownloadService::class.java).apply { action = ACTION_CANCEL },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
}
