// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import androidx.compose.animation.core.EaseOutCubic
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import com.jobeen.hime.R
import com.jobeen.hime.ui.theme.prism.GlassStyle
import com.jobeen.hime.ui.theme.prism.GlassSurface
import com.jobeen.hime.ui.theme.prism.PrismCard
import com.jobeen.hime.ui.theme.prism.PrismChevron
import com.jobeen.hime.ui.theme.prism.PrismCorner
import com.jobeen.hime.ui.theme.prism.PrismMetrics
import com.jobeen.hime.ui.theme.prism.PrismRadio
import com.jobeen.hime.ui.theme.prism.PrismRow
import com.jobeen.hime.ui.theme.prism.PrismRowDivider
import com.jobeen.hime.ui.theme.prism.PrismSectionHeader
import com.jobeen.hime.ui.theme.prism.PrismSlider
import com.jobeen.hime.ui.theme.prism.PrismSwitch
import com.jobeen.hime.ui.theme.prism.prismColors
import com.jobeen.hime.ui.theme.prism.prismType

/**
 * 行按压反馈：缩放 0.96 / 150ms / EaseOutCubic，无 Material 水波。
 * 与 PrismRow 同一手感，供页面组自绘行（非 PrismRow 形态）复用；
 * 缩放作用在整行上，点哪里都是同一处内缩。
 */
@Composable
internal fun Modifier.pressScaleClickable(
    enabled: Boolean = true,
    onClick: () -> Unit,
): Modifier {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.96f else 1f,
        animationSpec = tween(durationMillis = 150, easing = EaseOutCubic),
        label = "row-press-scale",
    )
    return this
        .graphicsLayer {
            scaleX = pressScale
            scaleY = pressScale
        }
        .clickable(
            interactionSource = interaction,
            indication = null,
            enabled = enabled,
            onClick = onClick,
        )
}

object ScreenComponent {
    /**
     * 顶栏页标题：居中小标题 17sp（Jime 两处顶栏同值：页签页与子页
     * 脚手架都是 17sp 半粗；.11 的 22sp 是安卓式大标题）。
     */
    val barFontSize = 17.sp

    /** 行标题：prism body 17sp。 */
    val rowFontSize = 17.sp

    /** 行副标题：prism subheadline 15sp。 */
    val rowSubFontSize = 15.sp

    /**
     * 行间发丝线：0.5dp、separator 色（PrismRowDivider）。
     * [startInset] 相对卡内列的左缘：GroupCard 已提供 24dp 横向留白、
     * 行文字就从列左缘起，故默认 0 与行文字对齐；带图标槽的行要让线
     * 从图标右侧起时传 40dp（24 图标槽 + 16 间距）。
     * .11 此函数是空实现（无分隔线列表），既有调用点现在会画出线。
     */
    @Composable
    fun GroupDivider(startInset: Dp = 0.dp) {
        PrismRowDivider(startInset = startInset)
    }

    @Composable
    fun ProgressButton(progress: Float, extracting: Boolean = false, width: Dp = 72.dp) {
        val fraction = progress.coerceIn(0f, 1f)
        val buttonWidth = if (width > 0.dp) width else 72.dp
        // 强调色玻璃药丸：34dp 高、17dp 圆角，进度用 accent@55% 铺左半
        // （Jime ScreenComponent.ProgressButton 同值）。
        val colors = prismColors
        val accent = MaterialTheme.colorScheme.primary
        GlassSurface(
            modifier = Modifier
                .width(buttonWidth)
                .defaultMinSize(minHeight = 34.dp),
            cornerRadius = 17.dp,
            style = GlassStyle.tinted(accent, colors.isDark),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 34.dp)
                    // 进度条按比例绘制，不参与布局：内层 Box 若用
                    // fillMaxHeight，在 wrap-content 父容器里会取到最大
                    // 约束，把整行撑到满屏高（.11 已修，保留）。
                    .drawBehind {
                        val w = size.width * fraction
                        if (w > 0f) {
                            drawRect(
                                color = accent.copy(alpha = 0.55f),
                                topLeft = Offset.Zero,
                                size = Size(w, size.height),
                            )
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                // 文字走 label：底是 accent@34% 玻璃＋accent@55% 进度，
                // 硬白字浅色未填充段约 1.74:1、深色填充段约 3.04:1；
                // label 浅色约 12:1／7.35:1，深色未填充段约 6.47:1。
                Text(
                    text = "${(fraction * 100).toInt()}%",
                    style = prismType.footnote,
                    color = colors.label,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }

    /**
     * 分组：组标题＋玻璃卡一体（PrismSectionHeader＋GroupCard）。
     * 组标题 13/18 半粗、次级文字色，左缩对齐卡内行文字
     * （页边距 16 + 此处 16 + 组头自带 8 ＝ 40，与行文字同线）；
     * 组间距由组头自带的上间距（PrismMetrics.listSectionGap）承担，
     * 卡后不再留 .11 的 20dp 尾距。
     * [titleColor] 保留只为兼容既有签名（.11 本就未用它上色，
     * 组标题色统一走 prism 次级色）。
     * 组标题同样登记定位锚点：搜索目标行被条件隐藏时，脚手架退而
     * 定位到所在分段（分段标题即本标题）。
     */
    @Composable
    fun SettingsGroup(
        title: String,
        icon: ImageVector? = null,
        titleColor: androidx.compose.ui.graphics.Color = prismColors.label,
        content: @Composable () -> Unit,
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(top = PrismMetrics.listSectionGap)) {
            GroupCard {
                Row(
                    modifier = Modifier.fillMaxWidth().rowAnchor(title).padding(top = 12.dp, bottom = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (icon != null) {
                        Icon(icon, contentDescription = null, tint = titleColor, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(10.dp))
                    }
                    Text(
                        text = title,
                        style = prismType.headline,
                        fontWeight = FontWeight.SemiBold,
                        color = titleColor,
                    )
                }
                content()
                Spacer(Modifier.height(8.dp))
            }
        }
    }

    /**
     * 分组卡片：一张 26dp 圆角液态玻璃卡装多行（PrismCard，regular 档），
     * 卡内纵向 6dp 由 PrismCard 提供，横向 24dp
     * （PrismMetrics.listRowHorizontalPadding）由本卡提供——行自身传
     * horizontalPadding = 0，内缩只算一次；卡内非行内容（文本、输入框、
     * 按钮）也靠这 24dp 不贴边（.11 是 16dp）。
     * 裸卡（无组标题）跟在另一张卡后时调用方须先留组间间距
     * （Spacer 16dp＝PrismMetrics.listSectionGap）：组间距只由组头
     * 承担，裸卡不补间距即与上一卡 0 间距贴合。
     * 例外（P3-10，已定）：主页“设置”组卡（MainScreen）不用 GroupCard，
     * 其 CategoryRow 自带横向留白，套 GroupCard 会再叠一层。
     */
    @Composable
    fun GroupCard(
        modifier: Modifier = Modifier,
        content: @Composable ColumnScope.() -> Unit,
    ) {
        PrismCard(modifier = modifier) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = PrismMetrics.listRowHorizontalPadding),
                content = content,
            )
        }
    }

    /**
     * 导航行：图标（可选）＋标题＋副标题＋尾随 ›（PrismRow：字形槽 24＋
     * 间距 16、单行纵向 15.5／双行 10、最小高 54、按压 0.96/150ms）。
     * 须放在卡片内：横向留白由卡片提供。
     * [trailing] 非空时尾随控件替代 ›（规则页行尾删除按钮）。
     * [subtitleFontFamily] 非空时（规则页正则原文等宽字体）走同尺寸
     * 自绘行：prism 层 PrismRow 暂无此参数，不能把等宽副标题丢掉。
     */
    @Composable
    fun NavRow(
        title: String,
        onClick: () -> Unit,
        icon: ImageVector? = null,
        titleColor: Color = prismColors.label,
        subtitle: String? = null,
        // G04：禁用态（只置灰不隐藏；锁定原因由调用方另给一行）。
        enabled: Boolean = true,
        // G02：副标题字体（规则页正则原文用等宽字体）与行尾附加控件
        // （规则页行尾删除按钮）；默认与原来一致。
        subtitleFontFamily: FontFamily? = null,
        trailing: (@Composable () -> Unit)? = null,
        iconTint: Color = MaterialTheme.colorScheme.primary,
        iconSize: Dp = 22.dp,
    ) {
        if (subtitleFontFamily == null) {
            PrismRow(
                title = title,
                subtitle = subtitle,
                onClick = onClick,
                enabled = enabled,
                titleColor = titleColor,
                trailing = trailing,
                horizontalPadding = 0.dp,
                modifier = Modifier.rowAnchor(title),
                leading = icon?.let { vector ->
                    {
                        Icon(
                            imageVector = vector,
                            contentDescription = null,
                            tint = if (enabled) iconTint else prismColors.tertiaryLabel,
                            modifier = Modifier.size(iconSize),
                        )
                    }
                },
            )
        } else {
            // 与 PrismRow 同尺寸的自绘行，只差副标题字体。
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .rowAnchor(title)
                    .heightIn(min = PrismMetrics.listRowMinHeight)
                    .then(
                        if (enabled) Modifier.pressScaleClickable(onClick = onClick)
                        else Modifier,
                    )
                    .padding(
                        vertical = if (subtitle == null) {
                            PrismMetrics.listRowVerticalPadding
                        } else {
                            PrismMetrics.listTwoLineRowVerticalPadding
                        },
                    )
                    .alpha(if (enabled) 1f else 0.4f),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (icon != null) {
                    Box(
                        modifier = Modifier.width(PrismMetrics.listLeadingSlotWidth),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = if (enabled) iconTint else prismColors.tertiaryLabel,
                            modifier = Modifier.size(iconSize),
                        )
                    }
                    Spacer(Modifier.width(PrismMetrics.listLeadingTitleGap))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = prismType.body,
                        color = titleColor,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (subtitle != null) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = subtitle,
                            style = prismType.subheadline,
                            fontFamily = subtitleFontFamily,
                            color = prismColors.secondaryLabel,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (trailing != null) {
                    Spacer(Modifier.width(12.dp))
                    trailing()
                } else {
                    Spacer(Modifier.width(8.dp))
                    PrismChevron()
                }
            }
        }
    }

    /** 琥珀色警告卡（内容流中的 Inline Alert，非 Banner）：tertiaryContainer 色相的 tinted 玻璃。 */
    @Composable
    fun WarningCard(
        modifier: Modifier = Modifier,
        content: @Composable ColumnScope.() -> Unit,
    ) {
        val dark = prismColors.isDark
        GlassSurface(
            modifier = modifier.fillMaxWidth(),
            cornerRadius = PrismCorner.listGroup,
            style = GlassStyle.tinted(MaterialTheme.colorScheme.tertiaryContainer, dark).copy(
                tint = MaterialTheme.colorScheme.tertiaryContainer
                    .copy(alpha = if (dark) 0.55f else 0.72f),
            ),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = PrismMetrics.listRowHorizontalPadding, vertical = 12.dp),
            ) {
                content()
            }
        }
    }

    /** 错误／失败卡：errorContainer 色相的 tinted 玻璃（与 [WarningCard] 同构）。 */
    @Composable
    fun ErrorCard(
        modifier: Modifier = Modifier,
        content: @Composable ColumnScope.() -> Unit,
    ) {
        val dark = prismColors.isDark
        GlassSurface(
            modifier = modifier.fillMaxWidth(),
            cornerRadius = PrismCorner.listGroup,
            style = GlassStyle.tinted(MaterialTheme.colorScheme.errorContainer, dark).copy(
                tint = MaterialTheme.colorScheme.errorContainer
                    .copy(alpha = if (dark) 0.55f else 0.72f),
            ),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = PrismMetrics.listRowHorizontalPadding, vertical = 12.dp),
            ) {
                content()
            }
        }
    }

    /**
     * 开关行：标题＋一行说明（有则显示）＋右侧 iOS 开关（PrismRow＋
     * PrismSwitch）；须放在卡片内，横向留白由卡片提供。整行可点即
     * 切换（点开关本身亦然，内层点按优先消费，不会双重切换）；
     * enabled＝false 时整行置灰不可点。
     * 注：.11 整行带 Role.Switch 语义，PrismRow 无 role 参数，
     * 该语义暂由开关自身承担（prism 层补 role 后再接回）。
     */
    @Composable
    fun SwitchRow(
        title: String,
        checked: Boolean,
        onCheckedChange: (Boolean) -> Unit,
        enabled: Boolean = true,
        subtitle: String? = null,
    ) {
        PrismRow(
            title = title,
            subtitle = subtitle,
            onClick = { onCheckedChange(!checked) },
            enabled = enabled,
            showChevron = false,
            horizontalPadding = 0.dp,
            modifier = Modifier.rowAnchor(title),
            trailing = {
                PrismSwitch(
                    checked = checked,
                    onCheckedChange = onCheckedChange,
                    enabled = enabled,
                )
            },
        )
    }

    /**
     * 操作行：标题＋副标题＋尾随控件，行本身不可点、无箭头；须放在卡片内。
     * [trailing] 可为 null：纯只读信息行（模型体积、运行状态这类）不传
     * 尾随，传空 lambda 会白留 12dp 槽位。
     */
    @Composable
    fun ActionRow(
        title: String,
        subtitle: String? = null,
        trailing: (@Composable () -> Unit)? = null,
    ) {
        PrismRow(
            title = title,
            subtitle = subtitle,
            onClick = null,
            showChevron = false,
            horizontalPadding = 0.dp,
            modifier = Modifier.rowAnchor(title),
            trailing = trailing,
        )
    }

    /**
     * 滑块行（弹窗形态，2026-11-16 定）：行内只显示标题 16sp＋当前值 14sp 灰色＋›，
     * 点行弹 Dialog 调值（当前值大字＋一条滑块，三钮 默认值／取消／确定）。
     * 拖动即写回 onValueChange（与旧行内滑块一致，行内值实时刷新）；
     * 取消把打开时的原值写回，确定才调 onValueChangeFinished 落盘
     * （如剪贴板上限：拖动只改本地显示，确定才按新上限裁剪历史）。
     * defaultValue＝null 时不显示「默认值」钮（默认值未核实的项不猜）。
     */
    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    fun SliderRow(
        title: String,
        value: Float,
        valueLabel: String,
        range: ClosedFloatingPointRange<Float>,
        onValueChange: (Float) -> Unit,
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
        // 行体交给 PrismRow，尾随＝当前值（subheadline 次级色）＋18dp ›。
        PrismRow(
            title = title,
            onClick = {
                dialogDraft = value
                dialogOriginal = value
                showDialog = true
            },
            enabled = enabled,
            showChevron = false,
            horizontalPadding = 0.dp,
            modifier = Modifier.rowAnchor(title),
            trailing = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = valueLabel,
                        style = prismType.subheadline,
                        color = prismColors.secondaryLabel,
                        maxLines = 1,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    PrismChevron()
                }
            },
        )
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
                            style = prismType.title1,
                            color = prismColors.label,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        // 弹窗内的滑块不接 onValueChangeFinished：
                        // 松手落盘只在点「确定」时做一次，否则取消恢复不了已落盘的中间值。
                        PrismSlider(
                            value = dialogDraft,
                            onValueChange = {
                                dialogDraft = it
                                onValueChange(it)
                            },
                            valueRange = range,
                            steps = steps,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp),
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
     * 重置应用设置二次确认（关于页用）：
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

    /**
     * 选中标记：圆底对勾（皮肤卡／图标行／下拉菜单共用同一标记，
     * 不再各处拼 "✓ " 字符串或散放 Check 图标）。
     */
    @Composable
    fun SelectedCheckBadge(modifier: Modifier = Modifier) {
        Box(
            modifier = modifier
                .size(20.dp)
                .background(MaterialTheme.colorScheme.primary, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Filled.Check,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(14.dp),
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
                        .heightIn(max = 320.dp)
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
                                .padding(vertical = 10.dp, horizontal = 4.dp),
                        ) {
                            PrismRadio(
                                selected = isSelected,
                                onClick = { onSelect(index) },
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = option,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = if (isSelected) FontWeight.Medium else FontWeight.Normal,
                                color = if (isSelected) MaterialTheme.colorScheme.primary
                                else prismColors.label,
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

}
