package com.jobeen.hime.ui.screen

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.jobeen.hime.R
import com.jobeen.hime.base.speech.AsrLanguage
import com.jobeen.hime.base.speech.AsrModelCheck
import com.jobeen.hime.base.speech.AsrModelManager
import com.jobeen.hime.base.speech.AsrModelStore
import com.jobeen.hime.base.speech.AsrVendorKind
import com.jobeen.hime.base.speech.AsrVendorRegistry
import com.jobeen.hime.base.speech.CatalogModelFiles
import com.jobeen.hime.base.speech.ModelDownloader
import com.jobeen.hime.base.speech.OfflineAsrModelCatalog
import com.jobeen.hime.base.speech.PunctModel
import com.jobeen.hime.base.speech.SherpaSpeechClient
import com.jobeen.hime.base.speech.VoiceCorrectionPrefs
import com.jobeen.hime.base.speech.VoiceCorrections
import com.jobeen.hime.base.speech.VoiceInputSwitchStore
import com.jobeen.hime.base.speech.cloud.BuiltinPlugins
import com.jobeen.hime.base.speech.cloud.KeystoreSecretStore
import com.jobeen.hime.base.speech.cloud.PluginStore
import com.jobeen.hime.base.speech.cloud.SharedPrefsStore
import com.jobeen.hime.base.speech.external.ExternalVoiceSwitchStore
import com.jobeen.hime.base.util.ToastUtil
import com.jobeen.hime.ui.screen.ScreenComponent.GroupCard
import com.jobeen.hime.ui.screen.ScreenComponent.SettingsGroup
import com.jobeen.hime.ui.theme.prism.PrismRow
import com.jobeen.hime.ui.theme.prism.PrismSwitch
import com.jobeen.hime.ui.theme.prism.prismColors
import com.jobeen.hime.ui.theme.prism.prismType
import com.jobeen.hime.ui.theme.prism.PrismTextField
import java.io.File
import com.jobeen.hime.ui.screen.ScreenComponent.rowSubFontSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

sealed interface DownloadUiState {
    data object Idle : DownloadUiState
    data class Downloading(
        val fileIndex: Int = 0,
        val fileCount: Int = 1,
        val progress: Float = 0f,
    ) : DownloadUiState

    data object Failed : DownloadUiState
}

sealed interface UpdateCheckState {
    data object Idle : UpdateCheckState
    data object Checking : UpdateCheckState
    data object HasUpdate : UpdateCheckState
    data object UpToDate : UpdateCheckState
    data object CheckFailed : UpdateCheckState
    data object Unverified : UpdateCheckState
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VoiceSettingsScreen(
    onBack: () -> Unit,
    autoDownload: Boolean = false,
    /** 点在线服务商进插件页时带插件 id；普通打开插件页时传 null。 */
    onOpenCloudVoicePlugins: (String?) -> Unit = {},
) {
    val context = LocalContext.current
    var modelReady by remember { mutableStateOf(SherpaSpeechClient.isModelReady(context)) }
    var downloadState by remember { mutableStateOf<DownloadUiState>(DownloadUiState.Idle) }
    var updateCheckState by remember { mutableStateOf<UpdateCheckState>(UpdateCheckState.Idle) }
    var progressFraction by remember { mutableStateOf(0f) }
    var isExtracting by remember { mutableStateOf(false) }

    // 标点模型（E06）：与本地语音模型同一套状态机口径，只换目标与
    // 调用方——模型文件只下一份（model/punct/），语音页与自动标点
    // 共用；不跟随语音模型的自动下载（autoDownload 只拉语音模型）。
    var punctModelReady by remember { mutableStateOf(SherpaSpeechClient.isPunctModelReady(context)) }
    var punctDownloadState by remember { mutableStateOf<DownloadUiState>(DownloadUiState.Idle) }
    var punctUpdateCheckState by remember { mutableStateOf<UpdateCheckState>(UpdateCheckState.Idle) }
    var punctProgressFraction by remember { mutableStateOf(0f) }
    var punctIsExtracting by remember { mutableStateOf(false) }
    // S3：标点模型删除确认框开关（已安装时才出删除行）。
    var punctDeleteConfirm by remember { mutableStateOf(false) }

    // 语音输入总开关：默认开；关闭后两个语音启动入口均不启动
    // （空格长按、工具栏语音键、自定义语音按钮同经该口）。
    val voiceSwitchStore = remember {
        VoiceInputSwitchStore.shared(File(context.filesDir, VoiceInputSwitchStore.FILE_NAME))
    }
    var voiceEnabled by remember { mutableStateOf(voiceSwitchStore.enabled) }

    // D05 外部语音开关：默认关；开启后与 Hime 同签名的应用才能经 AIDL
    // 调用 Hime 语音识别（门控见 ExternalSpeechSessionManager）。
    val externalVoiceSwitchStore = remember {
        ExternalVoiceSwitchStore.shared(
            File(context.filesDir, ExternalVoiceSwitchStore.FILE_NAME),
        )
    }
    var externalVoiceEnabled by remember { mutableStateOf(externalVoiceSwitchStore.enabled) }

    // 识别服务商：与云端插件管理页同一份偏好（cloud_voice）＋同一插件库；
    // 本页只做选择＋状态，不重复造管理页（导入／密钥／设置仍进管理页）。
    val pluginPrefs = remember { SharedPrefsStore(context, PluginStore.PREFS_NAME) }
    val pluginStore = remember { PluginStore(context.filesDir, pluginPrefs) }
    val secretStore = remember { KeystoreSecretStore(pluginPrefs) }
    var micGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var plugins by remember { mutableStateOf(pluginStore.list()) }
    var preferred by remember { mutableStateOf(pluginStore.getPreferred()) }
    var optIn by remember { mutableStateOf(pluginStore.isOptIn()) }
    // S7/D3：用户指定的备用识别服务商 id（null＝自动选择）。
    var backup by remember { mutableStateOf(pluginStore.getBackupPluginId()) }
    var backupDialog by remember { mutableStateOf(false) }
    var secretsMissingIds by remember {
        mutableStateOf(pluginSecretsMissingIds(plugins) { id, field -> secretStore.has(id, field) })
    }
    var providerDialog by remember { mutableStateOf(false) }
    var optInConfirmTarget by remember { mutableStateOf<String?>(null) }
    // 安全：备用云服务商同样走 opt-in 确认，确认目标区分首选/备用。
    var optInConfirmIsBackup by remember { mutableStateOf(false) }

    fun refreshProviderState() {
        // V-低1：总开关也重读 store 真值——写盘失败回滚／外部改动后
        // ON_RESUME 自愈，不只刷新插件／首选／麦克风权限。
        voiceEnabled = voiceSwitchStore.enabled
        externalVoiceEnabled = externalVoiceSwitchStore.enabled
        plugins = pluginStore.list()
        preferred = pluginStore.getPreferred()
        optIn = pluginStore.isOptIn()
        backup = pluginStore.getBackupPluginId()
        secretsMissingIds = pluginSecretsMissingIds(plugins) { id, field -> secretStore.has(id, field) }
        micGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
    }

    val scope = rememberCoroutineScope()

    // F11 离线模型清单 + 语音纠错：就绪态走 IO 读盘（切换/下载/卸载后刷新）。
    var catalogRefresh by remember { mutableStateOf(0) }
    // 编目模型是否可运行的判定（8 模型均已接引擎分支，见 AsrModelManager.isRunnable）。
    val catalogManager = remember { AsrModelManager(AsrModelStore.forApp(context)) }
    var catalogReadyIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var catalogSelectedId by remember { mutableStateOf<String?>(null) }
    var catalogDownloadingId by remember { mutableStateOf<String?>(null) }
    var catalogDownloadProgress by remember { mutableStateOf(0f) }
    var catalogDownloadFailedId by remember { mutableStateOf<String?>(null) }
    var correctionSettings by remember { mutableStateOf(VoiceCorrectionPrefs.load(context)) }
    var correctionRulesText by remember { mutableStateOf(correctionSettings.rules) }
    var correctionEditorOpen by remember { mutableStateOf(false) }

    LaunchedEffect(catalogRefresh) {
        val store = AsrModelStore.forApp(context)
        catalogReadyIds = withContext(Dispatchers.IO) {
            // D4 第二层：先清孤儿与残留临时项，再按 Check 模式验已装
            // 模型——校验失败的记损坏标记，不再列为已安装。
            store.cleanupOrphansAndPartFiles()
            OfflineAsrModelCatalog.MODELS.forEach { entry ->
                if (store.checkModel(entry.id) == AsrModelCheck.INTEGRITY_ERROR) {
                    store.markModelCorrupted(entry.id)
                }
            }
            store.installedIds().toSet()
        }
        catalogSelectedId = store.getSelectedModelId()
    }

    val checkUpdate: () -> Unit = check@{
        if (updateCheckState is UpdateCheckState.Checking) return@check
        updateCheckState = UpdateCheckState.Checking
        scope.launch {
            updateCheckState = when (SherpaSpeechClient.checkModelUpdate(context)) {
                ModelDownloader.UpdateCheckResult.HasUpdate -> UpdateCheckState.HasUpdate
                ModelDownloader.UpdateCheckResult.UpToDate -> UpdateCheckState.UpToDate
                ModelDownloader.UpdateCheckResult.Failed -> UpdateCheckState.CheckFailed
                ModelDownloader.UpdateCheckResult.Unverified -> UpdateCheckState.Unverified
            }
        }
    }

    val startDownload: () -> Unit = download@{
        // 下载中禁止重复触发；失败后允许重试、已就绪时允许重新下载
        if (downloadState is DownloadUiState.Downloading) return@download
        downloadState = DownloadUiState.Downloading()
        progressFraction = 0f
        isExtracting = false
        scope.launch {
            val ok = runCatching {
                SherpaSpeechClient.downloadModel(
                    context = context,
                    onProgress = { p ->
                        scope.launch(Dispatchers.Main.immediate) {
                            val fileFraction = if (p.total > 0) {
                                p.downloaded.toFloat() / p.total.toFloat()
                            } else {
                                0f
                            }
                            progressFraction =
                                ((p.fileIndex - 1) + fileFraction) / p.fileCount.coerceAtLeast(1)
                        }
                    },
                    onExtract = { current, total ->
                        scope.launch(Dispatchers.Main.immediate) {
                            isExtracting = true
                            progressFraction =
                                if (total > 0) current.toFloat() / total.toFloat() else 0f
                        }
                    },
                )
            }.getOrElse { e ->
                Timber.e(e, "Speech model download failed")
                false
            }
            progressFraction = 0f
            isExtracting = false
            if (ok) {
                modelReady = SherpaSpeechClient.isModelReady(context)
                // 刚从服务端下载的一定是最新版
                updateCheckState = UpdateCheckState.UpToDate
                SherpaSpeechClient.initialize(context)
                downloadState = DownloadUiState.Idle
            } else {
                downloadState = DownloadUiState.Failed
            }
        }
    }

    val checkPunctUpdate: () -> Unit = check@{
        if (punctUpdateCheckState is UpdateCheckState.Checking) return@check
        punctUpdateCheckState = UpdateCheckState.Checking
        scope.launch {
            punctUpdateCheckState = when (SherpaSpeechClient.checkPunctModelUpdate(context)) {
                ModelDownloader.UpdateCheckResult.HasUpdate -> UpdateCheckState.HasUpdate
                ModelDownloader.UpdateCheckResult.UpToDate -> UpdateCheckState.UpToDate
                ModelDownloader.UpdateCheckResult.Failed -> UpdateCheckState.CheckFailed
                ModelDownloader.UpdateCheckResult.Unverified -> UpdateCheckState.Unverified
            }
        }
    }

    val startPunctDownload: () -> Unit = download@{
        // 下载中禁止重复触发；失败后允许重试、已就绪时允许重新下载
        if (punctDownloadState is DownloadUiState.Downloading) return@download
        punctDownloadState = DownloadUiState.Downloading()
        punctProgressFraction = 0f
        punctIsExtracting = false
        scope.launch {
            val ok = runCatching {
                SherpaSpeechClient.downloadPunctModel(
                    context = context,
                    onProgress = { p ->
                        scope.launch(Dispatchers.Main.immediate) {
                            val fileFraction = if (p.total > 0) {
                                p.downloaded.toFloat() / p.total.toFloat()
                            } else {
                                0f
                            }
                            punctProgressFraction =
                                ((p.fileIndex - 1) + fileFraction) / p.fileCount.coerceAtLeast(1)
                        }
                    },
                    onExtract = { current, total ->
                        scope.launch(Dispatchers.Main.immediate) {
                            punctIsExtracting = true
                            punctProgressFraction =
                                if (total > 0) current.toFloat() / total.toFloat() else 0f
                        }
                    },
                )
            }.getOrElse { e ->
                Timber.e(e, "Punct model download failed")
                false
            }
            punctProgressFraction = 0f
            punctIsExtracting = false
            if (ok) {
                punctModelReady = SherpaSpeechClient.isPunctModelReady(context)
                // 刚从服务端下载的一定是最新版
                punctUpdateCheckState = UpdateCheckState.UpToDate
                punctDownloadState = DownloadUiState.Idle
            } else {
                punctDownloadState = DownloadUiState.Failed
            }
        }
    }

    LaunchedEffect(Unit) {
        if (autoDownload && !modelReady) startDownload()
    }

    // 内置插件首次打开即种子安装（与管理页同口径），装完刷新列表。
    LaunchedEffect(Unit) {
        val changed = withContext(Dispatchers.IO) {
            runCatching {
                BuiltinPlugins.ensure(pluginStore, { name ->
                    runCatching { context.assets.open(name).use { it.readBytes() } }.getOrNull()
                }, secretStore)
            }.getOrDefault(emptyList())
        }
        if (changed.isNotEmpty()) refreshProviderState()
    }

    // 从权限页／插件管理页返回时刷新：权限状态与服务商选择都可能已变。
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refreshProviderState()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    if (correctionEditorOpen) {
        BackHandler { correctionEditorOpen = false }
        SettingsPageScaffold(
            title = stringResource(R.string.voice_correction_rules),
            onBack = { correctionEditorOpen = false },
        ) {
            GroupCard {
                Text(
                    text = stringResource(R.string.voice_correction_desc),
                    style = prismType.footnote,
                    color = prismColors.secondaryLabel,
                    modifier = Modifier.padding(top = 12.dp, bottom = 8.dp),
                )
                PrismTextField(
                    value = correctionRulesText,
                    onValueChange = {
                        correctionRulesText = it
                        VoiceCorrectionPrefs.setRules(context, it)
                        correctionSettings = correctionSettings.copy(rules = it)
                    },
                    placeholder = { Text(stringResource(R.string.voice_correction_example)) },
                    supportingText = {
                        Text(stringResource(R.string.voice_correction_count, VoiceCorrections.of(correctionRulesText).size))
                    },
                    minLines = 10,
                    maxLines = 18,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                )
            }
        }
        return
    }

    SettingsPageScaffold(
        title = stringResource(R.string.voice_settings),
        onBack = onBack,
    ) {
        // Hub（2026-10-29 22:04 Lee 口述）：识别服务与模型卡＋
        // “语音输入”小标题＋首选语音输入法卡；点识别服务与模型
        // 卡进细则页（不再直接进对话框），点首选卡进对话框。
        // 顶部两张卡（参考结构）：识别服务与模型、首选语音输入法；
        // 均取现有首选服务商状态（两态共用，故定义在分支外）。
        val preferredId = preferred
        val preferredMeta = preferredId?.let { id -> plugins.singleOrNull { it.id == id } }
        // 首选副标题与对话框打勾同源：null＝本地离线模型，不再显示“未设置”
        // （显示名来源见 preferredProviderDisplay 纯函数）。
        val providerDisplay = when (val display = preferredProviderDisplay(preferredId, preferredMeta)) {
            PreferredProviderDisplay.Local -> stringResource(R.string.voice_provider_local)
            is PreferredProviderDisplay.BuiltinName -> stringResource(display.resId)
            is PreferredProviderDisplay.RawId -> display.id
        }
        // S7/D3：备用副标题与首选同源（内置展示名／原始 id）；未指定
        // 为自动选择；指定值指向已删插件时同样回落原始 id（路由侧
        // 回落自动选择，不静默用坏的备用）。
        val backupDisplay = when (
            val display = backup?.let { id ->
                preferredProviderDisplay(id, plugins.singleOrNull { it.id == id })
            }
        ) {
            null -> stringResource(R.string.voice_backup_auto)
            PreferredProviderDisplay.Local -> stringResource(R.string.voice_backup_auto)
            is PreferredProviderDisplay.BuiltinName -> stringResource(display.resId)
            is PreferredProviderDisplay.RawId -> display.id
        }
        // 语音页（2026-10-29 23:52 视频行结构，hub／细则替掉后）：
        // 单页行结构，顺序＝启用开关（裸行）→麦克风权限行→
        // 首选语音输入行→本地语音模型行→JS语音插件行。
        // 行在同一张 GroupCard 内（标题＋副标题行式，分隔线按
        // Hime 统一装饰系统不画）；提示小字与用法说明保留在行间／页底。

        // 裸行（2026-10-29 23:00 Lee 裁图）：标题＋开关，无卡片、无行内说明。
        // 落盘失败 toast 文案在组合期取好（回调里调 context.getString 会被 lint 拦）。
        val voiceSwitchSaveFailedText = stringResource(R.string.voice_input_switch_save_failed)
        val voiceInputSwitchChange: (Boolean) -> Unit = {
            // V-低1（WO36）：落盘失败时给 toast 明示，不再静默回弹；
            // toast 做法与相邻设置页同款（ToastUtil.showToast）。
            // 回弹逻辑本身不动：UI 永远显示 store 真值。
            if (voiceSwitchSaveFailed(voiceSwitchStore.setEnabled(it))) {
                ToastUtil.showToast(
                    context,
                    voiceSwitchSaveFailedText,
                )
            }
            // V-低1：UI 永远显示 store 真值——写盘失败时 setEnabled
            // 不翻内存，重读回滚本地态，不无条件跟随拨动值。
            voiceEnabled = voiceSwitchStore.enabled
        }
        SettingsGroup(title = stringResource(R.string.voice_settings)) {
        PrismRow(
            horizontalPadding = 0.dp,
            title = stringResource(R.string.voice_input_enable),
            modifier = Modifier.rowAnchor(stringResource(R.string.voice_input_enable)),
            onClick = { voiceInputSwitchChange(!voiceEnabled) },
            showChevron = false,
            trailing = {
                PrismSwitch(checked = voiceEnabled, onCheckedChange = voiceInputSwitchChange)
            },
        )
        Spacer(Modifier.height(12.dp))
        // D05 外部语音开关（裸行同款）：默认关；开启后与 Hime 同签名的应用
        // 才能经 AIDL 调用 Hime 语音识别，识别结果只发给调用方。
        val externalVoiceSwitchChange: (Boolean) -> Unit = {
            if (voiceSwitchSaveFailed(externalVoiceSwitchStore.setEnabled(it))) {
                ToastUtil.showToast(
                    context,
                    voiceSwitchSaveFailedText,
                )
            }
            externalVoiceEnabled = externalVoiceSwitchStore.enabled
        }
        PrismRow(
            horizontalPadding = 0.dp,
            title = stringResource(R.string.external_voice_enable),
            modifier = Modifier.rowAnchor(stringResource(R.string.external_voice_enable)),
            onClick = { externalVoiceSwitchChange(!externalVoiceEnabled) },
            showChevron = false,
            trailing = {
                PrismSwitch(checked = externalVoiceEnabled, onCheckedChange = externalVoiceSwitchChange)
            },
        )
        }
        SettingsGroup(title = stringResource(R.string.voice_provider)) {
            // 麦克风权限行（2026-10-29 23:37 推导）：无副标题，状态进标题
            // 文字；未授权点行进权限页，已授权不点按；回来刷新不变
            // （ON_RESUME 的 refreshProviderState 已覆盖）。
            if (micGranted) {
                VoiceStaticRow(title = stringResource(R.string.voice_mic_on))
            } else {
                PrismRow(
                    horizontalPadding = 0.dp,
                    title = stringResource(R.string.voice_mic_grant),
                    modifier = Modifier.rowAnchor(stringResource(R.string.voice_mic_grant)),
                    onClick = {
                        val intent = Intent(
                            context,
                            com.jobeen.hime.base.speech.SpeechPermissionActivity::class.java,
                        )
                        runCatching { context.startActivity(intent) }
                    },
                )
            }
            PrismRow(
                horizontalPadding = 0.dp,
                title = stringResource(R.string.voice_preferred_input),
                subtitle = providerDisplay,
                modifier = Modifier.rowAnchor(stringResource(R.string.voice_preferred_input)),
                onClick = { providerDialog = true },
            )
            // S7/D3：备用识别服务商（主引擎失败／超时后先切它，再本地）：
            // 未指定＝自动选择；点按进选择对话框（自动＋除首选外可用插件）。
            PrismRow(
                horizontalPadding = 0.dp,
                title = stringResource(R.string.voice_backup_provider),
                subtitle = backupDisplay,
                modifier = Modifier.rowAnchor(stringResource(R.string.voice_backup_provider)),
                onClick = { backupDialog = true },
            )
        val providerHint = voiceProviderHint(
            preferredId = preferredId,
            modelReady = modelReady,
            optIn = optIn,
            secretsMissingIds = secretsMissingIds,
            preferredInstalled = preferredId == null || preferredMeta != null,
        )
        if (providerHint != VoiceProviderHint.NONE) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(
                    when (providerHint) {
                        VoiceProviderHint.NO_USABLE_ENGINE -> R.string.voice_provider_hint_no_engine
                        VoiceProviderHint.PLUGIN_UNAVAILABLE -> R.string.voice_provider_hint_unavailable
                        VoiceProviderHint.CLOUD_NOT_ENABLED -> R.string.voice_provider_hint_not_enabled
                        VoiceProviderHint.PLUGIN_SECRETS_MISSING -> R.string.voice_provider_hint_keys
                        VoiceProviderHint.NONE -> R.string.voice_provider_hint_no_engine
                    },
                ),
                fontSize = rowSubFontSize,
                color = if (providerHint == VoiceProviderHint.CLOUD_NOT_ENABLED) {
                    prismColors.secondaryLabel
                } else {
                    MaterialTheme.colorScheme.error
                },
            )
        }
        PrismRow(
            horizontalPadding = 0.dp,
            title = stringResource(R.string.voice_js_plugins),
            modifier = Modifier.rowAnchor(stringResource(R.string.voice_js_plugins)),
            onClick = { onOpenCloudVoicePlugins(null) },
        )
        }
        SettingsGroup(title = stringResource(R.string.voice_local_model)) {
        // 本地语音模型行：点按即原模型卡动作（未下载／有新版→下载，
        // 未设值／检查失败／未验证→检查更新，下载中／检查中／已是最新
        // →无动作）；状态放副标题。
        val modelDownloading = downloadState is DownloadUiState.Downloading
        val modelSubtitle = when {
            modelDownloading -> stringResource(R.string.downloading) +
                " ${(progressFraction * 100).toInt()}%"
            updateCheckState is UpdateCheckState.HasUpdate ->
                stringResource(R.string.update_available)
            updateCheckState is UpdateCheckState.UpToDate ->
                stringResource(R.string.update_latest)
            modelReady -> stringResource(R.string.voice_model_ready)
            else -> stringResource(R.string.voice_model_not_ready)
        }
        // when 分支体的大括号是语句块而非 lambda，故直接取函数值；
        // startDownload／checkUpdate 本身就是 () -> Unit 的 val。
        val onModelCardClick: (() -> Unit)? = when {
            modelDownloading -> null
            !modelReady -> startDownload
            updateCheckState is UpdateCheckState.HasUpdate -> startDownload
            updateCheckState is UpdateCheckState.Idle ||
                updateCheckState is UpdateCheckState.CheckFailed ||
                updateCheckState is UpdateCheckState.Unverified -> checkUpdate
            else -> null
        }
        val modelClick = onModelCardClick
        if (modelClick == null) {
            VoiceStaticRow(
                title = stringResource(R.string.voice_local_model),
                subtitle = modelSubtitle,
            )
        } else {
            PrismRow(
                horizontalPadding = 0.dp,
                title = stringResource(R.string.voice_local_model),
                subtitle = modelSubtitle,
                modifier = Modifier.rowAnchor(stringResource(R.string.voice_local_model)),
                onClick = { modelClick() },
            )
        }
        if (downloadState is DownloadUiState.Failed) {
            Spacer(Modifier.height(4.dp))
            Text(
                stringResource(R.string.voice_model_download_failed),
                fontSize = rowSubFontSize,
                color = MaterialTheme.colorScheme.error,
            )
        }
        if (updateCheckState is UpdateCheckState.CheckFailed) {
            Spacer(Modifier.height(4.dp))
            Text(
                stringResource(R.string.update_check_failed),
                fontSize = rowSubFontSize,
                color = MaterialTheme.colorScheme.error,
            )
        }
        if (updateCheckState is UpdateCheckState.Unverified) {
            Spacer(Modifier.height(4.dp))
            Text(
                stringResource(R.string.voice_model_update_unverified),
                fontSize = rowSubFontSize,
                color = prismColors.secondaryLabel,
            )
        }
        // 标点模型行（E06）：与本地语音模型行同口径——点按即原模型卡
        // 动作（未下载／有新版→下载，未设值／检查失败／未验证→检查
        // 更新，下载中／检查中／已是最新→无动作）；状态放副标题。
        // 模型文件只下一份：语音页与自动标点共用同一份 model/punct/。
        val punctDownloading = punctDownloadState is DownloadUiState.Downloading
        val punctSubtitle = when {
            punctDownloading -> stringResource(R.string.downloading) +
                " ${(punctProgressFraction * 100).toInt()}%"
            punctUpdateCheckState is UpdateCheckState.HasUpdate ->
                stringResource(R.string.update_available)
            punctUpdateCheckState is UpdateCheckState.UpToDate ->
                stringResource(R.string.update_latest)
            punctModelReady -> stringResource(R.string.voice_model_ready)
            else -> stringResource(R.string.voice_punct_model_not_ready)
        }
        val onPunctCardClick: (() -> Unit)? = when {
            punctDownloading -> null
            !punctModelReady -> startPunctDownload
            punctUpdateCheckState is UpdateCheckState.HasUpdate -> startPunctDownload
            punctUpdateCheckState is UpdateCheckState.Idle ||
                punctUpdateCheckState is UpdateCheckState.CheckFailed ||
                punctUpdateCheckState is UpdateCheckState.Unverified -> checkPunctUpdate
            else -> null
        }
        val punctClick = onPunctCardClick
        if (punctClick == null) {
            VoiceStaticRow(
                title = stringResource(R.string.voice_punct_model),
                subtitle = punctSubtitle,
            )
        } else {
            PrismRow(
                horizontalPadding = 0.dp,
                title = stringResource(R.string.voice_punct_model),
                subtitle = punctSubtitle,
                modifier = Modifier.rowAnchor(stringResource(R.string.voice_punct_model)),
                onClick = { punctClick() },
            )
        }
        if (punctDownloadState is DownloadUiState.Failed) {
            Spacer(Modifier.height(4.dp))
            Text(
                stringResource(R.string.voice_model_download_failed),
                fontSize = rowSubFontSize,
                color = MaterialTheme.colorScheme.error,
            )
        }
        if (punctUpdateCheckState is UpdateCheckState.CheckFailed) {
            Spacer(Modifier.height(4.dp))
            Text(
                stringResource(R.string.update_check_failed),
                fontSize = rowSubFontSize,
                color = MaterialTheme.colorScheme.error,
            )
        }
        if (punctUpdateCheckState is UpdateCheckState.Unverified) {
            Spacer(Modifier.height(4.dp))
            Text(
                stringResource(R.string.voice_model_update_unverified),
                fontSize = rowSubFontSize,
                color = prismColors.secondaryLabel,
            )
        }
        // S3：标点模型删除行（只在已安装且不在下载时出现）：点按
        // 先弹确认框，确认后先卸后删（释放已加载引擎→删模型文件
        // →清清单标识），删完刷新就绪态与更新检查态。
        if (punctModelReady && !punctDownloading) {
            PrismRow(
                horizontalPadding = 0.dp,
                title = stringResource(R.string.voice_punct_delete),
                modifier = Modifier.rowAnchor(stringResource(R.string.voice_punct_delete)),
                onClick = { punctDeleteConfirm = true },
            )
        }
        }
        Spacer(Modifier.height(12.dp))
        // F11 离线模型清单：8 编目模型逐行显示真实状态（已选／点按切换／
        // 已下载引擎待接／点按下载／布局未核对）；切换写全局＋中文选择，
        // 下次语音绑定生效；卸载只列已下载且未被选中的模型。
        // Toast 文案在组合期取好（协程回调里不得调 context.getString，
        // lint LocalContextGetResourceValueCall）。
        val switchedText = stringResource(R.string.voice_model_switched)
        val uninstalledText = stringResource(R.string.voice_model_uninstalled)
        SettingsGroup(title = stringResource(R.string.voice_offline_catalog)) {
            OfflineAsrModelCatalog.MODELS.forEach { entry ->
                val ready = entry.id in catalogReadyIds
                val runnable = catalogManager.isRunnable(entry.id)
                val layoutVerified = CatalogModelFiles.isLayoutVerified(entry.arch)
                val selected = catalogSelectedId == entry.id
                val downloading = catalogDownloadingId == entry.id
                val subtitle = when {
                    downloading -> stringResource(R.string.downloading) +
                        " ${(catalogDownloadProgress * 100).toInt()}%"
                    selected && ready -> stringResource(R.string.voice_model_selected)
                    ready && !runnable -> stringResource(R.string.voice_model_engine_pending)
                    ready -> stringResource(R.string.voice_model_tap_select)
                    layoutVerified -> stringResource(R.string.voice_model_tap_download)
                    else -> stringResource(R.string.voice_model_layout_unverified)
                }
                val onClick: (() -> Unit)? = when {
                    downloading || selected -> null
                    ready && runnable -> {
                        {
                            scope.launch(Dispatchers.IO) {
                                runCatching {
                                    AsrModelManager(AsrModelStore.forApp(context))
                                        .setModel(entry.id, AsrLanguage.CHINESE)
                                }.onSuccess {
                                    withContext(Dispatchers.Main) {
                                        ToastUtil.showToast(
                                            context,
                                            switchedText,
                                        )
                                        catalogRefresh++
                                    }
                                }
                            }
                        }
                    }
                    !ready && layoutVerified -> {
                        {
                            catalogDownloadFailedId = null
                            catalogDownloadingId = entry.id
                            catalogDownloadProgress = 0f
                            scope.launch {
                                val result = runCatching {
                                    AsrModelManager(AsrModelStore.forApp(context)).download(
                                        entry.id,
                                        onProgress = { p ->
                                            scope.launch(Dispatchers.Main.immediate) {
                                                val frac =
                                                    if (p.total > 0) p.downloaded.toFloat() / p.total.toFloat() else 0f
                                                catalogDownloadProgress =
                                                    ((p.fileIndex - 1) + frac) / p.fileCount.coerceAtLeast(1)
                                            }
                                        },
                                    )
                                }.getOrElse { AsrModelManager.DownloadResult.Failed }
                                catalogDownloadingId = null
                                catalogDownloadProgress = 0f
                                if (result == AsrModelManager.DownloadResult.Downloaded) {
                                    modelReady = SherpaSpeechClient.isModelReady(context)
                                    catalogRefresh++
                                } else {
                                    catalogDownloadFailedId = entry.id
                                }
                            }
                        }
                    }
                    else -> null
                }
                if (onClick == null) {
                    VoiceStaticRow(title = entry.displayName, subtitle = subtitle)
                } else {
                    PrismRow(
                        horizontalPadding = 0.dp,
                        title = entry.displayName,
                        subtitle = subtitle,
                        modifier = Modifier.rowAnchor(entry.displayName),
                        onClick = onClick,
                    )
                }
            }
            OfflineAsrModelCatalog.MODELS.forEach { entry ->
                if (entry.id in catalogReadyIds && catalogSelectedId != entry.id) {
                    PrismRow(
                        horizontalPadding = 0.dp,
                        title = stringResource(R.string.voice_model_uninstall, entry.displayName),
                        modifier = Modifier.rowAnchor(stringResource(R.string.voice_model_uninstall, entry.displayName)),
                        onClick = {
                            scope.launch(Dispatchers.IO) {
                                AsrModelStore.forApp(context).uninstall(entry.id)
                                withContext(Dispatchers.Main) {
                                    ToastUtil.showToast(
                                        context,
                                        uninstalledText,
                                    )
                                    catalogRefresh++
                                }
                            }
                        },
                    )
                }
            }
        }
        if (catalogDownloadFailedId != null) {
            Spacer(Modifier.height(4.dp))
            Text(
                stringResource(R.string.voice_model_download_failed),
                fontSize = rowSubFontSize,
                color = MaterialTheme.colorScheme.error,
            )
        }
        Spacer(Modifier.height(12.dp))
        // F11 语音纠错：开关默认关；开后出词表（每行一条：错词 空格 正词）。
        SettingsGroup(title = stringResource(R.string.voice_correction)) {
            val voiceCorrectionSwitchChange: (Boolean) -> Unit = {
                VoiceCorrectionPrefs.setEnabled(context, it)
                correctionSettings = VoiceCorrectionPrefs.load(context)
            }
            PrismRow(
                horizontalPadding = 0.dp,
                title = stringResource(R.string.voice_correction),
                modifier = Modifier.rowAnchor(stringResource(R.string.voice_correction)),
                onClick = { voiceCorrectionSwitchChange(!correctionSettings.enabled) },
                showChevron = false,
                trailing = {
                    PrismSwitch(checked = correctionSettings.enabled, onCheckedChange = voiceCorrectionSwitchChange)
                },
            )
            if (correctionSettings.enabled) {
                PrismRow(
                    horizontalPadding = 0.dp,
                    title = stringResource(R.string.voice_correction_rules),
                    subtitle = stringResource(R.string.voice_correction_count, VoiceCorrections.of(correctionRulesText).size),
                    modifier = Modifier.rowAnchor(stringResource(R.string.voice_correction_rules)),
                    onClick = { correctionEditorOpen = true },
                )
            }
        }
            if (providerDialog) {
                // 服务商选择对话框：Hime 通用对话框样式（深色跟随 Hime 深色主题），
                // 在线／本地离线两组（本地只放自带模型＋远程三家）；行副标题＝状态＋真实能力标签（不搬对方标签集）。
                SettingsDialog(
                    onDismissRequest = { providerDialog = false },
                    title = stringResource(R.string.voice_provider),
                    body = {
                        // 标签文案先在组合作用域解析成表（变换 lambda 内
                        // 不可调组合函数），行内只做纯查表拼接。
                        val tagStrings = mapOf(
                            VoiceProviderTag.LOCAL to
                                stringResource(R.string.voice_tag_local),
                            VoiceProviderTag.ONLINE to
                                stringResource(R.string.voice_tag_online),
                            VoiceProviderTag.STREAMING to
                                stringResource(R.string.voice_tag_streaming),
                            VoiceProviderTag.BUILTIN to
                                stringResource(R.string.cloud_voice_builtin),
                            VoiceProviderTag.CUSTOM to
                                stringResource(R.string.voice_tag_custom),
                        )
                        val allProviderRows = voiceProviderRows(
                            modelReady = modelReady,
                            plugins = plugins,
                            preferredId = preferred,
                            secretsMissingIds = secretsMissingIds,
                        )
                        val (onlineProviderRows, localProviderRows) =
                            partitionProviderDialogRows(allProviderRows)
                        @Composable
                        fun ProviderRow(row: VoiceProviderRow) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            if (row.isLocal) {
                                                pluginStore.setPreferred(null)
                                                refreshProviderState()
                                                providerDialog = false
                                            } else if (row.selected) {
                                                // 已选在线行：点按即进该插件页（输 key／改设置）。
                                                providerDialog = false
                                                onOpenCloudVoicePlugins(row.pluginId)
                                            } else if (!optIn) {
                                                // 选云端插件且开启开关关着：先经隐私确认再同时开开关＋设首选，
                                                // 不静默改动用户未确认过的云端 consent；确认后进插件页。
                                                optInConfirmIsBackup = false
                                                optInConfirmTarget = row.pluginId
                                                providerDialog = false
                                            } else {
                                                pluginStore.setPreferred(row.pluginId)
                                                refreshProviderState()
                                                providerDialog = false
                                                onOpenCloudVoicePlugins(row.pluginId)
                                            }
                                        }
                                        .padding(vertical = 12.dp),
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            text = if (row.isLocal) {
                                                stringResource(R.string.voice_provider_local)
                                            } else {
                                                builtinDisplayName(row.key)?.let {
                                                    stringResource(it)
                                                } ?: row.key
                                            },
                                            style = MaterialTheme.typography.bodyLarge,
                                        )
                                        val tagText = voiceProviderTags(
                                            isLocal = row.isLocal,
                                            isBuiltin = !row.isLocal &&
                                                BuiltinPlugins.isBuiltin(row.key),
                                        ).joinToString(" · ") { tag -> tagStrings.getValue(tag) }
                                        Text(
                                            text = stringResource(
                                                when (row.status) {
                                                    VoiceProviderStatus.LOCAL_READY ->
                                                        R.string.voice_model_ready
                                                    VoiceProviderStatus.LOCAL_NOT_DOWNLOADED ->
                                                        R.string.voice_model_not_ready
                                                    VoiceProviderStatus.PLUGIN_READY ->
                                                        R.string.voice_provider_plugin_ready
                                                    VoiceProviderStatus.PLUGIN_SECRETS_MISSING ->
                                                        R.string.cloud_voice_secret_missing
                                                },
                                            ) + " · " + tagText,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = prismColors.secondaryLabel,
                                        )
                                    }
                                    if (row.selected) {
                                        Icon(
                                            imageVector = Icons.Filled.Check,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                }
                        }
                        Column {
                            if (onlineProviderRows.isNotEmpty()) {
                                Text(
                                    text = stringResource(R.string.voice_tag_online),
                                    style = prismType.subheadline,
                                    fontWeight = FontWeight.SemiBold,
                                    color = prismColors.label,
                                    modifier = Modifier.padding(top = 4.dp, bottom = 2.dp),
                                )
                                onlineProviderRows.forEach { ProviderRow(it) }
                            }
                            if (localProviderRows.isNotEmpty()) {
                                Text(
                                    text = stringResource(R.string.voice_dialog_group_local),
                                    style = prismType.subheadline,
                                    fontWeight = FontWeight.SemiBold,
                                    color = prismColors.label,
                                    modifier = Modifier.padding(top = 12.dp, bottom = 2.dp),
                                )
                                localProviderRows.forEach { ProviderRow(it) }
                            }
                            // D03 供应商矩阵：未接通的供应商只展示、不冒充可用——
                            // 静态行（无点按、无打勾），状态一律“未接入”；
                            // 本地 7 项模型均未就绪（下载源未核对），
                            // 故 readyLocalModelIds 传空集。
                            val unconnectedVendorRows = AsrVendorRegistry.unconnectedRows(
                                installedPluginIds = plugins.map { it.id }.toSet(),
                                secretsMissingPluginIds = secretsMissingIds,
                                readyLocalModelIds = emptySet(),
                            )
                            if (unconnectedVendorRows.isNotEmpty()) {
                                Text(
                                    text = stringResource(R.string.asr_vendor_group_not_connected),
                                    style = prismType.subheadline,
                                    fontWeight = FontWeight.SemiBold,
                                    color = prismColors.label,
                                    modifier = Modifier.padding(top = 12.dp, bottom = 2.dp),
                                )
                                unconnectedVendorRows.forEach { vendorRow ->
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 12.dp),
                                    ) {
                                        Text(
                                            text = vendorRow.label,
                                            style = MaterialTheme.typography.bodyLarge,
                                        )
                                        Text(
                                            text = stringResource(R.string.asr_vendor_not_connected) +
                                                " · " + tagStrings.getValue(
                                                    if (vendorRow.kind == AsrVendorKind.LOCAL) {
                                                        VoiceProviderTag.LOCAL
                                                    } else {
                                                        VoiceProviderTag.ONLINE
                                                    },
                                                ),
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = prismColors.secondaryLabel,
                                        )
                                    }
                                }
                            }
                        }
                    },
                    actions = listOf(
                        SettingsDialogAction(
                            text = stringResource(R.string.cancel),
                            onClick = { providerDialog = false },
                        ),
                    ),
                )
            }
            if (backupDialog) {
                // S7/D3：备用选择对话框（与服务商对话框同款样式）：
                // 自动选择＋除首选外可用插件（已装、未停用、密钥齐全）；
                // 不可用插件不列——选一个坏的备用比没有备用更糟。
                SettingsDialog(
                    onDismissRequest = { backupDialog = false },
                    title = stringResource(R.string.voice_backup_provider),
                    body = {
                        @Composable
                        fun BackupRow(id: String?, label: String, selected: Boolean) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        // 安全：opt-in 关时选云端备用先经隐私确认，
                                        // 不得先埋备用、待日后开 opt-in 时静默回放音频。
                                        if (id != null && !optIn) {
                                            optInConfirmIsBackup = true
                                            optInConfirmTarget = id
                                        } else {
                                            pluginStore.setBackupPluginId(id)
                                            refreshProviderState()
                                        }
                                        backupDialog = false
                                    }
                                    .padding(vertical = 12.dp),
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.bodyLarge,
                                    modifier = Modifier.weight(1f),
                                )
                                if (selected) {
                                    Icon(
                                        imageVector = Icons.Filled.Check,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                        }
                        Column {
                            BackupRow(
                                null,
                                stringResource(R.string.voice_backup_auto),
                                backup == null,
                            )
                            plugins.filter { meta ->
                                meta.id != preferred &&
                                    !pluginStore.isBudgetDisabled(meta.id) &&
                                    meta.id !in secretsMissingIds
                            }.forEach { meta ->
                                val label = builtinDisplayName(meta.id)?.let {
                                    stringResource(it)
                                } ?: meta.id
                                BackupRow(meta.id, label, backup == meta.id)
                            }
                        }
                    },
                    actions = listOf(
                        SettingsDialogAction(
                            text = stringResource(R.string.cancel),
                            onClick = { backupDialog = false },
                        ),
                    ),
                )
            }
            val confirmTarget = optInConfirmTarget
            if (confirmTarget != null) {
                SettingsConfirmDialog(
                    onDismissRequest = { optInConfirmTarget = null },
                    title = stringResource(R.string.voice_provider_cloud_confirm_title),
                    text = stringResource(R.string.voice_provider_cloud_confirm_text),
                    confirmText = stringResource(R.string.voice_provider_cloud_confirm_ok),
                    onConfirm = {
                        optInConfirmTarget = null
                        pluginStore.setOptIn(true)
                        if (optInConfirmIsBackup) {
                            pluginStore.setBackupPluginId(confirmTarget)
                            refreshProviderState()
                        } else {
                            pluginStore.setPreferred(confirmTarget)
                            refreshProviderState()
                            onOpenCloudVoicePlugins(confirmTarget)
                        }
                        optInConfirmIsBackup = false
                    },
                    dismissText = stringResource(R.string.cancel),
                    onDismiss = { optInConfirmTarget = null },
                )
            }
            // S3：标点模型删除确认（破坏性操作，确认色标红）：IO 线程
            // 先卸后删，删完回主线程刷新就绪态与更新检查态。
            if (punctDeleteConfirm) {
                val punctDeletedText = stringResource(R.string.voice_punct_deleted)
                SettingsConfirmDialog(
                    onDismissRequest = { punctDeleteConfirm = false },
                    title = stringResource(R.string.voice_punct_delete_title),
                    text = stringResource(R.string.voice_punct_delete_text),
                    confirmText = stringResource(R.string.cloud_voice_delete),
                    onConfirm = {
                        punctDeleteConfirm = false
                        scope.launch(Dispatchers.IO) {
                            val deleted = runCatching {
                                // 只有文件真删掉才清清单标识：删失败时
                                // 保留原记录，不谎报已删、不丢重下口径。
                                val ok = PunctModel.delete()
                                if (ok) ModelDownloader.clearPunctManifestId(context)
                                ok
                            }.getOrDefault(false)
                            withContext(Dispatchers.Main) {
                                punctModelReady =
                                    SherpaSpeechClient.isPunctModelReady(context)
                                punctUpdateCheckState = UpdateCheckState.Idle
                                if (deleted) {
                                    ToastUtil.showToast(context, punctDeletedText)
                                }
                            }
                        }
                    },
                    dismissText = stringResource(R.string.cancel),
                    onDismiss = { punctDeleteConfirm = false },
                    confirmColor = MaterialTheme.colorScheme.error,
                )
            }
    }
}

/**
 * 不可点按的行（与 NavRow 同一套字号／纵向留白，仅无点按）：
 * 用于已授权的权限行（状态即标题）与无动作的本地模型行，
 * 避免出现点按无反应的死涟漪。
 */
@Composable
private fun VoiceStaticRow(
    title: String,
    subtitle: String? = null,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            // U-M3：静态行同样登记定位锚点——模型未就绪时模型行是静态行，
            // 不登记则搜索“本地语音模型”在该状态下定位失败。
            .rowAnchor(title)
            .padding(vertical = 12.dp),
    ) {
        Text(
            text = title,
            style = prismType.callout,
            lineHeight = 21.sp,
            fontWeight = FontWeight.Medium,
            color = prismColors.label,
            maxLines = 1,
        )
        if (subtitle != null) {
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = prismType.subheadline,
                color = prismColors.secondaryLabel,
                maxLines = 1,
            )
        }
    }
}
