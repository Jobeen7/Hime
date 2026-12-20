// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.ui.screen

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.annotation.StringRes
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.isSystemInDarkTheme
import com.jobeen.hime.BuildConfig
import com.jobeen.hime.R
import com.jobeen.hime.data.keyboard.theme.KeyboardColors
import com.jobeen.hime.data.manager.KeyboardManager
import com.jobeen.hime.skin.appearance.AppearanceStore
import com.jobeen.hime.skin.library.SkinColorMode
import com.jobeen.hime.skin.library.SkinLibraryPrefs
import com.jobeen.hime.skin.model.SkinStyle
import com.jobeen.hime.skin.store.SkinSnapshotStore
import com.jobeen.hime.skin.editor.EditorKeyboards
import com.jobeen.hime.skin.editor.EditorTabs
import com.jobeen.hime.skin.editor.KeyFacePainter
import com.jobeen.hime.skin.editor.KeyLayoutGeometry
import com.jobeen.hime.skin.editor.PreviewMode
import com.jobeen.hime.skin.editor.SkinColorRoles
import com.jobeen.hime.skin.editor.ThemeColorPickerDialog
import com.jobeen.hime.skin.editor.ThemeDraft
import com.jobeen.hime.skin.editor.ThemeEditorPreview
import com.jobeen.hime.skin.editor.ThemeEditorState
import com.jobeen.hime.skin.model.KeyStyleRole
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.DpOffset
import com.jobeen.hime.ui.theme.prism.PrismGlassMenu
import com.jobeen.hime.ui.theme.prism.PrismMetrics
import com.jobeen.hime.ui.theme.prism.PrismGlassMenuItem
import com.jobeen.hime.ui.theme.prism.PrismMoreButton
import com.jobeen.hime.ui.theme.prism.PrismTextButton
import com.jobeen.hime.ui.theme.prism.PrismTheme
import com.jobeen.hime.ui.theme.prism.contrastSafeTextColor
import com.jobeen.hime.ui.theme.prism.PrismWideButton
import com.jobeen.hime.ui.theme.prism.prismColors
import com.jobeen.hime.ui.theme.prism.prismType
import com.jobeen.hime.ui.screen.ScreenComponent.SettingsGroup
import com.jobeen.hime.ui.theme.prism.topBarMenuOffset
import com.jobeen.hime.ui.theme.prism.GlassSurface
import com.jobeen.hime.ui.theme.prism.GlassStyle

// chips 下拉的两个锚点来源（PrismGlassMenu 每次只渲染一块板）。
private const val CHIP_KEYBOARD = 0
private const val CHIP_SCHEME = 1

/**
 * 主题样式编辑子页（原 ThemeEditorActivity 的状态构造移入本文件）：
 * 编辑对象是当前生效主题的快照（有覆盖层时读覆盖层后的快照，否则读
 * 内置主题快照）；宿主为皮肤库页，不再各立 Activity。
 */
@Composable
fun ThemeEditorPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val systemDark = isSystemInDarkTheme()
    val themeId = remember {
        KeyboardColors.effectiveBuiltinThemeId(
            SkinLibraryPrefs.getColorMode(context),
            KeyboardManager.Keyboard.getThemeId(context),
            KeyboardManager.Keyboard.getLightThemeId(context),
            KeyboardManager.Keyboard.getDarkThemeId(context),
            systemDark,
        )
    }
    val baseScheme = remember { KeyboardColors.resolve(context) }
    // M-U1：已激活的外观样式，与 baseScheme 同一次解析（外观预设变了
    // baseScheme 也变）；预览／取色按真机顺序算（草稿 → 再叠外观层）。
    val appearanceStyle = remember { AppearanceStore.resolveActiveStyle(context) }
    val snapshot = remember {
        SkinSnapshotStore.ensureLoaded(context, themeId)
            ?: SkinSnapshotStore.builtinSnapshot(context, themeId)
    }
    // 初始编辑深浅 = 当前生效深浅（颜色模式决议，与键盘侧同口径）：
    // 深色下打开编辑器改的必须是深色槽，否则应用后真机看不到变化。
    val effectiveDark = when (SkinLibraryPrefs.getColorMode(context)) {
        SkinColorMode.DARK -> true
        SkinColorMode.LIGHT -> false
        SkinColorMode.SYSTEM -> systemDark
    }
    // 初始预览布局 = 最后实际显示的键盘（九宫格用户打开编辑页
    // 应先看到九宫格，不是写死的 26 键）；读不到时回退 26 键。
    val initialLayout = remember {
        val lastName = runCatching {
            context.getSharedPreferences(
                KeyboardManager.PREFS_NAME, android.content.Context.MODE_PRIVATE,
            ).getString(
                com.jobeen.hime.base.log.DiagPackage.KEY_LAST_KEYBOARD_NAME, null,
            )
        }.getOrNull()
        lastName?.let {
            com.jobeen.hime.skin.library.previewLayoutForName(it)
        } ?: com.jobeen.hime.skin.library.BuiltinPreviewLayout.QWERTY
    }
    val editorState = remember(snapshot) {
        ThemeEditorState(
            snapshot,
            initialLayout = initialLayout,
            initialSchemeId = if (effectiveDark) ThemeDraft.DARK else ThemeDraft.LIGHT,
        )
    }
    ThemeEditorScreen(
        state = editorState,
        baseScheme = baseScheme,
        appearanceStyle = appearanceStyle,
        onBack = onBack,
    )
}

/**
 * 主题样式编辑页（施工方案 §2.3 第 4 条，Hime 自有 Compose 实现）：
 * 固定预览区（不随下方滚动）+ 横向 chips（键盘切换 + 配色 +
 * 等比/1:1）+ 可拖动高度 + 六个 tab（配色/键盘/字号/候选栏/
 * 阴影/按键）+ 内容区独立滚动。
 *
 * 行控件三种：颜色行（44dp + #RRGGBB + 色块）、滑杆行、多选 chips 行。
 * 取色器：色相条 + 饱和度/明度方块 + 透明度 + 手输 hex + 预设色。
 *
 * 一次只改一件事；滑杆拖动只在开始时压一次撤销栈。
 * 「应用」把草稿写进覆盖层并失效快照，真机键盘下次显示即同步；
 * 「导出」只导补丁（覆盖层 JSON），完整主题包二期。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThemeEditorScreen(
    state: ThemeEditorState,
    baseScheme: KeyboardColors.ColorScheme,
    // M-U1：已激活的外观样式（ThemeEditorPage 与 baseScheme 同一次解析；
    // 预览／取色按真机顺序算：草稿 → 再叠外观层）。默认 null = 无外观层。
    appearanceStyle: SkinStyle? = null,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current.density
    // 状态机是普通类：每次改动后 tick+1 触发重组。
    var tick by remember { mutableIntStateOf(0) }
    fun mutate(block: () -> Unit) {
        block()
        tick++
    }
    fun toast(message: String) {
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }

    var showMoreMenu by remember { mutableStateOf(false) }
    var showResetFactoryDialog by remember { mutableStateOf(false) }
    // M-U4：有草稿时返回须弹确认（保存／放弃／取消），不能静默丢草稿。
    var showDiscardDialog by remember { mutableStateOf(false) }
    fun requestBack() {
        if (state.isDirty) showDiscardDialog = true else onBack()
    }
    var pickerTarget by rememberSaveable(stateSaver = colorTargetSaver) { mutableStateOf<ColorTarget?>(null) }
    // chips 下拉（键盘切换 / 配色）：玻璃弹层锚在被点的 chip 上。
    var chipMenuKind by remember { mutableStateOf(CHIP_KEYBOARD) }
    var chipMenuOpen by remember { mutableStateOf(false) }
    val dpDensity = LocalDensity.current
    var chipMenuAt by remember { mutableStateOf(DpOffset.Zero) }
    var chipMenuTop by remember { mutableStateOf(0.dp) }
    val chipGeom = remember { mutableStateMapOf<Int, Triple<Float, Float, Float>>() }
    var exportContent by rememberSaveable { mutableStateOf<String?>(null) }

    val appearanceImportedText = stringResource(R.string.theme_editor_appearance_imported)
    val importFailedTemplate = stringResource(R.string.theme_editor_import_failed)
    // 回调里调 stringResource 会被 lint 拦，文案在组合期取全。
    val patchExportedText = stringResource(R.string.theme_editor_patch_exported)
    val exportFailedText = stringResource(R.string.theme_editor_export_failed)
    val readFailedText = stringResource(R.string.theme_editor_read_failed)
    val patchImportedText = stringResource(R.string.theme_editor_patch_imported)
    val appliedText = stringResource(R.string.theme_editor_applied)
    val applyFailedText = stringResource(R.string.theme_editor_apply_failed)
    val factoryRestoredText = stringResource(R.string.theme_editor_factory_restored)
    val factoryFailedText = stringResource(R.string.theme_editor_factory_failed)
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        val content = exportContent ?: return@rememberLauncherForActivityResult
        if (uri == null) return@rememberLauncherForActivityResult
        val ok = runCatching {
            context.contentResolver.openOutputStream(uri)?.use {
                it.write(content.toByteArray(Charsets.UTF_8))
            } != null
        }.getOrDefault(false)
        toast(if (ok) patchExportedText else exportFailedText)
    }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        // 安全：有界读（2MiB）且在 IO 线程，不在主线程整文件进内存。
        scope.launch {
            val text = withContext(Dispatchers.IO) { readCappedThemeImportText(context, uri) }
            if (text.isNullOrBlank()) {
                toast(readFailedText)
                return@launch
            }
            val reason = state.importPatch(context, text)
            if (reason == null) {
                toast(patchImportedText)
            } else {
                toast(importFailedTemplate.format(reason))
            }
            tick++
        }
    }

    val importAppearanceLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val text = withContext(Dispatchers.IO) { readCappedThemeImportText(context, uri) }
            if (text.isNullOrBlank()) {
                toast(readFailedText)
                return@launch
            }
            val reason = state.importAppearance(text)
            if (reason == null) {
                toast(appearanceImportedText)
            } else {
                toast(importFailedTemplate.format(reason))
            }
            tick++
        }
    }

    // M-U4：系统返回键同样走确认（对话框打开时让位给对话框自身的返回关闭）。
    androidx.activity.compose.BackHandler(enabled = !showDiscardDialog) { requestBack() }

    // Editing a light/dark variant must not inherit a foreground whose contrast
    // was calculated for the opposite mode. Use the actual page base as the
    // reference and preserve the accent when it already passes AA text contrast.
    val editorPrismColors = prismColors.copy(
        label = contrastSafeTextColor(prismColors.page, prismColors.label),
        secondaryLabel = contrastSafeTextColor(prismColors.page, prismColors.secondaryLabel),
        tertiaryLabel = contrastSafeTextColor(prismColors.page, prismColors.tertiaryLabel),
    )
    val editorAccent = contrastSafeTextColor(prismColors.page, MaterialTheme.colorScheme.primary)
    val editorMaterialColors = MaterialTheme.colorScheme.copy(
        primary = editorAccent,
        onPrimary = contrastSafeTextColor(editorAccent, MaterialTheme.colorScheme.onPrimary),
        secondary = editorAccent,
    )
    MaterialTheme(
        colorScheme = editorMaterialColors,
        typography = MaterialTheme.typography,
        shapes = MaterialTheme.shapes,
    ) {
      CompositionLocalProvider(PrismTheme.LocalColors provides editorPrismColors) {

    // 22sp 标题脚手架（SettingsPageLazyScaffold：内容自身滚动）；
    // 撤销／应用移出顶栏，改底部固定操作栏（见内容区末尾）。
    SettingsPageLazyScaffold(
        title = stringResource(R.string.theme_editor_title),
        onBack = { requestBack() },
        actions = {
            // 菜单本体挂页根 overlay（PrismGlassMenu 要铺满整页）。
            PrismMoreButton(
                contentDescription = stringResource(R.string.more),
                onClick = { showMoreMenu = true },
            )
        },
        overlay = {
            PrismGlassMenu(
                expanded = showMoreMenu,
                onDismiss = { showMoreMenu = false },
                offset = topBarMenuOffset(),
                items = listOf(
                    // M-U4：放弃/回基线（.11 独有，LM 菜单漏此项，保留）；
                    // 无草稿时置灰。
                    PrismGlassMenuItem(
                        label = stringResource(R.string.theme_editor_reset_baseline),
                        enabled = state.isDirty,
                    ) { mutate { state.resetToBaseline() } },
                    PrismGlassMenuItem(stringResource(R.string.theme_editor_reset_factory)) {
                        showResetFactoryDialog = true
                    },
                    PrismGlassMenuItem(stringResource(R.string.theme_editor_export_patch)) {
                        exportContent = state.exportPatch(
                            runCatching { BuildConfig.VERSION_NAME }.getOrDefault("1.0.0"),
                        )
                        exportLauncher.launch("${state.draft.themeId}.hime-patch.json")
                    },
                    PrismGlassMenuItem(stringResource(R.string.theme_editor_import_patch)) {
                        importLauncher.launch(arrayOf("application/json", "*/*"))
                    },
                    PrismGlassMenuItem(stringResource(R.string.theme_editor_import_appearance)) {
                        importAppearanceLauncher.launch(arrayOf("application/json", "*/*"))
                    },
                ),
            )
            // chips 下拉：锚在被点的 chip 右下角，勾选用「✓ 」前缀（Jime 口径）。
            PrismGlassMenu(
                expanded = chipMenuOpen,
                onDismiss = { chipMenuOpen = false },
                anchor = chipMenuAt,
                anchorTopY = chipMenuTop,
                items = if (chipMenuKind == CHIP_KEYBOARD) {
                    EditorKeyboards.ALL.map { layout ->
                        PrismGlassMenuItem(
                            label = (if (layout == state.previewLayout) "✓ " else "") + layout.label,
                        ) { mutate { state.switchPreviewLayout(layout) } }
                    }
                } else {
                    listOf(
                        PrismGlassMenuItem(
                            label = (if (state.draft.schemeId == ThemeDraft.LIGHT) "✓ " else "") +
                                stringResource(R.string.color_mode_light),
                        ) { mutate { state.switchScheme(ThemeDraft.LIGHT) } },
                        PrismGlassMenuItem(
                            label = (if (state.draft.schemeId == ThemeDraft.DARK) "✓ " else "") +
                                stringResource(R.string.color_mode_dark),
                        ) { mutate { state.switchScheme(ThemeDraft.DARK) } },
                    )
                },
            )
        },
    ) {
        // tick 必须在组合里被读：此前只写不读，状态机字段变了
        // 也不重组——切布局/切配色/点页签全不生效（录屏：下拉
        // 勾选已是九宫格，chip 与预览仍停在 26 键）。
        val recomposeTick = tick
        Column(
            modifier = Modifier.fillMaxSize(),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = state.draft.themeName,
                    style = prismType.headline,
                    color = prismColors.label,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = stringResource(if (state.isDirty) R.string.theme_editor_unsaved else R.string.theme_editor_saved),
                    style = prismType.footnote,
                    color = if (state.isDirty) MaterialTheme.colorScheme.primary else prismColors.secondaryLabel,
                )
            }
            // ---- 固定预览区（不随下方滚动） ----
            // 预览区调试自证行已删；背景走主题色，不再硬编码深色值。
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(state.previewHeightDp.dp)
                    .clip(RoundedCornerShape(26.dp))
                    .background(prismColors.block),
            ) {
                ThemeEditorPreview(
                    state = state,
                    baseScheme = baseScheme,
                    appearanceStyle = appearanceStyle,
                    modifier = Modifier.fillMaxSize(),
                    // 预览内部已调 state.selectKey；这里只涨 tick 触发
                    // 重组，让按键页显示新选中的键。
                    onKeyTapped = { tick++ },
                    revision = recomposeTick,
                )
            }
            // ---- 拖动条（96–420dp；点按复位） ----
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(18.dp)
                    .draggable(
                        orientation = Orientation.Vertical,
                        state = rememberDraggableState { delta ->
                            val next = state.previewHeightDp + (delta / density).toInt()
                            state.setPreviewHeight(next)
                            tick++
                        },
                    )
                    .clickable { mutate { state.resetPreviewHeight() } },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp, 4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(MaterialTheme.colorScheme.outlineVariant),
                )
            }
            // ---- chips 行：键盘切换 + 配色 + 等比/1:1 ----
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 0.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // 菜单本体挂页根 overlay（同窗口玻璃弹层），这里只留 chip。
                ChipButton(
                    modifier = Modifier.onGloballyPositioned { coords ->
                        val pos = coords.positionInRoot()
                        chipGeom[CHIP_KEYBOARD] = Triple(
                            with(dpDensity) { (pos.x + coords.size.width).toDp().value },
                            with(dpDensity) { (pos.y + coords.size.height).toDp().value },
                            with(dpDensity) { pos.y.toDp().value },
                        )
                    },
                    text = stringResource(
                        R.string.theme_editor_keyboard_chip,
                        state.previewLayout.label,
                    ),
                    onClick = {
                        chipGeom[CHIP_KEYBOARD]?.let { (right, bottom, top) ->
                            chipMenuAt = DpOffset(right.dp, bottom.dp)
                            chipMenuTop = top.dp
                        }
                        chipMenuKind = CHIP_KEYBOARD
                        chipMenuOpen = true
                    },
                )
                ChipButton(
                    modifier = Modifier.onGloballyPositioned { coords ->
                        val pos = coords.positionInRoot()
                        chipGeom[CHIP_SCHEME] = Triple(
                            with(dpDensity) { (pos.x + coords.size.width).toDp().value },
                            with(dpDensity) { (pos.y + coords.size.height).toDp().value },
                            with(dpDensity) { pos.y.toDp().value },
                        )
                    },
                    text = stringResource(
                        R.string.theme_editor_scheme_chip,
                        if (state.draft.schemeId == ThemeDraft.DARK) {
                            stringResource(R.string.color_mode_dark)
                        } else {
                            stringResource(R.string.color_mode_light)
                        },
                    ),
                    onClick = {
                        chipGeom[CHIP_SCHEME]?.let { (right, bottom, top) ->
                            chipMenuAt = DpOffset(right.dp, bottom.dp)
                            chipMenuTop = top.dp
                        }
                        chipMenuKind = CHIP_SCHEME
                        chipMenuOpen = true
                    },
                )
                ChipButton(
                    text = if (state.previewMode == PreviewMode.FIT) {
                        stringResource(R.string.theme_editor_fit)
                    } else {
                        "1:1"
                    },
                    onClick = {
                        mutate {
                            state.switchPreviewMode(
                                if (state.previewMode == PreviewMode.FIT) {
                                    PreviewMode.CROP
                                } else {
                                    PreviewMode.FIT
                                },
                            )
                        }
                    },
                )
            }
            // ---- 六个页签（横排分段轨道） ----
            val tabTitles = listOf(
                stringResource(R.string.theme_editor_tab_colors),
                stringResource(R.string.theme_editor_tab_keyboard),
                stringResource(R.string.theme_editor_tab_font_size),
                stringResource(R.string.theme_editor_tab_candidate),
                stringResource(R.string.theme_editor_tab_shadow),
                stringResource(R.string.theme_editor_tab_key),
            )
            // 页签横排：六页签等分整行（不再横向滚动），避免窄屏下末页
            // 被右缘裁掉半截；轨道圆角 14、内距 3、段圆角 11、选中强调色 18%。
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(prismColors.fill)
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                tabTitles.forEachIndexed { index, title ->
                    val selected = index == state.tab
                    val accent = MaterialTheme.colorScheme.primary
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 44.dp)
                            .clip(RoundedCornerShape(11.dp))
                            .background(
                                if (selected) accent.copy(alpha = 0.18f)
                                else Color.Transparent,
                            )
                            .clickable { mutate { state.switchTab(index) } }
                            .padding(horizontal = 2.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = title,
                            style = prismType.subheadline,
                            fontWeight = if (selected) {
                                FontWeight.SemiBold
                            } else {
                                FontWeight.Normal
                            },
                            color = if (selected) accent else prismColors.secondaryLabel,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            // ---- 内容区（独立滚动） ----
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
            ) {
                when (state.tab) {
                    EditorTabs.COLORS -> ColorsTab(state, baseScheme, { target ->
                        pickerTarget = target
                    }, { mutate { state.resetColor(it) } })
                    EditorTabs.KEYBOARD -> KeyboardTab(state, baseScheme, { mutate { state.beginChange() } }, { target ->
                        pickerTarget = target
                    }) { tick++ }
                    EditorTabs.FONT_SIZE -> FontSizeTab(state, { mutate { state.beginChange() } }) { tick++ }
                    EditorTabs.CANDIDATE -> CandidateTab(
                        state, baseScheme, { mutate { state.beginChange() } },
                        { target -> pickerTarget = target },
                        { mutate { state.resetColor(it) } },
                    ) { tick++ }
                    EditorTabs.SHADOW -> ShadowTab(state, { mutate { state.beginChange() } }, { target ->
                        pickerTarget = target
                    }, { mutate { state.resetColor(it) } }) { tick++ }
                    EditorTabs.KEY -> KeyTab(state, baseScheme, appearanceStyle, { target ->
                        pickerTarget = target
                    }) { tick++ }
                }
                Spacer(modifier = Modifier.height(24.dp))
            }
            // ---- 底部固定操作栏（撤销／应用移出顶栏） ----
            // 与上方滚动内容留 8dp 间隙并收进卡片圆角，避免操作栏直接压住
            // 内容最后一行（此前紧贴内容区，滚动到底时「按键底色」行被切一半）。
            Box(modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
            GlassSurface(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 22.dp,
                style = GlassStyle.regular(prismColors.isDark),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth().padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
              ) {
                PrismWideButton(
                    text = stringResource(R.string.theme_editor_undo),
                    onClick = { mutate { state.undo() } },
                    enabled = state.canUndo,
                    primary = false,
                    modifier = Modifier.weight(1f),
                )
                PrismWideButton(
                    text = stringResource(R.string.theme_editor_apply),
                    onClick = {
                        if (state.apply(context)) {
                            toast(appliedText)
                            tick++
                        } else {
                            toast(applyFailedText)
                        }
                    },
                    enabled = state.isDirty,
                    modifier = Modifier.weight(1f),
                )
              }
            }
            }
        }
    }

    // ---- 取色对话框 ----
    pickerTarget?.let { target ->
        val initial = target.currentArgb(state, baseScheme, appearanceStyle)
        ThemeColorPickerDialog(
            title = target.label,
            initialArgb = initial,
            onDismiss = { pickerTarget = null },
            onConfirm = { picked ->
                mutate {
                    when (target) {
                        is ColorTarget.RoleColor -> state.setColor(
                            target.roleKey, SkinColorRoles.hexOf(picked),
                        )
                        is ColorTarget.KeyColor -> state.setKeyField(
                            target.path, target.field, SkinColorRoles.hexOf(picked),
                        )
                    }
                }
                pickerTarget = null
            },
        )
    }
    // ---- 恢复出厂确认 ----
    if (showResetFactoryDialog) {
        GlassAlertDialog(
            onDismissRequest = { showResetFactoryDialog = false },
            title = { Text(text = stringResource(R.string.theme_editor_reset_factory)) },
            text = {
                Text(
                    text = stringResource(
                        R.string.theme_editor_reset_factory_message,
                        state.draft.themeName,
                    ),
                )
            },
            confirmButton = {
                PrismTextButton(
                    text = stringResource(R.string.theme_editor_reset_confirm),
                    onClick = {
                        showResetFactoryDialog = false
                        if (state.resetFactory(context)) {
                            toast(factoryRestoredText)
                            tick++
                        } else {
                            toast(factoryFailedText)
                        }
                    },
                )
            },
            dismissButton = {
                PrismTextButton(
                    text = stringResource(R.string.cancel),
                    onClick = { showResetFactoryDialog = false },
                )
            },
        )
    }
    // ---- M-U4：有草稿时返回确认（保存／放弃／取消） ----
    // 取消 = 关对话框留在编辑器（点框外／返回键同样取消）。
    if (showDiscardDialog) {
        GlassAlertDialog(
            onDismissRequest = { showDiscardDialog = false },
            title = { Text(text = stringResource(R.string.theme_editor_discard_title)) },
            text = { Text(text = stringResource(R.string.theme_editor_discard_message)) },
            confirmButton = {
                PrismTextButton(
                    text = stringResource(R.string.theme_editor_apply),
                    onClick = {
                        showDiscardDialog = false
                        if (state.apply(context)) {
                            toast(appliedText)
                            onBack()
                        } else {
                            toast(applyFailedText)
                        }
                    },
                )
            },
            dismissButton = {
                PrismTextButton(
                    text = stringResource(R.string.theme_editor_discard),
                    onClick = {
                        showDiscardDialog = false
                        onBack()
                    },
                )
            },
        )
    }
      }
    }
}

/** 取色目标的扁平化 Saver（第七遍 G3-P3-1）：RoleColor／KeyColor 展成字符串表进 Bundle，旋转后取色器仍指同一目标。 */
private val colorTargetSaver: Saver<ColorTarget?, List<String>> = Saver(
    save = { target ->
        when (target) {
            null -> emptyList()
            is ColorTarget.RoleColor -> listOf("role", target.roleKey, target.label)
            is ColorTarget.KeyColor -> listOf(
                "key",
                target.path.layoutId,
                target.path.row.toString(),
                target.path.column.toString(),
                target.field,
                target.label,
            )
        }
    },
    restore = { flat ->
        when (flat.firstOrNull()) {
            "role" -> if (flat.size == 3) ColorTarget.RoleColor(flat[1], flat[2]) else null
            "key" -> if (flat.size == 6) {
                ColorTarget.KeyColor(
                    KeyLayoutGeometry.KeyPath(
                        flat[1],
                        flat[2].toIntOrNull() ?: 0,
                        flat[3].toIntOrNull() ?: 0,
                    ),
                    flat[4],
                    flat[5],
                )
            } else {
                null
            }
            else -> null
        }
    },
)

/** 取色目标：整套配色角色键，或单键的某个字段。 */
private sealed interface ColorTarget {
    val label: String
    fun currentArgb(
        state: ThemeEditorState,
        base: KeyboardColors.ColorScheme,
        appearanceStyle: SkinStyle? = null,
    ): Int

    data class RoleColor(val roleKey: String, override val label: String) : ColorTarget {
        override fun currentArgb(
            state: ThemeEditorState,
            base: KeyboardColors.ColorScheme,
            appearanceStyle: SkinStyle?,
        ): Int {
            val ctx = state.draftContext()
            return ctx.colorOr(roleKey, 0xFF000000.toInt())
        }
    }

    data class KeyColor(
        val path: KeyLayoutGeometry.KeyPath,
        val field: String,
        override val label: String,
    ) : ColorTarget {
        override fun currentArgb(
            state: ThemeEditorState,
            base: KeyboardColors.ColorScheme,
            appearanceStyle: SkinStyle?,
        ): Int {
            val raw = state.draft.keyField(path, field)
            if (raw != null) {
                SkinColorRoles.parseHex(raw)?.let { return it }
                state.draftContext().color(raw)?.let { return it }
            }
            // 未覆盖：取该键当前面色（无键时回落主题按键底色，不硬编码）
            val defs = state.previewKeyDefs(state.previewScheme(base, appearanceStyle))
            val def = defs.getOrNull(path.row)?.getOrNull(path.column) ?: return base.keyBackground
            val face = KeyFacePainter.resolveFace(state.previewScheme(base, appearanceStyle), def)
            return when (field) {
                KeyStyleRole.FACE.jsonName -> face.fillColor
                KeyStyleRole.PRESSED.jsonName -> face.pressedColor
                KeyStyleRole.TEXT.jsonName -> face.textColor
                KeyStyleRole.BORDER.jsonName -> face.strokeColor
                else -> face.fillColor
            }
        }
    }
}

@Composable
private fun ChipButton(
    text: String,
    onClick: () -> Unit,
    selected: Boolean = false,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(
                if (selected) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    prismColors.inset
                },
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Text(
            text = text,
            style = prismType.subheadline,
            color = if (selected) MaterialTheme.colorScheme.primary else prismColors.label,
        )
    }
}

/** 颜色行（NavRow 口径：16sp 标题／13sp 副标题与色值；点按取色；↺ 复位）。 */
@Composable
private fun ColorRow(
    title: String,
    subtitle: String?,
    argb: Int?,
    onReset: (() -> Unit)?,
    onPick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = PrismMetrics.listRowMinHeight)
            .clickable(onClick = onPick)
            .padding(horizontal = 0.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = prismType.body)
            if (!subtitle.isNullOrEmpty()) {
                Text(
                    text = subtitle,
                    style = prismType.footnote,
                    color = prismColors.secondaryLabel,
                )
            }
            Text(
                text = argb?.let { SkinColorRoles.hexOf(it) }
                    ?: stringResource(R.string.theme_editor_color_unset),
                style = prismType.footnote,
                color = prismColors.secondaryLabel,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        Spacer(modifier = Modifier.width(10.dp))
        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(
                    argb?.let { Color(it) } ?: prismColors.inset,
                )
                .border(
                    1.dp,
                    MaterialTheme.colorScheme.outlineVariant,
                    RoundedCornerShape(7.dp),
                ),
        )
        if (onReset != null) {
            PrismTextButton(text = "↺", onClick = onReset)
        }
    }
}

/** 滑杆行：标题 + 滑条 + 当前值。 */
@Composable
private fun SliderRow(
    title: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    step: Float,
    format: (Float) -> String,
    onDragStart: () -> Unit,
    onValueChange: (Float) -> Unit,
    onDragEnd: () -> Unit,
) {
    var dragging by remember { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 0.dp, vertical = 4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(text = title, style = prismType.body)
            Text(
                text = format(value),
                style = prismType.footnote,
                color = prismColors.secondaryLabel,
            )
        }
        // PrismSlider 现行接口无 onValueChangeFinished，拖动结束回调
        // （onDragEnd）无处接，保留 Material Slider，待 prism 补参数。
        Slider(
            value = value,
            onValueChange = {
                if (!dragging) {
                    dragging = true
                    onDragStart()
                }
                onValueChange(it)
            },
            valueRange = range,
            // steps = 区间数 - 1（Compose 按 (max-min)/(steps+1) 分档）。
            steps = ((range.endInclusive - range.start) / step).toInt().minus(1).coerceAtLeast(0),
            onValueChangeFinished = {
                dragging = false
                onDragEnd()
            },
        )
    }
}

/** 多选 chips 行：标题 + 一组可选 chips（单选）。 */
@Composable
private fun MultiChipsRow(
    title: String,
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 0.dp, vertical = 4.dp),
    ) {
        Text(text = title, style = prismType.body)
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.horizontalScroll(rememberScrollState()).padding(top = 6.dp),
        ) {
            options.forEachIndexed { index, option ->
                ChipButton(
                    text = option,
                    selected = index == selected,
                    onClick = { onSelect(index) },
                )
            }
        }
    }
}

/**
 * 编辑器分组：与全站设置页同一卡片体系（组头 + 26dp 玻璃分组卡，
 * 卡内横向留白由卡片提供，行自身不再带横向 padding）。
 */
@Composable
private fun EditorGroup(
    title: String,
    content: @Composable () -> Unit,
) {
    SettingsGroup(title = title) {
        content()
    }
}

private data class ColorRowSpec(val roleKey: String, @StringRes val labelRes: Int)

private val KEY_COLOR_ROWS = listOf(
    ColorRowSpec(SkinColorRoles.KEY_BACK, R.string.theme_editor_color_key_back),
    ColorRowSpec(SkinColorRoles.KEY_PRESSED, R.string.theme_editor_color_key_pressed),
    ColorRowSpec(SkinColorRoles.KEY_BORDER, R.string.theme_editor_color_key_border),
    ColorRowSpec(SkinColorRoles.SPECIAL_KEY_BACK, R.string.theme_editor_color_special_back),
    ColorRowSpec(SkinColorRoles.SPECIAL_KEY_PRESSED, R.string.theme_editor_color_special_pressed),
    ColorRowSpec(SkinColorRoles.SPECIAL_KEY_BORDER, R.string.theme_editor_color_special_border),
    ColorRowSpec(SkinColorRoles.ACCENT_KEY_BACK, R.string.theme_editor_color_accent_back),
    ColorRowSpec(SkinColorRoles.ACCENT_KEY_PRESSED, R.string.theme_editor_color_accent_pressed),
    ColorRowSpec(SkinColorRoles.ACCENT_KEY_BORDER, R.string.theme_editor_color_accent_border),
    ColorRowSpec(SkinColorRoles.KEY_TEXT, R.string.theme_editor_color_key_text),
    ColorRowSpec(SkinColorRoles.SPECIAL_KEY_TEXT, R.string.theme_editor_color_special_text),
    ColorRowSpec(SkinColorRoles.ACCENT_KEY_TEXT, R.string.theme_editor_color_accent_text),
    ColorRowSpec(SkinColorRoles.ALT_TEXT, R.string.theme_editor_color_alt_text),
)

private val CANDIDATE_COLOR_ROWS = listOf(
    ColorRowSpec(SkinColorRoles.CANDIDATE_BACK, R.string.theme_editor_color_candidate_back),
    ColorRowSpec(SkinColorRoles.CANDIDATE_TEXT, R.string.theme_editor_color_candidate_text),
    ColorRowSpec(SkinColorRoles.CANDIDATE_INDEX, R.string.theme_editor_color_candidate_index),
    ColorRowSpec(SkinColorRoles.CANDIDATE_DIVIDER, R.string.theme_editor_color_candidate_divider),
    ColorRowSpec(SkinColorRoles.CANDIDATE_COMMENT, R.string.theme_editor_color_candidate_comment),
    ColorRowSpec(SkinColorRoles.HILITED_CANDIDATE_BACK, R.string.theme_editor_color_hilited_back),
    ColorRowSpec(SkinColorRoles.HILITED_CANDIDATE_TEXT, R.string.theme_editor_color_hilited_text),
)

private val PANEL_COLOR_ROWS = listOf(
    ColorRowSpec(SkinColorRoles.PANEL_BACK, R.string.theme_editor_color_panel_back),
    ColorRowSpec(SkinColorRoles.TOOLBAR_TEXT, R.string.theme_editor_color_toolbar_text),
    ColorRowSpec(SkinColorRoles.TOOLBAR_ACTIVE, R.string.theme_editor_color_toolbar_active),
    ColorRowSpec(SkinColorRoles.TOOLBAR_ICON, R.string.theme_editor_color_toolbar_icon),
    ColorRowSpec(SkinColorRoles.TOOLBAR_PRESSED, R.string.theme_editor_color_toolbar_pressed),
)

private val OTHER_COLOR_ROWS = listOf(
    ColorRowSpec(SkinColorRoles.BACK, R.string.theme_editor_color_back),
    ColorRowSpec(SkinColorRoles.BORDER, R.string.theme_editor_color_border),
    ColorRowSpec(SkinColorRoles.SHADOW, R.string.theme_editor_color_shadow),
    ColorRowSpec(SkinColorRoles.TEXT, R.string.theme_editor_color_text),
    ColorRowSpec(SkinColorRoles.PINNER_BACK, R.string.theme_editor_color_pinner_back),
    ColorRowSpec(SkinColorRoles.PINNER_TEXT, R.string.theme_editor_color_pinner_text),
    ColorRowSpec(SkinColorRoles.PINNER_SECONDARY_TEXT, R.string.theme_editor_color_pinner_secondary),
    ColorRowSpec(SkinColorRoles.TOAST_BACK, R.string.theme_editor_color_toast_back),
    ColorRowSpec(SkinColorRoles.TOAST_TEXT, R.string.theme_editor_color_toast_text),
)

@Composable
private fun ColorRowsGroup(
    specs: List<ColorRowSpec>,
    state: ThemeEditorState,
    baseScheme: KeyboardColors.ColorScheme,
    onPick: (ColorTarget) -> Unit,
    onReset: (String) -> Unit,
) {
    val ctx = state.draftContext()
    val baseCtxColors = if (state.draft.schemeId == ThemeDraft.DARK) {
        state.draft.baseStyle.darkColors
    } else {
        state.draft.baseStyle.colors
    }
    val currentColors = state.draft.currentColors()
    for (spec in specs) {
        val resolved = ctx.color(spec.roleKey)
        val changed = currentColors[spec.roleKey] != baseCtxColors[spec.roleKey]
        val label = stringResource(spec.labelRes)
        ColorRow(
            title = label,
            subtitle = if (resolved == null) {
                stringResource(R.string.theme_editor_color_unset_fallback)
            } else {
                null
            },
            argb = resolved,
            onReset = if (changed) {
                { onReset(spec.roleKey) }
            } else {
                null
            },
            onPick = { onPick(ColorTarget.RoleColor(spec.roleKey, label)) },
        )
    }
}

@Composable
private fun ColorsTab(
    state: ThemeEditorState,
    baseScheme: KeyboardColors.ColorScheme,
    onPick: (ColorTarget) -> Unit,
    onReset: (String) -> Unit,
) {
    EditorGroup(title = stringResource(R.string.theme_editor_section_keys)) {
    ColorRowsGroup(KEY_COLOR_ROWS, state, baseScheme, onPick, onReset)
    }
    EditorGroup(title = stringResource(R.string.theme_editor_section_candidate)) {
    ColorRowsGroup(CANDIDATE_COLOR_ROWS, state, baseScheme, onPick, onReset)
    }
    EditorGroup(title = stringResource(R.string.theme_editor_section_panel)) {
    ColorRowsGroup(PANEL_COLOR_ROWS, state, baseScheme, onPick, onReset)
    }
    EditorGroup(title = stringResource(R.string.theme_editor_section_other)) {
    ColorRowsGroup(OTHER_COLOR_ROWS, state, baseScheme, onPick, onReset)
    }
}

@Composable
private fun KeyboardTab(
    state: ThemeEditorState,
    baseScheme: KeyboardColors.ColorScheme,
    onDragStart: () -> Unit,
    onPick: (ColorTarget) -> Unit,
    onChanged: () -> Unit,
) {
    val style = state.draft.style
    EditorGroup(title = stringResource(R.string.theme_editor_section_keyboard)) {
    SliderRow(
        title = stringResource(R.string.theme_editor_slider_corner),
        value = style.keycap.cornerRadius?.toFloat() ?: 5f,
        range = 0f..16f,
        step = 1f,
        format = { "${it.toInt()}dp" },
        onDragStart = onDragStart,
        onValueChange = { v ->
            state.updateStyleDirect { it.copy(keycap = it.keycap.copy(cornerRadius = v.toDouble())) }
            onChanged()
        },
        onDragEnd = {},
    )
    SliderRow(
        title = stringResource(R.string.theme_editor_slider_border_width),
        value = style.keycap.borderWidth?.toFloat() ?: 1f,
        range = 0f..4f,
        step = 0.5f,
        format = { "${it}dp" },
        onDragStart = onDragStart,
        onValueChange = { v ->
            state.updateStyleDirect { it.copy(keycap = it.keycap.copy(borderWidth = v.toDouble())) }
            onChanged()
        },
        onDragEnd = {},
    )
    SliderRow(
        title = stringResource(R.string.theme_editor_slider_inset_x),
        value = style.spacing.visualInsetX?.toFloat() ?: 3f,
        range = 0f..8f,
        step = 1f,
        format = { "${it.toInt()}dp" },
        onDragStart = onDragStart,
        onValueChange = { v ->
            state.updateStyleDirect { it.copy(spacing = it.spacing.copy(visualInsetX = v.toDouble())) }
            onChanged()
        },
        onDragEnd = {},
    )
    SliderRow(
        title = stringResource(R.string.theme_editor_slider_inset_y),
        value = style.spacing.visualInsetY?.toFloat() ?: 4f,
        range = 0f..8f,
        step = 1f,
        format = { "${it.toInt()}dp" },
        onDragStart = onDragStart,
        onValueChange = { v ->
            state.updateStyleDirect { it.copy(spacing = it.spacing.copy(visualInsetY = v.toDouble())) }
            onChanged()
        },
        onDragEnd = {},
    )
    }
    EditorGroup(title = stringResource(R.string.theme_editor_section_background)) {
    val ctx = state.draftContext()
    val keyboardBackLabel = stringResource(R.string.theme_editor_color_back)
    ColorRow(
        title = keyboardBackLabel,
        subtitle = null,
        argb = ctx.color(SkinColorRoles.BACK),
        onReset = null,
        onPick = { onPick(ColorTarget.RoleColor(SkinColorRoles.BACK, keyboardBackLabel)) },
    )
    // M-U7：背景模糊／亮度滑杆（决定书 §6）：写进同一覆盖层，复用
    // 共享版 ScreenComponent.SliderRow（N1 口径，不开第三处实现）。
    // 显示的是生效值（覆盖层未指定时回落基线，即包主题默认值）；
    // 拖动即写覆盖层值，预览与真机走同一投影（applySnapshotColors /
    // deriveScheme）。滑杆刻度与方案文档同口径：模糊 0–25dp、亮度 0–2。
    val blur = style.backgroundBlurRadius?.toFloat() ?: baseScheme.backgroundBlurRadiusDp
    ScreenComponent.SliderRow(
        title = stringResource(R.string.theme_editor_slider_blur),
        value = blur,
        valueLabel = "${blur.toInt()}dp",
        range = 0f..25f,
        onValueChange = { v ->
            state.updateStyleDirect { it.copy(backgroundBlurRadius = v.toDouble()) }
            onChanged()
        },
        steps = 24,
    )
    val brightness = style.backgroundBrightness?.toFloat() ?: baseScheme.backgroundBrightness
    ScreenComponent.SliderRow(
        title = stringResource(R.string.theme_editor_slider_brightness),
        value = brightness,
        valueLabel = "%.1f".format(brightness),
        range = 0f..2f,
        onValueChange = { v ->
            state.updateStyleDirect { it.copy(backgroundBrightness = v.toDouble()) }
            onChanged()
        },
        steps = 19,
    )
    }
}

@Composable
private fun FontSizeTab(
    state: ThemeEditorState,
    onDragStart: () -> Unit,
    onChanged: () -> Unit,
) {
    val size = state.draft.style.typography.keySize?.toFloat() ?: 22f
    EditorGroup(title = stringResource(R.string.theme_editor_section_font_size)) {
    MultiChipsRow(
        title = stringResource(R.string.theme_editor_font_size_tier),
        options = listOf(
            stringResource(R.string.theme_editor_font_size_small),
            stringResource(R.string.theme_editor_font_size_standard),
            stringResource(R.string.theme_editor_font_size_large),
        ),
        selected = when (size) {
            18f -> 0
            26f -> 2
            else -> 1
        },
        onSelect = { index ->
            val target = when (index) {
                0 -> 18f
                2 -> 26f
                else -> 22f
            }
            state.updateStyle { it.copy(typography = it.typography.copy(keySize = target.toDouble())) }
            onChanged()
        },
    )
    val fontScaleTemplate = stringResource(R.string.theme_editor_font_scale)
    SliderRow(
        title = stringResource(R.string.theme_editor_slider_key_size),
        value = size,
        range = 12f..32f,
        step = 1f,
        format = {
            "${it.toInt()}sp（" + fontScaleTemplate.format(String.format("%.0f%%", it / 22f * 100)) + "）"
        },
        onDragStart = onDragStart,
        onValueChange = { v ->
            state.updateStyleDirect { it.copy(typography = it.typography.copy(keySize = v.toDouble())) }
            onChanged()
        },
        onDragEnd = {},
    )
    }
}

@Composable
private fun CandidateTab(
    state: ThemeEditorState,
    baseScheme: KeyboardColors.ColorScheme,
    onDragStart: () -> Unit,
    onPick: (ColorTarget) -> Unit,
    onReset: (String) -> Unit,
    onChanged: () -> Unit,
) {
    val style = state.draft.style
    EditorGroup(title = stringResource(R.string.theme_editor_section_candidate)) {
    // 候选字号滑杆（8–28sp 步进 1，随主题走；未指定显示基线 18，
    // 拖动即写草稿 typography.candidateSize，预览与真机同投影）。
    SliderRow(
        title = stringResource(R.string.theme_editor_slider_candidate_size),
        value = style.typography.candidateSize?.toFloat()
            ?: baseScheme.candidateTextSizeSp ?: 18f,
        range = 8f..28f,
        step = 1f,
        format = { "${it.toInt()}sp" },
        onDragStart = onDragStart,
        onValueChange = { v ->
            state.updateStyleDirect {
                it.copy(typography = it.typography.copy(candidateSize = v.toDouble()))
            }
            onChanged()
        },
        onDragEnd = {},
    )
    // 点九开关：主题带表面图时决定切片方式（开 = 点九切片，
    // 关 = 整图拉伸）；无表面图时不改纯色渲染。
    ScreenComponent.SwitchRow(
        title = stringResource(R.string.theme_editor_candidate_nine_patch),
        checked = style.candidateBarUsesNinePatch
            ?: baseScheme.panel.candidateBarUsesNinePatch,
        onCheckedChange = { v ->
            state.updateStyle { it.copy(candidateBarUsesNinePatch = v) }
            onChanged()
        },
    )
    ScreenComponent.SwitchRow(
        title = stringResource(R.string.theme_editor_floating_nine_patch),
        checked = style.floatingCandidatesUseNinePatch
            ?: baseScheme.panel.floatingCandidatesUseNinePatch,
        onCheckedChange = { v ->
            state.updateStyle { it.copy(floatingCandidatesUseNinePatch = v) }
            onChanged()
        },
    )
    ColorRowsGroup(CANDIDATE_COLOR_ROWS, state, baseScheme, onPick, onReset)
    }
}

@Composable
private fun ShadowTab(
    state: ThemeEditorState,
    onDragStart: () -> Unit,
    onPick: (ColorTarget) -> Unit,
    onReset: (String) -> Unit,
    onChanged: () -> Unit,
) {
    val style = state.draft.style
    EditorGroup(title = stringResource(R.string.theme_editor_section_shadow)) {
    val ctx = state.draftContext()
    val baseShadow = if (state.draft.schemeId == ThemeDraft.DARK) {
        state.draft.baseStyle.darkColors[SkinColorRoles.SHADOW]
    } else {
        state.draft.baseStyle.colors[SkinColorRoles.SHADOW]
    }
    val currentShadow = state.draft.currentColors()[SkinColorRoles.SHADOW]
    val shadowColorLabel = stringResource(R.string.theme_editor_color_shadow)
    val offText = stringResource(R.string.theme_editor_off)
    ColorRow(
        title = shadowColorLabel,
        subtitle = if ((style.keycap.shadowDp?.toFloat() ?: 0f) <= 0f) {
            stringResource(R.string.theme_editor_shadow_zero_hint)
        } else {
            null
        },
        argb = ctx.color(SkinColorRoles.SHADOW),
        onReset = if (currentShadow != baseShadow) {
            { onReset(SkinColorRoles.SHADOW) }
        } else {
            null
        },
        onPick = { onPick(ColorTarget.RoleColor(SkinColorRoles.SHADOW, shadowColorLabel)) },
    )
    SliderRow(
        title = stringResource(R.string.theme_editor_slider_shadow_size),
        value = style.keycap.shadowDp?.toFloat() ?: 0f,
        range = 0f..8f,
        step = 1f,
        format = { if (it <= 0f) offText else "${it.toInt()}dp" },
        onDragStart = onDragStart,
        onValueChange = { v ->
            state.updateStyleDirect { it.copy(keycap = it.keycap.copy(shadowDp = v.toDouble())) }
            onChanged()
        },
        onDragEnd = {},
    )
    SliderRow(
        title = stringResource(R.string.theme_editor_slider_shadow_dy),
        value = style.keycap.shadowDyDp?.toFloat() ?: 0f,
        range = 0f..4f,
        step = 1f,
        format = { "${it.toInt()}dp" },
        onDragStart = onDragStart,
        onValueChange = { v ->
            state.updateStyleDirect { it.copy(keycap = it.keycap.copy(shadowDyDp = v.toDouble())) }
            onChanged()
        },
        onDragEnd = {},
    )
    }
}

@Composable
private fun KeyTab(
    state: ThemeEditorState,
    baseScheme: KeyboardColors.ColorScheme,
    appearanceStyle: SkinStyle? = null,
    onPick: (ColorTarget) -> Unit,
    onChanged: () -> Unit,
) {
    val path = state.selectedKey
    if (path == null) {
        EditorGroup(title = stringResource(R.string.theme_editor_tab_key)) {
            Text(
                text = stringResource(R.string.theme_editor_key_hint),
                style = prismType.footnote,
                color = prismColors.secondaryLabel,
                modifier = Modifier.padding(vertical = 12.dp),
            )
        }
        return
    }
    val scheme = state.previewScheme(baseScheme, appearanceStyle)
    val defs = state.previewKeyDefs(scheme)
    val def = defs.getOrNull(path.row)?.getOrNull(path.column)
    if (def == null) {
        EditorGroup(title = stringResource(R.string.theme_editor_tab_key)) {
            Text(
                text = stringResource(R.string.theme_editor_key_missing),
                style = prismType.footnote,
                modifier = Modifier.padding(vertical = 12.dp),
            )
        }
        return
    }
    EditorGroup(
        title = stringResource(
            R.string.theme_editor_key_title,
            KeyFacePainter.labelOf(def),
            path.row + 1,
            path.column + 1,
        ),
    ) {
    val face = KeyFacePainter.resolveFace(scheme, def)
    val inheritText = stringResource(R.string.theme_editor_key_inherit)
    val refTemplate = stringResource(R.string.theme_editor_key_ref)
    val fields = listOf(
        Triple(
            KeyStyleRole.FACE.jsonName,
            stringResource(R.string.theme_editor_key_face),
            face.fillColor,
        ),
        Triple(
            KeyStyleRole.PRESSED.jsonName,
            stringResource(R.string.theme_editor_key_pressed_color),
            face.pressedColor,
        ),
        Triple(
            KeyStyleRole.TEXT.jsonName,
            stringResource(R.string.theme_editor_key_text_color),
            face.textColor,
        ),
        Triple(
            KeyStyleRole.BORDER.jsonName,
            stringResource(R.string.theme_editor_key_border_color),
            face.strokeColor,
        ),
    )
    for ((field, label, inherited) in fields) {
        val raw = state.draft.keyField(path, field)
        val argb = raw?.let { SkinColorRoles.parseHex(it) }
            ?: raw?.let { state.draftContext().color(it) }
            ?: inherited
        ColorRow(
            title = label,
            subtitle = if (raw == null) {
                inheritText
            } else if (raw.let { SkinColorRoles.parseHex(it) } == null) {
                refTemplate.format(raw)
            } else {
                null
            },
            argb = argb,
            onReset = if (state.draft.hasKeyField(path, field)) {
                {
                    state.removeKeyField(path, field)
                    onChanged()
                }
            } else {
                null
            },
            onPick = { onPick(ColorTarget.KeyColor(path, field, "$label · ${KeyFacePainter.labelOf(def)}")) },
        )
    }
    PrismTextButton(
        text = stringResource(R.string.theme_editor_key_clear),
        onClick = {
            state.clearKey(path)
            onChanged()
        },
        modifier = Modifier.padding(start = 8.dp),
    )
    }
}

/** 主题补丁/外观导入的有界读：超 2MiB 返回 null（调用方报读失败）。 */
private fun readCappedThemeImportText(
    context: android.content.Context,
    uri: android.net.Uri,
): String? = runCatching {
    context.contentResolver.openInputStream(uri)?.use { stream ->
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (true) {
            val n = stream.read(buf)
            if (n < 0) break
            total += n
            if (total > 2 * 1024 * 1024) return@use null
            out.write(buf, 0, n)
        }
        out.toString(Charsets.UTF_8.name())
    }
}.getOrNull()
