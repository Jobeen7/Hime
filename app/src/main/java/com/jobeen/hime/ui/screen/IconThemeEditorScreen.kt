// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.jobeen.hime.R
import com.jobeen.hime.data.keyboard.theme.ThemeCode
import com.jobeen.hime.skin.icon.HimeIconTheme
import com.jobeen.hime.skin.icon.IconThemeDiagException
import com.jobeen.hime.skin.icon.IconThemeManager
import com.jobeen.hime.skin.icon.IconThemeQrCodec
import com.jobeen.hime.skin.icon.IconThemeQrImporter
import com.jobeen.hime.skin.icon.IconSlotEditorLogic
import com.jobeen.hime.skin.icon.IconThemeStore
import com.jobeen.hime.skin.icon.IconThemeZipExport
import com.jobeen.hime.ui.screen.ScreenComponent.GroupCard
import com.jobeen.hime.ui.screen.ScreenComponent.NavRow
import com.jobeen.hime.ui.theme.LauncherIcon
import com.jobeen.hime.ui.theme.prism.prismColors
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.jobeen.hime.ui.theme.prism.PrismIconButton
import com.jobeen.hime.ui.theme.prism.PrismTextButton
import com.jobeen.hime.ui.theme.prism.PrismTextField
import com.jobeen.hime.ui.theme.prism.PrismWideButton

/**
 * 图标主题编辑页（C25，B1.6）。
 *
 * 可改：
 * 1. 桌面图标：42 项 Alias 登记中的一个 slug，应用时经
 *    LauncherIcon.setSelected 切换，桌面图标随之变化；
 * 2. 图标槽位（IconSlotEditorSection）：4 分类 tab＋分类禁用
 *    开关＋槽位选 PNG/SVG 或填文字＋只看已自定义过滤，保存/
 *    应用后经既有图标主题链路生效（29 槽/tint/分类禁用）。
 * QR 分享／扫码／粘贴码字共用 IconThemeQrCodec + IconThemeQrImporter；
 * 导出 ZIP 走 IconThemeZipExport；非法内容一律诚实报错、不写盘。
 */
@Composable
fun IconThemeEditorScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // G3-P2-1：主题列表与编辑中草稿（HimeIconTheme，非 Bundle 类型）
    // 进 ViewModel；其余 String／Boolean／Int 字段态改 rememberSaveable。
    val activity = context as? ComponentActivity
    val editorVm = remember(activity) {
        activity?.let { ViewModelProvider(it)[IconThemeEditorViewModel::class.java] }
            ?: IconThemeEditorViewModel()
    }
    var themes by editorVm.themesState
    // M-I4：损坏的图标主题文件名（可读但解析失败）；列表页灰显一行，可删。
    var corruptThemes by remember { mutableStateOf<List<String>>(emptyList()) }
    var pendingDeleteCorrupt by rememberSaveable { mutableStateOf<String?>(null) }
    var activeName by rememberSaveable { mutableStateOf<String?>(null) }
    var editing by editorVm.editingState
    /** 打开编辑时的原名（null = 新建）：重名检查与改名后删旧文件用。 */
    var originalName by rememberSaveable { mutableStateOf<String?>(null) }
    var errorText by rememberSaveable { mutableStateOf<String?>(null) }
    var showDeleteConfirm by rememberSaveable { mutableStateOf(false) }
    var showQrDialog by rememberSaveable { mutableStateOf(false) }
    var pasteCode by rememberSaveable { mutableStateOf("") }
    var showPastePage by rememberSaveable { mutableStateOf(false) }
    // 组合期预取的文案（lint 禁 LocalContext 读资源；回调里只用这些 val）。
    val msgQrWrongType = stringResource(R.string.icon_theme_qr_wrong_type)
    val msgQrInvalid = stringResource(R.string.icon_theme_qr_invalid)
    val unnamedTemplate = stringResource(R.string.icon_theme_unnamed)
    val msgNameHint = stringResource(R.string.icon_theme_name_hint)
    val msgNameExists = stringResource(R.string.icon_theme_name_exists)
    val msgSaved = stringResource(R.string.icon_theme_saved)
    val msgApplied = stringResource(R.string.icon_theme_applied)
    val msgDeleted = stringResource(R.string.icon_theme_deleted)
    val msgCodeCopied = stringResource(R.string.icon_theme_code_copied)
    val msgScanPrompt = stringResource(R.string.skin_lib_scan_prompt)
    val msgExported = stringResource(R.string.icon_theme_exported)
    val msgExportFailed = stringResource(R.string.icon_theme_export_failed)
    // 导入成功提示带动态名：名进 state，文案组合期解析，nonce 驱动 Toast。
    var importedToastName by rememberSaveable { mutableStateOf<String?>(null) }
    var importedToastSeq by rememberSaveable { mutableIntStateOf(0) }
    val importedToastText = importedToastName?.let {
        stringResource(R.string.icon_theme_qr_imported, it)
    }
    LaunchedEffect(importedToastSeq) {
        if (importedToastSeq > 0) {
            importedToastText?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
        }
    }

    fun refresh() {
        scope.launch {
            val (loaded, corrupt) = withContext(Dispatchers.IO) { IconThemeStore.listWithCorrupt(context) }
            themes = loaded
            corruptThemes = corrupt
            activeName = IconThemeStore.getActiveName(context)
        }
    }

    LaunchedEffect(Unit) { refresh() }

    val draft = editing
    // 安全：导入同名主题不静默覆盖既有（可能正生效的）主题，
    // 自动改名保存，实际落盘名经此回传给编辑态。
    var lastImportedSavedName: String? = null
    val importer = remember {
        IconThemeQrImporter(saveTheme = { theme ->
            val existing = IconThemeStore.listWithCorrupt(context).first.map { it.name }.toSet()
            var name = theme.name
            var i = 2
            while (name in existing) name = "${theme.name} (${i++})"
            lastImportedSavedName = name
            IconThemeStore.save(context, if (name == theme.name) theme else theme.copy(name = name))
        })
    }

    fun toast(text: String) =
        Toast.makeText(context, text, Toast.LENGTH_SHORT).show()

    /** 扫码／粘贴共用的导入处理：成功进列表并打开编辑，失败诚实报错。 */
    fun handleImported(theme: HimeIconTheme) {
        refresh()
        val saved = lastImportedSavedName?.let { theme.copy(name = it) } ?: theme
        lastImportedSavedName = null
        editing = saved
        showPastePage = false
        originalName = saved.name
        errorText = null
        importedToastName = saved.name
        importedToastSeq++
    }

    fun handleScanResult(result: IconThemeQrImporter.ScanResult) {
        when (result) {
            is IconThemeQrImporter.ScanResult.Imported -> handleImported(result.theme)
            is IconThemeQrImporter.ScanResult.WrongType ->
                errorText = msgQrWrongType
            is IconThemeQrImporter.ScanResult.Invalid ->
                // M-I4：带原因的 Invalid 如实报错（是“码不对”“版本不对”
                // 还是“映射非法”）；无原因时回落笼统无效。
                errorText = result.template?.let {
                    IconThemeDiagException(it, result.args).format(context.resources)
                } ?: msgQrInvalid
        }
    }

    val qrScanOptions = remember {
        ScanOptions().apply {
            setDesiredBarcodeFormats(ScanOptions.QR_CODE)
            setPrompt(msgScanPrompt)
            setOrientationLocked(false)
            setBeepEnabled(false)
        }
    }
    val qrScanLauncher = rememberLauncherForActivityResult(ScanContract()) { result ->
        val contents = result.contents ?: return@rememberLauncherForActivityResult
        scope.launch { handleScanResult(importer.addScan(contents)) }
    }
    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) qrScanLauncher.launch(qrScanOptions)
    }
    fun launchQrScan() {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) qrScanLauncher.launch(qrScanOptions)
        else cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
    }

    // 导出 ZIP：草稿经 IconThemeZipExport 打包，系统文件选择器落盘。
    val exportZipLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri ->
        val current = editing ?: return@rememberLauncherForActivityResult
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(IconThemeZipExport.export(current))
                    } ?: throw IllegalStateException("open failed")
                }.isSuccess
            }
            toast(if (ok) msgExported else msgExportFailed)
        }
    }

    fun importPastedCode() {
        val code = pasteCode.trim()
        if (code.isEmpty()) return
        scope.launch {
            runCatching { importer.importText(code) }
                .onSuccess { handleImported(it) }
                .onFailure { errorText = (it as? IconThemeDiagException)?.format(context.resources) ?: msgQrInvalid }
        }
    }

    fun navigateBack() {
        when {
            editing != null -> { editing = null; originalName = null; errorText = null }
            showPastePage -> { showPastePage = false; errorText = null }
            else -> onBack()
        }
    }
    BackHandler(enabled = editing != null || showPastePage) { navigateBack() }

    SettingsPageScaffold(
        title = if (showPastePage) stringResource(R.string.icon_theme_qr_paste)
            else draft?.name?.takeIf { it.isNotBlank() }
                ?: stringResource(if (draft == null) R.string.icon_theme_title else R.string.icon_theme_new),
        onBack = { navigateBack() },
        actions = {
            if (draft == null && !showPastePage) {
            PrismIconButton(
                icon = Icons.Filled.Add,
                contentDescription = stringResource(R.string.icon_theme_new),
                onClick = {
                val names = themes.map { it.name }.toSet()
                var i = 1
                while (String.format(unnamedTemplate, i) in names) i++
                editing = HimeIconTheme(name = String.format(unnamedTemplate, i))
                originalName = null
                errorText = null
            },
            )
            PrismIconButton(
                icon = Icons.Filled.QrCode2,
                contentDescription = stringResource(R.string.icon_theme_qr_scan),
                onClick = { launchQrScan() },
            )
            }
        },
    ) {
        if (showPastePage) {
            GroupCard {
                PrismTextField(
                    value = pasteCode,
                    onValueChange = { pasteCode = it },
                    label = { Text(stringResource(R.string.icon_theme_qr_paste)) },
                    placeholder = { Text(stringResource(R.string.icon_theme_qr_paste_hint)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = false,
                )
                Spacer(Modifier.height(12.dp))
                PrismWideButton(
                    text = stringResource(R.string.icon_theme_qr_import),
                    enabled = pasteCode.isNotBlank(),
                    onClick = { importPastedCode() },
                    modifier = Modifier.fillMaxWidth(),
                )
                errorText?.let { Text(it, color = androidx.compose.material3.MaterialTheme.colorScheme.error) }
            }
            return@SettingsPageScaffold
        }
        if (draft == null) {
            // ---- 主题列表 ----
            GroupCard {
                if (themes.isEmpty() && corruptThemes.isEmpty()) {
                    Text(
                        text = stringResource(R.string.icon_theme_no_themes),
                        modifier = Modifier.padding(vertical = 12.dp),
                    )
                }
                themes.forEach { theme ->
                    NavRow(
                        title = theme.name +
                            if (theme.name == activeName) "（${stringResource(R.string.icon_theme_active)}）" else "",
                        subtitle = LauncherIcon.displayName(context, theme.launcherIcon.ifEmpty { LauncherIcon.getSelected(context) }),
                        onClick = { editing = theme; originalName = theme.name; errorText = null },
                    )
                }
                // M-I4：损坏的图标主题灰显一行（副标题“已损坏，可删除”），
                // 点删除弹确认；不进可用列表、不谎报为可用主题。
                corruptThemes.forEach { name ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = name,
                                color = com.jobeen.hime.ui.theme.prism.prismColors.secondaryLabel,
                            )
                            Text(
                                text = stringResource(R.string.icon_theme_corrupt_row),
                                color = androidx.compose.material3.MaterialTheme.colorScheme.error,
                            )
                        }
                        PrismTextButton(
                            text = stringResource(R.string.icon_theme_delete),
                            onClick = { pendingDeleteCorrupt = name },
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            GroupCard {
                NavRow(title = stringResource(R.string.icon_theme_new), onClick = {
                    val names = themes.map { it.name }.toSet()
                    var i = 1
                    while (String.format(unnamedTemplate, i) in names) i++
                    editing = HimeIconTheme(name = String.format(unnamedTemplate, i))
                    originalName = null
                    errorText = null
                })
                com.jobeen.hime.ui.theme.prism.PrismHairline()
                NavRow(title = stringResource(R.string.icon_theme_qr_scan), onClick = { launchQrScan() })
                com.jobeen.hime.ui.theme.prism.PrismHairline()
                NavRow(title = stringResource(R.string.icon_theme_qr_paste), onClick = { showPastePage = true; errorText = null })
            }
            errorText?.let {
                Spacer(Modifier.height(12.dp))
                Text(text = it, modifier = Modifier.padding(horizontal = 16.dp))
            }
            return@SettingsPageScaffold
        }

        // ---- 编辑草稿 ----
        val launcherOptions = listOf(stringResource(R.string.icon_theme_launcher_icon_none)) +
            LauncherIcon.SLUGS.map { LauncherIcon.displayName(context, it) }
        val launcherIndex = if (draft.launcherIcon.isEmpty()) 0
            else LauncherIcon.SLUGS.indexOf(draft.launcherIcon) + 1
        var showLauncherDialog by remember { mutableStateOf(false) }

        GroupCard {
            Column(Modifier.padding(vertical = 8.dp)) {
                PrismTextField(
                    value = draft.name,
                    onValueChange = { editing = draft.copy(name = it) },
                    label = { Text(stringResource(R.string.icon_theme_name)) },
                    placeholder = { Text(stringResource(R.string.icon_theme_name_hint)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                Spacer(Modifier.height(12.dp))
                NavRow(
                    title = stringResource(R.string.icon_theme_launcher_icon),
                    subtitle = launcherOptions[launcherIndex.coerceIn(0, launcherOptions.lastIndex)],
                    onClick = { showLauncherDialog = true },
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        IconSlotEditorSection(
            draft = draft,
            onDraftChange = { editing = it },
            onCategoryEnabledChange = { categoryKey, enabled ->
                val updated = IconSlotEditorLogic.setCategoryEnabled(
                    draft, categoryKey, enabled,
                )
                editing = updated
                // 编辑已有主题时分类开关立即落盘（来源仓
                // setCategoryEnabled 同口径）：以盘上主题为底只改
                // 禁用集合，未保存的槽位草稿不被顺带保存；正生效
                // 时经 applyTheme 刷新缓存与工具栏覆盖。
                val storedName = originalName
                if (storedName != null) {
                    scope.launch {
                        runCatching {
                            withContext(Dispatchers.IO) {
                                val stored = IconThemeStore.load(context, storedName)
                                    ?: return@withContext
                                val persisted = IconSlotEditorLogic.setCategoryEnabled(
                                    stored, categoryKey, enabled,
                                )
                                // 保存后统一走 onStoredThemeChanged：
                                // 正生效（用户活动或绑定覆盖）时
                                // 丢缓存+bump，旧口径绑定主题只
                                // save 不刷新、工具栏保持旧图；
                                // 不再经 applyTheme，避免改活动名
                                // 与桌面图标副作用。
                                IconThemeStore.save(context, persisted)
                                IconThemeStore.clearBundledHash(
                                    context, storedName,
                                )
                                IconThemeManager.onStoredThemeChanged(
                                    context, storedName,
                                )
                            }
                        }.onFailure {
                            errorText = (it as? IconThemeDiagException)
                                ?.format(context.resources) ?: it.message
                        }
                    }
                }
            },
            onError = { errorText = it },
        )
        errorText?.let {
            Spacer(Modifier.height(8.dp))
            Text(text = it, modifier = Modifier.padding(horizontal = 16.dp))
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            PrismWideButton(
                modifier = Modifier.weight(1f),
                text = stringResource(R.string.icon_theme_save),
                onClick = {
                val name = draft.name.trim()
                // m-04：保存与应用共用 validateIconThemeName（空名／重名
                // 同口径拒绝；重名排除自身原名）。
                when (validateIconThemeName(name, themes.map { it.name }, originalName)) {
                    IconThemeNameError.EMPTY -> {
                        errorText = msgNameHint
                        return@PrismWideButton
                    }
                    IconThemeNameError.DUPLICATE -> {
                        errorText = msgNameExists
                        return@PrismWideButton
                    }
                    null -> {}
                }
                val toSave = draft.copy(name = name)
                scope.launch {
                    runCatching {
                        withContext(Dispatchers.IO) {
                            IconThemeStore.save(context, toSave)
                            // 用户编辑保存：副本按用户主题保护，
                            // 升级对齐不再覆盖。
                            IconThemeStore.clearBundledHash(context, name)
                            // 改名：删旧名文件，不留孤文件；活动名/
                            // 绑定名跟随新名（delete 会清活动名，
                            // 不跟随则保存后生效主题被静默清除）。
                            if (originalName != null && originalName != name) {
                                val wasActive =
                                    IconThemeStore.getActiveName(context) ==
                                        originalName
                                val wasBound =
                                    com.jobeen.hime.data.keyboard.theme
                                        .BoundThemeOverrides
                                        .iconThemeName(context) == originalName
                                IconThemeStore.delete(context, originalName!!)
                                if (wasActive) {
                                    IconThemeStore.setActiveName(context, name)
                                }
                                if (wasBound) {
                                    com.jobeen.hime.data.keyboard.theme
                                        .BoundThemeOverrides
                                        .setIconThemeName(context, name)
                                }
                            }
                            // 保存的正是生效主题时刷新工具栏，
                            // 不必再点一次应用才生效。
                            IconThemeManager.onStoredThemeChanged(context, name)
                        }
                    }.onSuccess {
                        editing = toSave
                        originalName = name
                        errorText = null
                        refresh()
                        toast(msgSaved)
                    }.onFailure {
                        errorText = (it as? IconThemeDiagException)?.format(context.resources) ?: it.message
                    }
                }
            },
            )
            Spacer(Modifier.width(8.dp))
            PrismWideButton(
                modifier = Modifier.weight(1f),
                text = stringResource(R.string.icon_theme_apply),
                onClick = {
                val name = draft.name.trim()
                // m-04：与保存同一口径——应用前也校验空名与重名（旧口径
                // 只查空名，重名会直接应用并删旧文件）。
                when (validateIconThemeName(name, themes.map { it.name }, originalName)) {
                    IconThemeNameError.EMPTY -> {
                        errorText = msgNameHint
                        return@PrismWideButton
                    }
                    IconThemeNameError.DUPLICATE -> {
                        errorText = msgNameExists
                        return@PrismWideButton
                    }
                    null -> {}
                }
                scope.launch {
                    runCatching {
                        withContext(Dispatchers.IO) {
                            // 编辑器应用与设置页同口径：显式自选立即
                            // 生效，绑定保留；自建主题无随包 id，
                            // 清包 id 使选中态与自建主题一致。
                            com.jobeen.hime.skin.library.SkinLibraryPrefs
                                .setActiveIconTheme(context, null)
                            IconThemeManager.applyTheme(context, draft.copy(name = name))
                            if (originalName != null && originalName != name) {
                                IconThemeStore.delete(context, originalName!!)
                            }
                        }
                    }.onSuccess {
                        editing = draft.copy(name = name)
                        originalName = name
                        errorText = null
                        refresh()
                        toast(msgApplied)
                    }.onFailure {
                        errorText = (it as? IconThemeDiagException)?.format(context.resources) ?: it.message
                    }
                }
            },
            )
        }
        Spacer(Modifier.height(12.dp))
        GroupCard {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            PrismIconButton(
                icon = Icons.Filled.Share,
                contentDescription = stringResource(R.string.icon_theme_qr_share),
                onClick = { showQrDialog = true },
            )
            Spacer(Modifier.width(8.dp))
            PrismTextButton(
                text = stringResource(R.string.icon_theme_export_zip),
                onClick = {
                    if (draft.name.isBlank()) {
                        errorText = msgNameHint
                    } else {
                        exportZipLauncher.launch(IconThemeZipExport.fileName(draft.name))
                    }
                },
            )
            Spacer(Modifier.weight(1f))
            PrismIconButton(
                icon = Icons.Filled.Delete,
                contentDescription = stringResource(R.string.icon_theme_delete),
                onClick = { showDeleteConfirm = true },
            )
        }
        }

        if (showLauncherDialog) {
            val pickerOptions = remember {
                listOf<Pair<String?, String>>(
                    null to launcherOptions[0],
                ) + LauncherIcon.SLUGS.map { it to LauncherIcon.displayName(context, it) }
            }
            IconPickerDialog(
                title = stringResource(R.string.icon_theme_launcher_icon),
                options = pickerOptions,
                selectedIndex = launcherIndex,
                onSelect = { index ->
                    editing = draft.copy(
                        launcherIcon = if (index == 0) "" else LauncherIcon.SLUGS[index - 1],
                    )
                    showLauncherDialog = false
                },
                onDismiss = { showLauncherDialog = false },
            )
        }

        if (showDeleteConfirm) {
            GlassAlertDialog(
                onDismissRequest = { showDeleteConfirm = false },
                title = { Text(stringResource(R.string.icon_theme_delete)) },
                text = { Text(stringResource(R.string.icon_theme_delete_confirm, draft.name)) },
                confirmButton = {
                    PrismTextButton(
                        text = stringResource(R.string.icon_theme_delete),
                        onClick = {
                        showDeleteConfirm = false
                        val target = originalName ?: draft.name
                        scope.launch {
                            withContext(Dispatchers.IO) { IconThemeStore.delete(context, target) }
                            editing = null
                            originalName = null
                            refresh()
                            toast(msgDeleted)
                        }
                    },
                    )
                },
                dismissButton = {
                    PrismTextButton(
                        text = stringResource(android.R.string.cancel),
                        onClick = { showDeleteConfirm = false },
                    )
                },
            )
        }

        // M-I4：损坏的图标主题删除确认（列表页灰显行触发）。
        pendingDeleteCorrupt?.let { target ->
            GlassAlertDialog(
                onDismissRequest = { pendingDeleteCorrupt = null },
                title = { Text(stringResource(R.string.icon_theme_delete)) },
                text = { Text(stringResource(R.string.icon_theme_delete_confirm, target)) },
                confirmButton = {
                    PrismTextButton(
                        text = stringResource(R.string.icon_theme_delete),
                        onClick = {
                        pendingDeleteCorrupt = null
                        scope.launch {
                            withContext(Dispatchers.IO) { IconThemeStore.delete(context, target) }
                            refresh()
                            toast(msgDeleted)
                        }
                    },
                    )
                },
                dismissButton = {
                    PrismTextButton(
                        text = stringResource(android.R.string.cancel),
                        onClick = { pendingDeleteCorrupt = null },
                    )
                },
            )
        }

        if (showQrDialog) {
            val code = runCatching { IconThemeQrCodec.encode(draft) }.getOrNull()
            val bitmap = remember(code) {
                runCatching { code?.let { ThemeCode.toBitmap(it) } }.getOrNull()
            }
            GlassAlertDialog(
                onDismissRequest = { showQrDialog = false },
                title = { Text(stringResource(R.string.icon_theme_qr_share)) },
                text = {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        if (bitmap != null) {
                            Image(
                                bitmap = bitmap.asImageBitmap(),
                                contentDescription = null,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        } else {
                            Text(text = stringResource(R.string.icon_theme_qr_invalid))
                        }
                    }
                },
                confirmButton = {
                    PrismTextButton(
                        text = stringResource(R.string.icon_theme_copy_code),
                        onClick = {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE)
                            as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText("icon-theme", code.orEmpty()))
                        toast(msgCodeCopied)
                    },
                    )
                },
                dismissButton = {
                    PrismTextButton(
                        text = stringResource(android.R.string.cancel),
                        onClick = { showQrDialog = false },
                    )
                },
            )
        }
    }
}

/**
 * 图标主题编辑页的状态持有者（G3-P2-1）：主题列表与编辑中草稿
 * （HimeIconTheme，非 Bundle 类型）活在 ViewModel 里，旋转不丢；
 * 列表由屏内 refresh() 从盘重读（旋转重建后 LaunchedEffect(Unit)
 * 会重跑，列表无用户未保存态可丢；草稿只由编辑操作写）。
 */
internal class IconThemeEditorViewModel : ViewModel() {
    val themesState = mutableStateOf<List<HimeIconTheme>>(emptyList())
    val editingState = mutableStateOf<HimeIconTheme?>(null)

    /** 第七遍 G3-P3-2：退出编辑页时丢弃未保存草稿，重进不再回到旧草稿。 */
    fun discardEditing() {
        editingState.value = null
    }
}

/** m-04：图标主题名校验失败原因（保存与应用共用同一口径）。 */
internal enum class IconThemeNameError { EMPTY, DUPLICATE }

/**
 * m-04：图标主题名校验（纯函数，JVM 可单测）——保存与应用共用：
 * 空名拒绝；与他人重名拒绝；改回自身原名不算重名。
 * 调用方先 trim 再传 name。
 */
internal fun validateIconThemeName(
    name: String,
    existingNames: List<String>,
    originalName: String?,
): IconThemeNameError? {
    if (name.isEmpty()) return IconThemeNameError.EMPTY
    if (existingNames.any { it == name && it != originalName }) return IconThemeNameError.DUPLICATE
    return null
}
