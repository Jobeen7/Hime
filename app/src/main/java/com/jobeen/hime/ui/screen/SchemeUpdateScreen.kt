package com.jobeen.hime.ui.screen

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jobeen.hime.ImeApplication
import com.jobeen.hime.R
import com.jobeen.hime.base.ngram.DownloadResult
import com.jobeen.hime.base.ngram.GramModelDownloader
import com.jobeen.hime.base.update.MirrorRule
import com.jobeen.hime.base.update.UpdateHosts
import com.jobeen.hime.base.update.UpdateMirror
import com.jobeen.hime.base.update.WanxiangUpdateManager
import com.jobeen.hime.base.util.FileStamp
import com.jobeen.hime.engine.EngineFactory
import com.jobeen.hime.data.manager.EngineDeployState
import com.jobeen.hime.data.manager.SchemeDirs
import com.jobeen.hime.engine.rime.core.Rime
import com.jobeen.hime.engine.rime.core.RimeConfig
import com.jobeen.hime.engine.rime.data.DataManager
import com.jobeen.hime.ui.screen.ScreenComponent.SettingsGroup
import com.jobeen.hime.ui.screen.ScreenComponent.ProgressButton
import com.jobeen.hime.ui.screen.ScreenComponent.SingleChoiceDialog
import com.jobeen.hime.ui.screen.ScreenComponent.rowSubFontSize
import com.jobeen.hime.ui.theme.prism.PrismRow
import com.jobeen.hime.ui.theme.prism.PrismSwitch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 方案更新独立页：语法模型下载 + 万象更新检查 + 本地/远程信息。
 * 机器与原方案页更新区同一套（WanxiangUpdateManager / GramModelDownloader
 * 的进程级状态流），只是换了落点：不再出现在方案页，改由设置 home 的
 * 「方案更新」行进入。本页逻辑与原更新区同口径（守门、结果消费标记、
 * 应用级作用域下载、更新后 reload 与复检）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SchemeUpdateScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val updatePrefs = remember {
        context.getSharedPreferences(WanxiangUpdateManager.PREFS_NAME, Context.MODE_PRIVATE)
    }

    var grammarLanguage by remember { mutableStateOf<String?>(null) }
    var grammarReady by remember { mutableStateOf(false) }
    val grammarDownloading by GramModelDownloader.isRunning.collectAsStateWithLifecycle()
    val grammarProgress by GramModelDownloader.progress.collectAsStateWithLifecycle()
    val grammarResult by GramModelDownloader.lastResult.collectAsStateWithLifecycle()
    // 最近一次独立下载的模型是否经过登记摘要校验（P2-2）：false
    // 时界面如实标“未校验”；null=本进程内尚未经独立下载成功安装过。
    val grammarVerified by GramModelDownloader.lastVerified.collectAsStateWithLifecycle()
    var grammarResultSeenAtMs by remember { mutableLongStateOf(0L) }
    val shownGrammarResult = grammarResult?.takeIf { it.finishedAtMs > grammarResultSeenAtMs }
    val grammarFailed = !grammarReady && !grammarDownloading &&
        shownGrammarResult?.result == DownloadResult.FAILED
    var grammarPending by remember { mutableStateOf(false) }

    var updateInfo by remember { mutableStateOf<WanxiangUpdateManager.UpdateInfo?>(null) }
    val updating by WanxiangUpdateManager.isRunning.collectAsStateWithLifecycle()
    // 交叉守门：部署进行中（含超时孤儿）时更新页不启动检查/
    // 下载——部署失败回滚会删刚换上的新 dicts，偏好却已记新版，
    // 此后更新入口不再出现。管理器入口与换位前复核是强制关，
    // 此处订阅只决定按钮可用态与入口早退（防误触）。
    val deployRunning by EngineDeployState.running.collectAsStateWithLifecycle()
    val orphanRunning by EngineDeployState.orphanRunning.collectAsStateWithLifecycle()
    val deployBusy = deployRunning || orphanRunning
    val updateProgress by WanxiangUpdateManager.progress.collectAsStateWithLifecycle()
    val updateResult by WanxiangUpdateManager.lastResult.collectAsStateWithLifecycle()
    var updateResultSeenAtMs by remember { mutableLongStateOf(0L) }
    val shownUpdateResult = updateResult?.takeIf { it.finishedAtMs > updateResultSeenAtMs }
    val updateDone = shownUpdateResult?.result == DownloadResult.SUCCESS
    val updateFailed = shownUpdateResult?.result == DownloadResult.FAILED
    var checkingUpdate by remember { mutableStateOf(false) }
    var updateCheckFailed by remember { mutableStateOf(false) }
    // P2-9：下载前重算目标与检查时的 info.target 不一致时置位，
    // 拒绝下载并提示重新检查；下次检查开始时复位。
    var updateStale by remember { mutableStateOf(false) }
    var updatePending by remember { mutableStateOf(false) }
    var localInfo by remember { mutableStateOf<WanxiangUpdateManager.LocalInfo?>(null) }
    var currentSchemaName by remember { mutableStateOf("") }
    // 更新跟随当前方案：目标与源在页面加载时按当前目录解析一次。
    var updateTarget by remember {
        mutableStateOf<WanxiangUpdateManager.UpdateTarget>(
            WanxiangUpdateManager.UpdateTarget.Shared,
        )
    }
    var updateSource by remember {
        mutableStateOf<WanxiangUpdateManager.UpdateSource>(
            WanxiangUpdateManager.UpdateSource.NoSource,
        )
    }

    val stageDownloadingSchema = stringResource(R.string.schema_update_downloading_schema)
    val stageExtracting = stringResource(R.string.schema_update_extracting)
    val stageDownloadingGram = stringResource(R.string.schema_update_downloading_gram)
    val stageDeploying = stringResource(R.string.schema_update_deploying)
    val updateStageText = when (updateProgress?.stage) {
        WanxiangUpdateManager.UpdateProgress.Stage.SCHEMA_DOWNLOAD -> stageDownloadingSchema
        WanxiangUpdateManager.UpdateProgress.Stage.DICTS_EXTRACT -> stageExtracting
        WanxiangUpdateManager.UpdateProgress.Stage.GRAM_DOWNLOAD -> stageDownloadingGram
        null -> ""
    }

    fun downloadGrammar(language: String) {
        if (grammarPending || updatePending) return
        if (GramModelDownloader.isRunning.value || WanxiangUpdateManager.isRunning.value) return
        if (EngineDeployState.isRunning() || EngineDeployState.isOrphanRunning()) return
        grammarPending = true
        grammarResultSeenAtMs = System.currentTimeMillis()
        val workScope =
            (context.applicationContext as? ImeApplication)?.applicationScope ?: scope
        workScope.launch {
            try {
                if (GramModelDownloader.download(language) == DownloadResult.SUCCESS) {
                    // 部署进行中不 reload：那会把进行中的全量编译
                    // 推倒重来；在途部署编的即是刚落盘的内容。
                    if (!EngineDeployState.isRunning() && !EngineDeployState.isOrphanRunning()) {
                        EngineFactory.current()?.reload()
                    }
                }
            } finally {
                grammarPending = false
            }
        }
    }

    fun checkWanxiangUpdate() {
        if (updatePending || checkingUpdate) return
        if (WanxiangUpdateManager.isRunning.value) return
        if (EngineDeployState.isRunning() || EngineDeployState.isOrphanRunning()) return
        val wanxiangSource =
            updateSource as? WanxiangUpdateManager.UpdateSource.Wanxiang ?: return
        WanxiangUpdateManager.ensureVersionHousekeeping(context)
        checkingUpdate = true
        updateResultSeenAtMs = System.currentTimeMillis()
        updateCheckFailed = false
        updateStale = false
        scope.launch {
            val result = WanxiangUpdateManager.checkForUpdates(
                updatePrefs, updateTarget, wanxiangSource,
            )
            checkingUpdate = false
            result.onSuccess { info ->
                updateInfo = info
            }.onFailure {
                updateCheckFailed = true
            }
        }
    }

    fun startWanxiangUpdate(info: WanxiangUpdateManager.UpdateInfo) {
        if (updatePending || grammarPending) return
        if (WanxiangUpdateManager.isRunning.value || GramModelDownloader.isRunning.value) return
        if (EngineDeployState.isRunning() || EngineDeployState.isOrphanRunning()) return
        // P2-9：下载前重算目标并与检查时的 info.target 比对——
        // 切目录后回页（页面留栈、入页解析不重跑）时 info 仍是旧
        // 目录的，继续下载会把更新落到旧目录。不一致即拒并提示重查。
        if (WanxiangUpdateManager.resolveUpdateTarget(context) != info.target) {
            updateStale = true
            return
        }
        updatePending = true
        updateResultSeenAtMs = System.currentTimeMillis()
        updateCheckFailed = false
        val workScope =
            (context.applicationContext as? ImeApplication)?.applicationScope ?: scope
        workScope.launch {
            try {
                val result = WanxiangUpdateManager.downloadAndApply(
                    updatePrefs,
                    info,
                    context.cacheDir,
                )
                if (result == DownloadResult.SUCCESS) {
                    // 部署进行中不 reload：理由同 downloadGrammar；
                    // 在途部署编的即是刚换上的内容。
                    if (!EngineDeployState.isRunning() && !EngineDeployState.isOrphanRunning()) {
                        EngineFactory.current()?.reload()
                    }
                    (updateSource as? WanxiangUpdateManager.UpdateSource.Wanxiang)?.let { source ->
                        WanxiangUpdateManager.checkForUpdates(updatePrefs, updateTarget, source)
                            .onSuccess { refreshed ->
                                updateInfo = refreshed
                            }
                            .onFailure {
                                updateCheckFailed = true
                            }
                    }
                    localInfo = WanxiangUpdateManager.getLocalInfo(
                        updatePrefs, updateTarget,
                        updateSource is WanxiangUpdateManager.UpdateSource.Wanxiang,
                    )
                }
            } finally {
                updatePending = false
            }
        }
    }

    LaunchedEffect(Unit) {
        WanxiangUpdateManager.ensureVersionHousekeeping(context)
        val target = WanxiangUpdateManager.resolveUpdateTarget(context)
        updateTarget = target
        val detected = withContext(Dispatchers.IO) {
            runCatching {
                Rime.runOnRimeMain {
                    val currentSchema = currentSchema()
                    val language = RimeConfig.openSchema(currentSchema.schemaId).use { config ->
                        config.getString("grammar/language")?.trim()?.takeIf { it.isNotEmpty() }
                    }
                    language to currentSchema.schemaId
                }
            }.getOrNull()
        }
        grammarLanguage = detected?.first
        val schemaId = detected?.second
        val source = WanxiangUpdateManager.resolveUpdateSource(target, schemaId, schemaId)
        updateSource = source
        localInfo = WanxiangUpdateManager.getLocalInfo(
            updatePrefs, target,
            source is WanxiangUpdateManager.UpdateSource.Wanxiang,
        )
        if (schemaId != null) {
            // 变体是目录（方案包）的属性：先按当前目录内容判定；
            // Base 与 Lite 共用 wanxiang_t9 / wanxiang_english，按
            // 方案 id 派生会把 Base 目录误判为 Lite。目录判定不明
            // （内置目录无文件、合并目录多主方案并存）时回退旧口径。
            val dirVariant = WanxiangUpdateManager.variantNameOfDir(
                File(DataManager.schemeDirsRoot, SchemeDirs.currentDirName(context)),
            )
            currentSchemaName = dirVariant
                ?: WanxiangUpdateManager.variantNameOf(schemaId, schemaId)
                ?: schemaId
        }
        if (grammarLanguage != null) {
            grammarReady = File(DataManager.sharedDataDir, "$grammarLanguage.gram").isFile
        }
    }

    var wasUpdating by remember { mutableStateOf(false) }
    LaunchedEffect(updating) {
        if (wasUpdating && !updating) {
            localInfo = WanxiangUpdateManager.getLocalInfo(
                updatePrefs, updateTarget,
                updateSource is WanxiangUpdateManager.UpdateSource.Wanxiang,
            )
        }
        wasUpdating = updating
    }

    LaunchedEffect(grammarDownloading) {
        if (!grammarDownloading && grammarLanguage != null) {
            grammarReady = File(DataManager.sharedDataDir, "$grammarLanguage.gram").isFile
        }
    }

    SettingsPageScaffold(
        title = stringResource(R.string.schema_update_title),
        onBack = onBack,
    ) {

            // 语法模型是万象专属：非万象目录不显示模型区（含下载按钮）。
            if (updateSource is WanxiangUpdateManager.UpdateSource.Wanxiang) {
            SettingsGroup(title = stringResource(R.string.schema_model_grammar)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            stringResource(R.string.schema_model_grammar),
                            fontSize = 16.sp,
                            lineHeight = 21.sp,
                            fontWeight = FontWeight.Medium,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            when {
                                grammarLanguage == null ->
                                    stringResource(R.string.schema_grammar_model_unavailable)
                                grammarReady && grammarVerified == false ->
                                    stringResource(R.string.schema_grammar_model_unverified)
                                grammarReady ->
                                    stringResource(R.string.schema_grammar_model_ready)
                                grammarFailed ->
                                    stringResource(R.string.schema_grammar_model_failed)
                                else -> stringResource(R.string.schema_grammar_model_desc)
                            },
                            fontSize = 14.sp,
                            lineHeight = 20.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    when {
                        grammarReady -> Icon(
                            imageVector = Icons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp),
                        )
                        grammarDownloading -> ProgressButton(grammarProgress)
                        grammarLanguage != null -> Button(
                            onClick = { downloadGrammar(grammarLanguage!!) },
                            enabled = !updating && !updatePending && !deployBusy,
                            shape = MaterialTheme.shapes.large,
                        ) {
                            Text(stringResource(R.string.download), fontSize = rowSubFontSize)
                        }
                    }
                }
            }
            }

            SettingsGroup(title = stringResource(R.string.schema_update_local_info)) {
                val local = localInfo
                val noGram = stringResource(R.string.schema_update_no_gram)
                UpdateInfoRow(
                    label = stringResource(R.string.schema_update_current_schema),
                    value = currentSchemaName.ifEmpty { "—" },
                )
                UpdateInfoRow(
                    label = stringResource(R.string.schema_update_local_schema),
                    value = local?.schemaVersion?.takeIf { it.isNotEmpty() } ?: "—",
                )
                UpdateInfoRow(
                    label = stringResource(R.string.schema_update_local_dict),
                    value = local?.dictFingerprint?.takeIf { it.isNotEmpty() }?.let {
                        WanxiangUpdateManager.shortFingerprint(it)
                    } ?: "—",
                )
                // 非万象目录不显示模型行（模型是万象专属）。
                if (updateSource is WanxiangUpdateManager.UpdateSource.Wanxiang) {
                    UpdateInfoRow(
                        label = stringResource(R.string.schema_update_local_gram),
                        value = local?.gramFingerprint?.let {
                            WanxiangUpdateManager.shortFingerprint(it)
                        } ?: noGram,
                    )
                }
            }

            val info = updateInfo
            if (info != null) {
                val local = localInfo
                val diffColor = MaterialTheme.colorScheme.primary
                val darkColor = MaterialTheme.colorScheme.onSurface
                val schemaDiff = local != null && local.schemaVersion != info.schemaRemoteVersion
                val dictDiff = info.dictRemoteFingerprint != null &&
                    local?.dictFingerprint?.isNotEmpty() == true &&
                    info.dictRemoteFingerprint != local.dictFingerprint
                val gramDiff = info.gramRemoteFingerprint != null &&
                    local?.gramFingerprint != null &&
                    info.gramRemoteFingerprint != local.gramFingerprint
                SettingsGroup(title = stringResource(R.string.schema_update_remote_info)) {
                    UpdateInfoRow(
                        label = stringResource(R.string.schema_update_remote_schema),
                        value = info.schemaRemoteVersion,
                        valueColor = if (schemaDiff) diffColor else darkColor,
                    )
                    UpdateInfoRow(
                        label = stringResource(R.string.schema_update_remote_dict),
                        value = info.dictRemoteFingerprint?.let {
                            WanxiangUpdateManager.shortFingerprint(it)
                        } ?: "—",
                        valueColor = if (dictDiff) diffColor else darkColor,
                    )
                    UpdateInfoRow(
                        label = stringResource(R.string.schema_update_remote_gram),
                        value = info.gramRemoteFingerprint?.let {
                            WanxiangUpdateManager.shortFingerprint(it)
                        } ?: "—",
                        valueColor = if (gramDiff) diffColor else darkColor,
                    )
                }
            }

            // C14 更新镜像与 Hosts：切换后下一次检查/下载即走新镜像与新 DNS。
            UpdateMirrorHostsSection(updatePrefs)

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                val statusText = when {
                    updateSource is WanxiangUpdateManager.UpdateSource.NoSource ->
                        stringResource(R.string.schema_update_no_source)
                    updateSource is WanxiangUpdateManager.UpdateSource.UnsupportedVariant ->
                        stringResource(R.string.schema_update_pro_unsupported)
                    updating && updateProgress != null -> {
                        val p = updateProgress!!
                        val pct = if (p.total > 0L) {
                            (p.downloaded * 100 / p.total).toInt()
                        } else {
                            0
                        }
                        "$updateStageText $pct%"
                    }
                    updating -> updateStageText.ifEmpty {
                        stringResource(R.string.schema_update_deploying)
                    }
                    updateCheckFailed -> stringResource(R.string.schema_update_check_failed)
                    updateStale -> stringResource(R.string.schema_update_stale_recheck)
                    updatePending && updateDone -> stageDeploying
                    updateDone -> stringResource(R.string.schema_update_success)
                    updateFailed -> stringResource(R.string.schema_update_failed)
                    checkingUpdate -> stringResource(R.string.schema_update_checking)
                    info == null -> ""
                    info.schemaUpdateAvailable ->
                        "${stringResource(R.string.schema_update_available)} " +
                            info.schemaRemoteVersion
                    info.gramUpdateAvailable ->
                        stringResource(R.string.schema_update_gram_only)
                    !info.gramContentVerified ->
                        stringResource(R.string.schema_update_unverified)
                    else -> "${stringResource(R.string.schema_update_latest)} " +
                        "(${info.schemaRemoteVersion})"
                }
                Text(
                    text = statusText,
                    fontSize = rowSubFontSize,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                when {
                    updateDone -> Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp),
                        )
                        Button(
                            onClick = { checkWanxiangUpdate() },
                            shape = MaterialTheme.shapes.large,
                        ) {
                            Text(
                                stringResource(R.string.schema_update_check),
                                fontSize = rowSubFontSize,
                                maxLines = 1,
                            )
                        }
                    }
                    updating -> ProgressButton(
                        progress = updateProgress?.let {
                            if (it.total > 0L) it.downloaded.toFloat() / it.total.toFloat() else 0f
                        } ?: 0f,
                    )
                    checkingUpdate -> Button(
                        onClick = {},
                        enabled = false,
                        shape = MaterialTheme.shapes.large,
                    ) {
                        Text(
                            stringResource(R.string.schema_update_checking),
                            fontSize = rowSubFontSize,
                            maxLines = 1,
                        )
                    }
                    info?.hasUpdate == true && updateStale -> Button(
                        onClick = { checkWanxiangUpdate() },
                        shape = MaterialTheme.shapes.large,
                    ) {
                        Text(
                            stringResource(R.string.schema_update_check),
                            fontSize = rowSubFontSize,
                            maxLines = 1,
                        )
                    }
                    info?.hasUpdate == true -> Button(
                        onClick = { startWanxiangUpdate(info) },
                        enabled = !grammarDownloading && !grammarPending && !deployBusy,
                        shape = MaterialTheme.shapes.large,
                    ) {
                        Text(
                            stringResource(R.string.schema_update_start),
                            fontSize = rowSubFontSize,
                        )
                    }
                    // 无官方源时不提供检查按钮（状态区已说明原因）。
                    updateSource !is WanxiangUpdateManager.UpdateSource.Wanxiang -> {}
                    else -> Button(
                        onClick = { checkWanxiangUpdate() },
                        shape = MaterialTheme.shapes.large,
                    ) {
                        Text(
                            stringResource(R.string.schema_update_check),
                            fontSize = rowSubFontSize,
                            maxLines = 1,
                        )
                    }
                }
            }
    }
}

@Composable
private fun UpdateInfoRow(
    label: String,
    value: String,
    valueColor: Color = MaterialTheme.colorScheme.onSurface,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = value,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            color = valueColor,
            maxLines = 1,
        )
    }
}

/**
 * C14 更新镜像与 Hosts 区（方案更新页内）：
 * 镜像切换后下一次检查/下载即走新镜像；Hosts 映射下载失败时
 * 状态行原样展示失败原因，不谎报成功。镜像规则改方案/数据
 * 更新地址与模型下载地址（D13），不碰应用自身版本更新（D07）。
 */
@Composable
private fun UpdateMirrorHostsSection(updatePrefs: android.content.SharedPreferences) {
    val scope = rememberCoroutineScope()
    var mirrorRules by remember { mutableStateOf<List<MirrorRule>>(emptyList()) }
    var selectedMirrorId by remember { mutableStateOf<String?>(null) }
    var showMirrorPicker by remember { mutableStateOf(false) }
    var showAddMirror by remember { mutableStateOf(false) }
    var hostsEnabled by remember { mutableStateOf(false) }
    var hostsSource by remember { mutableStateOf("") }
    var hostsStatus by remember { mutableStateOf("") }
    var hostsUpdating by remember { mutableStateOf(false) }

    // Hosts 状态文案在组合期取全（回调里调 context.getString 会被 lint 拦，
    // 见 BuiltinThemeScreen.kt:183 的口径）：带格式参数的先取模板，
    // 回调里 .format(参数)。
    val hostsUpdatedFormat = stringResource(R.string.update_hosts_updated)
    val hostsNeverText = stringResource(R.string.update_hosts_never)
    val hostsSourceRequiredText = stringResource(R.string.update_hosts_source_required)
    val hostsSourceInvalidText = stringResource(R.string.update_hosts_source_invalid)
    val hostsEnableRequiredText = stringResource(R.string.update_hosts_enable_required)
    val hostsFailedFormat = stringResource(R.string.update_hosts_failed)

    fun refreshHostsStatus() {
        val config = UpdateHosts.loadConfig(updatePrefs)
        hostsEnabled = config.enabled
        hostsSource = config.sourceUrl
        hostsStatus = if (config.updatedAt > 0L) {
            hostsUpdatedFormat.format(config.mapping.size) + " · " + FileStamp.formatDisplay(config.updatedAt)
        } else {
            hostsNeverText
        }
    }

    LaunchedEffect(Unit) {
        mirrorRules = UpdateMirror.loadRules(updatePrefs)
        selectedMirrorId = UpdateMirror.loadSelectedId(updatePrefs)
        refreshHostsStatus()
    }

    val selectedRule = mirrorRules.firstOrNull { it.id == selectedMirrorId }
    val directLabel = stringResource(R.string.update_mirror_direct)

    SettingsGroup(title = stringResource(R.string.update_mirror_hosts_title)) {
        val mirrorTitle = stringResource(R.string.update_mirror_title)
        PrismRow(
            horizontalPadding = 0.dp,
            title = mirrorTitle,
            modifier = Modifier.rowAnchor(mirrorTitle),
            showChevron = false,
            subtitle = selectedRule?.name ?: directLabel,
            trailing = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (selectedRule != null) {
                        TextButton(onClick = {
                            val rest = mirrorRules.filter { it.id != selectedRule.id }
                            UpdateMirror.saveRules(updatePrefs, rest)
                            UpdateMirror.saveSelectedId(updatePrefs, null)
                            mirrorRules = rest
                            selectedMirrorId = null
                        }) {
                            Text(stringResource(R.string.delete), fontSize = rowSubFontSize)
                        }
                    }
                    Button(
                        onClick = { showMirrorPicker = true },
                        shape = MaterialTheme.shapes.large,
                    ) {
                        Text(stringResource(R.string.external_rime_dir_choose), fontSize = rowSubFontSize)
                    }
                }
            },
        )
        val addTitle = stringResource(R.string.update_mirror_add)
        PrismRow(
            horizontalPadding = 0.dp,
            title = addTitle,
            modifier = Modifier.rowAnchor(addTitle),
            showChevron = false,
            trailing = {
                Button(
                    onClick = { showAddMirror = true },
                    shape = MaterialTheme.shapes.large,
                ) {
                    Text(stringResource(R.string.update_mirror_add), fontSize = rowSubFontSize)
                }
            },
        )

        val hostsTitle = stringResource(R.string.update_hosts_enable)
        val onHostsCheckedChange: (Boolean) -> Unit = {
            UpdateHosts.saveHostsSettings(updatePrefs, it, hostsSource)
            hostsEnabled = it
        }
        PrismRow(
            horizontalPadding = 0.dp,
            title = hostsTitle,
            subtitle = stringResource(R.string.update_hosts_enable_desc),
            onClick = { onHostsCheckedChange(!hostsEnabled) },
            showChevron = false,
            modifier = Modifier.rowAnchor(hostsTitle),
            trailing = {
                PrismSwitch(
                    checked = hostsEnabled,
                    onCheckedChange = onHostsCheckedChange,
                )
            },
        )
        OutlinedTextField(
            value = hostsSource,
            onValueChange = { hostsSource = it },
            label = { Text(stringResource(R.string.update_hosts_source)) },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = hostsStatus,
                fontSize = rowSubFontSize,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Button(
                onClick = {
                    if (hostsUpdating) return@Button
                    val source = hostsSource.trim()
                    if (source.isEmpty()) {
                        hostsStatus = hostsSourceRequiredText
                        return@Button
                    }
                    if (!source.startsWith("https://") || !UpdateMirror.isValidHttpUrl(source)) {
                        hostsStatus = hostsSourceInvalidText
                        return@Button
                    }
                    if (!hostsEnabled) {
                        hostsStatus = hostsEnableRequiredText
                        return@Button
                    }
                    UpdateHosts.saveHostsSettings(updatePrefs, true, source)
                    hostsUpdating = true
                    scope.launch {
                        try {
                            UpdateHosts.updateHostsMapping(updatePrefs)
                            refreshHostsStatus()
                        } catch (t: Throwable) {
                            timber.log.Timber.w(t, "Failed to update hosts mappings")
                            hostsStatus = hostsFailedFormat.format(t.message ?: t.javaClass.simpleName)
                        } finally {
                            hostsUpdating = false
                        }
                    }
                },
                enabled = !hostsUpdating,
                shape = MaterialTheme.shapes.large,
            ) {
                Text(stringResource(R.string.update_hosts_update), fontSize = rowSubFontSize)
            }
        }
    }

    if (showMirrorPicker) {
        SingleChoiceDialog(
            title = stringResource(R.string.update_mirror_title),
            options = listOf(directLabel) + mirrorRules.map { it.name },
            selectedIndex = selectedRule?.let { mirrorRules.indexOf(it) + 1 } ?: 0,
            onSelect = { index ->
                val id = if (index == 0) null else mirrorRules[index - 1].id
                UpdateMirror.saveSelectedId(updatePrefs, id)
                selectedMirrorId = id
                showMirrorPicker = false
            },
            onDismiss = { showMirrorPicker = false },
        )
    }

    if (showAddMirror) {
        AddMirrorDialog(
            onDismiss = { showAddMirror = false },
            onSave = { rule ->
                UpdateMirror.saveRules(updatePrefs, mirrorRules + rule)
                UpdateMirror.saveSelectedId(updatePrefs, rule.id)
                mirrorRules = mirrorRules + rule
                selectedMirrorId = rule.id
                showAddMirror = false
            },
        )
    }
}

/** 新增镜像规则对话框：保存前校验，非法规则当场拦住、不落盘。 */
@Composable
private fun AddMirrorDialog(
    onDismiss: () -> Unit,
    onSave: (MirrorRule) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var pattern by remember { mutableStateOf(UpdateMirror.SAMPLE_MIRROR_PATTERN) }
    var replacement by remember { mutableStateOf(UpdateMirror.SAMPLE_MIRROR_REPLACEMENT) }
    var error by remember { mutableStateOf<String?>(null) }
    val patternInvalid = stringResource(R.string.update_mirror_pattern_invalid)
    val replacementInvalid = stringResource(R.string.update_mirror_replacement_invalid)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.update_mirror_add)) },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.update_mirror_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = pattern,
                    onValueChange = { pattern = it },
                    label = { Text(stringResource(R.string.update_mirror_pattern)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = replacement,
                    onValueChange = { replacement = it },
                    label = { Text(stringResource(R.string.update_mirror_replacement)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                error?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = it,
                        fontSize = rowSubFontSize,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                when (UpdateMirror.validateMirrorRule(pattern, replacement)) {
                    UpdateMirror.MirrorRuleValidation.PATTERN_INVALID -> {
                        error = patternInvalid
                    }
                    UpdateMirror.MirrorRuleValidation.REPLACEMENT_INVALID -> {
                        error = replacementInvalid
                    }
                    UpdateMirror.MirrorRuleValidation.VALID -> {
                        onSave(
                            UpdateMirror.newRule(
                                name.ifBlank { UpdateMirror.SAMPLE_MIRROR_NAME },
                                pattern,
                                replacement,
                            ),
                        )
                    }
                }
            }) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}
