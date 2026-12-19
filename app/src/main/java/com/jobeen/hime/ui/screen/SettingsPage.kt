// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.jobeen.hime.R
import com.jobeen.hime.ui.theme.prism.GlassStyle
import com.jobeen.hime.ui.theme.prism.GlassSurface
import com.jobeen.hime.ui.theme.prism.LocalGlassBackdrop
import com.jobeen.hime.ui.theme.prism.PrismBackButton
import com.jobeen.hime.ui.theme.prism.PrismBackdrop
import com.jobeen.hime.ui.theme.prism.PrismCorner
import com.jobeen.hime.ui.theme.prism.PrismMetrics
import com.jobeen.hime.ui.theme.prism.PrismMotion
import com.jobeen.hime.ui.theme.prism.PrismTextButton
import com.jobeen.hime.ui.theme.prism.prismColors
import com.jobeen.hime.ui.theme.prism.rememberLifecycleGatedLayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 行定位注册表：通用渲染器的搜索定位用。
 * 行组件在布局时把标题→根坐标 Y 登记进来；页脚手架按标题滚动到该行。
 * 标题重复时取最靠上的一行（最小 Y，即同页第一行）：每行布局变化
 * （如滚动）都会重登记，只比大小、不比先后，故滚动时仍跟住第一行；
 * 标题不在本页时定位静默放弃。
 */
class RowAnchorRegistry {
    val offsets = mutableStateMapOf<String, Float>()
    var columnY by mutableStateOf(0f)

    /** 登记一行：同标题只留最小 Y（第一行），后登记的重名行不覆盖。 */
    fun record(title: String, y: Float) {
        val prev = offsets[title]
        if (prev == null || y < prev) offsets[title] = y
    }
}

val LocalRowAnchors = compositionLocalOf<RowAnchorRegistry?> { null }

/** 行定位锚点：无脚手架提供注册表时为空操作，可安全用在任何行上。 */
fun Modifier.rowAnchor(title: String): Modifier = composed {
    val registry = LocalRowAnchors.current
    if (registry == null) {
        this
    } else {
        onGloballyPositioned { coords: LayoutCoordinates ->
            registry.record(title, coords.positionInRoot().y)
        }
    }
}

/**
 * 跨页定位请求：搜索页设置后打开目标页，目标页脚手架首次组合时消费一次。
 * 尽力而为：进程重建、标题不在本页时静默放弃，不报错、不阻塞。
 * 隐藏项的键也要消费掉：目标行被条件隐藏时不把键留给下一页，
 * 否则下次进页会误滚（键消费规则）。
 */
object PendingFocus {
    var title: String? = null

    /** 目标行所在分段标题：目标行不显示时退而定位到分段；与 title 一起消费。 */
    var sectionTitle: String? = null

    /** 一次取走标题与分段（两者一起清掉，不残留）。 */
    fun consume(): Pair<String?, String?> =
        (title to sectionTitle).also { title = null; sectionTitle = null }
}


/**
 * 底栏占位高度：悬浮 21 + 62 + 21＝104（本地模型版 HimeDock 的
 * SettingsDockReserve 同值同口径），内容列表按它留底部安全区，
 * 保证滚到底时最后一行能露在浮动底栏之上。本文件自带一份私有值，
 * 不依赖底栏文件是否已入树；底栏高度若改，两处须同步。
 */
private val ScaffoldDockReserve = 104.dp

/**
 * 页面玻璃根：极光背景 + 背板录制 + 向下提供 [LocalGlassBackdrop]。
 *
 * 结构（本地模型版 SettingsPage.GlassPageRoot，与 Jime 的 Activity 根同构）：
 * ```
 * Box {                                  // 极光与内容同层
 *   Box(layerBackdrop(backdrop)) {       // 只录极光，不能录到玻璃面板
 *     PrismBackdrop()
 *   }
 *   CompositionLocalProvider(LocalGlassBackdrop provides backdrop) {
 *     content()                          // 卡片采样这块背板
 *   }
 * }
 * ```
 * 录制子树里若包含玻璃面板，RenderNode 会自引用，libhwui 直接 SIGSEGV，
 * 所以极光必须单独包一层、作为内容的兄弟节点。
 *
 * 已在外层玻璃根里（Activity 包一层、页面脚手架又包一层）就复用外层背板，
 * 不再自建：嵌套各自建一份 LayerBackdrop 费显存，内层极光还会盖掉外层。
 * 但结构必须恒定、只条件性地多一个极光兄弟节点：外层背板是
 * lifecycle-gated 的（onStop 释放、onStart 重建），若用
 * `if (outer != null) { content(); return }` 分支，返回页面时条件翻转，
 * content() 落到另一个组合分支，整棵页面子树销毁重建（滚动位置、
 * 页签状态全归零）。
 */
@Composable
fun GlassPageRoot(content: @Composable () -> Unit) {
    val outer = LocalGlassBackdrop.current
    val own = if (outer == null) rememberLifecycleGatedLayerBackdrop() else null
    val effective = outer ?: own
    Box(Modifier.fillMaxSize()) {
        if (own != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .layerBackdrop(own),
            ) {
                PrismBackdrop()
            }
        }
        CompositionLocalProvider(LocalGlassBackdrop provides effective) {
            content()
        }
    }
}

/**
 * 通用设置页脚手架：所有设置页共用同一结构，不再各写 Scaffold。
 * 顶栏＝返回＋标题＋可选操作；内容＝纵向滚动列，左右 16dp 页边距；
 * focusTitle（或 PendingFocus）命中时滚动定位到该标题行；目标行
 * 不显示（被条件隐藏）时退而定位到 focusSectionTitle 所在分段。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsPageScaffold(
    title: String,
    onBack: () -> Unit,
    actions: @Composable RowScope.() -> Unit = {},
    focusTitle: String? = null,
    focusSectionTitle: String? = null,
    /**
     * 页根浮层（玻璃菜单要铺满整页：塞进顶栏 actions 只占一条布局高度，
     * 且遮罩盖不住内容）。浮层挂在页面根 Box 上、Scaffold 之上。
     */
    overlay: @Composable BoxScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    val scrollState = rememberScrollState()
    var scrollPageTitle by rememberSaveable { mutableStateOf(title) }
    LaunchedEffect(title) {
        if (scrollPageTitle != title) {
            scrollState.scrollTo(0)
            scrollPageTitle = title
        }
    }
    val registry = remember { RowAnchorRegistry() }
    val (pendingTitle, pendingSection) = remember { PendingFocus.consume() }
    val targetTitle = focusTitle ?: pendingTitle
    val targetSection = focusSectionTitle ?: pendingSection
    GlassPageRoot {
        Box(Modifier.fillMaxSize()) {
            Scaffold(
                // 透明底：让极光背景从下面透上来，玻璃卡才有东西可折射。
                containerColor = Color.Transparent,
                topBar = {
                    CenterAlignedTopAppBar(
                        title = {
                            Text(
                                text = title,
                                // 居中小标题 17sp 半粗（barFontSize，Jime 同口径），
                                // 不是安卓式大标题。
                                fontSize = ScreenComponent.barFontSize,
                                fontWeight = FontWeight.SemiBold,
                                color = prismColors.label,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        // 返回是 38dp 圆形玻璃钮 + 自绘细箭头（PrismBackButton），
                        // 不是 Material 的裸回退箭头；左缩 12dp（+ 顶栏自带 4dp
                        // ＝16dp）与卡片左沿对齐。
                        navigationIcon = {
                            Box(Modifier.padding(start = 12.dp)) {
                                PrismBackButton(
                                    contentDescription = stringResource(R.string.back),
                                    onClick = onBack,
                                )
                            }
                        },
                        // 动作槽统一补 12dp 右内边距（＋顶栏自带 4dp＝16dp），
                        // 让圆钮右缘、卡片右边框、玻璃菜单右缘三者同线；
                        // 逐页在按钮上补 padding 会漏（48dp 命中区的页面）。
                        actions = {
                            Row(
                                modifier = Modifier.padding(end = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                content = actions,
                            )
                        },
                        // 顶栏不设背景，透出极光底；滚动后 M3 会切到
                        // scrolledContainerColor（默认不透明），一并置透明，
                        // 否则顶栏会盖出一条深色带、切断极光。
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = Color.Transparent,
                            scrolledContainerColor = Color.Transparent,
                        ),
                    )
                },
            ) { padding ->
                // Scaffold 的 containerColor 是透明色，M3 由它推导 contentColor
                // 时匹配不到角色，LocalContentColor 会退回默认黑——深色极光上
                // 没显式写 color 的 Text 全黑不可见。这里把内容色钉成
                // onSurface；玻璃卡内部仍会各自覆盖。
                CompositionLocalProvider(
                    LocalRowAnchors provides registry,
                    LocalContentColor provides prismColors.label,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(padding)
                            .imePadding()
                            .verticalScroll(scrollState)
                            .padding(horizontal = PrismMetrics.listMarginCompact)
                            // 底栏浮在内容之上（列表从玻璃下面滚过去，玻璃才有
                            // 东西可折射）；只留尾部安全区，滚到底最后一行
                            // 能露在底栏之上。
                            .padding(top = PrismMetrics.appBarContentGap, bottom = ScaffoldDockReserve)
                            .onGloballyPositioned { coords: LayoutCoordinates ->
                                registry.columnY = coords.positionInRoot().y
                            },
                        content = content,
                    )
                }
            LaunchedEffect(targetTitle) {
            val wanted = targetTitle ?: return@LaunchedEffect
            val absoluteY = withTimeoutOrNull(2000) {
                snapshotFlow { registry.offsets[wanted] }.filterNotNull().first()
            } ?: run {
                // 目标行不显示（被条件隐藏）：退而定位到所在分段；
                // 分段标题与目标行同名时第一次等待已覆盖，不再等一次。
                val section = targetSection?.takeIf { it != wanted } ?: return@LaunchedEffect
                withTimeoutOrNull(1000) {
                    snapshotFlow { registry.offsets[section] }.filterNotNull().first()
                }
            } ?: return@LaunchedEffect
                val top = (absoluteY - registry.columnY).toInt().coerceAtLeast(0)
                scrollState.animateScrollTo(top)
            }
            }
            overlay()
        }
    }
}

/**
 * 懒列设置页脚手架：与通用脚手架同一顶栏与页边距，但内容自身滚动
 * （LazyColumn 等懒列不能嵌进纵向滚动列）。搜索定位不适用此类页
 * （仅页级结果，无行级定位），故不提供注册表与定位逻辑。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsPageLazyScaffold(
    title: String,
    onBack: () -> Unit,
    actions: @Composable RowScope.() -> Unit = {},
    /** 页根浮层（玻璃菜单要铺满整页，见 [SettingsPageScaffold]）。 */
    overlay: @Composable BoxScope.() -> Unit = {},
    /**
     * 正文左右页边距。默认 16dp（与设置页一致）；正文自己已经带 16dp
     * 页边距的页面（日志页全文铺满）传 0dp，免得叠成 32dp。
     */
    horizontalPadding: Dp = PrismMetrics.listMarginCompact,
    content: @Composable () -> Unit,
) {
    GlassPageRoot {
        Box(Modifier.fillMaxSize()) {
            Scaffold(
                // 透明底：让极光背景从下面透上来，玻璃卡才有东西可折射。
                containerColor = Color.Transparent,
                topBar = {
                    CenterAlignedTopAppBar(
                        title = {
                            Text(
                                text = title,
                                fontSize = ScreenComponent.barFontSize,
                                fontWeight = FontWeight.SemiBold,
                                color = prismColors.label,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        navigationIcon = {
                            Box(Modifier.padding(start = 12.dp)) {
                                PrismBackButton(
                                    contentDescription = stringResource(R.string.back),
                                    onClick = onBack,
                                )
                            }
                        },
                        // 与 SettingsPageScaffold 同一口径：动作槽补 12dp 右内边距。
                        actions = {
                            Row(
                                modifier = Modifier.padding(end = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                content = actions,
                            )
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = Color.Transparent,
                            scrolledContainerColor = Color.Transparent,
                        ),
                    )
                },
            ) { padding ->
                // 与通用脚手架同理：透明 Scaffold 推导不出内容色，钉 onSurface，
                // 免得深色极光上裸 Text 全黑。
                CompositionLocalProvider(
                    LocalContentColor provides prismColors.label,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(padding)
                            .imePadding()
                            .padding(horizontal = horizontalPadding)
                            // 底栏浮在内容之上，留尾部安全区。
                            .padding(top = PrismMetrics.appBarContentGap, bottom = ScaffoldDockReserve),
                        content = { content() },
                    )
                }
            }
            overlay()
        }
    }
}

/**
 * 父页分类列表（分类迁移）：合并后的父页（输入方案／候选与预测／词库／
 * 工具栏／剪贴板／命令面板／文件）共用的一层列表——一组 GroupCard
 * 内 NavRow，点行开子页；子页自带脚手架，返回即回列表。
 * title 已是解析后的字符串（Activity 内 stringResource 取）。
 */
data class ParentSectionRow(
    val title: String,
    val subtitle: String? = null,
    val onClick: () -> Unit,
)

@Composable
fun ParentSectionList(
    title: String,
    onBack: () -> Unit,
    rows: List<ParentSectionRow>,
) {
    SettingsPageScaffold(
        title = title,
        onBack = onBack,
    ) {
        ScreenComponent.GroupCard {
            rows.forEachIndexed { index, row ->
                ScreenComponent.NavRow(
                    title = row.title,
                    subtitle = row.subtitle,
                    onClick = row.onClick,
                )
                if (index < rows.lastIndex) ScreenComponent.GroupDivider(startInset = 0.dp)
            }
        }
    }
}

/**
 * 对话框操作字：默认主题强调色；传 color 可覆盖（如错误色用于破坏性确认）。 */
data class SettingsDialogAction(
    val text: String,
    val onClick: () -> Unit,
    val color: Color? = null,
    val enabled: Boolean = true,
)

/**
 * 通用设置对话框：玻璃对话框＋玻璃子卡分段＋操作字。
 * 对话框面＝menu 档玻璃、圆角 PrismCorner.alert（34dp），自带极光背板；
 * 分段子卡＝regular 档玻璃、圆角 PrismCorner.listGroup（26dp）；
 * 操作字末位强调色、其余次级色（显式 color 优先）；
 * 3 个及以上操作字左右铺开，2 个及以下靠右。
 * scrollable 为 false 时内容自身滚动（如单选列表自带滚动），默认整框滚动。
 *
 * 内边距分层：标题／说明 24dp；正文由 bodyPadding 决定——外观编辑器
 * 传 12dp，其余对话框保持 24dp；操作字外层 12dp、字间 16dp。
 * containerColor 缺省＝menu 档玻璃；显式传色时以该色相做 tinted 玻璃，
 * 不再是 .11 的实色面。
 */
@Composable
fun SettingsDialog(
    onDismissRequest: () -> Unit,
    title: String,
    description: String? = null,
    sections: List<Pair<String, @Composable () -> Unit>> = emptyList(),
    body: (@Composable () -> Unit)? = null,
    actions: List<SettingsDialogAction>,
    scrollable: Boolean = true,
    bodyPadding: PaddingValues = PaddingValues(horizontal = 24.dp),
    containerColor: Color? = null,
) {
    // 弹窗自绘整屏，才能在弹窗窗口里自己铺一层「可采样的背板」：
    // 跨窗口的 Dialog 采不到主窗口背板，必须在弹窗窗口内重建一份，
    // 极光 + 录制层是玻璃面板的兄弟节点，drawBackdrop 才能真的采到东西。
    // 关闭语义与 .11 一致：返回键／点框外／操作字点按都立即回调，
    // 不播退场延迟——操作字里有不关闭对话框的（滑块「默认值」、校验
    // 留框的保存），统一延迟回调会改掉它们的时序。
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            // 让弹窗窗口也铺满状态栏区域：不设的话状态栏那一条仍显示下层
            // 窗口，弹窗的极光在状态栏底会留下一条横向接缝。
            decorFitsSystemWindows = false,
        ),
    ) {
        val dialogBackdrop = rememberLifecycleGatedLayerBackdrop()
        val dark = prismColors.isDark
        // 进场 404ms（PrismMotion.DialogMs）淡入＋0.98→1 微放大；
        // 减弱动效时只淡入、不缩放。
        val enter = remember { Animatable(0f) }
        LaunchedEffect(Unit) {
            enter.animateTo(
                1f,
                tween(durationMillis = PrismMotion.DialogMs, easing = PrismMotion.EaseOutCubic),
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                // 内容根铺满整个 Dialog 窗口，Dialog 自带的点框外检测
                // 永远触发不了，须自己在外层接点按关闭。
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClickLabel = stringResource(R.string.close),
                ) { onDismissRequest() },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .then(
                        if (dialogBackdrop != null) Modifier.layerBackdrop(dialogBackdrop)
                        else Modifier,
                    ),
            ) {
                PrismBackdrop()
                // 遮罩压到 0.18：太厚会把极光压成一块灰，弹窗里的玻璃
                // 就只剩平色。
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(Color.Black.copy(alpha = 0.18f)),
                )
            }
            CompositionLocalProvider(LocalGlassBackdrop provides dialogBackdrop) {
                GlassSurface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp)
                        // 上限 360dp：手机上留 24dp 边距，平板上不被拉成通栏。
                        .widthIn(max = 360.dp)
                        // 卡内点按只消费、不关闭（不冒泡到外层关闭点按；
                        // 卡内按钮／输入框仍由各自点按先行消费）。
                        .pointerInput(Unit) { detectTapGestures { } }
                        .graphicsLayer {
                            alpha = enter.value
                            val scale = if (PrismMotion.isReducedMotion()) {
                                1f
                            } else {
                                0.98f + 0.02f * enter.value
                            }
                            scaleX = scale
                            scaleY = scale
                        },
                    cornerRadius = PrismCorner.alert,
                    // 对话框＝menu 档：模糊更厚、底色更实，文字压在任意
                    // 背景上都可读。调用方显式传色时以它的色相做 tinted 玻璃
                    // （不再是 .11 的实色面）。
                    style = if (containerColor != null) {
                        GlassStyle.tinted(containerColor, dark)
                    } else {
                        GlassStyle.menu(dark)
                    },
                ) {
                            val scroll = rememberScrollState()
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (scrollable) Modifier.verticalScroll(scroll) else Modifier)
                            .padding(vertical = 20.dp),
                    ) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.headlineSmall,
                            color = prismColors.label,
                            modifier = Modifier.padding(horizontal = 24.dp),
                        )
                        if (description != null) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = description,
                                style = MaterialTheme.typography.bodyMedium,
                                color = prismColors.secondaryLabel,
                                modifier = Modifier.padding(horizontal = 24.dp),
                            )
                        }
                        if (sections.isNotEmpty() || body != null) {
                            Spacer(Modifier.height(16.dp))
                        }
                        sections.forEach { (sectionTitle, sectionContent) ->
                            // 弹窗内分组也用玻璃卡，避免一块不透明 surface 压在糊底下。
                            GlassSurface(
                                modifier = Modifier.padding(horizontal = 24.dp),
                                cornerRadius = PrismCorner.listGroup,
                                style = GlassStyle.regular(dark),
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                ) {
                                    Text(
                                        text = sectionTitle,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = prismColors.label,
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    sectionContent()
                                }
                            }
                            Spacer(Modifier.height(12.dp))
                        }
                        if (body != null) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bodyPadding),
                            ) {
                                body()
                            }
                            Spacer(Modifier.height(16.dp))
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp),
                            horizontalArrangement =
                                if (actions.size >= 3) Arrangement.SpaceBetween
                                else Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            actions.forEachIndexed { index, action ->
                                // PrismTextButton 自身不带横向内边距（相邻间距由
                                // 调用方给），这里补 16dp，否则「取消继续」挤成一坨。
                                if (index > 0) Spacer(Modifier.width(16.dp))
                                PrismTextButton(
                                    text = action.text,
                                    onClick = action.onClick,
                                    enabled = action.enabled,
                                    // 取消等次要动作用次级文字色，最后一个（确定／
                                    // 继续）用强调色；调用方显式给了 color（删除类）
                                    // 时以它为准。
                                    contentColor = action.color ?: if (index == actions.lastIndex) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        prismColors.secondaryLabel
                                    },
                                )
                            }
                            }
                        }
                    }
                }
            }
            }
}

/** 二选确认对话框：标题＋说明文字＋取消／确认操作字（确认可传错误色）。 */
@Composable
fun SettingsConfirmDialog(
    onDismissRequest: () -> Unit,
    title: String,
    text: String,
    confirmText: String,
    onConfirm: () -> Unit,
    dismissText: String? = null,
    onDismiss: (() -> Unit)? = null,
    confirmColor: Color? = null,
) {
    val actions = buildList {
        if (dismissText != null) {
            add(SettingsDialogAction(dismissText, onDismiss ?: onDismissRequest))
        }
        add(SettingsDialogAction(confirmText, onConfirm, confirmColor))
    }
    SettingsDialog(
        onDismissRequest = onDismissRequest,
        title = title,
        body = {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = prismColors.secondaryLabel,
            )
        },
        actions = actions,
    )
}
