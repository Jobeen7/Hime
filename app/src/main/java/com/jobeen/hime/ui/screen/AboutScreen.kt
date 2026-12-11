package com.jobeen.hime.ui.screen

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jobeen.hime.BuildConfig
import com.jobeen.hime.R
import com.jobeen.hime.base.CrashTrap
import com.jobeen.hime.base.log.AppLogBuffer
import com.jobeen.hime.base.log.DiagPackage
import com.jobeen.hime.base.net.UpdateCheckResult
import com.jobeen.hime.base.net.VersionChecker
import com.jobeen.hime.base.update.AppUpdateManager
import com.jobeen.hime.base.update.ApkDownloadService
import com.jobeen.hime.base.update.ApkDownloadState
import com.jobeen.hime.base.util.FileStamp
import com.jobeen.hime.data.manager.AppReset
import com.jobeen.hime.ui.MainActivity
import com.jobeen.hime.base.log.DiagExport
import com.jobeen.hime.skin.diag.DiagPrefs
import com.jobeen.hime.skin.perf.PerfMonitor
import com.jobeen.hime.skin.diag.DiagExporter
import com.jobeen.hime.skin.diag.DiagLog
import timber.log.Timber
import com.jobeen.hime.ui.screen.ScreenComponent.ActionRow
import com.jobeen.hime.ui.screen.ScreenComponent.GroupCard
import com.jobeen.hime.ui.screen.ScreenComponent.NavRow
import com.jobeen.hime.ui.screen.ScreenComponent.ResetConfirmDialogs
import com.jobeen.hime.ui.screen.ScreenComponent.SwitchRow
import com.jobeen.hime.ui.screen.ScreenComponent.rowSubFontSize
import com.jobeen.hime.ui.theme.prism.PrismSmallButton
import com.jobeen.hime.ui.theme.prism.PrismTextButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(onBack: () -> Unit, onOpenLogs: () -> Unit = {}, initialSection: String? = null) {
    val context = LocalContext.current
    val versionName = remember {
        try {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            info.versionName ?: "1.0"
        } catch (e: Exception) {
            // P1-6：自家包信息读不到时回落 "1.0"，同时落盘（不再空 catch）。
            Timber.w(e, "AboutScreen versionName fallback")
            "1.0"
        }
    }
    val versionCode = remember {
        try {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                info.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                info.versionCode.toLong()
            }
        } catch (e: Exception) {
            // P1-6：同上，回落 0L 并落盘。
            Timber.w(e, "AboutScreen versionCode fallback")
            0L
        }
    }
    var checkingUpdate by remember { mutableStateOf(false) }
    // 2026-12-10：Jime 的「关于」页签把外观与主题、许可证直接列在页签上，
    // 不再套一层「关于我们」。主页关于页签因此带分段键直达这两个子页。
    var showLicenses by remember { mutableStateOf(initialSection == "licenses") }
    var showTheme by remember { mutableStateOf(initialSection == "theme") }
    val scope = rememberCoroutineScope()
    // 自更新内联状态（查到新版后在「版本更新」组内展开，不弹对话框）
    var updateInfo by remember { mutableStateOf<UpdateCheckResult.Available?>(null) }
    // 下载跑在 ApkDownloadService 前台服务里（D07）：离开本页不取消，
    // 本页订阅进程内共享状态同步行内进度/完成/失败。
    val downloadState by ApkDownloadService.state.collectAsState()
    // 本页启动的那一路下载的版本号：只认领这一路的完成/失败事件，
    // 旧一路的状态不误标新一路的卡片。
    var downloadVersion by remember { mutableStateOf<String?>(null) }
    var downloadedFile by remember { mutableStateOf<java.io.File?>(null) }
    val downloading = downloadState is ApkDownloadState.Running
    val downloadPercent = (downloadState as? ApkDownloadState.Running)?.percent ?: 0
    // 协程内不可用 stringResource，提前在组合阶段解析
    val msgCheckFailed = stringResource(R.string.update_check_failed)
    val msgAvailable = stringResource(R.string.update_available)
    val msgLatest = stringResource(R.string.update_latest)
    val msgDownloadFailed = stringResource(R.string.update_download_failed)
    val msgDownloadStarted = stringResource(R.string.apk_download_started)
    val msgNeedPermission = stringResource(R.string.update_need_permission)
    val msgDebugUnsupported = stringResource(R.string.debug_update_unsupported)
    val msgDiagFailed = stringResource(R.string.about_diag_failed)
    val msgContactOpenFailed = stringResource(R.string.about_contact_open_failed)
    val diagShareTitle = stringResource(R.string.about_diag_share)
    val msgResetFailed = stringResource(R.string.about_reset_failed)
    var resetStep by remember { mutableStateOf(0) }
    var resetting by remember { mutableStateOf(false) }
    // 诊断模式开关（与既有实现同口径）：读写 DiagPrefs，PerfMonitor 监听同一偏好键，
    // 开关即时生效、无需重启；默认关闭（DiagPrefs 缺省值 false）。
    var diagMode by remember { mutableStateOf(DiagPrefs.isDiagnosticMode(context)) }
    // 模块自检结果（原合并页分流）：点行即跑，结果只展示。
    var selfCheckResult by remember { mutableStateOf<String?>(null) }

    fun toast(msg: String) {
        android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_SHORT).show()
    }

    // 只认本页启动的那一路：完成 → 行内出“立即安装”按钮（不再自动弹
    // 安装器，避免用户已离开本页时后台起安装意图；通知点按同样可装）；
    // 失败 → 诚实 Toast；取消是用户主动操作，不再提示。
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

    // 内嵌子页（主题／许可证）：系统返回键先退回关于页，而不是直接关掉本页。
    BackHandler(enabled = showTheme || showLicenses) {
        if (initialSection != null) {
            onBack()
        } else if (showTheme) {
            showTheme = false
        } else {
            showLicenses = false
        }
    }

    if (showLicenses) {
        LicenseScreen(onBack = { if (initialSection != null) onBack() else showLicenses = false })
        return
    }

    // 主题设置页（对齐 Jime 的「关于 → 主题」）：整页接管，返回即回关于页。
    // 配色按 HimePalettes 接（HimeThemeScreen 内），本页不另接 ThemeAccent。
    if (showTheme) {
        HimeThemeScreen(onBack = { if (initialSection != null) onBack() else showTheme = false })
        return
    }

    /** 重置执行：成功后以新任务重进设置 home（旧栈清掉，偏好重读默认值）。 */
    fun doReset() {
        if (resetting) return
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
                toast(msgResetFailed)
            }
        }
    }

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

    // 主页关于页签直达动作：导出直接跑，重置只推进到第一步（确认框照旧）。
    // 位置必须在 exportDiag 定义之后：Kotlin 局部函数先声明后使用。
    androidx.compose.runtime.LaunchedEffect(initialSection) {
        when (initialSection) {
            "diag_export" -> exportDiag()
            "reset" -> if (!resetting) resetStep = 1
        }
    }

    // 尝试安装：缺「安装未知应用」授权时先去设置，文件留着，用户回来再点即可
    // （不再本地验签：下载时已校验大小与登记摘要，签名不一致由系统
    // 安装器拒绝，见 Q12）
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

    /** 检查更新（版本号文字点按触发；行内逻辑与旧版一致）。 */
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
                        // 发行版没有 APK 资产时退回旧流程：打开 Release 页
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
                    // 下载进行中不清除：卡片内含下载进度行与安装按钮，
                    // 清掉会藏起进行中的下载（检查按钮在下载时仍可用）。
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

    SettingsPageScaffold(
        title = stringResource(R.string.about_us),
        onBack = onBack,
    ) {

            // Hero 卡例外：居中 logo＋标题需 24/28dp 宽松留白，
            // GroupCard 的 16/8dp 会挤压版式；圆角 16dp 本就与
            // shapes.large 一致，只有留白是例外（内补 8/20dp 凑足）。
            GroupCard {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        modifier = Modifier
                            .size(100.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .clickable(onClick = onOpenLogs),
                        contentAlignment = Alignment.Center,
                    ) {
                        androidx.compose.foundation.Image(
                            painter = painterResource(R.drawable.ic_about_logo),
                            contentDescription = stringResource(R.string.app_name),
                            modifier = Modifier.size(100.dp),
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = stringResource(R.string.hero_app_name),
                        style = MaterialTheme.typography.titleLarge,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.height(10.dp))
                    Box(
                        modifier = Modifier
                            .padding(horizontal = 12.dp, vertical = 4.dp)
                            .clickable(
                                enabled = !checkingUpdate && !BuildConfig.DEBUG,
                            ) { checkUpdate() },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = stringResource(
                                R.string.about_version_pill,
                                versionName,
                                versionCode,
                            ),
                            fontSize = 15.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    // 顶部：简介行；版本号点按检查更新（2026-11-16 定，检查更新按钮已删）。
                    // logo 保持现有透明底（ic_about_logo 本身无底卡，不加实色底）。
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = stringResource(R.string.about_description_text),
                        fontSize = 15.sp,
                        lineHeight = 20.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth(),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                    if (BuildConfig.DEBUG) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = msgDebugUnsupported,
                            fontSize = rowSubFontSize,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            // 主题入口（对齐 Jime 的「关于 → 主题」）。
            GroupCard {
                NavRow(
                    title = stringResource(R.string.theme_title),
                    subtitle = stringResource(R.string.theme_subtitle),
                    onClick = { showTheme = true },
                )
            }

            // 查到新版后在行内内联展开（随版本号点按触发，逻辑不变）：
            // 一行版本信息 + 操作按钮，下载中时下方再出一行进度条。
            // 只有点「检查更新」才会走到这里。
            updateInfo?.let { info ->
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
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                downloadedFile != null -> PrismSmallButton(
                                    text = stringResource(R.string.update_install_now),
                                    onClick = { tryInstall() },
                                    selected = true,
                                )
                                else -> PrismSmallButton(
                                    text = stringResource(R.string.update_download_install),
                                    onClick = { startDownload() },
                                    selected = true,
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
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            // 平铺列表（不分组）：一张卡内依次为运行日志、导出诊断日志、
            // 重置应用设置、开源许可、开源仓库、反馈问题。重置行无副文、页底无脚注；
            // 点击后弹出的二次确认警告保留（ResetConfirmDialogs）。
            // 运行日志入口（分类迁移）与导出诊断日志并列。
            GroupCard {
                NavRow(
                    title = stringResource(R.string.app_logs),
                    onClick = onOpenLogs,
                )
                // 诊断模式开关（与既有实现同位置）：
                // 在导出诊断日志行之上，副文沿用既有文案。
                SwitchRow(
                    title = stringResource(R.string.about_diag_mode),
                    subtitle = stringResource(R.string.about_diag_mode_desc),
                    checked = diagMode,
                    onCheckedChange = { diagMode = it; DiagPrefs.setDiagnosticMode(context, it) },
                )
                NavRow(
                    title = stringResource(R.string.about_diag_export),
                    onClick = { scope.launch { exportDiag() } },
                )
                NavRow(
                    title = stringResource(R.string.about_reset),
                    onClick = { if (!resetting) resetStep = 1 },
                    titleColor = MaterialTheme.colorScheme.error,
                )
                NavRow(
                    title = stringResource(R.string.licenses_index),
                    onClick = { showLicenses = true },
                )
                NavRow(
                    title = stringResource(R.string.about_contact_repo),
                    onClick = { openContactUrl(AboutContact.REPO_URL) },
                )
                NavRow(
                    title = stringResource(R.string.about_contact_issues),
                    onClick = { openContactUrl(AboutContact.ISSUES_URL) },
                )
            }
            if (resetting) {
                Text(
                    text = stringResource(R.string.about_reset_busy),
                    fontSize = rowSubFontSize,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }

            // 模块自检（原合并页分流）：逐项调用 18 个模块，结果只展示。
            Spacer(Modifier.height(20.dp))
            GroupCard {
                NavRow(
                    title = stringResource(R.string.about_selfcheck),
                    onClick = { selfCheckResult = runMergedSelfCheck(context) },
                )
                if (selfCheckResult != null) {
                    Text(
                        text = selfCheckResult!!,
                        fontSize = rowSubFontSize,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                }
            }

    }

    // 重置二次确认：两次都只有取消 / 继续，绝不加“不再询问”。
    ResetConfirmDialogs(
        step = resetStep,
        onStepChange = { resetStep = it },
        onConfirmed = { doReset() },
    )

}
