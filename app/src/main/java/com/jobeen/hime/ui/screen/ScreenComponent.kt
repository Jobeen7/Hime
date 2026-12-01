package com.jobeen.hime.ui.screen

import android.provider.Settings
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.jobeen.hime.R
import com.jobeen.hime.data.keyboard.theme.KeyboardTheme
import com.jobeen.hime.skin.library.SkinMiniPreview
import com.jobeen.hime.skin.library.genericPreviewRows
import com.jobeen.hime.skin.library.miniPreviewPalette
import com.jobeen.hime.ui.theme.LocalMonetCardColor
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.pow

object ScreenComponent {
    val barFontSize = 22.sp
    // 行标题 16sp / 行副标题 14sp
    // （androidx.preference 默认 ?attr/textAppearanceListItem 为 16sp，
    //  summary 为 14sp；此前 15/13 是自有取值）。
    val rowFontSize = 16.sp
    val rowSubFontSize = 14.sp
    const val SWITCH_SCALE = 1f

    /**
     * 行间分隔：同组各行连成一整块 20dp 圆角面，视觉上就是「没有分隔线」。
     * 保留此函数只为兼容既有调用点，不绘制任何内容。
     */
    @Composable
    fun GroupDivider() {
        // 有意留空：无分隔线列表。
    }

    @Composable
    fun ProgressButton(progress: Float, extracting: Boolean = false, width: Dp = SettingsMetrics.Spacing.rowIndent) {
        val fraction = progress.coerceIn(0f, 1f)
        val buttonWidth = if (width > 0.dp) width else SettingsMetrics.Spacing.rowIndent
        val containerColor = MaterialTheme.colorScheme.primary
        val progressColor = MaterialTheme.colorScheme.onPrimary
        Box(
            modifier = Modifier
                .width(buttonWidth)
                // 与去定高后的 Button 同高（自然高、字号再大也不裁）：
                // 最小 40dp（Material Button 自然高），内容更高时随内容长。
                .defaultMinSize(minHeight = SettingsMetrics.Spacing.segmentHeight)
                .clip(MaterialTheme.shapes.large)
                .background(containerColor)
                // 进度条按比例绘制，不参与布局：此前内层 Box 用 fillMaxHeight，
                // 在 wrap-content 父容器里取到最大约束，把整行撑到满屏高。
                .drawBehind {
                    val w = size.width * fraction
                    if (w > 0f) {
                        drawRect(
                            color = progressColor.copy(alpha = 0.3f),
                            topLeft = Offset.Zero,
                            size = Size(w, size.height),
                        )
                    }
                },
        ) {
            Text(
                text = "${(fraction * 100).toInt()}%",
                color = progressColor,
                fontSize = SettingsMetrics.Type.navRowSubtitleSize,
                modifier = Modifier.align(Alignment.Center),
            )
        }
    }

    /**
     * 分组：组标题＋卡片一体（统一装饰系统）。
     * 组标题取冻结 token：Label Medium 12sp/500/16sp、主色（定案⑥）；
     * 标题与卡间距 8dp（定案⑧）；卡后留 20dp 组末间距。
     * 卡内横向留白由卡片提供，行自身不再加横向边距。
     */
    @Composable
    fun SettingsGroup(
        title: String,
        icon: ImageVector? = null,
        titleColor: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurface,
        content: @Composable () -> Unit,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // 分组标题
            Text(
                text = title,
                fontSize = SettingsMetrics.Type.groupTitleSize,
                lineHeight = SettingsMetrics.Type.groupTitleLineHeight,
                fontWeight = SettingsMetrics.Type.groupTitleWeight,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = SettingsMetrics.Spacing.segmentHeight)
                    .padding(
                        start = SettingsMetrics.Spacing.pageMargin,
                        end = SettingsMetrics.Spacing.pageMargin,
                        top = SettingsMetrics.Spacing.rowVerticalPadding,
                        bottom = SettingsMetrics.Spacing.touchSpacing,
                    ),
            )
            // 分类标题与首行之间 8dp（定案⑧）。
            Spacer(Modifier.height(SettingsMetrics.Spacing.groupTitleToCardSpacing))
            GroupCard {
                content()
            }
            Spacer(Modifier.height(SettingsMetrics.Spacing.groupSpacing))
        }
    }

    /**
     * 分组卡片：一张卡片装多行，行之间无分隔线、靠行内纵向留白区分。
     * 卡片即“一页中的一组”；卡内横向 16dp、纵向 8dp 留白由卡片统一提供，
     * 行自身不再加横向边距（此前各行各自加边距、有的加有的不加，是外观页
     * 内容贴屏边的根因之一）。
     */
    @Composable
    fun GroupCard(
        modifier: Modifier = Modifier,
        content: @Composable ColumnScope.() -> Unit,
    ) {
        Card(
            modifier = modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(
                // 分组卡片面＝莫奈色（2026-10-30 莫奈色轮，浅／深两模式皆然）。
                containerColor = LocalMonetCardColor.current,
            ),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        horizontal = SettingsMetrics.Spacing.cardHorizontalPadding,
                        vertical = SettingsMetrics.Spacing.cardVerticalPadding,
                    ),
            ) {
                content()
            }
        }
    }

    /**
     * 导航行：图标（可选）＋标题＋副标题，无箭头（可点性由整行点按承担）。
     * 须放在卡片内：横向留白由卡片提供，行自身只留纵向 14dp。
     * 图标只用于主页组行；组页与详情页行不传图标（标题＋副标题）。
     */
    @Composable
    fun NavRow(
        title: String,
        onClick: () -> Unit,
        icon: ImageVector? = null,
        titleColor: Color = MaterialTheme.colorScheme.onSurface,
        subtitle: String? = null,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .rowAnchor(title)
                .padding(vertical = SettingsMetrics.Spacing.navRowVerticalPadding),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(SettingsMetrics.Spacing.rowIconSize),
                )
                Spacer(Modifier.width(SettingsMetrics.Spacing.rowGap))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    fontSize = SettingsMetrics.Type.rowTitleSize,
                    lineHeight = SettingsMetrics.Type.rowTitleLineHeight,
                    fontWeight = FontWeight.Bold,
                    color = titleColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle != null) {
                    Spacer(Modifier.height(SettingsMetrics.Spacing.gapExtraSmall))
                    Text(
                        text = subtitle,
                        fontSize = SettingsMetrics.Type.navRowSubtitleSize,
                        lineHeight = SettingsMetrics.Type.rowSubtitleLineHeight,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }

    /** 琥珀色警告卡（内容流中的 Inline Alert，非 Banner）：容器取 tertiaryContainer。 */
    @Composable
    fun WarningCard(
        modifier: Modifier = Modifier,
        content: @Composable ColumnScope.() -> Unit,
    ) {
        Card(
            modifier = modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
            ),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        horizontal = SettingsMetrics.Spacing.cardHorizontalPadding,
                        vertical = SettingsMetrics.Spacing.rowVerticalPadding,
                    ),
            ) {
                content()
            }
        }
    }

    /**
     * 开关行：标题 16sp＋一行说明（14sp 灰色，有则显示）＋右侧 M3 Switch；
     * 须放在卡片内，横向留白由卡片提供。整行可点即切换（点 Switch 本身亦然，
     * 内层点按优先消费，不会双重切换）；enabled＝false 时整行置灰不可点。
     * 禁用时必须给原因（Vibe §十.1：禁用控件要写原因，不只置灰）：
     * 传 [disabledReason] 即在标题下显示一行 13sp 错误色原因，
     * [onDisabledReasonClick] 非空时原因行可点（跳去解禁处）。
     * showDivider 保留参数以兼容调用点，按对齐要求不再绘制分隔线。
     */
    @Composable
    fun SwitchRow(
        title: String,
        checked: Boolean,
        onCheckedChange: (Boolean) -> Unit,
        showDivider: Boolean = false,
        enabled: Boolean = true,
        subtitle: String? = null,
        disabledReason: String? = null,
        onDisabledReasonClick: (() -> Unit)? = null,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .rowAnchor(title)
                .then(
                    if (enabled) {
                        Modifier.clickable(role = Role.Switch) { onCheckedChange(!checked) }
                    } else {
                        Modifier
                    },
                )
                .padding(vertical = SettingsMetrics.Spacing.rowVerticalPadding),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (enabled) MaterialTheme.colorScheme.onSurface
                    else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
                )
                if (subtitle != null) {
                    Spacer(Modifier.height(SettingsMetrics.Spacing.gapExtraSmall))
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (!enabled && disabledReason != null) {
                    Spacer(Modifier.height(SettingsMetrics.Spacing.gapExtraSmall))
                    Text(
                        text = disabledReason,
                        fontSize = SettingsMetrics.Type.navRowSubtitleSize,
                        lineHeight = SettingsMetrics.Type.rowSubtitleLineHeight,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.then(
                            if (onDisabledReasonClick != null) {
                                Modifier.clickable(onClick = onDisabledReasonClick)
                            } else {
                                Modifier
                            },
                        ),
                    )
                }
            }
            Spacer(Modifier.width(SettingsMetrics.Spacing.rowGap))
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                enabled = enabled,
                modifier = Modifier.scale(SWITCH_SCALE),
            )
        }
    }

    /**
     * 行内开关（复合行里的开关单元格）：裸 Switch 的唯一合法形态。
     * 48dp 触摸区＋整格可点，补足 Switch 本身约 52×32dp、高度不足 48dp
     * 的缺口。独立设置行一律用 [SwitchRow]，不要用这个。
     */
    @Composable
    fun InlineSwitch(
        checked: Boolean,
        onCheckedChange: (Boolean) -> Unit,
        enabled: Boolean = true,
        contentDescription: String? = null,
    ) {
        Box(
            modifier = Modifier
                .size(SettingsMetrics.Spacing.touchTarget)
                .semantics {
                    role = Role.Switch
                    if (contentDescription != null) {
                        this.contentDescription = contentDescription
                    }
                }
                .then(
                    if (enabled) {
                        Modifier.clickable(role = Role.Switch) { onCheckedChange(!checked) }
                    } else {
                        Modifier
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                enabled = enabled,
            )
        }
    }

    /**
     * 操作行：标题 16sp、副标题 14sp，纵向 12dp；须放在卡片内。
     * showDivider 保留参数以兼容调用点，按对齐要求不再绘制分隔线。
     */
    @Composable
    fun ActionRow(
        title: String,
        subtitle: String? = null,
        trailing: @Composable () -> Unit,
        showDivider: Boolean = false,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .rowAnchor(title)
                .padding(vertical = SettingsMetrics.Spacing.rowVerticalPadding),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                )
                if (subtitle != null) {
                    Spacer(Modifier.height(SettingsMetrics.Spacing.gapExtraSmall))
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.width(SettingsMetrics.Spacing.rowGap))
            trailing()
        }
    }

    /**
     * 滑块行（弹窗形态，2026-11-16 定）：行内只显示标题 16sp＋当前值 14sp 灰色＋›，
     * 点行弹 Dialog 调值（当前值大字＋一条滑块，三钮 默认值／取消／确定）。
     * 拖动即写回 onValueChange（与旧行内滑块一致，行内值实时刷新）；
     * 取消把打开时的原值写回，确定才调 onValueChangeFinished 落盘
     * （如剪贴板上限：拖动只改本地显示，确定才按新上限裁剪历史）。
     * defaultValue＝null 时不显示「默认值」钮（默认值未核实的项不猜）。
     * 弹窗内大值取冻结 token Headline Large 32sp/500（定案⑤）。
     * showDivider 保留参数以兼容调用点，按对齐要求不再绘制分隔线。
     */
    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    fun SliderRow(
        title: String,
        value: Float,
        valueLabel: String,
        range: ClosedFloatingPointRange<Float>,
        onValueChange: (Float) -> Unit,
        showDivider: Boolean = false,
        enabled: Boolean = true,
        onValueChangeFinished: (() -> Unit)? = null,
        // 滑块调用都传了 stepSize（0.5 / 1 / 0.1），轨道上因此有一排刻度点。
        // Compose 里对应 steps = (max-min)/step - 1；steps = 0 时只有两端 stop 点、没有刻度点。
        steps: Int = 0,
        defaultValue: Float? = null,
    ) {
        var showDialog by remember { mutableStateOf(false) }
        var dialogDraft by remember { mutableStateOf(value) }
        var dialogOriginal by remember { mutableStateOf(value) }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .rowAnchor(title)
                .then(
                    if (enabled) {
                        Modifier.clickable {
                            dialogDraft = value
                            dialogOriginal = value
                            showDialog = true
                        }
                    } else {
                        Modifier
                    },
                )
                .padding(vertical = SettingsMetrics.Spacing.rowVerticalPadding),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                fontSize = SettingsMetrics.Type.rowTitleSize,
                lineHeight = SettingsMetrics.Type.rowTitleLineHeight,
                color = if (enabled) MaterialTheme.colorScheme.onSurface
                else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = valueLabel,
                fontSize = SettingsMetrics.Type.rowSubtitleSize,
                lineHeight = SettingsMetrics.Type.rowSubtitleLineHeight,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
            Spacer(modifier = Modifier.width(SettingsMetrics.Spacing.touchSpacing))
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(SettingsMetrics.Spacing.rowIconSize),
            )
        }
        if (showDialog) {
            SettingsDialog(
                onDismissRequest = {
                    showDialog = false
                    onValueChange(dialogOriginal)
                },
                title = title,
                body = {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = valueLabel,
                            fontSize = SettingsMetrics.Type.dialogLargeValueSize,
                            lineHeight = SettingsMetrics.Type.dialogLargeValueLineHeight,
                            fontWeight = SettingsMetrics.Type.dialogLargeValueWeight,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(modifier = Modifier.height(SettingsMetrics.Spacing.touchSpacing))
                        // 弹窗内的滑块不接 onValueChangeFinished：
                        // 松手落盘只在点「确定」时做一次，否则取消恢复不了已落盘的中间值。
                        Slider(
                            value = dialogDraft,
                            onValueChange = {
                                dialogDraft = it
                                onValueChange(it)
                            },
                            valueRange = range,
                            steps = steps,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(SettingsMetrics.Spacing.sliderHeight),
                        )
                    }
                },
                actions = buildList {
                    if (defaultValue != null) {
                        add(
                            SettingsDialogAction(
                                text = stringResource(R.string.settings_slider_default),
                                onClick = {
                                    dialogDraft = defaultValue
                                    onValueChange(defaultValue)
                                },
                            ),
                        )
                    }
                    add(
                        SettingsDialogAction(
                            text = stringResource(R.string.cancel),
                            onClick = {
                                showDialog = false
                                onValueChange(dialogOriginal)
                            },
                        ),
                    )
                    add(
                        SettingsDialogAction(
                            text = stringResource(R.string.settings_slider_confirm),
                            onClick = {
                                showDialog = false
                                onValueChange(dialogDraft)
                                onValueChangeFinished?.invoke()
                            },
                        ),
                    )
                },
            )
        }
    }

    /**
     * 重置应用设置二次确认（关于页与 RIME 页共用，同一动作、同一文案）：
     * step 1 = 首确认（范围说明 + 不可撤销），step 2 = 再次确认；
     * 两次都只有取消 / 继续，绝不加“不再询问”。
     */
    @Composable
    fun ResetConfirmDialogs(
        step: Int,
        onStepChange: (Int) -> Unit,
        onConfirmed: () -> Unit,
    ) {
        if (step == 1) {
            SettingsConfirmDialog(
                onDismissRequest = { onStepChange(0) },
                title = stringResource(R.string.about_reset),
                text = stringResource(R.string.about_reset_footnote) +
                    stringResource(R.string.about_reset_confirm1_msg),
                confirmText = stringResource(R.string.about_reset_continue),
                onConfirm = { onStepChange(2) },
                dismissText = stringResource(R.string.cancel),
            )
        }
        if (step == 2) {
            SettingsConfirmDialog(
                onDismissRequest = { onStepChange(0) },
                title = stringResource(R.string.about_reset_confirm2_title),
                text = stringResource(R.string.about_reset_confirm2_msg),
                confirmText = stringResource(R.string.about_reset_confirm),
                onConfirm = {
                    onStepChange(0)
                    onConfirmed()
                },
                dismissText = stringResource(R.string.cancel),
                confirmColor = MaterialTheme.colorScheme.error,
            )
        }
    }

    @Composable
    fun SingleChoiceDialog(
        title: String,
        options: List<String>,
        selectedIndex: Int,
        onSelect: (Int) -> Unit,
        onDismiss: () -> Unit,
    ) {
        SettingsDialog(
            onDismissRequest = onDismiss,
            title = title,
            scrollable = false,
            body = {
                Column(
                    modifier = Modifier
                        .heightIn(max = SettingsMetrics.Spacing.dialogMaxHeight)
                        .verticalScroll(rememberScrollState()),
                ) {
                    options.forEachIndexed { index, option ->
                        val isSelected = index == selectedIndex
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(MaterialTheme.shapes.small)
                                .clickable { onSelect(index) }
                                .background(
                                    if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                                    else Color.Transparent
                                )
                                .padding(
                                    vertical = SettingsMetrics.Spacing.gapLarge,
                                    horizontal = SettingsMetrics.Spacing.gapSmall,
                                ),
                        ) {
                            RadioButton(
                                selected = isSelected,
                                onClick = { onSelect(index) },
                                colors = RadioButtonDefaults.colors(
                                    selectedColor = MaterialTheme.colorScheme.primary,
                                    unselectedColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                ),
                            )
                            Spacer(Modifier.width(SettingsMetrics.Spacing.touchSpacing))
                            Text(
                                text = option,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = if (isSelected) FontWeight.Medium else FontWeight.Normal,
                                color = if (isSelected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurface,
                            )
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

    /**
     * 单项删除确认（Vibe §十.4 Popconfirm 位）：轻量紧凑确认框，
     * 不走 SettingsDialog 的分段容器——只有标题＋一行说明＋取消／动词确认。
     * 确认按钮默认错误色，文案须写动词（如“删除”，不许写“确定”）。
     * 锚在触发按钮旁的弹出形态暂无锚点基础设施，先用居中紧凑框收编，
     * 与裸 AlertDialog 的全屏遮罩区分开。
     */
    @Composable
    fun PopconfirmDialog(
        title: String,
        text: String,
        confirmText: String,
        onConfirm: () -> Unit,
        onDismissRequest: () -> Unit,
        dismissText: String? = null,
        confirmColor: Color? = null,
    ) {
        Dialog(onDismissRequest = onDismissRequest) {
            Card(
                shape = MaterialTheme.shapes.extraLarge,
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                ),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            horizontal = SettingsMetrics.Spacing.dialogPadding,
                            vertical = SettingsMetrics.Spacing.rowVerticalPadding + SettingsMetrics.Spacing.touchSpacing,
                        ),
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.headlineSmall,
                    )
                    Spacer(Modifier.height(SettingsMetrics.Spacing.touchSpacing))
                    Text(
                        text = text,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(SettingsMetrics.Spacing.pageMargin))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (dismissText != null) {
                            TextButton(onClick = onDismissRequest) {
                                Text(text = dismissText)
                            }
                        }
                        TextButton(onClick = onConfirm) {
                            Text(
                                text = confirmText,
                                color = confirmColor ?: MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            }
        }
    }

    /**
     * 步进器行（叶子页规范 §四.3）：离散小整数（范围 ≤20、步进 1，
     * 如候选数、历史条数档位）。行标题 16sp＋当前值 20sp Medium 居中；
     * 左右各一个 48×48dp 按钮（−／+，主色）；值区最小宽 48dp；
     * 到边界时对应按钮置灰（0.38f）不可点。点按即 ±1 并落盘，
     * 长按 500ms 后每 100ms 连续步进。
     */
    @Composable
    fun StepperRow(
        title: String,
        value: Int,
        range: IntRange,
        onValueChange: (Int) -> Unit,
        subtitle: String? = null,
        enabled: Boolean = true,
        step: Int = 1,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .rowAnchor(title)
                .padding(vertical = SettingsMetrics.Spacing.rowVerticalPadding),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (enabled) MaterialTheme.colorScheme.onSurface
                    else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
                )
                if (subtitle != null) {
                    Spacer(Modifier.height(SettingsMetrics.Spacing.gapExtraSmall))
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            StepperButton(
                enabled = enabled && value - step >= range.first,
                contentDescription = "减少 $title",
                onStep = { onValueChange((value - step).coerceIn(range)) },
            ) {
                Icon(
                    imageVector = Icons.Filled.Remove,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
            Text(
                text = value.toString(),
                fontSize = SettingsMetrics.Type.stepperValueSize,
                fontWeight = SettingsMetrics.Type.stepperValueWeight,
                color = if (enabled) MaterialTheme.colorScheme.onSurface
                else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
                textAlign = TextAlign.Center,
                modifier = Modifier.defaultMinSize(
                    minWidth = SettingsMetrics.Spacing.stepperValueMinWidth,
                ),
            )
            StepperButton(
                enabled = enabled && value + step <= range.last,
                contentDescription = "增加 $title",
                onStep = { onValueChange((value + step).coerceIn(range)) },
            ) {
                Icon(
                    imageVector = Icons.Filled.Add,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }

    /** 步进器 ± 按钮：点按一步，长按连续步进（500ms 后每 100ms 一步）。 */
    @Composable
    private fun StepperButton(
        enabled: Boolean,
        contentDescription: String,
        onStep: () -> Unit,
        content: @Composable () -> Unit,
    ) {
        val scope = rememberCoroutineScope()
        Box(
            modifier = Modifier
                .size(SettingsMetrics.Spacing.stepperButtonSize)
                .semantics {
                    role = Role.Button
                    this.contentDescription = contentDescription
                }
                .then(
                    if (enabled) {
                        Modifier.pointerInput(onStep) {
                            detectTapGestures(
                                onPress = {
                                    onStep()
                                    val repeat = scope.launch {
                                        delay(500)
                                        while (true) {
                                            onStep()
                                            delay(100)
                                        }
                                    }
                                    tryAwaitRelease()
                                    repeat.cancel()
                                },
                            )
                        }
                    } else {
                        Modifier
                    },
                )
                .graphicsLayer { alpha = if (enabled) 1f else 0.38f },
            contentAlignment = Alignment.Center,
        ) {
            content()
        }
    }

    /**
     * 数字输入行（叶子页规范 §四.3）：精确大值／小数（如超时秒数、端口）。
     * 行标题 16sp＋右侧 OutlinedTextField（宽 96dp、圆角 12dp、单行、
     * 数字键盘）；单位后缀写在输入框外（14sp 副标题色，如“秒”“字”）；
     * 失焦或点完成即校验落盘，非法值不落盘、保留原值，描边变错误色＋
     * 下方一行 13sp 错误提示（写清合法范围）。
     */
    @Composable
    fun NumberInputRow(
        title: String,
        value: Int,
        onValueChange: (Int) -> Unit,
        unit: String? = null,
        range: IntRange? = null,
        subtitle: String? = null,
        enabled: Boolean = true,
    ) {
        var text by remember(value) { mutableStateOf(value.toString()) }
        var error by remember { mutableStateOf<String?>(null) }
        val focusManager = LocalFocusManager.current
        fun commit() {
            val parsed = text.trim().toIntOrNull()
            when {
                parsed == null -> error = "请输入整数"
                range != null && parsed !in range ->
                    error = "请输入 ${range.first}–${range.last} 的整数"
                else -> {
                    error = null
                    if (parsed != value) onValueChange(parsed)
                }
            }
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .rowAnchor(title)
                .padding(vertical = SettingsMetrics.Spacing.rowVerticalPadding),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (enabled) MaterialTheme.colorScheme.onSurface
                        else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
                    )
                    if (subtitle != null) {
                        Spacer(Modifier.height(SettingsMetrics.Spacing.gapExtraSmall))
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.filter { c -> c.isDigit() || c == '-' }; error = null },
                    singleLine = true,
                    enabled = enabled,
                    isError = error != null,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            commit()
                            focusManager.clearFocus()
                        },
                    ),
                    shape = RoundedCornerShape(SettingsMetrics.Spacing.radiusMedium),
                    modifier = Modifier
                        .width(SettingsMetrics.Spacing.numberInputWidth)
                        .onFocusChanged { if (!it.isFocused && text != value.toString()) commit() },
                )
                if (unit != null) {
                    Spacer(Modifier.width(SettingsMetrics.Spacing.gapSmall))
                    Text(
                        text = unit,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (error != null) {
                Spacer(Modifier.height(SettingsMetrics.Spacing.gapSmall))
                Text(
                    text = error!!,
                    fontSize = SettingsMetrics.Type.navRowSubtitleSize,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }

    /**
     * 分段行（叶子页规范 §四.6）：2–4 档高频互斥切换（深浅模式、候选方向、
     * 语音模式、皮肤变体 2 档时）。浮片式：容器弱底＋选中段白片＋淡影
     * （HeroUI 语言）；段高 40dp、整体圆角 20dp；点段即切换并立即生效；
     * 段标签 14sp 单行省略。低频切换改单选弹窗，不用分段。
     */
    @Composable
    fun SegmentedRow(
        title: String,
        options: List<String>,
        selectedIndex: Int,
        onSelect: (Int) -> Unit,
        subtitle: String? = null,
        enabled: Boolean = true,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .rowAnchor(title)
                .padding(vertical = SettingsMetrics.Spacing.rowVerticalPadding),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (enabled) MaterialTheme.colorScheme.onSurface
                else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
            )
            if (subtitle != null) {
                Spacer(Modifier.height(SettingsMetrics.Spacing.gapExtraSmall))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(SettingsMetrics.Spacing.touchSpacing))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(SettingsMetrics.Spacing.cardRadius))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(SettingsMetrics.Spacing.gapSmall),
                horizontalArrangement = Arrangement.spacedBy(SettingsMetrics.Spacing.gapSmall),
            ) {
                options.forEachIndexed { index, option ->
                    val isSelected = index == selectedIndex
                    val bgColor by animateColorAsState(
                        targetValue = if (isSelected) {
                            if (isSystemInDarkThemeCompat()) MaterialTheme.colorScheme.surface
                            else SettingsMetrics.HeroUi.segmentedSelectedBackground
                        } else {
                            Color.Transparent
                        },
                        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                        label = "segmentedBg",
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(SettingsMetrics.Spacing.segmentHeight)
                            .then(
                                if (isSelected) {
                                    Modifier.shadow(
                                        SettingsMetrics.HeroUi.segmentedSelectedElevation,
                                        RoundedCornerShape(SettingsMetrics.Spacing.cardRadius),
                                    )
                                } else {
                                    Modifier
                                },
                            )
                            .clip(RoundedCornerShape(SettingsMetrics.Spacing.cardRadius))
                            .background(bgColor)
                            .then(
                                if (enabled) {
                                    Modifier.clickable(role = Role.RadioButton) { onSelect(index) }
                                } else {
                                    Modifier
                                },
                            )
                            .semantics {
                                role = Role.RadioButton
                                contentDescription = "$option，${if (isSelected) "已选中" else "未选中"}，${index + 1} 之 ${options.size}"
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = option,
                            fontSize = SettingsMetrics.Type.rowSubtitleSize,
                            fontWeight = if (isSelected) FontWeight.Medium else FontWeight.Normal,
                            color = if (isSelected) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }

    /** 深色判断（SegmentedRow 选中白片只用于浅色，深色改用卡面色）。 */
    @Composable
    private fun isSystemInDarkThemeCompat(): Boolean =
        androidx.compose.foundation.isSystemInDarkTheme()

    /**
     * 文本输入行（叶子页规范 §四.7）：必须手打的值（API Key、服务器地址、
     * 自定义词条等）。标签永远在框上（指南 No.54），框形 12dp、单行、
     * 14sp；密码态带可见切换（指南 No.60，48dp 触摸）；失焦校验
     * （指南 No.56），错误态描边错误色＋下方一行 13sp 具体提示
     * （指南 No.55/No.139，写清合法格式，不只写“无效”）。
     * 输入即改本地值、不落盘；失焦或点完成且校验通过才调 onCommit 落盘；
     * 非法值不落盘、保留原值。密码态默认掩码，切换可见时不写日志。
     */
    @Composable
    fun TextInputRow(
        title: String,
        value: String,
        onValueChange: (String) -> Unit,
        keyboardType: KeyboardType = KeyboardType.Text,
        password: Boolean = false,
        unit: String? = null,
        placeholder: String? = null,
        subtitle: String? = null,
        validator: ((String) -> String?)? = null,
        onCommit: ((String) -> Unit)? = null,
        enabled: Boolean = true,
    ) {
        var text by remember(value) { mutableStateOf(value) }
        var error by remember { mutableStateOf<String?>(null) }
        var passwordVisible by remember { mutableStateOf(false) }
        val focusManager = LocalFocusManager.current
        fun commit() {
            val message = validator?.invoke(text)
            if (message != null) {
                error = message
                return
            }
            error = null
            onCommit?.invoke(text)
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .rowAnchor(title)
                .padding(vertical = SettingsMetrics.Spacing.rowVerticalPadding),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (enabled) MaterialTheme.colorScheme.onSurface
                else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
            )
            if (subtitle != null) {
                Spacer(Modifier.height(SettingsMetrics.Spacing.gapExtraSmall))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(SettingsMetrics.Spacing.touchSpacing))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = text,
                    onValueChange = {
                        text = it
                        error = null
                        onValueChange(it)
                    },
                    singleLine = true,
                    enabled = enabled,
                    isError = error != null,
                    placeholder = placeholder?.let { { Text(text = it) } },
                    visualTransformation = if (password && !passwordVisible) {
                        PasswordVisualTransformation()
                    } else {
                        VisualTransformation.None
                    },
                    trailingIcon = if (password) {
                        {
                            IconButton(
                                onClick = { passwordVisible = !passwordVisible },
                                modifier = Modifier.size(SettingsMetrics.Spacing.touchTarget),
                            ) {
                                Icon(
                                    imageVector = if (passwordVisible) Icons.Filled.VisibilityOff
                                    else Icons.Filled.Visibility,
                                    contentDescription = if (passwordVisible) "隐藏密码" else "显示密码",
                                )
                            }
                        }
                    } else {
                        null
                    },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = if (password) KeyboardType.Password else keyboardType,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            commit()
                            focusManager.clearFocus()
                        },
                    ),
                    shape = RoundedCornerShape(SettingsMetrics.Spacing.radiusMedium),
                    modifier = Modifier
                        .weight(1f)
                        .onFocusChanged { if (!it.isFocused && text != value) commit() },
                )
                if (unit != null) {
                    Spacer(Modifier.width(SettingsMetrics.Spacing.gapSmall))
                    Text(
                        text = unit,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (error != null) {
                Spacer(Modifier.height(SettingsMetrics.Spacing.gapSmall))
                Text(
                    text = error!!,
                    fontSize = SettingsMetrics.Type.navRowSubtitleSize,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }

    /**
     * 颜色行（叶子页规范 §四.8）：改一个颜色值。行标题 16sp＋副标题 14sp
     * （当前色名，如“青”）；行尾 52×34dp 活色板（当前色，圆角 8dp）；
     * 点行进取色器，不在行内展开。颜色须配文字名，不许只靠颜色区分。
     */
    @Composable
    fun SkinColorRow(
        title: String,
        color: Color,
        colorName: String,
        onClick: () -> Unit,
        subtitle: String? = null,
        enabled: Boolean = true,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .rowAnchor(title)
                .then(
                    if (enabled) {
                        Modifier.clickable(onClick = onClick)
                    } else {
                        Modifier
                    },
                )
                .padding(vertical = SettingsMetrics.Spacing.rowVerticalPadding),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (enabled) MaterialTheme.colorScheme.onSurface
                    else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
                )
                Text(
                    text = subtitle ?: colorName,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(SettingsMetrics.Spacing.rowGap))
            Box(
                modifier = Modifier
                    .size(
                        width = SettingsMetrics.Spacing.swatchWidth,
                        height = SettingsMetrics.Spacing.swatchHeight,
                    )
                    .clip(RoundedCornerShape(SettingsMetrics.Spacing.radiusSmall))
                    .background(color)
                    .border(
                        width = SettingsMetrics.Spacing.hairline,
                        color = MaterialTheme.colorScheme.outlineVariant,
                        shape = RoundedCornerShape(SettingsMetrics.Spacing.radiusSmall),
                    ),
            )
        }
    }

    /**
     * 行内单选列表行（叶子页规范 §四.5，收编 MergedSchemeRow）：
     * 行内 RadioButton＋标题 16sp＋说明 14sp＋选中标签（主色，如“已选”）；
     * 整行可点；选中行不加背景色（靠圆点＋标签区分）。
     */
    @Composable
    fun RadioListRow(
        title: String,
        subtitle: String? = null,
        selected: Boolean,
        selectedLabel: String? = null,
        onClick: () -> Unit,
        enabled: Boolean = true,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .rowAnchor(title)
                .then(
                    if (enabled) {
                        Modifier.clickable(role = Role.RadioButton, onClick = onClick)
                    } else {
                        Modifier
                    },
                )
                .padding(vertical = SettingsMetrics.Spacing.rowVerticalPadding),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(
                selected = selected,
                onClick = if (enabled) onClick else null,
                enabled = enabled,
                colors = RadioButtonDefaults.colors(
                    selectedColor = MaterialTheme.colorScheme.primary,
                    unselectedColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
            )
            Spacer(Modifier.width(SettingsMetrics.Spacing.touchSpacing))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (enabled) MaterialTheme.colorScheme.onSurface
                    else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
                )
                if (subtitle != null) {
                    Spacer(Modifier.height(SettingsMetrics.Spacing.gapExtraSmall))
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (selected && selectedLabel != null) {
                Spacer(Modifier.width(SettingsMetrics.Spacing.rowGap))
                Text(
                    text = selectedLabel,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }

    /**
     * 拖拽排序行（叶子页规范 §四.9，收编两套实现＋上下移动按钮）。
     * 左侧 24dp 拖动手柄（48dp 触摸区），标题 16sp＋副标题 14sp，
     * 右侧上下移动按钮（48dp，指南 No.103 的必备备选：TalkBack 用户
     * 无法拖动，按钮就是备选）；拖起态：轻阴影 2dp＋scale 1.02。
     * 长按手柄开始拖动（不许整行拖动，避免与点击冲突）；落点涟漪
     * 用 [reorderRippleOffset]／[reorderRippleDelayMs]（Vibe §十.3：
     * 偏移 10px × 0.7ⁿ、延迟 24ms × n，只动 transform 不动布局）。
     * 拖拽状态由调用方的 DragReorderState 接线，[insertOffsetPx] 传
     * 拖拽行的跟手偏移（px），[isDragging] 传是否正在拖本行。
     */
    @Composable
    fun ReorderRow(
        title: String,
        subtitle: String? = null,
        index: Int,
        count: Int,
        onMoveUp: () -> Unit,
        onMoveDown: () -> Unit,
        onDelete: (() -> Unit)? = null,
        isDragging: Boolean = false,
        insertOffsetPx: Float = 0f,
        enabled: Boolean = true,
        showHandle: Boolean = true,
        trailing: (@Composable () -> Unit)? = null,
    ) {
        // 落位回弹：200–300ms 取中值 250ms（Motion.reorderSettleDurationMs），
        // 无回弹 overshoot（DampingRatioNoBouncy）。
        val dragScale by animateFloatAsState(
            targetValue = if (isDragging) 1.02f else 1f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = Spring.StiffnessMediumLow,
            ),
            label = "reorderScale",
        )
        val dragElevation by androidx.compose.animation.core.animateDpAsState(
            targetValue = if (isDragging) SettingsMetrics.Spacing.gapExtraSmall else 0.dp,
            animationSpec = androidx.compose.animation.core.tween(
                durationMillis = SettingsMetrics.Motion.reorderSettleDurationMs,
            ),
            label = "reorderElevation",
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .rowAnchor(title)
                .graphicsLayer {
                    translationY = insertOffsetPx
                    scaleX = dragScale
                    scaleY = dragScale
                }
                .shadow(dragElevation, MaterialTheme.shapes.medium)
                .padding(vertical = SettingsMetrics.Spacing.rowVerticalPadding),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showHandle) {
                Box(
                    modifier = Modifier.size(SettingsMetrics.Spacing.touchTarget),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Filled.DragHandle,
                        contentDescription = "拖动排序 $title",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(SettingsMetrics.Spacing.dragHandleSize),
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (enabled) MaterialTheme.colorScheme.onSurface
                    else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle != null) {
                    Spacer(Modifier.height(SettingsMetrics.Spacing.gapExtraSmall))
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (trailing != null) {
                trailing()
            }
            IconButton(
                onClick = onMoveUp,
                enabled = enabled && index > 0,
                modifier = Modifier.size(SettingsMetrics.Spacing.touchTarget),
            ) {
                Icon(
                    imageVector = Icons.Filled.ArrowUpward,
                    contentDescription = "上移 $title",
                )
            }
            IconButton(
                onClick = onMoveDown,
                enabled = enabled && index < count - 1,
                modifier = Modifier.size(SettingsMetrics.Spacing.touchTarget),
            ) {
                Icon(
                    imageVector = Icons.Filled.ArrowDownward,
                    contentDescription = "下移 $title",
                )
            }
            if (onDelete != null) {
                IconButton(
                    onClick = onDelete,
                    enabled = enabled,
                    modifier = Modifier.size(SettingsMetrics.Spacing.touchTarget),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Delete,
                        contentDescription = "删除 $title",
                        tint = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }

    /**
     * 拖拽涟漪让位（Vibe §十.3）：邻项按距插入线的距离 n 偏移
     * 10px × 0.7ⁿ、延迟 24ms × n；只动 transform，不动布局。
     */
    fun reorderRippleOffset(distance: Int): Dp =
        (10f * 0.7f.pow(distance.coerceAtLeast(0))).dp

    fun reorderRippleDelayMs(distance: Int): Int =
        24 * distance.coerceAtLeast(0)

    /**
     * 拖拽涟漪让位位移（Vibe §十.3，接线用）：插入线位于目标行
     * [targetIndex] 之上；插入线上方的邻项向上让位、下方邻项向下
     * 让位，位移量 10px × 0.7ⁿ（n＝距插入线的行距）；拖拽行本身、
     * 未拖拽、目标无效时返回 0dp。只动 transform，不动布局。
     * 调用方用 animateDpAsState + tween(delayMillis =
     * [reorderRippleDelayMs] (n)) 做 24ms × n 的级联延迟。
     */
    fun reorderRippleOffsetY(
        index: Int,
        dragIndex: Int,
        targetIndex: Int,
        isDragging: Boolean,
        reduceMotion: Boolean,
    ): Dp {
        if (!isDragging || reduceMotion || index == dragIndex || targetIndex < 0) {
            return 0.dp
        }
        val distance = abs(index - targetIndex)
        val magnitude = reorderRippleOffset(distance)
        return if (index < targetIndex) -magnitude else magnitude
    }

    /**
     * 拖拽插入线（Vibe §十.3 规则 1）：目标间隙处的细线（2dp 主色），
     * 用 drawBehind 画在行顶（[atBottom] 时画行底），不占布局高度、
     * 不推挤邻行。减弱动效时只留此线（邻项位移由
     * [reorderRippleOffsetY] 在减弱动效时返回 0dp）。
     */
    fun reorderInsertionLineModifier(
        show: Boolean,
        atBottom: Boolean,
        color: Color,
    ): Modifier = Modifier.drawBehind {
        if (show) {
            val y = if (atBottom) size.height else 0f
            drawLine(
                color = color,
                start = Offset(0f, y),
                end = Offset(size.width, y),
                strokeWidth = SettingsMetrics.Spacing.gapExtraSmall.toPx(),
            )
        }
    }

    /**
     * 减弱动效开关：系统“移除动画”（动画时长缩放＝0）时为 true，
     * 拖拽只留插入线、邻项不做涟漪位移（Vibe §十.3 规则 4；
     * 统一方案指南 No.99：尊重系统动画开关）。
     */
    @Composable
    fun isReduceMotionEnabled(): Boolean {
        val context = LocalContext.current
        return remember {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) == 0f
        }
    }

    /**
     * 警告色（统一方案定案②）：浅 #B45309／深 #FBBF24，
     * 不用 tertiary（信息蓝）表警告语义。深浅按系统深色判断，
     * 与 SegmentedRow 选中白片的深色分支同口径。
     */
    @Composable
    fun warningColor(): Color =
        if (isSystemInDarkThemeCompat()) SettingsMetrics.ColorsDark.warning
        else SettingsMetrics.ColorsLight.warning

    /**
     * 恢复本页默认行（叶子页规范 §五）：每页首行，只重置本页
     * （抄 BambooIME PrefRestore + QQ 自定义短语设置同构做法，
     * 不做全局恢复出厂）。点行弹二次确认（“只重置本页，其他页不动”），
     * 确认才调 [onRestore]。
     */
    @Composable
    fun RestoreDefaultsRow(
        onRestore: () -> Unit,
        title: String? = null,
        subtitle: String? = null,
    ) {
        var showConfirm by remember { mutableStateOf(false) }
        val rowTitle = title ?: stringResource(R.string.settings_restore_page)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .rowAnchor(rowTitle)
                .clickable { showConfirm = true }
                .padding(vertical = SettingsMetrics.Spacing.rowVerticalPadding),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = rowTitle,
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    text = subtitle ?: stringResource(R.string.settings_restore_page_desc),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(SettingsMetrics.Spacing.rowGap))
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(SettingsMetrics.Spacing.rowIconSize),
            )
        }
        if (showConfirm) {
            SettingsConfirmDialog(
                onDismissRequest = { showConfirm = false },
                title = rowTitle,
                text = stringResource(R.string.settings_restore_page_desc),
                confirmText = stringResource(R.string.settings_restore_page_confirm),
                onConfirm = {
                    showConfirm = false
                    onRestore()
                },
                dismissText = stringResource(R.string.cancel),
                confirmColor = MaterialTheme.colorScheme.error,
            )
        }
    }

    /**
     * 组导航行（叶子页规范 §五）：长配置页先出分节链接页
     * （抄 boomker 拼音 sectionNavigation）；未入节的选项自动进末尾
     * “其他”兜底节，新项不被静默丢弃。标题＋副标题＋›，点行进分节。
     */
    @Composable
    fun SectionNavRow(
        title: String,
        onClick: () -> Unit,
        subtitle: String? = null,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .rowAnchor(title)
                .padding(vertical = SettingsMetrics.Spacing.navRowVerticalPadding),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    fontSize = SettingsMetrics.Type.rowTitleSize,
                    lineHeight = SettingsMetrics.Type.rowTitleLineHeight,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle != null) {
                    Spacer(Modifier.height(SettingsMetrics.Spacing.gapExtraSmall))
                    Text(
                        text = subtitle,
                        fontSize = SettingsMetrics.Type.navRowSubtitleSize,
                        lineHeight = SettingsMetrics.Type.rowSubtitleLineHeight,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.width(SettingsMetrics.Spacing.rowGap))
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(SettingsMetrics.Spacing.rowIconSize),
            )
        }
    }

    /**
     * 分节链接卡（叶子页规范 §五 SectionNavRow）：长配置页页顶出
     * 一组 SectionNavRow，列出本页各节；点一行滚动到对应节（调用方
     * 用 LazyColumn 的 scrollToItem / animateScrollToItem 跳转，不走
     * 搜索定位的 focusTitle）。未入节的选项由调用方归入末尾“其他”节。
     */
    data class SectionNavEntry(
        val key: String,
        val title: String,
        val subtitle: String? = null,
    )

    @Composable
    fun SectionNavCard(
        entries: List<SectionNavEntry>,
        onSelect: (Int) -> Unit,
    ) {
        GroupCard {
            entries.forEachIndexed { index, entry ->
                SectionNavRow(
                    title = entry.title,
                    subtitle = entry.subtitle,
                    onClick = { onSelect(index) },
                )
            }
        }
    }

    /**
     * 皮肤卡（叶子页规范 §四.4，收编 BuiltinThemeCard）：
     * 卡面莫奈色、圆角 large 20dp；激活态 2dp 主色边框＋左上角 20dp
     * 圆形主色徽章＋14dp 白色勾；未激活 1dp outline 边框；名称 14sp
     * Medium 单行省略。点按即切。预览用通用示意行只呈现配色，
     * 不接真实键盘渲染。皮肤卡是允许轻阴影的“可点性”暗示处之一，
     * 由 Impeccable 评审逐处定夺，本处先用 0 elevation（莫奈卡面区分层级）。
     */
    @Composable
    fun SkinCard(
        theme: KeyboardTheme,
        isActive: Boolean,
        enabled: Boolean,
        onClick: () -> Unit,
        modifier: Modifier = Modifier,
        label: String? = null,
    ) {
        val borderColor = if (isActive) MaterialTheme.colorScheme.primary
        else MaterialTheme.colorScheme.outline
        Box(
            modifier = modifier
                .clip(MaterialTheme.shapes.large)
                .background(LocalMonetCardColor.current)
                .border(
                    width = if (isActive) SettingsMetrics.Spacing.gapExtraSmall
                    else SettingsMetrics.Spacing.hairline,
                    color = borderColor,
                    shape = MaterialTheme.shapes.large,
                )
                .clickable(enabled = enabled, onClick = onClick),
        ) {
            Column(
                modifier = Modifier.padding(SettingsMetrics.Spacing.touchSpacing),
            ) {
                Box {
                    SkinMiniPreview(
                        palette = miniPreviewPalette(theme.colors),
                        layoutRows = genericPreviewRows(),
                    )
                    if (isActive) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(SettingsMetrics.Spacing.gapSmall)
                                .size(SettingsMetrics.Spacing.skinCheckBadgeSize)
                                .background(MaterialTheme.colorScheme.primary, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Filled.Check,
                                contentDescription = stringResource(R.string.skin_lib_active),
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(SettingsMetrics.Spacing.skinCheckBadgeIconSize),
                            )
                        }
                    }
                }
                Text(
                    label ?: theme.name,
                    fontWeight = FontWeight.Medium,
                    fontSize = SettingsMetrics.Type.rowSubtitleSize,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = SettingsMetrics.Spacing.gapMedium),
                )
            }
        }
    }

}
