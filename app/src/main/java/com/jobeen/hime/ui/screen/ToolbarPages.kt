// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import android.content.Context
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt
import com.jobeen.hime.ui.theme.prism.PrismChevron
import com.jobeen.hime.ui.theme.prism.PrismHairline
import com.jobeen.hime.ui.theme.prism.PrismMetrics
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.EmojiEmotions
import androidx.compose.material.icons.outlined.List
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.OpenWith
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Redo
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.Undo
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import com.jobeen.hime.ui.theme.prism.PrismCard
import com.jobeen.hime.ui.theme.prism.PrismGlassMenu
import com.jobeen.hime.ui.theme.prism.PrismGlassMenuItem
import com.jobeen.hime.ui.theme.prism.PrismMoreButton
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jobeen.hime.R
import com.jobeen.hime.input.panel.toolbar.CustomButtonSlot
import com.jobeen.hime.input.panel.toolbar.CustomDisplayKind
import com.jobeen.hime.input.panel.toolbar.ToolbarActionBinding
import com.jobeen.hime.input.panel.toolbar.ToolbarBackground
import com.jobeen.hime.input.panel.toolbar.ToolbarButtonEntry
import com.jobeen.hime.input.panel.toolbar.ToolbarConfig
import com.jobeen.hime.input.panel.toolbar.ToolbarCustomButton
import com.jobeen.hime.input.panel.toolbar.ToolbarCustomConfig
import com.jobeen.hime.input.panel.toolbar.ToolbarSkinState
import com.jobeen.hime.input.panel.toolbar.ToolbarUserData
import com.jobeen.hime.input.panel.toolbar.ToolbarUserStore
import com.jobeen.hime.skin.icon.MaterialSymbols
import androidx.activity.ComponentActivity
import com.jobeen.hime.skin.model.WhitelistAction
import com.jobeen.hime.base.log.DiagLog
import com.jobeen.hime.ui.screen.ScreenComponent.GroupCard
import com.jobeen.hime.ui.screen.ScreenComponent.NavRow
import com.jobeen.hime.ui.screen.ScreenComponent.SettingsGroup
import com.jobeen.hime.ui.screen.ScreenComponent.SliderRow
import com.jobeen.hime.ui.screen.ScreenComponent.SwitchRow
import com.jobeen.hime.ui.theme.prism.prismColors
import com.jobeen.hime.ui.theme.prism.prismType
import com.jobeen.hime.ui.theme.prism.PrismTextButton
import com.jobeen.hime.ui.theme.prism.prismType
import java.io.File
import java.util.UUID
import com.jobeen.hime.ui.theme.prism.PrismIconButton
import com.jobeen.hime.ui.theme.prism.ArrowDirection
import com.jobeen.hime.ui.theme.prism.PrismArrowButton
import com.jobeen.hime.ui.theme.prism.PrismSmallButton
import com.jobeen.hime.ui.theme.prism.PrismSwitch
import com.jobeen.hime.ui.theme.prism.PrismTextField
import com.jobeen.hime.ui.theme.prism.PrismWideButton




// 自 ToolbarScreen.kt 拆出（god 文件拆分，行为不变）。

/**
 * 自定义工具栏管理页（外部皮肤「键盘工具栏」页签）：上方当前工具栏按钮磁贴
 * （横向可滑），下方一块编辑面板——左上图标＝选图标／编辑自定义按钮，
 * 右上向下箭头＝把选中项在工具栏里后移一位（末位时禁用，对应外部皮肤
 * 「向下移动」），两枚按钮右上各带红底白「−」圆点（外部皮肤同款装饰），
 * 面板内无文字，重置／保存两枚药丸位于面板上半部。
 */
@Composable
internal fun ToolbarToolbarsPage(
    list: List<ToolbarButtonEntry>,
    defOf: (String) -> ToolbarCustomButton?,
    onIconPick: (String) -> Unit,
    onEditCustom: (String) -> Unit,
    onReset: (ToolbarButtonEntry) -> Unit,
    onMoveDown: (ToolbarButtonEntry) -> Unit,
    onSave: () -> Unit,
) {
    var selectedRef by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(list) {
        if (selectedRef == null || list.none { it.ref == selectedRef }) {
            selectedRef = list.firstOrNull()?.ref
        }
    }
    if (list.isEmpty()) {
        HcCard {
            Text(
                text = stringResource(R.string.toolbar_empty_note),
                style = prismType.callout,
                color = prismColors.secondaryLabel,
                modifier = Modifier.padding(vertical = 8.dp),
            )
        }
        Spacer(Modifier.height(20.dp))
        return
    }
    val selected = list.firstOrNull { it.ref == selectedRef } ?: list.first()
    val selectedIndex = list.indexOfFirst { it.ref == selected.ref }
    val canMoveDown = selectedIndex in 0 until list.lastIndex
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        list.forEach { entry ->
            val customDef = if (ToolbarUserStore.isCustomRef(entry.ref)) {
                defOf(entry.ref)
            } else null
            val label = if (customDef != null) {
                when {
                    customDef.kind == CustomDisplayKind.IMAGE ->
                        stringResource(R.string.toolbar_image_button)
                    else -> customDef.display.ifBlank { entry.ref }
                }
            } else if (ToolbarUserStore.isCustomRef(entry.ref)) {
                entry.ref
            } else {
                ToolbarConfig.item(entry.ref)?.label ?: entry.ref
            }
            ToolbarTile(
                label = label,
                icon = toolbarTileIcon(entry.ref, customDef != null),
                selected = entry.ref == selected.ref,
                enabled = entry.enabled,
                onClick = { selectedRef = entry.ref },
            )
        }
    }
    Spacer(Modifier.height(16.dp))
    val selectedDef = if (ToolbarUserStore.isCustomRef(selected.ref)) {
        defOf(selected.ref)
    } else null
    PrismCard(cornerRadius = 24.dp) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .height(340.dp)
                .padding(horizontal = 20.dp, vertical = 16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BadgedPanelButton(
                    tint = MaterialTheme.colorScheme.primary,
                    enabled = true,
                    onClick = {
                        if (selectedDef != null) onEditCustom(selected.ref)
                        else onIconPick(selected.ref)
                    },
                ) {
                    Icon(
                        imageVector = toolbarTileIcon(selected.ref, selectedDef != null),
                        contentDescription = stringResource(R.string.toolbar_icon_title),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp),
                    )
                }
                Spacer(Modifier.weight(1f))
                BadgedPanelButton(
                    tint = if (canMoveDown) prismColors.label else prismColors.tertiaryLabel,
                    enabled = canMoveDown,
                    onClick = { onMoveDown(selected) },
                ) {
                    PanelDownChevron(
                        tint = if (canMoveDown) prismColors.label else prismColors.tertiaryLabel,
                        contentDescription = stringResource(R.string.toolbar_move_down),
                    )
                }
            }
            Spacer(Modifier.height(48.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Spacer(Modifier.weight(1f))
                PanelPill(
                    text = stringResource(R.string.toolbar_reset),
                    container = Color(0xFFE5484D),
                    content = Color.White,
                    onClick = { onReset(selected) },
                )
                Spacer(Modifier.weight(1f))
                PanelPill(
                    text = stringResource(R.string.toolbar_save),
                    container = MaterialTheme.colorScheme.primary,
                    content = MaterialTheme.colorScheme.onPrimary,
                    onClick = onSave,
                )
                Spacer(Modifier.weight(1f))
            }
            Spacer(Modifier.weight(1f))
        }
    }
    Spacer(Modifier.height(20.dp))
}

/** 编辑面板圆钮（外部皮肤同款：右上角带红底白「−」小圆点装饰）。 */
@Composable
internal fun BadgedPanelButton(
    tint: Color,
    enabled: Boolean,
    onClick: () -> Unit,
    iconContent: @Composable () -> Unit,
) {
    Box(modifier = Modifier.size(44.dp)) {
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .size(44.dp)
                .clip(CircleShape)
                .clickable(enabled = enabled, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            iconContent()
        }
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset(x = 2.dp, y = (-2).dp)
                .size(16.dp)
                .clip(CircleShape)
                .background(Color(0xFFE5484D)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Filled.Remove,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(10.dp),
            )
        }
    }
}

/** 编辑面板向下箭头（外部皮肤「向下移动」）：自绘圆端折线，不用尖角图标字形。 */
@Composable
internal fun PanelDownChevron(
    tint: Color,
    contentDescription: String,
    modifier: Modifier = Modifier,
) {
    Canvas(
        modifier = modifier
            .size(22.dp)
            .semantics { this.contentDescription = contentDescription },
    ) {
        val w = size.width
        val h = size.height
        val stroke = 2.dp.toPx()
        drawLine(
            color = tint,
            start = Offset(w * 0.2f, h * 0.36f),
            end = Offset(w * 0.5f, h * 0.66f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.5f, h * 0.66f),
            end = Offset(w * 0.8f, h * 0.36f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
    }
}

/** 编辑面板药丸（外部皮肤「重置」红底白字／「保存」强调色底）。 */
@Composable
internal fun PanelPill(
    text: String,
    container: Color,
    content: Color,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .height(34.dp)
            .clip(RoundedCornerShape(50))
            .background(container)
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = prismType.subheadline,
            fontWeight = FontWeight.SemiBold,
            color = content,
            maxLines = 1,
        )
    }
}

/** 键盘工具栏磁贴（外部皮肤同款近方贴，约 92dp 见方）：图标在上、名称在下。 */
@Composable
internal fun ToolbarTile(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val accent = MaterialTheme.colorScheme.primary
    val shape = RoundedCornerShape(24.dp)
    val base = if (selected) accent.copy(alpha = 0.22f) else prismColors.fill
    Column(
        modifier = Modifier
            .size(width = 92.dp, height = 92.dp)
            .clip(shape)
            .background(base)
            .then(
                if (selected) {
                    Modifier.border(1.dp, accent.copy(alpha = 0.7f), shape)
                } else {
                    Modifier
                },
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = when {
                !enabled -> prismColors.tertiaryLabel
                selected -> accent
                else -> prismColors.label
            },
            modifier = Modifier.size(24.dp),
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = label,
            style = prismType.footnote,
            color = if (enabled) prismColors.label else prismColors.tertiaryLabel,
            maxLines = 2,
            textAlign = TextAlign.Center,
            lineHeight = 15.sp,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 工具栏按钮 id → 磁贴图标（Hime 无外部皮肤符号资产，取近似 Material 图标）。 */
internal fun toolbarTileIcon(ref: String, isCustom: Boolean): ImageVector {
    if (isCustom) return Icons.Outlined.Widgets
    return when (ref) {
        "emoji" -> Icons.Outlined.EmojiEmotions
        "symbol" -> Icons.Outlined.Category
        "select_all" -> Icons.Outlined.SelectAll
        "copy" -> Icons.Outlined.ContentCopy
        "paste" -> Icons.Outlined.ContentPaste
        "clipboard" -> Icons.Outlined.List
        "phrases" -> Icons.Outlined.ChatBubbleOutline
        "voice" -> Icons.Outlined.Mic
        "cursor" -> Icons.Outlined.OpenWith
        "undo" -> Icons.Outlined.Undo
        "redo" -> Icons.Outlined.Redo
        "palette" -> Icons.Outlined.Palette
        "random_theme" -> Icons.Outlined.Shuffle
        "traditional_chinese" -> Icons.Outlined.Translate
        "command_panel" -> Icons.Outlined.Terminal
        "assistant_panel" -> Icons.Outlined.AutoAwesome
        "voice_plugin" -> Icons.Outlined.RecordVoiceOver
        "kb_screenshot" -> Icons.Outlined.CameraAlt
        else -> Icons.Outlined.Widgets
    }
}

/** 选择自定义工具栏对话框：切换唯一入口——列出自定义栏（点行
 * 使用并关闭），使用中行只标“使用中”不点；有使用中栏时给回默认
 * 动作；空表时只显示暂无文案＋取消。 */
@Composable
internal fun ToolbarSelectDialog(
    data: ToolbarUserData,
    activeId: String?,
    skinId: String,
    onUse: (String) -> Unit,
    onUseDefault: () -> Unit,
    onDismiss: () -> Unit,
) {
    SettingsDialog(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.toolbar_select_toolbar),
        body = {
            Column {
                if (data.customToolbars.isEmpty()) {
                    Text(
                        text = stringResource(R.string.toolbar_no_toolbars),
                        style = MaterialTheme.typography.bodyMedium,
                        color = prismColors.secondaryLabel,
                        modifier = Modifier.padding(vertical = 12.dp),
                    )
                }
                data.customToolbars.values.forEach { config ->
                    val isActive = config.id == activeId
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (isActive) Modifier
                                else Modifier.clickable { onUse(config.id) },
                            )
                            .padding(vertical = 12.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = config.name,
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = stringResource(
                                    R.string.toolbar_config_summary,
                                    ToolbarUserStore.listRowCount(
                                        skinId,
                                        data,
                                        null,
                                        config,
                                        isActive,
                                    ),
                                    toolbarBackgroundSummary(config.background),
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                color = prismColors.secondaryLabel,
                            )
                        }
                        if (isActive) {
                            Text(
                                text = stringResource(R.string.toolbar_in_use),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(start = 8.dp),
                            )
                        }
                    }
                }
            }
        },
        actions = buildList {
            if (activeId != null) {
                add(
                    SettingsDialogAction(
                        text = stringResource(R.string.toolbar_use_default),
                        onClick = onUseDefault,
                    ),
                )
            }
            add(
                SettingsDialogAction(
                    text = stringResource(R.string.cancel),
                    onClick = onDismiss,
                ),
            )
        },
    )
}

/** 添加按钮对话框：新建行在首，其后池行（副标题带 Hime 原生 id），最后未进列表的自定义行。 */
@Composable
internal fun ToolbarAddDialog(
    list: List<ToolbarButtonEntry>,
    customButtons: Map<String, ToolbarCustomButton>,
    onAddPool: (String) -> Unit,
    onAddCustom: (String) -> Unit,
    onNewCustom: () -> Unit,
    onDismiss: () -> Unit,
) {
    SettingsDialog(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.toolbar_add_button),
        body = {
            Column {
                ToolbarUserStore.toolbarAddRows(list, customButtons).forEach { row ->
                    when (row) {
                        is ToolbarUserStore.ToolbarAddRow.NewCustom -> Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onNewCustom() }
                                .padding(vertical = 12.dp),
                        ) {
                            // 新建行：单行（与池行名·id 同行一致；说明行已并入标题省略号）。
                            Text(
                                text = stringResource(R.string.toolbar_new_custom_button) + "...",
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        is ToolbarUserStore.ToolbarAddRow.Pool -> Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(
                                    if (row.added) Modifier.alpha(0.5f)
                                    else Modifier.clickable { onAddPool(row.id) },
                                )
                                .padding(vertical = 12.dp),
                        ) {
                            // 添加行：名·id 同行（池 id 即 Hime 原生 id）。
                            Text(
                                text = "${row.label} · ${row.id}",
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (row.added) {
                                Text(
                                    text = stringResource(R.string.toolbar_added),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = prismColors.secondaryLabel,
                                )
                            }
                        }
                        is ToolbarUserStore.ToolbarAddRow.Custom -> Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onAddCustom(row.id) }
                                .padding(vertical = 12.dp),
                        ) {
                            // 添加行：名·id 同行（自定义钮 id 即内部标识）。
                            Text(
                                text = if (row.isImage) {
                                    "${stringResource(R.string.toolbar_image_button)} · ${row.id}"
                                } else {
                                    "${row.display} · ${row.id}"
                                },
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        },
        actions = listOf(
            SettingsDialogAction(
                text = stringResource(R.string.cancel),
                onClick = onDismiss,
            ),
        ),
    )
}

/** 自定义按钮单个手势槽行：动作行＋必填值输入框（与页式表单同口径）。 */
@Composable
internal fun ToolbarCustomSlotRow(
    slot: CustomButtonSlot,
    binding: ToolbarActionBinding?,
    onPick: () -> Unit,
    onValueChange: (String) -> Unit,
) {
    NavRow(
        title = customSlotLabel(slot),
        subtitle = when {
            binding == null -> stringResource(R.string.toolbar_unspecified)
            binding.action.valueRule == WhitelistAction.ValueRule.REQUIRED &&
                binding.value.isNullOrBlank() -> stringResource(R.string.toolbar_value_missing)
            else -> whitelistActionLabel(binding.action)
        },
        onClick = onPick,
    )
    if (binding != null &&
        binding.action.valueRule == WhitelistAction.ValueRule.REQUIRED
    ) {
        PrismTextField(
            shape = MaterialTheme.shapes.medium,
            value = binding.value ?: "",
            onValueChange = onValueChange,
            label = { Text(text = requiredValueHint(binding.action)) },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
        )
    }
}

/** 新建／编辑自定义按钮对话框：基本＋点击＋外观＋更多手势与尺寸（默认收起）。 */
@Composable
internal fun ToolbarCustomFormDialog(
    existing: ToolbarCustomButton?,
    imageDir: File,
    onSave: (ToolbarCustomButton, Boolean) -> Unit,
    onDelete: (ToolbarCustomButton) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // G3-P2-1：新建／编辑自定义按钮对话框的字段态改 rememberSaveable——
    // 旋转后对话框不关、已填字段不丢；bindings（Map，非 Bundle 类型）
    // 经 toolbarBindingsSaver 展平成字符串表保存。
    var kind by rememberSaveable { mutableStateOf(existing?.kind ?: CustomDisplayKind.TEXT) }
    var display by rememberSaveable { mutableStateOf(existing?.display ?: "") }
    var imageFile by rememberSaveable { mutableStateOf(existing?.imageFile) }
    var iconSize by rememberSaveable {
        mutableStateOf((existing?.iconSizeDp ?: ToolbarUserStore.DEFAULT_ICON_DP).toFloat())
    }
    var width by rememberSaveable {
        mutableStateOf((existing?.widthDp ?: ToolbarUserStore.DEFAULT_WIDTH_DP).toFloat())
    }
    var backgroundArgb by rememberSaveable { mutableStateOf(existing?.backgroundArgb) }
    var fontSizeSp by rememberSaveable { mutableStateOf(existing?.fontSizeSp) }
    var borderArgb by rememberSaveable { mutableStateOf(existing?.borderArgb) }
    var borderWidthDp by rememberSaveable { mutableStateOf(existing?.borderWidthDp ?: 0f) }
    var pressedArgb by rememberSaveable { mutableStateOf(existing?.pressedArgb) }
    var bindings by rememberSaveable(stateSaver = toolbarBindingsSaver) {
        mutableStateOf(existing?.bindings ?: emptyMap())
    }
    var errorText by rememberSaveable { mutableStateOf<String?>(null) }
    var imageError by remember { mutableStateOf(false) }
    var actionSlot by remember { mutableStateOf<CustomButtonSlot?>(null) }
    var colorDialog by remember { mutableStateOf(false) }
    var borderColorDialog by remember { mutableStateOf(false) }
    var pressedColorDialog by remember { mutableStateOf(false) }
    var appearanceDialog by remember { mutableStateOf(false) }
    var moreExpanded by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    val imagePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        imageError = false
        scope.launch {
            val imported = withContext(Dispatchers.IO) {
                importToolbarImage(context, imageDir, uri)
            }
            if (imported != null) {
                // Keep the old image while this form is still a draft. It may
                // still be referenced by the saved definition if the user
                // cancels or the host is recreated before saving.
                imageFile = imported
                kind = CustomDisplayKind.IMAGE
            } else {
                imageError = true
            }
        }
    }

    SettingsDialog(
        onDismissRequest = onDismiss,
        title = if (existing == null) {
            stringResource(R.string.toolbar_new_custom_button)
        } else {
            stringResource(
                R.string.toolbar_edit_named,
                if (existing.kind == CustomDisplayKind.IMAGE) {
                    stringResource(R.string.toolbar_image_button)
                } else {
                    existing.display
                },
            )
        },
        body = {
            Column {
                ToolbarFormHeading(stringResource(R.string.toolbar_form_display))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                ) {
                    CustomDisplayKind.entries.forEach { entry ->
                        PrismSmallButton(
                            text = customKindLabel(entry),
                            onClick = { kind = entry },
                            selected = kind == entry,
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                }
                if (kind != CustomDisplayKind.IMAGE) {
                    PrismTextField(
                        shape = MaterialTheme.shapes.medium,
                        value = display,
                        onValueChange = { display = it },
                        label = {
                            Text(
                                text = if (kind == CustomDisplayKind.EMOJI) {
                                    stringResource(R.string.toolbar_display_emoji)
                                } else {
                                    stringResource(R.string.toolbar_display_text)
                                },
                            )
                        },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                    )
                } else {
                    PrismWideButton(
                        text = if (imageFile != null) {
                            stringResource(R.string.toolbar_image_picked, imageFile!!)
                        } else {
                            stringResource(R.string.toolbar_pick_image)
                        },
                        onClick = { imagePicker.launch(arrayOf("image/*")) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                    )
                    if (imageError) {
                        Text(
                            text = stringResource(R.string.toolbar_image_error),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(start = 4.dp),
                        )
                    }
                }
                SliderRow(
                    title = stringResource(R.string.toolbar_icon_size),
                    value = iconSize,
                    defaultValue = 24f,
                    valueLabel = stringResource(R.string.toolbar_dp_value, iconSize.toInt()),
                    range = ToolbarUserStore.MIN_ICON_DP.toFloat()..ToolbarUserStore.MAX_ICON_DP.toFloat(),
                    onValueChange = { iconSize = it },
                )
                ScreenComponent.GroupDivider()
                ToolbarFormHeading(stringResource(R.string.toolbar_form_actions))
                ToolbarCustomSlotRow(
                    slot = CustomButtonSlot.TAP,
                    binding = bindings[CustomButtonSlot.TAP],
                    onPick = { actionSlot = CustomButtonSlot.TAP },
                    onValueChange = { value ->
                        bindings[CustomButtonSlot.TAP]?.let { current ->
                            bindings = bindings + (CustomButtonSlot.TAP to current.copy(value = value))
                        }
                    },
                )
                NavRow(
                    title = stringResource(R.string.toolbar_button_appearance),
                    subtitle = presetColorName(backgroundArgb),
                    onClick = { appearanceDialog = true },
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { moreExpanded = !moreExpanded }
                        .padding(vertical = 12.dp),
                ) {
                    Text(
                        text = stringResource(R.string.toolbar_more_gestures_size),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = if (moreExpanded) "▼" else "▶",
                        style = MaterialTheme.typography.bodyMedium,
                        color = prismColors.secondaryLabel,
                    )
                }
                if (moreExpanded) {
                    ToolbarFormHeading(stringResource(R.string.toolbar_more_gestures_size))
                    SliderRow(
                        title = stringResource(R.string.toolbar_button_width),
                        value = width,
                        defaultValue = 48f,
                        valueLabel = stringResource(R.string.toolbar_dp_value, width.toInt()),
                        range = ToolbarUserStore.MIN_WIDTH_DP.toFloat()..ToolbarUserStore.MAX_WIDTH_DP.toFloat(),
                        onValueChange = { width = it },
                    )
                    listOf(
                        CustomButtonSlot.LONG_PRESS,
                        CustomButtonSlot.DOUBLE_TAP,
                        CustomButtonSlot.SWIPE_UP,
                        CustomButtonSlot.SWIPE_DOWN,
                        CustomButtonSlot.SWIPE_LEFT,
                        CustomButtonSlot.SWIPE_RIGHT,
                    ).forEach { slot ->
                        ToolbarCustomSlotRow(
                            slot = slot,
                            binding = bindings[slot],
                            onPick = { actionSlot = slot },
                            onValueChange = { value ->
                                bindings[slot]?.let { current ->
                                    bindings = bindings + (slot to current.copy(value = value))
                                }
                            },
                        )
                    }
                }
                if (errorText != null) {
                    Text(
                        text = errorText!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(start = 4.dp, top = 4.dp),
                    )
                }
                if (existing != null) {
                    Spacer(Modifier.height(8.dp))
                    PrismWideButton(
                        text = stringResource(R.string.toolbar_delete),
                        onClick = { confirmDelete = true },
                        primary = false,
                        contentColor = MaterialTheme.colorScheme.error,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        actions = listOf(
            SettingsDialogAction(
                text = stringResource(R.string.cancel),
                onClick = onDismiss,
            ),
            SettingsDialogAction(
                text = stringResource(R.string.toolbar_save),
                onClick = {
                    val id = existing?.id ?: ToolbarUserStore.newCustomButtonId()
                    val (def, problems) = ToolbarUserStore.buildCustomButton(
                        id = id,
                        kind = kind,
                        display = display,
                        imageFile = imageFile,
                        iconSizeDp = iconSize.toInt(),
                        widthDp = width.toInt(),
                        backgroundArgb = backgroundArgb,
                        fontSizeSp = fontSizeSp,
                        borderArgb = borderArgb,
                        borderWidthDp = borderWidthDp,
                        pressedArgb = pressedArgb,
                        bindings = bindings,
                    )
                    if (def != null) {
                        errorText = null
                        onSave(def, existing == null)
                    } else {
                        errorText = problems.joinToString("；")
                    }
                },
            ),
        ),
    )
    // 按钮外观子对话框：控件直写表单态（与颜色对话框同口径），完成即关闭，
    // 真正保存仍由主表单的保存按钮完成。
    if (appearanceDialog) {
        SettingsDialog(
            onDismissRequest = { appearanceDialog = false },
            title = stringResource(R.string.toolbar_button_appearance),
            body = {
                Column {
                    SwitchRow(
                        title = stringResource(R.string.toolbar_font_follow_icon),
                        checked = fontSizeSp == null,
                        onCheckedChange = { follow ->
                            fontSizeSp = if (follow) null else ToolbarUserStore.DEFAULT_FONT_SP
                        },
                    )
                    val fontSp = fontSizeSp
                    if (fontSp != null) {
                        SliderRow(
                            title = stringResource(R.string.toolbar_font_size),
                            value = fontSp,
                            defaultValue = 14f,
                            valueLabel = stringResource(R.string.toolbar_sp_value, fontSp.toInt()),
                            range = ToolbarUserStore.MIN_FONT_SP..ToolbarUserStore.MAX_FONT_SP,
                            onValueChange = { fontSizeSp = it },
                        )
                    }
                    NavRow(
                        title = stringResource(R.string.toolbar_button_background),
                        subtitle = presetColorName(backgroundArgb),
                        onClick = { colorDialog = true },
                    )
                    SliderRow(
                        title = stringResource(R.string.toolbar_border_width),
                        value = borderWidthDp,
                        defaultValue = 0f,
                        valueLabel = stringResource(R.string.toolbar_dp_value, borderWidthDp.toInt()),
                        range = ToolbarUserStore.MIN_BORDER_DP..ToolbarUserStore.MAX_BORDER_DP,
                        onValueChange = { v ->
                            borderWidthDp = v
                            if (v > 0f && borderArgb == null) {
                                borderArgb = ToolbarUserStore.DEFAULT_BORDER_ARGB
                            }
                        },
                    )
                    NavRow(
                        title = stringResource(R.string.toolbar_button_border_color),
                        subtitle = borderArgb?.let { presetColorName(it) }
                            ?: stringResource(R.string.toolbar_border_none),
                        onClick = { borderColorDialog = true },
                    )
                    NavRow(
                        title = stringResource(R.string.toolbar_pressed_color),
                        subtitle = pressedArgb?.let { presetColorName(it) }
                            ?: stringResource(R.string.toolbar_pressed_default),
                        onClick = { pressedColorDialog = true },
                    )
                }
            },
            actions = listOf(
                SettingsDialogAction(
                    text = stringResource(R.string.toolbar_done),
                    onClick = { appearanceDialog = false },
                ),
            ),
        )
    }
    if (colorDialog) {
        ToolbarColorDialog(
            selected = backgroundArgb,
            onSelect = { backgroundArgb = it },
            onDismiss = { colorDialog = false },
        )
    }
    if (borderColorDialog) {
        ToolbarColorDialog(
            selected = borderArgb,
            includeFollow = false,
            onSelect = { borderArgb = it },
            onDismiss = { borderColorDialog = false },
        )
    }
    if (pressedColorDialog) {
        ToolbarColorDialog(
            selected = pressedArgb,
            onSelect = { pressedArgb = it },
            onDismiss = { pressedColorDialog = false },
        )
    }
    val slot = actionSlot
    if (slot != null) {
        val current = bindings[slot]
        SettingsDialog(
            onDismissRequest = { actionSlot = null },
            title = stringResource(R.string.toolbar_pick_action, customSlotLabel(slot)),
            body = {
                Column {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                bindings = bindings - slot
                                actionSlot = null
                            }
                            .padding(vertical = 10.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.toolbar_unspecified),
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f),
                        )
                        if (current == null) {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = null,
                            )
                        }
                    }
                    WhitelistAction.entries.forEach { action ->
                        val voiceBlocked = action == WhitelistAction.VOICE_INPUT &&
                            slot != CustomButtonSlot.LONG_PRESS
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(
                                    if (voiceBlocked) Modifier.alpha(0.5f)
                                    else Modifier.clickable {
                                        bindings = bindings +
                                            (slot to ToolbarActionBinding(action, null))
                                        actionSlot = null
                                    },
                                )
                                .padding(vertical = 10.dp),
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = whitelistActionLabel(action),
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                                if (voiceBlocked) {
                                    Text(
                                        text = stringResource(R.string.toolbar_voice_long_only),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = prismColors.secondaryLabel,
                                    )
                                }
                            }
                            if (current?.action == action) {
                                Icon(
                                    imageVector = Icons.Filled.Check,
                                    contentDescription = null,
                                )
                            }
                        }
                    }
                }
            },
            actions = listOf(
                SettingsDialogAction(
                    text = stringResource(R.string.cancel),
                    onClick = { actionSlot = null },
                ),
            ),
        )
    }
    if (confirmDelete && existing != null) {
        SettingsDialog(
            onDismissRequest = { confirmDelete = false },
            title = stringResource(R.string.toolbar_delete_custom_title),
            description = stringResource(R.string.toolbar_delete_custom_note),
            actions = listOf(
                SettingsDialogAction(
                    text = stringResource(R.string.cancel),
                    onClick = { confirmDelete = false },
                ),
                SettingsDialogAction(
                    text = stringResource(R.string.toolbar_delete),
                    color = MaterialTheme.colorScheme.error,
                    onClick = {
                        confirmDelete = false
                        onDelete(existing)
                    },
                ),
            ),
        )
    }
}

@Composable
internal fun ToolbarFormHeading(title: String) {
    Text(
        text = title,
        style = prismType.footnote,
        fontWeight = FontWeight.SemiBold,
        color = prismColors.secondaryLabel,
        modifier = Modifier.padding(top = 16.dp, bottom = 8.dp),
    )
}

/** 新建／编辑自定义工具栏对话框：栏名＋栏背景＋（既有栏）按钮编辑入口。 */
@Composable
internal fun ToolbarToolbarFormDialog(
    existing: ToolbarCustomConfig?,
    customButtons: Map<String, ToolbarCustomButton>,
    imageDir: File,
    skinId: String,
    data: ToolbarUserData,
    onSave: (ToolbarCustomConfig, Boolean) -> Unit,
    onEditButtons: (String) -> Unit,
    onDelete: (ToolbarCustomConfig) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // 回调内不可用 stringResource，提前在组合阶段解析（P3-30）。
    val msgToolbarNameEmpty = stringResource(R.string.toolbar_name_empty)
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var background by remember {
        mutableStateOf<ToolbarBackground>(
            existing?.background ?: ToolbarBackground.Transparent,
        )
    }
    var errorText by remember { mutableStateOf<String?>(null) }
    var backgroundDialog by remember { mutableStateOf(false) }
    var colorDialog by remember { mutableStateOf(false) }
    var imageError by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    val imagePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        imageError = false
        scope.launch {
            val imported = withContext(Dispatchers.IO) {
                importToolbarImage(context, imageDir, uri)
            }
            if (imported != null) {
                // Keep the previous image until the form is committed. The
                // imported image is draft state and cancelling must leave the
                // saved background usable.
                background = ToolbarBackground.Image(imported)
            } else {
                imageError = true
            }
        }
    }

    SettingsDialog(
        onDismissRequest = onDismiss,
        title = if (existing == null) {
            stringResource(R.string.toolbar_new_toolbar)
        } else {
            stringResource(R.string.toolbar_edit_named, existing.name)
        },
        body = {
            Column {
                ToolbarFormHeading(stringResource(R.string.toolbar_form_details))
                PrismTextField(
                    shape = MaterialTheme.shapes.medium,
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(text = stringResource(R.string.toolbar_toolbar_name)) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                )
                NavRow(
                    title = stringResource(R.string.toolbar_toolbar_background),
                    subtitle = toolbarBackgroundSummary(background),
                    onClick = { backgroundDialog = true },
                )
                if (existing != null) {
                    ScreenComponent.GroupDivider()
                    ToolbarFormHeading(stringResource(R.string.toolbar_form_contents))
                    NavRow(
                        title = stringResource(R.string.toolbar_edit_buttons),
                        subtitle = stringResource(
                            R.string.toolbar_button_count,
                            ToolbarUserStore.listRowCount(
                                skinId,
                                data,
                                null,
                                existing,
                                existing.id == data.skins[skinId]?.activeToolbarId,
                            ),
                        ),
                        onClick = { onEditButtons(existing.id) },
                    )
                }
                if (imageError) {
                    Text(
                        text = stringResource(R.string.toolbar_image_error),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(start = 4.dp),
                    )
                }
                if (errorText != null) {
                    Text(
                        text = errorText!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(start = 4.dp, top = 4.dp),
                    )
                }
                if (existing != null) {
                    Spacer(Modifier.height(8.dp))
                    PrismWideButton(
                        text = stringResource(R.string.toolbar_delete),
                        onClick = { confirmDelete = true },
                        primary = false,
                        contentColor = MaterialTheme.colorScheme.error,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        actions = listOf(
            SettingsDialogAction(
                text = stringResource(R.string.cancel),
                onClick = onDismiss,
            ),
            SettingsDialogAction(
                text = stringResource(R.string.toolbar_save),
                onClick = {
                    if (name.isBlank()) {
                        errorText = msgToolbarNameEmpty
                    } else {
                        errorText = null
                        val config = ToolbarCustomConfig(
                            id = existing?.id ?: ToolbarUserStore.newCustomToolbarId(),
                            name = name.trim(),
                            buttons = existing?.buttons ?: emptyList(),
                            background = background,
                            // Editing the toolbar name/background must preserve
                            // per-button icon overrides already stored on it.
                            iconOverrides = existing?.iconOverrides.orEmpty(),
                        )
                        val problems = ToolbarUserStore.validateCustomToolbar(config, customButtons)
                        if (problems.isEmpty()) {
                            onSave(config, existing == null)
                        } else {
                            errorText = problems.joinToString("；")
                        }
                    }
                },
            ),
        ),
    )
    if (backgroundDialog) {
        SettingsDialog(
            onDismissRequest = { backgroundDialog = false },
            title = stringResource(R.string.toolbar_toolbar_background),
            body = {
                Column {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                backgroundDialog = false
                                colorDialog = true
                            }
                            .padding(vertical = 10.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.toolbar_bg_color),
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f),
                        )
                        if (background is ToolbarBackground.Color) {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = null,
                            )
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                background = ToolbarBackground.Transparent
                                backgroundDialog = false
                            }
                            .padding(vertical = 10.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.toolbar_bg_transparent),
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f),
                        )
                        if (background is ToolbarBackground.Transparent) {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = null,
                            )
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                backgroundDialog = false
                                imagePicker.launch(arrayOf("image/*"))
                            }
                            .padding(vertical = 10.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.toolbar_bg_image),
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f),
                        )
                        if (background is ToolbarBackground.Image) {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = null,
                            )
                        }
                    }
                }
            },
            actions = listOf(
                SettingsDialogAction(
                    text = stringResource(R.string.cancel),
                    onClick = { backgroundDialog = false },
                ),
            ),
        )
    }
    if (colorDialog) {
        ToolbarColorDialog(
            selected = (background as? ToolbarBackground.Color)?.argb,
            includeFollow = false,
            onSelect = { argb ->
                if (argb != null) background = ToolbarBackground.Color(argb)
            },
            onDismiss = { colorDialog = false },
        )
    }
    if (confirmDelete && existing != null) {
        SettingsDialog(
            onDismissRequest = { confirmDelete = false },
            title = stringResource(R.string.toolbar_delete_toolbar_title),
            description = stringResource(R.string.toolbar_delete_toolbar_note),
            actions = listOf(
                SettingsDialogAction(
                    text = stringResource(R.string.cancel),
                    onClick = { confirmDelete = false },
                ),
                SettingsDialogAction(
                    text = stringResource(R.string.toolbar_delete),
                    color = MaterialTheme.colorScheme.error,
                    onClick = {
                        confirmDelete = false
                        onDelete(existing)
                    },
                ),
            ),
        )
    }
}
