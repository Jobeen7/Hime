// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jobeen.hime.R
import com.jobeen.hime.base.CrashTrap
import com.jobeen.hime.base.log.AppLogBuffer
import com.jobeen.hime.base.log.DiagExport
import com.jobeen.hime.base.log.DiagPackage
import com.jobeen.hime.base.util.FileStamp
import com.jobeen.hime.data.manager.AppReset
import com.jobeen.hime.skin.diag.DiagExporter
import com.jobeen.hime.skin.diag.DiagLog
import com.jobeen.hime.skin.perf.PerfMonitor
import com.jobeen.hime.ui.theme.prism.prismColors
import com.jobeen.hime.ui.theme.prism.prismType
import timber.log.Timber
import com.jobeen.hime.skin.diag.DiagPrefs
import com.jobeen.hime.ui.MainActivity
import com.jobeen.hime.ui.screen.ScreenComponent.GroupCard
import com.jobeen.hime.ui.screen.ScreenComponent.NavRow
import com.jobeen.hime.ui.screen.ScreenComponent.ResetConfirmDialogs
import com.jobeen.hime.ui.screen.ScreenComponent.SwitchRow
import com.jobeen.hime.ui.screen.ScreenComponent.rowSubFontSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.collectAsState
import com.jobeen.hime.BuildConfig
import com.jobeen.hime.base.net.UpdateCheckResult
import com.jobeen.hime.base.net.VersionChecker
import com.jobeen.hime.base.update.ApkDownloadService
import com.jobeen.hime.base.update.ApkDownloadState
import com.jobeen.hime.base.update.AppUpdateManager
import com.jobeen.hime.ui.screen.ScreenComponent.ActionRow
import com.jobeen.hime.ui.theme.prism.PrismSmallButton
import com.jobeen.hime.ui.theme.prism.PrismTextButton

/**
 * 「关于」页签的内容：对齐 Jime 1.1.21.17 的关于页（真机取数）。
 *
 * Jime 的关于页不是「一列入口」，而是**先一张 hero 卡**（图标／应用名／
 * 版本号／一句话简介），**再一张设置卡**：
 *   外观与主题 ›
 *   诊断模式      [开关]  ← 副标题「开启后记录按键到上屏的耗时，用于…」
 *   导出诊断日志 ›
 *   第三方组件与许可证 ›
 *   重置应用设置 ›
 *
 * Hime 独有的「运行日志」按功能类别并入诊断组（导出诊断日志之后），
 * 不新开分组、也不删功能——Jime 那页没有这一行，但 Hime 的日志入口
 * 需要留在原处。
 */
@Composable
fun AboutTabContent(
    onOpenTheme: () -> Unit,
    onOpenLogs: () -> Unit,
    onOpenLicenses: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val versionName = remember {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: "1.0"
    }
    val versionCode = remember {
        runCatching {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                info.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                info.versionCode.toLong()
            }
        }.getOrNull() ?: 0L
    }
    // 诊断模式：与 DiagLog 的 DEBUG 级门控同一个偏好键，开关立即生效。
    var diagMode by remember { mutableStateOf(DiagPrefs.isDiagnosticMode(context)) }
    // 重置两步确认在本页内完成（Jime 也是就地弹框，不跳页）。
    var resetStep by remember { mutableStateOf(0) }
    var resetting by remember { mutableStateOf(false) }
    // 模块自检（Hime 独有）：点行即跑，结果就地展示。
    var selfCheckResult by remember { mutableStateOf<String?>(null) }

    // ---- 自更新（Jime 口径：版本号点按触发检查；查到新版在行内展开）----
    var checkingUpdate by remember { mutableStateOf(false) }
    var updateInfo by remember { mutableStateOf<UpdateCheckResult.Available?>(null) }
    // 下载跑在 ApkDownloadService 前台服务里：离开本页不取消，
    // 本页订阅进程内共享状态同步行内进度／完成／失败。
    val downloadState by ApkDownloadService.state.collectAsState()
    var downloadVersion by remember { mutableStateOf<String?>(null) }
    var downloadedFile by remember { mutableStateOf<java.io.File?>(null) }
    val downloading = downloadState is ApkDownloadState.Running
    val downloadPercent = (downloadState as? ApkDownloadState.Running)?.percent ?: 0
    val msgCheckFailed = stringResource(R.string.update_check_failed)
    val msgAvailable = stringResource(R.string.update_available)
    val msgLatest = stringResource(R.string.update_latest)
    val msgDownloadFailed = stringResource(R.string.update_download_failed)
    val msgDownloadStarted = stringResource(R.string.apk_download_started)
    val msgNeedPermission = stringResource(R.string.update_need_permission)
    val msgDebugUnsupported = stringResource(R.string.debug_update_unsupported)

    fun toast(msg: String) {
        android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_SHORT).show()
    }

    // 只认本页启动的那一路：完成 → 行内出「立即安装」；
    // 失败 → Toast；取消是用户主动操作，不再提示。
    androidx.compose.runtime.LaunchedEffect(downloadState) {
        val expected = downloadVersion ?: return@LaunchedEffect
        when (val s = downloadState) {
            is ApkDownloadState.Completed -> if (s.version == expected) downloadedFile = s.file
            is ApkDownloadState.Failed -> if (s.version == expected) {
                downloadVersion = null
                toast(msgDownloadFailed)
            }
            else -> Unit
        }
    }

    fun tryInstall() {
        val file = downloadedFile ?: return
        if (AppUpdateManager.needsInstallPermission(context)) {
            toast(msgNeedPermission)
            runCatching { AppUpdateManager.openInstallPermissionSettings(context) }
            return
        }
        runCatching { AppUpdateManager.installApk(context, file) }
            .onSuccess { updateInfo = null }
            .onFailure { toast(msgDownloadFailed) }
    }

    fun startDownload() {
        val info = updateInfo ?: return
        if (downloading) return
        downloadVersion = info.version
        downloadedFile = null
        ApkDownloadService.startDownload(
            context, info.apkUrl, info.apkName, info.apkSize, info.apkSha256, info.version,
        )
        toast(msgDownloadStarted)
    }

    fun cancelDownload() {
        downloadVersion = null
        ApkDownloadService.cancelDownload(context)
    }

    /** 检查更新（版本号点按触发）。 */
    fun checkUpdate() {
        if (BuildConfig.DEBUG) {
            toast(msgDebugUnsupported)
            return
        }
        if (checkingUpdate) return
        checkingUpdate = true
        scope.launch {
            val result = VersionChecker.check(versionName)
            checkingUpdate = false
            when (result) {
                is UpdateCheckResult.Available -> {
                    if (result.apkUrl.isEmpty()) {
                        // 发行版没有 APK 资产时退回旧流程：打开 Release 页。
                        toast(msgAvailable)
                        runCatching {
                            context.startActivity(
                                android.content.Intent(
                                    android.content.Intent.ACTION_VIEW,
                                    android.net.Uri.parse(result.pageUrl),
                                ),
                            )
                        }.onFailure { toast(msgCheckFailed) }
                    } else {
                        updateInfo = result
                    }
                }
                UpdateCheckResult.Latest -> {
                    if (!downloading) updateInfo = null
                    toast(msgLatest)
                }
                UpdateCheckResult.Failed -> {
                    if (!downloading) updateInfo = null
                    toast(msgCheckFailed)
                }
            }
        }
    }

    val diagShareTitle = stringResource(R.string.about_diag_share)
    val msgContactOpenFailed = stringResource(R.string.about_contact_open_failed)
    val msgDiagFailed = stringResource(R.string.about_diag_failed)
    val msgResetFailed = stringResource(R.string.about_reset_failed)

    // 导出诊断日志与联系入口：.11 AboutScreen 现行逻辑整段保留
    // （本地模型版是 .9 旧导出：只打包缓冲+最近崩溃、空包门、cacheDir
    // 根目录落盘；.11 已改全量诊断包+shared 落盘+断点日志，且删了
    // about_diag_empty 字符串——照旧版会编译不过且退回 .11 修复）。
    /** 诊断导出：共用 diagnostic.txt 全文（头 + 状态快照 + 崩溃 +
     * 资产核对 + 环形缓冲）+ logs/ + crash/（含 crash/index.txt
     * 与 crash_journal.txt）+ performance/（PerfMonitor 的
     * perf-*.jsonl），打包成 zip 分享。快照/资产/崩溃永远有内容，
     * 故不再设“空包不分享”门（旧门只认缓冲与最近崩溃）。失败时把
     * 断点（步骤 + 异常类）写进日志缓冲（元数据级，无用户内容），
     * 下次导出成功时可直接从日志里看到上次断在哪一步；用户侧仍
     * 只出 Toast。采集与写盘都在 IO 线程，不阻塞键盘；完成后回主
     * 线程起分享 / 弹提示（沿用本页 doReset 的协程体例）。 */
    suspend fun exportDiag() {
        var step = "build-txt"
        runCatching {
            val now = FileStamp.stamp(System.currentTimeMillis())
            val appContext = context.applicationContext
            val built = withContext(Dispatchers.IO) {
                val entries = AppLogBuffer.entries.value
                val (overflowDropped, dedupDropped) = AppLogBuffer.droppedCounts()
                val txt = DiagPackage.buildFullDiagnosticText(
                    appContext, versionName, now, entries, overflowDropped, dedupDropped,
                )
                val extRoot = appContext.getExternalFilesDir(null) ?: appContext.filesDir
                val logsDir = DiagLog.logsDir() ?: java.io.File(extRoot, "logs")
                val crashDir = java.io.File(appContext.filesDir, "crash")
                val records = CrashTrap.listCrashRecords(crashDir)
                val extraFiles = buildList {
                    DiagExporter.collectLogs(logsDir).forEach { add("logs/${it.name}" to it) }
                    DiagExporter.collectCrashes(crashDir)
                        .forEach { add("crash/${it.name}" to it) }
                    DiagExporter.collectJournal(crashDir)
                        ?.let { add("crash/${it.name}" to it) }
                    PerfMonitor.performanceFiles()
                        .forEach { add("performance/${it.name}" to it) }
                }
                val extraTexts = listOf(
                    "crash/index.txt" to DiagPackage.formatCrashIndex(
                        records, versionName, FileStamp::formatDisplay,
                    ),
                )
                Triple(txt, extraFiles, extraTexts)
            }
            step = "write-zip"
            // 落盘必须进 cacheDir/shared/（file_paths.xml 唯一覆盖诊断 zip 的根）；
            // 旧实现写 cacheDir 根目录，getUriForFile 恒抛 IllegalArgumentException。
            val zipFile = withContext(Dispatchers.IO) {
                DiagExport.writeDiagZip(
                    DiagExport.diagZipFile(context.cacheDir, now),
                    built.first, built.second, built.third,
                )
            }
            step = "get-uri"
            val uri = androidx.core.content.FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                zipFile,
            )
            step = "start-share"
            val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                type = "application/zip"
                putExtra(android.content.Intent.EXTRA_STREAM, uri)
                addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(
                android.content.Intent.createChooser(
                    intent,
                    diagShareTitle,
                ),
            )
        }.onFailure { e ->
            Timber.tag("DiagExport").e(e, "DiagExport failed at $step: ${e::class.java.simpleName}")
            toast(msgDiagFailed)
        }
    }


    /** 联系入口：只开 AboutContact 的公开 GitHub 链接（常量，无用户输入）；
     * 打开失败时 Toast（沿用本页 checkUpdate 的 runCatching + Toast 体例）。 */
    fun openContactUrl(url: String) {
        runCatching {
            context.startActivity(
                android.content.Intent(
                    android.content.Intent.ACTION_VIEW,
                    android.net.Uri.parse(url),
                ),
            )
        }.onFailure { toast(msgContactOpenFailed) }
    }


    Column(modifier = Modifier.fillMaxWidth()) {
        // hero 卡：居中图标＋应用名＋版本号＋简介，留白比列表卡宽松。
        GroupCard {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_about_logo),
                    contentDescription = stringResource(R.string.app_name),
                    // 2026-12-11 去重：logo 原来也可点进运行日志，与下面
                    // 「运行日志」那一行是同一个入口；只保留显式那一行。
                    modifier = Modifier
                        .size(100.dp)
                        .clip(RoundedCornerShape(2.dp)),
                )
                Spacer(Modifier.height(14.dp))
                Text(
                    text = stringResource(R.string.hero_app_name),
                    style = prismType.title3,
                    fontWeight = FontWeight.Bold,
                    color = prismColors.label,
                )
                Spacer(Modifier.height(10.dp))
                // 版本号点按＝检查更新（Jime 口径：不放「检查更新」按钮）。
                Text(
                    text = stringResource(R.string.about_version_pill, versionName, versionCode),
                    style = prismType.subheadline,
                    color = prismColors.secondaryLabel,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(enabled = !checkingUpdate && !BuildConfig.DEBUG) {
                            checkUpdate()
                        }
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    text = stringResource(R.string.about_description_text),
                    style = prismType.subheadline,
                    lineHeight = 20.sp,
                    color = prismColors.secondaryLabel,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        // 查到新版后在行内展开（不弹对话框）：一行版本信息 + 操作按钮，
        // 下载中再出一行进度条。
        updateInfo?.let { info ->
            Spacer(Modifier.height(16.dp))
            GroupCard {
                ActionRow(
                    title = stringResource(R.string.update_found_version, info.version),
                    subtitle = stringResource(
                        R.string.update_package_size,
                        android.text.format.Formatter.formatFileSize(context, info.apkSize),
                    ),
                    trailing = {
                        when {
                            downloading -> Text(
                                stringResource(R.string.update_downloading, downloadPercent),
                                fontSize = rowSubFontSize,
                                color = prismColors.secondaryLabel,
                            )
                            downloadedFile != null -> PrismSmallButton(
                                text = stringResource(R.string.update_install_now),
                                onClick = { tryInstall() },
                            )
                            else -> PrismSmallButton(
                                text = stringResource(R.string.update_download_install),
                                onClick = { startDownload() },
                            )
                        }
                    },
                )
                if (downloading) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        androidx.compose.material3.LinearProgressIndicator(
                            progress = { downloadPercent / 100f },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            PrismTextButton(
                                text = stringResource(R.string.update_cancel_download),
                                onClick = { cancelDownload() },
                                contentColor = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))

        GroupCard {
            NavRow(
                title = stringResource(R.string.about_theme_entry),
                onClick = onOpenTheme,
            )
            SwitchRow(
                title = stringResource(R.string.about_diag_mode),
                subtitle = stringResource(R.string.about_diag_mode_sub),
                checked = diagMode,
                onCheckedChange = {
                    diagMode = it
                    DiagPrefs.setDiagnosticMode(context, it)
                },
            )
            NavRow(
                title = stringResource(R.string.about_diag_export),
                onClick = { scope.launch { exportDiag() } },
            )
            NavRow(
                title = stringResource(R.string.app_logs),
                onClick = onOpenLogs,
            )
            NavRow(
                title = stringResource(R.string.about_selfcheck),
                onClick = { selfCheckResult = runMergedSelfCheck(context) },
            )
            selfCheckResult?.let { text ->
                // 自检结果是一段等宽键值转储（每行 "key: value"）：用等宽字、
                // 12/17 行高、上下留白，长行才读得出「一行一条」的结构；
                // 用正文字体的话长行会按中文断行规则乱折。
                Text(
                    text = text,
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                    style = prismType.caption1,
                    lineHeight = 17.sp,
                    color = prismColors.secondaryLabel,
                    // 横向留白由外层 GroupCard 提供（24dp）；这里再加 24dp 会
                    // 变成 48dp，自检转储会比上面的 NavRow 缩进一大截。
                    modifier = Modifier.padding(vertical = 10.dp),
                )
            }
            NavRow(
                title = stringResource(R.string.licenses_index),
                onClick = onOpenLicenses,
            )
            // .11 新增联系入口（公开仓库/issues）：页签版同样保留，
            // 不因换 hero 卡布局而丢入口。
            NavRow(
                title = stringResource(R.string.about_contact_repo),
                onClick = { openContactUrl(AboutContact.REPO_URL) },
            )
            NavRow(
                title = stringResource(R.string.about_contact_issues),
                onClick = { openContactUrl(AboutContact.ISSUES_URL) },
            )
            NavRow(
                title = stringResource(R.string.about_reset),
                onClick = { if (!resetting) resetStep = 1 },
            )
        }

        if (resetting) {
            Text(
                text = stringResource(R.string.about_reset_busy),
                fontSize = rowSubFontSize,
                color = prismColors.secondaryLabel,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
            )
        }
    }

    ResetConfirmDialogs(
        step = resetStep,
        onStepChange = { resetStep = it },
        onConfirmed = {
            if (!resetting) {
                resetting = true
                scope.launch {
                    val result = AppReset.resetToInitialState(context)
                    resetting = false
                    result.onSuccess {
                        val intent = android.content.Intent(context, MainActivity::class.java).apply {
                            flags = android.content.Intent.FLAG_ACTIVITY_NEW_TASK or
                                android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK
                        }
                        context.startActivity(intent)
                        (context as? android.app.Activity)?.finish()
                    }.onFailure {
                        android.widget.Toast.makeText(
                            context,
                            msgResetFailed,
                            android.widget.Toast.LENGTH_SHORT,
                        ).show()
                    }
                }
            }
        },
    )
}
