// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.ui.screen

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jobeen.hime.BuildConfig
import com.jobeen.hime.data.keyboard.theme.KeyboardColors
import com.jobeen.hime.skin.editor.DraftSkinRenderContext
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
    onBack: () -> Unit,
) {
    val context = LocalContext.current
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
    var pickerTarget by remember { mutableStateOf<ColorTarget?>(null) }
    var keyboardMenuOpen by remember { mutableStateOf(false) }
    var schemeMenuOpen by remember { mutableStateOf(false) }
    var exportContent by remember { mutableStateOf<String?>(null) }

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
        toast(if (ok) "补丁已导出" else "导出失败")
    }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val text = runCatching {
            context.contentResolver.openInputStream(uri)?.use {
                it.readBytes().toString(Charsets.UTF_8)
            }
        }.getOrNull()
        if (text.isNullOrBlank()) {
            toast("读取失败")
            return@rememberLauncherForActivityResult
        }
        val reason = state.importPatch(context, text)
        if (reason == null) {
            toast("已导入并应用")
        } else {
            toast("导入失败：$reason")
        }
        tick++
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    // R1 修：320dp 下标题与操作区挤占会折成两行，溢出
                    // TopAppBar（64dp）撞上预览区顶部的自证行。单行省略
                    //（叶子页规范 §十.3：长文本截断留省略号）。
                    Text(
                        text = "主题样式 · ${state.draft.themeName}",
                        fontSize = SettingsMetrics.Type.rowTitleSize,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "返回",
                        )
                    }
                },
                actions = {
                    TextButton(
                        onClick = { mutate { state.undo() } },
                        enabled = state.canUndo,
                    ) { Text(text = "撤销") }
                    TextButton(
                        onClick = {
                            if (state.apply(context)) {
                                toast("已应用到键盘")
                                tick++
                            } else {
                                toast("应用失败")
                            }
                        },
                        enabled = state.isDirty,
                    ) { Text(text = "应用") }
                    Box {
                        IconButton(onClick = { showMoreMenu = true }) {
                            Icon(Icons.Filled.MoreVert, contentDescription = "更多")
                        }
                        DropdownMenu(
                            expanded = showMoreMenu,
                            onDismissRequest = { showMoreMenu = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text(text = "恢复主题出厂样式") },
                                onClick = {
                                    showMoreMenu = false
                                    showResetFactoryDialog = true
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(text = "导出我的改动（补丁）") },
                                onClick = {
                                    showMoreMenu = false
                                    exportContent = state.exportPatch(
                                        runCatching { BuildConfig.VERSION_NAME }.getOrDefault("1.0.0"),
                                    )
                                    exportLauncher.launch("${state.draft.themeId}.hime-patch.json")
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(text = "导入补丁") },
                                onClick = {
                                    showMoreMenu = false
                                    importLauncher.launch(arrayOf("application/json", "*/*"))
                                },
                            )
                        }
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            // ---- 固定预览区（不随下方滚动） ----
            // R1 返修：自证行不再覆盖在预览顶部——它与预览内候选条
            // 同处顶部一带，字形相撞（第一版只修了标题单行，漏了这处）。
            // 改为通栏置于预览上方，预览占剩余高度，结构上杜绝重叠。
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(state.previewHeightDp.dp)
                    .background(SettingsMetrics.Legacy.editorPreviewCanvas),
            ) {
                val scheme = state.previewScheme(baseScheme)
                // 自证行：配色槽 + 角色键数 + 关键色（空配色一眼可见）
                val summary = remember(tick) { previewSummary(state, scheme) }
                Text(
                    text = summary,
                    fontSize = SettingsMetrics.Type.groupTitleSize,
                    color = SettingsMetrics.Legacy.editorPreviewSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(SettingsMetrics.Spacing.touchSpacing),
                )
                ThemeEditorPreview(
                    state = state,
                    baseScheme = baseScheme,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    // 预览内部已调 state.selectKey；这里只涨 tick 触发
                    // 重组，让按键页显示新选中的键。
                    onKeyTapped = { tick++ },
                )
            }
            // ---- 拖动条（96–420dp；点按复位） ----
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(SettingsMetrics.Spacing.compactHeight)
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
                        .size(SettingsMetrics.Spacing.touchTarget, SettingsMetrics.Spacing.gapSmall)
                        .clip(RoundedCornerShape(SettingsMetrics.Spacing.radiusMinimal))
                        .background(MaterialTheme.colorScheme.outlineVariant),
                )
            }
            // ---- chips 行：键盘切换 + 配色 + 等比/1:1 ----
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = SettingsMetrics.Spacing.rowGap, vertical = SettingsMetrics.Spacing.gapSmall),
                horizontalArrangement = Arrangement.spacedBy(SettingsMetrics.Spacing.touchSpacing),
            ) {
                Box {
                    ChipButton(
                        text = "键盘 · ${state.previewLayout.label}",
                        onClick = { keyboardMenuOpen = true },
                    )
                    DropdownMenu(
                        expanded = keyboardMenuOpen,
                        onDismissRequest = { keyboardMenuOpen = false },
                    ) {
                        for (layout in EditorKeyboards.ALL) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        (if (layout == state.previewLayout) "✓ " else "") +
                                            layout.label,
                                    )
                                },
                                onClick = {
                                    keyboardMenuOpen = false
                                    mutate { state.switchPreviewLayout(layout) }
                                },
                            )
                        }
                    }
                }
                Box {
                    ChipButton(
                        text = "配色 · ${if (state.draft.schemeId == ThemeDraft.DARK) "深色" else "浅色"}",
                        onClick = { schemeMenuOpen = true },
                    )
                    DropdownMenu(
                        expanded = schemeMenuOpen,
                        onDismissRequest = { schemeMenuOpen = false },
                    ) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    (if (state.draft.schemeId == ThemeDraft.LIGHT) "✓ " else "") +
                                        "浅色",
                                )
                            },
                            onClick = {
                                schemeMenuOpen = false
                                mutate { state.switchScheme(ThemeDraft.LIGHT) }
                            },
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    (if (state.draft.schemeId == ThemeDraft.DARK) "✓ " else "") +
                                        "深色",
                                )
                            },
                            onClick = {
                                schemeMenuOpen = false
                                mutate { state.switchScheme(ThemeDraft.DARK) }
                            },
                        )
                    }
                }
                ChipButton(
                    text = if (state.previewMode == PreviewMode.FIT) "等比" else "1:1",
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
            // ---- 六个 tab ----
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = SettingsMetrics.Spacing.touchSpacing),
            ) {
                val titles = listOf("配色", "键盘", "字号", "候选栏", "阴影", "按键")
                titles.forEachIndexed { index, title ->
                    val on = index == state.tab
                    TextButton(
                        onClick = { mutate { state.switchTab(index) } },
                    ) {
                        Text(
                            text = title,
                            fontSize = SettingsMetrics.Type.navRowSubtitleSize,
                            fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                            color = if (on) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                }
            }
            // ---- 内容区（独立滚动） ----
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = SettingsMetrics.Spacing.gapSmall),
            ) {
                // 每页首行：恢复本页默认（接 ⋮ 菜单“恢复主题出厂样式”
                // 同一确认框，只重置当前主题的出厂样式，不动其他主题）。
                ScreenComponent.GroupCard {
                    ScreenComponent.RestoreDefaultsRow(
                        onRestore = { showResetFactoryDialog = true },
                    )
                }
                Spacer(Modifier.height(SettingsMetrics.Spacing.rowIconSize))
                when (state.tab) {
                    EditorTabs.COLORS -> ColorsTab(state, baseScheme, { target ->
                        pickerTarget = target
                    }, { mutate { state.resetColor(it) } })
                    EditorTabs.KEYBOARD -> KeyboardTab(state, { mutate { state.beginChange() } }, { target ->
                        pickerTarget = target
                    }) { tick++ }
                    EditorTabs.FONT_SIZE -> FontSizeTab(state, { mutate { state.beginChange() } }) { tick++ }
                    EditorTabs.CANDIDATE -> CandidateTab(state, baseScheme, { target ->
                        pickerTarget = target
                    }, { mutate { state.resetColor(it) } })
                    EditorTabs.SHADOW -> ShadowTab(state, { mutate { state.beginChange() } }, { target ->
                        pickerTarget = target
                    }, { mutate { state.resetColor(it) } }) { tick++ }
                    EditorTabs.KEY -> KeyTab(state, baseScheme, { target ->
                        pickerTarget = target
                    }) { tick++ }
                }
                Spacer(modifier = Modifier.height(SettingsMetrics.Spacing.dragHandleSize))
            }
        }
    }

    // ---- 取色对话框 ----
    pickerTarget?.let { target ->
        val initial = target.currentArgb(state, baseScheme)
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
    // 高影响操作：Dialog 二次确认，确认按钮写动词“恢复”（Vibe §十.4）。
    if (showResetFactoryDialog) {
        SettingsConfirmDialog(
            onDismissRequest = { showResetFactoryDialog = false },
            title = "恢复主题出厂样式",
            text = "会删掉这个主题的所有自定义（${state.draft.themeName}），恢复成主题自带的样子。",
            confirmText = "恢复",
            onConfirm = {
                showResetFactoryDialog = false
                if (state.resetFactory(context)) {
                    toast("已恢复出厂样式")
                    tick++
                } else {
                    toast("恢复失败")
                }
            },
            dismissText = "取消",
            confirmColor = MaterialTheme.colorScheme.error,
        )
    }
}

/** 取色目标：整套配色角色键，或单键的某个字段。 */
private sealed interface ColorTarget {
    val label: String
    fun currentArgb(state: ThemeEditorState, base: KeyboardColors.ColorScheme): Int

    data class RoleColor(val roleKey: String, override val label: String) : ColorTarget {
        override fun currentArgb(state: ThemeEditorState, base: KeyboardColors.ColorScheme): Int {
            val ctx = state.draftContext()
            return ctx.colorOr(roleKey, 0xFF000000.toInt())
        }
    }

    data class KeyColor(
        val path: KeyLayoutGeometry.KeyPath,
        val field: String,
        override val label: String,
    ) : ColorTarget {
        override fun currentArgb(state: ThemeEditorState, base: KeyboardColors.ColorScheme): Int {
            val raw = state.draft.keyField(path, field)
            if (raw != null) {
                SkinColorRoles.parseHex(raw)?.let { return it }
                state.draftContext().color(raw)?.let { return it }
            }
            // 未覆盖：取该键当前面色
            val defs = state.previewKeyDefs(state.previewScheme(base))
            val def = defs.getOrNull(path.row)?.getOrNull(path.column) ?: return 0xFF33363B.toInt()
            val face = KeyFacePainter.resolveFace(state.previewScheme(base), def)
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

private fun previewSummary(state: ThemeEditorState, scheme: KeyboardColors.ColorScheme): String {
    val ctx: DraftSkinRenderContext = state.draftContext()
    val back = ctx.colorOr(SkinColorRoles.BACK, 0)
    val text = ctx.colorOr(SkinColorRoles.KEY_TEXT, 0)
    val schemeName = if (state.draft.schemeId == ThemeDraft.DARK) "深色" else "浅色"
    return "配色=$schemeName 角色=${ctx.colorCount()} " +
        "背景=${SkinColorRoles.hexOf(back)} 文字=${SkinColorRoles.hexOf(text)} " +
        "代次=${state.draft.revision}"
}

@Composable
private fun ChipButton(text: String, onClick: () -> Unit, selected: Boolean = false) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(SettingsMetrics.Spacing.cardRadius))
            .background(
                if (selected) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceVariant
                },
            )
            .clickable(onClick = onClick)
            .padding(horizontal = SettingsMetrics.Spacing.rowGap, vertical = SettingsMetrics.Spacing.gapMedium),
    ) {
        Text(text = text, fontSize = SettingsMetrics.Type.groupTitleSize)
    }
}

/** 颜色行：44dp 行高 + #RRGGBB + 色块；点按取色；↺ 复位。 */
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
            .height(SettingsMetrics.Spacing.compactRowHeight)
            .clickable(onClick = onPick)
            .padding(horizontal = SettingsMetrics.Spacing.cardHorizontalPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, fontSize = SettingsMetrics.Type.navRowSubtitleSize)
            if (!subtitle.isNullOrEmpty()) {
                Text(
                    text = subtitle,
                    fontSize = SettingsMetrics.Type.groupTitleSize,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Text(
            text = argb?.let { SkinColorRoles.hexOf(it) } ?: "未设置",
            fontSize = SettingsMetrics.Type.groupTitleSize,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.width(SettingsMetrics.Spacing.gapLarge))
        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(RoundedCornerShape(SettingsMetrics.Spacing.radiusSmall))
                .background(argb?.let { Color(it) } ?: SettingsMetrics.Legacy.editorColorUnsetFill)
                .border(SettingsMetrics.Spacing.hairline, SettingsMetrics.Legacy.editorColorUnsetBorder, RoundedCornerShape(SettingsMetrics.Spacing.radiusSmall)),
        )
        if (onReset != null) {
            TextButton(onClick = onReset) { Text(text = "↺", fontSize = SettingsMetrics.Type.rowTitleSize) }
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
    // 编辑器例外（叶子页规范 §四.2）：行内滑杆只留在此处——主题编辑器
    // 实时预览场景，拖动起止回调用于预览防抖；标题／值字号已按规范
    // 对齐 16／14sp，轨道与拇指走 SliderDefaults。设置页一律用弹窗 SliderRow。
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                horizontal = SettingsMetrics.Spacing.pageMargin,
                vertical = SettingsMetrics.Spacing.gapSmall,
            ),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(text = title, fontSize = SettingsMetrics.Type.rowTitleSize)
            Text(
                text = format(value),
                fontSize = SettingsMetrics.Type.rowSubtitleSize,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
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
            .padding(horizontal = SettingsMetrics.Spacing.cardHorizontalPadding, vertical = SettingsMetrics.Spacing.gapSmall),
    ) {
        Text(text = title, fontSize = SettingsMetrics.Type.navRowSubtitleSize)
        Row(
            horizontalArrangement = Arrangement.spacedBy(SettingsMetrics.Spacing.touchSpacing),
            modifier = Modifier.padding(top = SettingsMetrics.Spacing.gapMedium),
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

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        fontSize = SettingsMetrics.Type.groupTitleSize,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = SettingsMetrics.Spacing.pageMargin, top = SettingsMetrics.Spacing.rowGap, bottom = SettingsMetrics.Spacing.gapSmall),
    )
}

private data class ColorRowSpec(val roleKey: String, val label: String)

private val KEY_COLOR_ROWS = listOf(
    ColorRowSpec(SkinColorRoles.KEY_BACK, "按键底色"),
    ColorRowSpec(SkinColorRoles.KEY_PRESSED, "按键按压"),
    ColorRowSpec(SkinColorRoles.KEY_BORDER, "按键描边"),
    ColorRowSpec(SkinColorRoles.SPECIAL_KEY_BACK, "功能键底色"),
    ColorRowSpec(SkinColorRoles.SPECIAL_KEY_PRESSED, "功能键按压"),
    ColorRowSpec(SkinColorRoles.SPECIAL_KEY_BORDER, "功能键描边"),
    ColorRowSpec(SkinColorRoles.ACCENT_KEY_BACK, "强调键底色"),
    ColorRowSpec(SkinColorRoles.ACCENT_KEY_PRESSED, "强调键按压"),
    ColorRowSpec(SkinColorRoles.ACCENT_KEY_BORDER, "强调键描边"),
    ColorRowSpec(SkinColorRoles.KEY_TEXT, "按键文字"),
    ColorRowSpec(SkinColorRoles.SPECIAL_KEY_TEXT, "功能键文字"),
    ColorRowSpec(SkinColorRoles.ACCENT_KEY_TEXT, "强调键文字"),
    ColorRowSpec(SkinColorRoles.ALT_TEXT, "副文字"),
)

private val CANDIDATE_COLOR_ROWS = listOf(
    ColorRowSpec(SkinColorRoles.CANDIDATE_BACK, "候选栏背景"),
    ColorRowSpec(SkinColorRoles.CANDIDATE_TEXT, "候选文字"),
    ColorRowSpec(SkinColorRoles.CANDIDATE_INDEX, "候选序号"),
    ColorRowSpec(SkinColorRoles.CANDIDATE_DIVIDER, "候选分隔线"),
    ColorRowSpec(SkinColorRoles.CANDIDATE_COMMENT, "候选注释"),
    ColorRowSpec(SkinColorRoles.HILITED_CANDIDATE_BACK, "首选候选背景"),
    ColorRowSpec(SkinColorRoles.HILITED_CANDIDATE_TEXT, "首选候选文字"),
)

private val PANEL_COLOR_ROWS = listOf(
    ColorRowSpec(SkinColorRoles.PANEL_BACK, "面板背景"),
    ColorRowSpec(SkinColorRoles.TOOLBAR_TEXT, "工具栏文字"),
    ColorRowSpec(SkinColorRoles.TOOLBAR_ACTIVE, "工具栏激活"),
    ColorRowSpec(SkinColorRoles.TOOLBAR_ICON, "工具栏图标"),
    ColorRowSpec(SkinColorRoles.TOOLBAR_PRESSED, "工具栏按压"),
)

private val OTHER_COLOR_ROWS = listOf(
    ColorRowSpec(SkinColorRoles.BACK, "键盘背景"),
    ColorRowSpec(SkinColorRoles.BORDER, "描边"),
    ColorRowSpec(SkinColorRoles.SHADOW, "阴影颜色"),
    ColorRowSpec(SkinColorRoles.TEXT, "文字"),
    ColorRowSpec(SkinColorRoles.PINNER_BACK, "拼音条背景"),
    ColorRowSpec(SkinColorRoles.PINNER_TEXT, "拼音条文字"),
    ColorRowSpec(SkinColorRoles.PINNER_SECONDARY_TEXT, "拼音条副文字"),
    ColorRowSpec(SkinColorRoles.TOAST_BACK, "提示背景"),
    ColorRowSpec(SkinColorRoles.TOAST_TEXT, "提示文字"),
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
        ColorRow(
            title = spec.label,
            subtitle = if (resolved == null) "未设置（走回退链）" else null,
            argb = resolved,
            onReset = if (changed) {
                { onReset(spec.roleKey) }
            } else {
                null
            },
            onPick = { onPick(ColorTarget.RoleColor(spec.roleKey, spec.label)) },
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
    SectionTitle(text = "按键")
    ColorRowsGroup(KEY_COLOR_ROWS, state, baseScheme, onPick, onReset)
    SectionTitle(text = "候选栏")
    ColorRowsGroup(CANDIDATE_COLOR_ROWS, state, baseScheme, onPick, onReset)
    SectionTitle(text = "面板与工具栏")
    ColorRowsGroup(PANEL_COLOR_ROWS, state, baseScheme, onPick, onReset)
    SectionTitle(text = "其他")
    ColorRowsGroup(OTHER_COLOR_ROWS, state, baseScheme, onPick, onReset)
}

@Composable
private fun KeyboardTab(
    state: ThemeEditorState,
    onDragStart: () -> Unit,
    onPick: (ColorTarget) -> Unit,
    onChanged: () -> Unit,
) {
    val style = state.draft.style
    SectionTitle(text = "键盘")
    SliderRow(
        title = "圆角",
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
        title = "描边宽",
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
        title = "横向间距",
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
        title = "纵向间距",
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
    SectionTitle(text = "背景")
    val ctx = state.draftContext()
    ColorRow(
        title = "键盘背景",
        subtitle = null,
        argb = ctx.color(SkinColorRoles.BACK),
        onReset = null,
        onPick = { onPick(ColorTarget.RoleColor(SkinColorRoles.BACK, "键盘背景")) },
    )
}

@Composable
private fun FontSizeTab(
    state: ThemeEditorState,
    onDragStart: () -> Unit,
    onChanged: () -> Unit,
) {
    val size = state.draft.style.typography.keySize?.toFloat() ?: 22f
    SectionTitle(text = "字号")
    MultiChipsRow(
        title = "档位",
        options = listOf("小", "标准", "大"),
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
    SliderRow(
        title = "按键字号",
        value = size,
        range = 12f..32f,
        step = 1f,
        format = { "${it.toInt()}sp（缩放 ${String.format("%.0f%%", it / 22f * 100)}）" },
        onDragStart = onDragStart,
        onValueChange = { v ->
            state.updateStyleDirect { it.copy(typography = it.typography.copy(keySize = v.toDouble())) }
            onChanged()
        },
        onDragEnd = {},
    )
}

@Composable
private fun CandidateTab(
    state: ThemeEditorState,
    baseScheme: KeyboardColors.ColorScheme,
    onPick: (ColorTarget) -> Unit,
    onReset: (String) -> Unit,
) {
    SectionTitle(text = "候选栏")
    ColorRowsGroup(CANDIDATE_COLOR_ROWS, state, baseScheme, onPick, onReset)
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
    SectionTitle(text = "阴影")
    val ctx = state.draftContext()
    val baseShadow = if (state.draft.schemeId == ThemeDraft.DARK) {
        state.draft.baseStyle.darkColors[SkinColorRoles.SHADOW]
    } else {
        state.draft.baseStyle.colors[SkinColorRoles.SHADOW]
    }
    val currentShadow = state.draft.currentColors()[SkinColorRoles.SHADOW]
    ColorRow(
        title = "阴影颜色",
        subtitle = if ((style.keycap.shadowDp?.toFloat() ?: 0f) <= 0f) "阴影大小为 0，当前不显示" else null,
        argb = ctx.color(SkinColorRoles.SHADOW),
        onReset = if (currentShadow != baseShadow) {
            { onReset(SkinColorRoles.SHADOW) }
        } else {
            null
        },
        onPick = { onPick(ColorTarget.RoleColor(SkinColorRoles.SHADOW, "阴影颜色")) },
    )
    SliderRow(
        title = "阴影大小",
        value = style.keycap.shadowDp?.toFloat() ?: 0f,
        range = 0f..8f,
        step = 1f,
        format = { if (it <= 0f) "关闭" else "${it.toInt()}dp" },
        onDragStart = onDragStart,
        onValueChange = { v ->
            state.updateStyleDirect { it.copy(keycap = it.keycap.copy(shadowDp = v.toDouble())) }
            onChanged()
        },
        onDragEnd = {},
    )
    SliderRow(
        title = "阴影下移",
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

@Composable
private fun KeyTab(
    state: ThemeEditorState,
    baseScheme: KeyboardColors.ColorScheme,
    onPick: (ColorTarget) -> Unit,
    onChanged: () -> Unit,
) {
    val path = state.selectedKey
    if (path == null) {
        Text(
            text = "点一下预览里的键，这里显示它的全部配置项。",
            fontSize = SettingsMetrics.Type.navRowSubtitleSize,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(SettingsMetrics.Spacing.pageMargin),
        )
        return
    }
    val scheme = state.previewScheme(baseScheme)
    val defs = state.previewKeyDefs(scheme)
    val def = defs.getOrNull(path.row)?.getOrNull(path.column)
    SectionTitle(text = "按键 · ${def?.let { KeyFacePainter.labelOf(it) }.orEmpty()}（${path.row + 1}行${path.column + 1}列）")
    if (def == null) {
        Text(
            text = "该键不在当前键盘里。",
            fontSize = SettingsMetrics.Type.navRowSubtitleSize,
            modifier = Modifier.padding(SettingsMetrics.Spacing.pageMargin),
        )
        return
    }
    val face = KeyFacePainter.resolveFace(scheme, def)
    val fields = listOf(
        Triple(KeyStyleRole.FACE.jsonName, "键面颜色", face.fillColor),
        Triple(KeyStyleRole.PRESSED.jsonName, "按压颜色", face.pressedColor),
        Triple(KeyStyleRole.TEXT.jsonName, "文字颜色", face.textColor),
        Triple(KeyStyleRole.BORDER.jsonName, "描边颜色", face.strokeColor),
    )
    for ((field, label, inherited) in fields) {
        val raw = state.draft.keyField(path, field)
        val argb = raw?.let { SkinColorRoles.parseHex(it) }
            ?: raw?.let { state.draftContext().color(it) }
            ?: inherited
        ColorRow(
            title = label,
            subtitle = if (raw == null) "继承整套配色" else if (raw.let { SkinColorRoles.parseHex(it) } == null) "引用：$raw" else null,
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
    TextButton(
        onClick = {
            state.clearKey(path)
            onChanged()
        },
        modifier = Modifier.padding(start = SettingsMetrics.Spacing.touchSpacing),
    ) { Text(text = "清除本键全部改动") }
}
