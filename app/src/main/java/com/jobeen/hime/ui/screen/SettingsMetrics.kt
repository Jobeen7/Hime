package com.jobeen.hime.ui.screen

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jobeen.hime.ui.theme.AccentBlueDark
import com.jobeen.hime.ui.theme.AccentBlueLight
import com.jobeen.hime.ui.theme.BackgroundDark
import com.jobeen.hime.ui.theme.BackgroundLight
import com.jobeen.hime.ui.theme.ErrorDark
import com.jobeen.hime.ui.theme.ErrorLight
import com.jobeen.hime.ui.theme.OnBackgroundDark
import com.jobeen.hime.ui.theme.OnBackgroundLight
import com.jobeen.hime.ui.theme.OnErrorDark
import com.jobeen.hime.ui.theme.OnErrorLight
import com.jobeen.hime.ui.theme.OnPrimaryDark
import com.jobeen.hime.ui.theme.OnPrimaryLight
import com.jobeen.hime.ui.theme.OnSecondaryDark
import com.jobeen.hime.ui.theme.OnSecondaryLight
import com.jobeen.hime.ui.theme.OnSecondaryTeal
import com.jobeen.hime.ui.theme.OnSurfaceDark
import com.jobeen.hime.ui.theme.OnSurfaceLight
import com.jobeen.hime.ui.theme.OnSurfaceVariantDark
import com.jobeen.hime.ui.theme.OnSurfaceVariantLight
import com.jobeen.hime.ui.theme.OutlineVariantDark
import com.jobeen.hime.ui.theme.OutlineVariantLight
import com.jobeen.hime.ui.theme.PrimaryDark
import com.jobeen.hime.ui.theme.PrimaryLight
import com.jobeen.hime.ui.theme.RingDark
import com.jobeen.hime.ui.theme.RingLight
import com.jobeen.hime.ui.theme.SecondaryDark
import com.jobeen.hime.ui.theme.SecondaryLight
import com.jobeen.hime.ui.theme.SecondaryTeal
import com.jobeen.hime.ui.theme.SurfaceDark
import com.jobeen.hime.ui.theme.SurfaceLight
import com.jobeen.hime.ui.theme.SurfaceVariantDark
import com.jobeen.hime.ui.theme.SurfaceVariantLight
import com.jobeen.hime.ui.theme.TertiaryContainerDark
import com.jobeen.hime.ui.theme.TertiaryContainerLight
import com.jobeen.hime.ui.theme.WarningDark
import com.jobeen.hime.ui.theme.WarningLight

/**
 * 设置页设计 token 冻结值（2026-12-01，第一段施工：token 冻结）。
 *
 * 来源：统一方案 `hime-unified-ui-scheme.md` §3（UI UX Pro Max 聚合方案：
 * 风格 No.76 + 配色 No.36/No.16 + 字体 No.65/No.25）与叶子页控件规范
 * `leaf-component-design-spec.md` §一/§七；方案 §5.1 的 11 项待定已全部定案，
 * 定案与理由见本文件各 token 注释与统一方案 §5.1 末尾「定案（2026-12-01）」。
 *
 * 规则：页内一律引用此处 token，不许出现字面量 `N.dp` / `N.sp` /
 * `Color(0xFF…)`；`Theme.kt` / `Color.kt` / `Type.kt` 只提供 M3 语义色与
 * type scale，本文件是设置页专用的度量与语义 token 唯一来源。
 *
 * 位置：放在 `ui/screen/`（与 `ScreenComponent` 同目录），不放 `ui/theme/`——
 * `ui/theme/` 只放全应用 M3 主题（配色方案 / type scale / shapes），
 * 本文件是设置页专用的度量层，由 `ScreenComponent` 与各叶子页消费。
 */
object SettingsMetrics {

    /** 颜色 token：浅色（配色 No.36 全套 + No.16 次要青，见统一方案 §3.1）。 */
    object ColorsLight {
        val primary: Color = PrimaryLight // 主色 #0F766E
        val onPrimary: Color = OnPrimaryLight // 主色上文字 #FFFFFF（5.47:1）
        val secondaryTeal: Color = SecondaryLight // 次青 #14B8A6
        val onSecondaryTeal: Color = OnSecondaryLight // 次青上文字 #0F172A
        val accentBlue: Color = AccentBlueLight // 信息/链接蓝 #0369A1
        val background: Color = BackgroundLight // 页底 #F0FDFA（非纯白）
        val onBackground: Color = OnBackgroundLight // 正文 #134E4A（9.09:1）
        val surface: Color = SurfaceLight // 卡面 #FFFFFF
        val onSurface: Color = OnSurfaceLight // 卡上正文 #134E4A
        val muted: Color = SurfaceVariantLight // 选中/弱底 #E8F0F3
        val onSurfaceVariant: Color = OnSurfaceVariantLight // 副标题 #475569（7.58:1）
        val border: Color = OutlineVariantLight // 边框 #99F6E4
        val error: Color = ErrorLight // 错误 #DC2626（白字 4.83:1）
        val onError: Color = OnErrorLight // 错误上文字 #FFFFFF
        val ring: Color = RingLight // 焦点环 #0F766E
        // 次要青（hover / 按下 / 次要强调，No.16 Primary）：#0D9488 上不许放白字。
        val secondaryTealDeep: Color = SecondaryTeal
        val onSecondaryTealDeep: Color = OnSecondaryTeal // #000000（5.61:1）
        // 警告色（定案②）：仓库无警告色字段；取 amber-700 文字色 #B45309
        //（在 #F0FDFA 上 4.81:1、在卡面 #FFFFFF 上 5.02:1，均达标），
        // 警告容器沿用现有 tertiaryContainer（WarningCard 已在用）。
        val warning: Color = WarningLight
        val warningContainer: Color = TertiaryContainerLight
    }

    /** 颜色 token：深色（按统一方案 §3.2 `color-dark-mode` 规则派生，定案③④）。 */
    object ColorsDark {
        val primary: Color = PrimaryDark // 深主色 #2DD4BF（定案④，仓库已有值）
        val onPrimary: Color = OnPrimaryDark // 深主色上文字 #134E4A（5.09:1）
        val secondaryTeal: Color = SecondaryDark // 深次青 #14B8A6（深底上 7.17:1）
        val onSecondaryTeal: Color = OnSecondaryDark // #0F172A
        // 深信息蓝（定案③附带）：#0369A1 在深底仅 3.01:1 不达标，
        // 按 tonal 提亮规则取 #38BDF8（深底上 8.33:1）。
        val accentBlue: Color = AccentBlueDark
        val background: Color = BackgroundDark // 深页底 #121917（沿用现有值）
        val onBackground: Color = OnBackgroundDark // 深正文 #E4EFED（15.18:1）
        val surface: Color = SurfaceDark // 深卡面 #1F2624（沿用现有值）
        val onSurface: Color = OnSurfaceDark // 深卡上正文 #E4EFED
        val muted: Color = SurfaceVariantDark // 深弱底 #2A3331
        val onSurfaceVariant: Color = OnSurfaceVariantDark // 深副标题 #B5C5C2（8.62:1）
        val border: Color = OutlineVariantDark // 深边框 #2A3331
        val error: Color = ErrorDark // 深错误 #FFB4AB（深底上 10.51:1，沿用现有值）
        val onError: Color = OnErrorDark // #690005
        val ring: Color = RingDark // 深焦点环 #2DD4BF
        val secondaryTealDeep: Color = SecondaryTeal // #0D9488
        val onSecondaryTealDeep: Color = OnSecondaryTeal // #000000
        val warning: Color = WarningDark // 深警告 #FBBF24（深底上 10.69:1）
        val warningContainer: Color = TertiaryContainerDark
    }

    /** 字号层级 token（字体 No.65 MD3 type scale，见统一方案 §3.3）。 */
    object Type {
        val topBarTitleSize: TextUnit = 22.sp // 顶栏标题 Title Large 22sp/500/28sp
        val topBarTitleWeight: FontWeight = FontWeight.Medium
        val topBarTitleLineHeight: TextUnit = 28.sp
        val rowTitleSize: TextUnit = 16.sp // 行标题 Body Large 16sp/400/24sp
        val rowTitleWeight: FontWeight = FontWeight.Normal
        val rowTitleLineHeight: TextUnit = 24.sp
        // 行副标题（定案⑦）：保留 14sp/400——14sp 是 Android 偏好设置副标题
        // 标准档（ScreenComponent 既有注释依据），#475569 在白卡上 7.58:1；
        // 改 16sp 会与行标题同级、层级消失。
        val rowSubtitleSize: TextUnit = 14.sp
        val rowSubtitleWeight: FontWeight = FontWeight.Normal
        val rowSubtitleLineHeight: TextUnit = 20.sp
        // 组标题（定案⑥）：取 Label Medium 原文 12sp/500/16sp，不取自造 13sp Bold；
        // #0F766E 在卡面 #FFFFFF 上 5.47:1，达标。
        val groupTitleSize: TextUnit = 12.sp
        val groupTitleWeight: FontWeight = FontWeight.Medium
        val groupTitleLineHeight: TextUnit = 16.sp
        // 弹窗内大值（定案⑤）：取 Headline Large 原文 32sp/500/40sp，
        // 不取 22 与 32 之间无出处的 28sp。
        val dialogLargeValueSize: TextUnit = 32.sp
        val dialogLargeValueWeight: FontWeight = FontWeight.Medium
        val dialogLargeValueLineHeight: TextUnit = 40.sp
        // 备用大标题（No.65 Display Large 56sp/400/64sp）与 Headline Large。
        val displayLargeSize: TextUnit = 56.sp
        val displayLargeWeight: FontWeight = FontWeight.Normal
        val displayLargeLineHeight: TextUnit = 64.sp
        // 按钮与标签字距（No.65 原文 0.1px）；字重上限 700（No.65 原文）。
        val buttonLetterSpacing: TextUnit = 0.1.sp
        val maxFontWeight: Int = 700
        // 步进器值（叶子页规范 §四.3）：20sp Medium，现有值，仓库无对应档（定案⑩）。
        val stepperValueSize: TextUnit = 20.sp
        val stepperValueWeight: FontWeight = FontWeight.Medium
        // 导航行副标题（叶子页规范 §一）：13sp，现有值，保留（与组标题 12sp 不同档）。
        val navRowSubtitleSize: TextUnit = 13.sp
    }

    /** 间距与圆角 token（统一方案 §3.4 + 叶子页规范 §七.1）。 */
    object Spacing {
        val pageMargin: Dp = 16.dp // 页边距
        val groupSpacing: Dp = 20.dp // 组间距（卡后间距）
        val cardHorizontalPadding: Dp = 16.dp // 卡内横向留白
        val cardVerticalPadding: Dp = 8.dp // 卡内纵向留白
        // 组标题与卡间距（定案⑧）：取 8dp——指南 No.23 下限 8px，6dp 低于下限。
        val groupTitleToCardSpacing: Dp = 8.dp
        val rowVerticalPadding: Dp = 12.dp // 行纵向留白（导航行 14dp）
        val navRowVerticalPadding: Dp = 14.dp
        val rowMinHeight: Dp = 48.dp // 行最小高
        val touchTarget: Dp = 48.dp // 最小触摸目标（指南 No.22，Android 48dp）
        val touchSpacing: Dp = 8.dp // 触摸目标最小间距（指南 No.23）
        // 间隙 token（第二段收编新增）：字面量 dp 只许出现在这里。
        // 语义缺口补齐——行内小间隙按 4dp 网格分档，值与原字面量逐一对齐，
        // 不改任何一处实际间距，只换引用来源。
        val gapExtraSmall: Dp = 2.dp // 行内 2dp 间隙（标题／副标题行距等）
        val gapTiny: Dp = 3.dp // 拖动手柄圆点间距
        val gapSmall: Dp = 4.dp // 行内 4dp 间隙
        val gapMedium: Dp = 6.dp // 行内 6dp 间隙
        val gapLarge: Dp = 10.dp // 行内 10dp 间隙
        val gapExtraLarge: Dp = 14.dp // 行内 14dp 间隙
        val rowGap: Dp = 12.dp // 行内 12dp 间隙（标题与尾部控件间距等）
        val dialogPadding: Dp = 24.dp // 对话框横向内边距
        val rowIndent: Dp = 72.dp // 嵌套行缩进（图标列宽＋间隙）
        val hairline: Dp = 1.dp // 细边框线宽（卡片未激活边框、色板描边）
        val hairlineThick: Dp = 1.5.dp // 加粗细边框（方案列表勾选圆圈描边）
        // 圆角小档（第二段收编新增，值照搬原字面量）：2/3/6dp 均低于
        // 4dp 网格下限，仅用于既有小圆角（徽章／键帽／预览条），新代码
        // 优先用 radiusExtraSmall(4dp) 及以上，待 Impeccable 评审再收。
        val radiusMinimal: Dp = 2.dp
        val radiusTiny: Dp = 3.dp
        val radiusCompact: Dp = 6.dp
        // 紧凑尺寸（第二段收编新增，值照搬原字面量）。
        val compactHeight: Dp = 18.dp // 紧凑条高（编辑器拖动条／迷你键盘键高）
        val compactRowHeight: Dp = 44.dp // 紧凑行高（布局键预览行／编辑器行）
        val smallIconSize: Dp = 16.dp // 小图标（方案列表勾选图标）
        val mediumIconSize: Dp = 22.dp // 中图标（方案更新状态图标）
        val dragHandleBoxSize: Dp = 28.dp // 方案列表拖动手柄框
        val heroCardVerticalPadding: Dp = 28.dp // 关于页 Hero 卡纵向内边距
        val aboutLogoSize: Dp = 100.dp // 关于页 Logo 尺寸
        val checkImageSize: Dp = 72.dp // 皮肤切换确认图尺寸
        val sectionPadding: Dp = 32.dp // 空状态／内容区纵向留白
        val groupRowMinHeight: Dp = 68.dp // 首页组行最小高（两行行高＋留白）
        val statLabelWidth: Dp = 76.dp // 统计页标签列宽
        val fabBaseSize: Dp = 60.dp // 首页 FAB 基础尺寸（缩放基准）
        val fabActionSize: Dp = 52.dp // 首页 FAB 扇出动作钮尺寸
        val fabProgressSize: Dp = 26.dp // 首页 FAB 运行态进度弧尺寸
        val fabGlyphSize: Dp = 32.dp // 首页 FAB 字形尺寸
        val cardRadius: Dp = 20.dp // 卡片圆角 large（Style No.76 容器半径 16–28 内）
        val searchRadius: Dp = 28.dp // 搜索框圆角（容器半径上限）
        val pillRadius: Dp = 999.dp // 按钮 / chips 圆角 pill
        // 圆角 4/8/12dp 三档（定案⑨）：保留——它们是控件内层半径
        //（输入框、活色板、徽章），按 r = R − p 公式由外层 20/28dp 派生，
        // 4dp 网格下限 4dp；删掉会逼各页自造半径。
        val radiusExtraSmall: Dp = 4.dp
        val radiusSmall: Dp = 8.dp
        val radiusMedium: Dp = 12.dp
        // 嵌套圆角（Vibe Design Tips 004）：内层半径 r = 外层半径 R − 内边距 p，
        // 不低于 4dp；胶囊 / 圆形除外。
        fun nestedRadius(outerRadius: Dp, padding: Dp): Dp =
            (outerRadius - padding).coerceAtLeast(radiusExtraSmall)
        // 叶子页规范 §七.1 新增项（定案⑩：全部保留现有值，仓库无对应尺寸）。
        val sliderHeight: Dp = 48.dp // 弹窗内滑杆高
        val stepperButtonSize: Dp = 48.dp // 步进器 ± 按钮
        val stepperValueMinWidth: Dp = 48.dp // 步进器值区最小宽
        val numberInputWidth: Dp = 96.dp // 数字输入框宽
        val swatchWidth: Dp = 52.dp // 活色板宽（松烟做法）
        val swatchHeight: Dp = 34.dp // 活色板高
        val segmentHeight: Dp = 40.dp // 分段单段高
        val rowIconSize: Dp = 20.dp // 导航行／行尾图标尺寸
        val fabSize: Dp = 56.dp // 首页 FAB 星芒钮尺寸
        val dragHandleSize: Dp = 24.dp // 拖动手柄（触摸区 48dp）
        val skinCardRadius: Dp = 20.dp // 皮肤卡片圆角（large）
        val skinCheckBadgeSize: Dp = 20.dp // 皮肤激活徽章（勾 14dp）
        val skinCheckBadgeIconSize: Dp = 14.dp
        val dialogMaxHeight: Dp = 320.dp // 单选弹窗最高
    }

    /** 动效 token（Style No.76 + 叶子页规范 §三.7）。 */
    object Motion {
        // 强调缓动（Style No.76 原文 Easing.bezier(0.2,0,0,1)）。
        val emphasizedEasing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
        // 状态层按压遮罩（Style No.76 原文 pressed overlays 10–15% opacity）。
        val stateLayerPressedAlphaMin: Float = 0.10f
        val stateLayerPressedAlphaMax: Float = 0.15f
        // 动效时长（定案⑪）：仓库无时长数值，保留现有值——状态变化
        // 100–200ms tween/easeOut（取中值 150ms）、对话框进场 150–200ms
        //（取中值 175ms）、页间 300ms 推入只定一种；尊重系统动画开关。
        const val stateChangeDurationMs: Int = 150 // 范围 100–200ms
        const val dialogEnterDurationMs: Int = 175 // 范围 150–200ms
        const val pageTransitionDurationMs: Int = 300
        // 拖拽落位回弹（叶子页规范 §四.9）：200–300ms，取中值 250ms。
        const val reorderSettleDurationMs: Int = 250
    }

    /**
     * HeroUI 语言补充（v2 设计图已定的 HeroUI 语言，须落成 token）。
     * 与统一方案的关系：HeroUI 是 v2 设计图的视觉语言（扁平白卡体系），
     * 与 Style No.76 的容器圆角 16–28dp 同区间；此处 token 只用于
     * HeroUI 形态的卡片 / 分段 / 滑杆，标准设置卡仍用 [Spacing.cardRadius] 20dp。
     */
    object HeroUi {
        val nearWhiteBackground: Color = Color(0xFFFAFAFA) // 近白底
        val cardBorder: Color = Color(0xFFE4E4E7) // 卡片细边框
        val cardRadius: Dp = 16.dp // 卡片 16dp 圆角 + 细边框 + 淡影
        val cardElevation: Dp = 1.dp // 淡影（ambient only，无硬阴影）
        // 浮片式分段：选中态为白片 + 淡影（未选段透明底）。
        val segmentedSelectedBackground: Color = Color(0xFFFFFFFF)
        val segmentedSelectedElevation: Dp = 1.dp
        // 滑杆：轨道 8dp + 滑块 16dp 白圆点描边 + 数值外置（不叠在滑杆上）。
        val sliderTrackHeight: Dp = 8.dp
        val sliderThumbDiameter: Dp = 16.dp
        val sliderThumbBackground: Color = Color(0xFFFFFFFF)
        const val sliderValueOutside: Boolean = true
    }

    /**
     * 遗留定色（第二段收编新增）：值照搬原字面量，不改视觉，只收进 token。
     * 均为用户指定或编辑器画布定色，不属于 No.36 配色体系，待 Impeccable
     * 评审再定去留；新代码不许再引此类定色。
     */
    object Legacy {
        // 首页 FAB 星芒钮底色与字形色（MainScreen，用户指定配色）。
        val fabBackground: Color = Color(0xFF54A0B8)
        val fabGlyph: Color = Color(0xFFDBD9C5)
        // 主题编辑器预览画布底色与自证行文字色（ThemeEditorScreen，
        // 预览区是有意深色画布，不跟随系统深浅）。
        val editorPreviewCanvas: Color = Color(0xFF22262B)
        val editorPreviewSummary: Color = Color(0xFFB9BEC7)
        // 主题编辑器颜色行：未设色时的占位填充与描边（白 20%／27% 透明）。
        val editorColorUnsetFill: Color = Color(0x33FFFFFF)
        val editorColorUnsetBorder: Color = Color(0x44FFFFFF)
    }
}
