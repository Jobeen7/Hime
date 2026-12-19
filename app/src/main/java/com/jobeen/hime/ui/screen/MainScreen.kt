package com.jobeen.hime.ui.screen

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Style
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import com.jobeen.hime.ui.AboutActivity
import com.jobeen.hime.ui.LogActivity
import com.jobeen.hime.ui.theme.FabCream
import com.jobeen.hime.ui.theme.FabTeal
import com.jobeen.hime.ui.theme.prism.GlassStyle
import com.jobeen.hime.ui.theme.prism.GlassSurface
import com.jobeen.hime.ui.theme.prism.PrismTextButton
import com.jobeen.hime.ui.theme.prism.PrismCorner
import com.jobeen.hime.ui.theme.prism.PrismMetrics
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.ui.text.style.TextAlign
import com.jobeen.hime.ui.theme.prism.PrismIconButton
import com.jobeen.hime.ui.theme.prism.PrismRow
import com.jobeen.hime.ui.theme.prism.PrismChevron
import com.jobeen.hime.ui.theme.prism.PrismTextField
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.TopAppBarDefaults
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import com.jobeen.hime.ui.theme.prism.prismColors
import com.jobeen.hime.ui.theme.prism.prismType
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jobeen.hime.R
import com.jobeen.hime.base.util.TraditionalConverter
import com.jobeen.hime.data.merge.FloatingKeyboard
import com.jobeen.hime.data.merge.MergeWiring
import com.jobeen.hime.data.manager.SchemeDirs
import com.jobeen.hime.data.keyboard.theme.KeyboardColors
import com.jobeen.hime.input.stats.InputStats
import com.jobeen.hime.skin.library.MiniPreviewPalette
import com.jobeen.hime.skin.library.SkinColorMode
import com.jobeen.hime.skin.library.SkinLibraryPrefs
import com.jobeen.hime.skin.library.SkinMiniPreview
import com.jobeen.hime.skin.library.miniPreviewPalette
import com.jobeen.hime.ui.screen.ScreenComponent.GroupCard
import com.jobeen.hime.ui.screen.ScreenComponent.GroupDivider
import com.jobeen.hime.ui.screen.ScreenComponent.NavRow
import com.jobeen.hime.ui.screen.ScreenComponent.SettingsGroup
import com.jobeen.hime.ui.theme.prism.PrismChip
import com.jobeen.hime.ui.theme.prism.PrismBackButton

// 方案 A（2026-11-12 他定）：主钮 4 层实心圆全删，只留磨砂玻璃底，
// 故颜色常量一并删除。

/**
 * 设置 home（Lee 2026-10-29 开工，分组重组）：顶栏（返回＋Hime＋
 * 键盘图标）＋搜索框＋“设置”区 7 组卡片（图标＋标题＋副标题），
 * 点组进分组子页（顶栏返回＋组标题，行＝标题＋副标题，返回回主页）；
 * 搜索按行标题＋副标题过滤，无匹配的组自动隐藏。
 * 应用外观（Lee 2026-10-29 定，2026-11-01 默认改跟随系统）：
 * 跟随系统／莫奈色／亮色／暗色，只影响设置页，与皮肤颜色模式独立。
 * FAB 只放在主页：辅助触控式玻璃圆钮，可拖动、松手贴边；
 * 展开时部署、同步两动作自钮位扇出（圆形玻璃钮＋onSurface 图标）。
 */
/** 相对亮度：判断当前是深色还是浅色，用于选玻璃档位。 */
private fun Color.luminanceH(): Float = 0.2126f * red + 0.7152f * green + 0.0722f * blue

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(    /**
     * 当前页签。**由 MainActivity 持有**（单一真源）：
     * 之前这里是 `rememberSaveable`，初始值恒为 HOME，靠 `jumpToTab`（上一次
     * 「要求跳转」的旧值）在 `LaunchedEffect` 里纠正。一旦组合被重建
     * （返回二级页、recreate 等），页签先掉回 HOME，再被那个旧值拽走 ——
     * 用户看到的就是「左滑返回落到别的页签」。状态上提后不存在第二份副本。
     */
    selectedTab: HimeTab = HimeTab.HOME,
    onOpenImeSetup: () -> Unit,
    onOpenSchemaSettings: () -> Unit,
    isImeConfigured: Boolean = true,
    onOpenImePicker: () -> Unit = {},
    onOpenKeyboardSettings: () -> Unit,
    onOpenKeyboardTheme: () -> Unit = {},
    onOpenKeyboardMenu: () -> Unit = {},
    onOpenLayoutEditor: () -> Unit = {},
    onOpenToolbar: () -> Unit = {},
    onOpenAppearance: () -> Unit = {},
    // 2026-12-10 拍平：外观组的「键盘字体」「外观编辑」在主页即可直达，
    // 不再先经「外观」三行列表（Jime 主页第一层就是「键盘字体」）。
    onOpenAppearanceFonts: () -> Unit = {},
    onOpenInputStats: () -> Unit = {},
    onOpenKbScreenshot: () -> Unit = {},
    onOpenClipboard: () -> Unit,
    onOpenPhrase: () -> Unit = {},
    onOpenAi: () -> Unit = {},
    onOpenModelSettings: () -> Unit,
    onOpenVoiceSettings: () -> Unit,
    onOpenVoiceAi: () -> Unit = {},
    onOpenUserDict: () -> Unit,
    onOpenFiles: () -> Unit,
    onOpenBackup: () -> Unit,
    onOpenAbout: () -> Unit,
    /**
     * 父页内分段直达（分类迁移）：并掉的子页键与 sectionKey 行由此打开
     * 父页指定分段（pageKey＝父页键，section＝分段键，与各父页 EXTRA_SECTION 同口径）。
     */
    onOpenSection: (pageKey: String, section: String) -> Unit,
    onDeploy: () -> Unit,
    onSync: () -> Unit,
    deployRunning: Boolean = false,
    syncRunning: Boolean = false,
    /** deep link 待导航页键（WO52 4.2）：MainActivity 置入，消费后清掉。 */
    deepLinkPageKey: String? = null,
    onDeepLinkConsumed: () -> Unit = {},
) {
    // U-M1：页内态用 rememberSaveable——旋转／recreate 不丢展开态、
    // 搜索词与打开的分组。枚举 MainSettingGroup 可进 Bundle
    //（Serializable），无需自定义 Saver。
    var fabExpanded by rememberSaveable { mutableStateOf(false) }
    // 空白点按收起 FAB 的指示源（W14-1）：无指示、无涟漪。
    // 必须无条件 remember——不可放在条件分支里。
    val fabDismissInteraction = remember { MutableInteractionSource() }
    // 第七遍 G3-P3-5：全屏关闭层的无障碍描述，组合期预取。
    val fabDismissText = stringResource(R.string.main_fab_dismiss)
    // 主页搜索（.11 行为恢复）：搜索词与搜索页开关同属页内态，
    // 入口只在主页页签，搜索页替换主页内容列（顶栏不动）。
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var settingsCategoryKey by rememberSaveable { mutableStateOf<String?>(null) }
    var settingsMenuOpen by remember { mutableStateOf(false) }
    // 「更多」菜单的重置应用设置：与关于页同一套两步确认弹窗，就地弹框不跳页。
    var resetStep by remember { mutableStateOf(0) }
    var resetting by remember { mutableStateOf(false) }
    val moreScope = rememberCoroutineScope()
    val moreContext = LocalContext.current
    val resetIconDoneText = stringResource(R.string.main_more_reset_icon_done)
    val resetFailedText = stringResource(R.string.about_reset_failed)
    val settingsCategory = remember(settingsCategoryKey) {
        (settingsCategories() + symbolBarSettingsCategory()).firstOrNull { it.key == settingsCategoryKey }
    }
    // 星芒旋转角度（U-L4）：必须在 FAB 覆盖层条件之外持有——覆盖层只在
    // 主页组合，进组页／搜索页即离开组合，角度放钮内会归零；旋转进度
    // 随页内态保存，点按后未转完就离页再回来继续转完。
    var spinDegrees by rememberSaveable { mutableFloatStateOf(0f) }
    val homeScroll = rememberScrollState()
    LaunchedEffect(settingsCategoryKey, selectedTab) { homeScroll.scrollTo(0) }
    val searchScroll = rememberScrollState()
    val fabAnyRunning = deployRunning || syncRunning

    // 测试输入面板：只属于主页；图标点按打开覆盖式底部面板，
    // 面板自身处理返回／下滑收起，进分组子页时收起。
    val testInputState = remember { TestInputPanelState() }
    val keyboardController = LocalSoftwareKeyboardController.current

    // 独立搜索页：打开即聚焦输入框并调键盘；搜索页内不做主页过滤，
    // 主页恒列本页签入口（过滤只发生在搜索页结果里）。
    val searchFocusRequester = remember { FocusRequester() }
    LaunchedEffect(searchOpen) {
        if (searchOpen) {
            // 进搜索页即收起 FAB 扇出——覆盖层在搜索期间不渲染，
            // 展开态原样保留会让退出搜索后扇出无故重现。
            fabExpanded = false
            searchFocusRequester.requestFocus()
            keyboardController?.show()
        }
    }
    // 搜索入口只在主页页签：切走页签即关搜索页，不让搜索页
    // 盖在文件／工具／关于页签内容之上。
    LaunchedEffect(selectedTab) {
        if (selectedTab != HimeTab.HOME && selectedTab != HimeTab.SETTINGS) searchOpen = false
        if (selectedTab != HimeTab.SETTINGS) settingsCategoryKey = null
        settingsMenuOpen = false
    }


    // 辅助触控式悬浮钮（仅设置页内）：可拖动、松手左右贴边、
    // 闲置 3 秒变淡、扇出方向跟随钮的位置（上半屏向下展开）。
    val context = LocalContext.current
    val fabPrefs = remember { context.getSharedPreferences("hime_fab", Context.MODE_PRIVATE) }
    val density = LocalDensity.current
    // 悬浮缩放接线：默认比值 1（保持 60.dp）；用户在合并功能页改缩放后按比例跟随。
    val fabScale = remember { MergeWiring.floatingScale(context.applicationContext) }
    val fabDp = 60.dp * (fabScale / FloatingKeyboard.SCALE_MEDIUM)
    val fabSizePx = with(density) { (if (fabDp < 24.dp) 24.dp else fabDp).toPx() }
    val fabMarginPx = with(density) { 16.dp.toPx() }
    // 底距：Jime `PrismFabStack` 的 FabBottomInset = 100.dp（钮离屏幕底 100dp，
    // 正好浮在底栏之上）。Hime 之前是 16dp，底栏上移到 Activity 层后就压在钮上了。
    val fabBottomInsetPx = with(density) { 100.dp.toPx() }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    var fabFrac by remember {
        mutableStateOf(
            Offset(
                fabPrefs.getFloat("x_frac", 1f),
                fabPrefs.getFloat("y_frac", 1f),
            ),
        )
    }
    var dragOffset by remember { mutableStateOf(Offset.Zero) }
    var dragging by remember { mutableStateOf(false) }
    var fabFaded by remember { mutableStateOf(false) }
    var interactSeq by remember { mutableStateOf(0) }
    fun touch() {
        interactSeq++
        fabFaded = false
    }
    // 原汁原味（视频实测）：闲置 3 秒后整钮淡到 0.4（闲置中心
    // #707A7F 对墙纸 #23363E 解出约 0.40；拖动/展开时中心皆为
    // 纯白 #FFFFFF，即不透明）；触摸/拖动/展开/运行中恒为 1。
    // 拖动中途不淡：dragging 进 effect 键与条件，松手才重计
    // 3 秒（旧实现长拖超 3 秒会在拖动中途变淡）。
    LaunchedEffect(interactSeq, fabExpanded, fabAnyRunning, dragging) {
        if (fabExpanded || fabAnyRunning || dragging) {
            fabFaded = false
        } else {
            delay(3000)
            fabFaded = true
        }
    }
    // 运行开始自动收起：任一运行源起跑（fabAnyRunning 由 false
    // 变 true）时，若扇出正展开则收起；已收起时不写状态，无额外
    // 副作用；运行结束不自动再展开。fabExpanded 刻意不进键：触发
    // 点只应是运行状态变化，而非扇出自身的开关。运行指示与上
    // 述变淡 effect 均不动。
    LaunchedEffect(fabAnyRunning) {
        if (fabAnyRunning && fabExpanded) {
            fabExpanded = false
        }
    }
    val fabAlpha by animateFloatAsState(
        targetValue = if (fabFaded) 0.4f else 1f,
        label = "fabFade",
    )
    fun fracToPx(f: Offset, size: IntSize): Offset {
        if (size == IntSize.Zero) return Offset.Zero
        val w = (size.width - fabSizePx - 2 * fabMarginPx).coerceAtLeast(0f)
        // 纵向可用行程与 boundedY 同一套边界（底距 = fabBottomInsetPx），
        // 否则 y_frac=1 存回来的位置会被下面的 coerce 夹住、与存档不一致。
        val h = (size.height - fabSizePx - fabMarginPx - fabBottomInsetPx).coerceAtLeast(0f)
        return Offset(f.x * w + fabMarginPx, f.y * h + fabMarginPx)
    }
    // 跟手时直接显示，松手后 X 向贴边值做弹簧动画。
    val rawPos = fracToPx(fabFrac, containerSize) + dragOffset
    val boundedX = rawPos.x.coerceIn(
        fabMarginPx,
        (containerSize.width - fabSizePx - fabMarginPx).coerceAtLeast(fabMarginPx),
    )
    val boundedY = rawPos.y.coerceIn(
        fabMarginPx,
        (containerSize.height - fabSizePx - fabBottomInsetPx).coerceAtLeast(fabMarginPx),
    )
    val snapX by animateFloatAsState(
        targetValue = boundedX,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "fabSnapX",
    )
    val displayX = if (dragging || containerSize == IntSize.Zero) boundedX else snapX
    val displayY = boundedY
    var fanoutHeightPx by remember { mutableStateOf(0) }
    val expandDown = displayY < containerSize.height / 2f
    // 松手/取消统一落位：从实时状态重算当前位置（不用组合期捕获的
    // boundedX/Y，避免旧手势闭包读到首帧零尺寸），贴最近左右边、
    // 保持高度并持久化；取消不再弹回旧位。
    fun settleFab() {
        val curRaw = fracToPx(fabFrac, containerSize) + dragOffset
        val cur = Offset(
            curRaw.x.coerceIn(
                fabMarginPx,
                (containerSize.width - fabSizePx - fabMarginPx).coerceAtLeast(fabMarginPx),
            ),
            curRaw.y.coerceIn(
                fabMarginPx,
                (containerSize.height - fabSizePx - fabBottomInsetPx).coerceAtLeast(fabMarginPx),
            ),
        )
        dragOffset = Offset.Zero
        val h = (containerSize.height - fabSizePx - fabMarginPx - fabBottomInsetPx)
            .coerceAtLeast(1f)
        val snapped = Offset(
            x = if (cur.x < containerSize.width / 2f) 0f else 1f,
            y = ((cur.y - fabMarginPx) / h).coerceIn(0f, 1f),
        )
        fabFrac = snapped
        fabPrefs.edit()
            .putFloat("x_frac", snapped.x)
            .putFloat("y_frac", snapped.y)
            .apply()
    }

    // 目录行：标题＋副标题＋组＋点击动作；入口与目的地与改版前完全一致，
    // 只改呈现（主页组卡片＋子页行），不改偏好键、不改回调、不碰键盘服务。
    // 行表唯一来源＝目录表 catalogPages（键、标题、副标题、组与之一致）。
    // 并掉的子页键是分段别名：经 onOpenSection 打开父页指定分段。
    val rowClicks: Map<String, () -> Unit> = mapOf(
        "schema" to onOpenSchemaSettings,
        "scheme_update" to { onOpenSection("schema", "scheme_update") },
        "rime" to { onOpenSection("schema", "rime") },
        "language_learning" to { onOpenSection("schema", "language_learning") },
        "candidates" to { onOpenSection("candidates", "candidates") },
        "smart_prediction" to { onOpenSection("candidates", "smart_prediction") },
        "smart_learning" to { onOpenSection("candidates", "smart_learning") },
        "contacts" to { onOpenSection("candidates", "contacts") },
        "userdict" to onOpenUserDict,
        "dict_manage" to { onOpenSection("userdict", "dict_manage") },
        "poetry" to { onOpenSection("userdict", "poetry") },
        "kb_screenshot" to onOpenKbScreenshot,
        "keyboard" to onOpenKeyboardSettings,
        "keyboard_extra" to {
            context.startActivity(Intent(context, com.jobeen.hime.ui.ExtraKeyboardSettingsActivity::class.java))
        },
        "input_behavior" to {
            context.startActivity(Intent(context, com.jobeen.hime.ui.InputBehaviorActivity::class.java))
        },
        "sound_haptics" to {
            context.startActivity(Intent(context, com.jobeen.hime.ui.SoundHapticsActivity::class.java))
        },
        "symbol_bar_number" to {
            context.startActivity(
                Intent(context, com.jobeen.hime.ui.SymbolBarSettingsActivity::class.java)
                    .putExtra(com.jobeen.hime.ui.SymbolBarSettingsActivity.EXTRA_KIND, com.jobeen.hime.skin.symbol.SymbolBarKind.NUMBER.name),
            )
        },
        "symbol_bar_t9" to {
            context.startActivity(
                Intent(context, com.jobeen.hime.ui.SymbolBarSettingsActivity::class.java)
                    .putExtra(com.jobeen.hime.ui.SymbolBarSettingsActivity.EXTRA_KIND, com.jobeen.hime.skin.symbol.SymbolBarKind.T9.name),
            )
        },
        "skin" to onOpenKeyboardTheme,
        "keyboardMenu" to onOpenKeyboardMenu,
        "layout_editor" to onOpenLayoutEditor,
        "toolbar" to { onOpenSection("toolbar", "toolbar") },
        "js_toolbar_plugins" to { onOpenSection("toolbar", "js_toolbar_plugins") },
        "appearance" to onOpenAppearance,
        // 关于页签的三个直达入口（2026-12-10）：外观与主题、运行日志、许可证
        // 从「关于我们」里提出来，与 Jime 的关于页签逐行对应。
        "theme" to {
            context.startActivity(
                Intent(context, AboutActivity::class.java)
                    .putExtra(AboutActivity.EXTRA_SECTION, "theme"),
            )
        },
        "logs" to { context.startActivity(Intent(context, LogActivity::class.java)) },
        "licenses" to {
            context.startActivity(
                Intent(context, AboutActivity::class.java)
                    .putExtra(AboutActivity.EXTRA_SECTION, "licenses"),
            )
        },
        "fonts" to onOpenAppearanceFonts,
        "clipboard" to onOpenClipboard,
        "clipboard_sync" to { onOpenSection("clipboard", "clipboard_sync") },
        "phrase" to onOpenPhrase,
        "script" to { onOpenSection("toolbar", "js_toolbar_plugins") },
        "command_panel" to {
            context.startActivity(
                Intent(context, com.jobeen.hime.ui.UtilityToolsActivity::class.java)
                    .putExtra(com.jobeen.hime.ui.UtilityToolsActivity.EXTRA_SECTION, "command_panel"),
            )
        },
        "ai" to { onOpenSection("ai", "ai") },
        "assistant" to { onOpenSection("ai", "assistant") },
        "ai_theme_assistant" to { onOpenSection("ai", "ai_theme_assistant") },
        "neural_rerank" to { onOpenSection("ai", "neural_rerank") },
        "voice" to onOpenVoiceSettings,
        "voice_ai" to onOpenVoiceAi,
        "stats" to onOpenInputStats,
        "backup" to onOpenBackup,
        "files" to onOpenFiles,
        "net_storage" to {
            context.startActivity(
                Intent(context, com.jobeen.hime.ui.UtilityFilesActivity::class.java)
                    .putExtra(com.jobeen.hime.ui.UtilityFilesActivity.EXTRA_SECTION, "net_storage"),
            )
        },
        "leveldb" to {
            context.startActivity(
                Intent(context, com.jobeen.hime.ui.UtilityFilesActivity::class.java)
                    .putExtra(com.jobeen.hime.ui.UtilityFilesActivity.EXTRA_SECTION, "leveldb"),
            )
        },
        "file_cleanup" to {
            context.startActivity(
                Intent(context, com.jobeen.hime.ui.UtilityFilesActivity::class.java)
                    .putExtra(com.jobeen.hime.ui.UtilityFilesActivity.EXTRA_SECTION, "file_cleanup"),
            )
        },
        "external_dir" to { onOpenSection("files", "external_dir") },
        "about" to onOpenAbout,
    )
    // deep link 导航（WO52 4.2）：页键到即走 rowClicks 的同一回调，
    // 消费一次；未知键由路由层先拦，此处 getValue 找不到即跳过。
    LaunchedEffect(deepLinkPageKey) {
        val key = deepLinkPageKey ?: return@LaunchedEffect
        rowClicks[key]?.invoke()
        onDeepLinkConsumed()
    }
    // 底栏五页签（主页／设置／文件／工具／关于）：页签页＝一张卡，
    // 直接列出 [pageKeysForTab] 给的设置页入口，没有分组标题，也没有组页。
    // 状态在 MainActivity（见形参注释）：这里只读，不再自持一份。
    val tabPageKeys = remember(selectedTab) { pageKeysForTab(selectedTab) }
    // 按 pageKeysForTab 的顺序取页，不用 catalogPages 的原序：Jime 每一页的
    // 行序是「最常用在前」，键列表就是显示顺序的单一来源。
    val visiblePages = remember(tabPageKeys) {
        val byKey = catalogPages().associateBy { it.key }
        // 页签直达键（fonts/scheme_update/rime/theme/logs/licenses）
        // 不在目录页集内，
        // 在此按本地模型目录表合成行数据，标题/副标题/图标同源。
        tabPageKeys.mapNotNull { byKey[it] ?: tabDirectPages[it] }
    }.let { pages -> if (selectedTab == HimeTab.SETTINGS) emptyList() else pages }

    // 搜索页解析：目录页＋行一次解析成字符串，纯搜索函数在其上跑；
    // 行定位标题：缺省行标题，键盘行定位到所在分类行。目录口径不变：
    // 22 页＋行表，搜索只读目录，不新增入口。
    val categoryDestinations = remember {
        settingsCategories().flatMap { it.entries }.associateBy { it.key }
    }
    val resolvedPages = catalogPages().map { page ->
        val categoryTitle = settingsCategoryTitleResForPage(page.key)
            ?.let { stringResource(it) } ?: groupTitle(page.group)
        ResolvedPage(
            page.key,
            stringResource(categoryDestinations[page.key]?.titleRes ?: page.titleRes),
            page.subtitleRes?.let { stringResource(it) },
            categoryTitle,
        )
    }
    val resolvedRows = catalogRows().mapNotNull { row ->
        // 分段别名键不在目录页内：页名／组名按父页解析（见 parentPageKey）。
        val page = resolvedPages.firstOrNull { it.key == row.pageKey }
            ?: resolvedPages.firstOrNull { it.key == parentPageKey(row.pageKey) }
            ?: return@mapNotNull null
        ResolvedRow(
            title = stringResource(row.titleRes),
            pageKey = row.pageKey,
            pageTitle = categoryDestinations[row.pageKey]?.titleRes
                ?.let { stringResource(it) } ?: page.title,
            groupTitle = settingsCategoryTitleResForPage(row.pageKey)
                ?.let { stringResource(it) } ?: page.groupTitle,
            sectionTitle = row.sectionRes?.let { stringResource(it) },
            focusTitle = row.focusTitleRes?.let { stringResource(it) },
            sectionKey = row.sectionKey,
        )
    }
    val searchResults = searchCatalog(
        searchQuery,
        resolvedPages,
        resolvedRows,
        TraditionalConverter::toSimplified,
    )

    // 页签切换进场不在这里做：照 Jime 现行版由 ImeActivity 内容层用
    // PrismDockMemory.enterProgress 驱动（alpha/offset，见 ImeActivity）。
    // 本地模型版在此用本地 Animatable + graphicsLayer，与 Jime 不一致
    // （先全亮一帧、背板采旧贴图），已删，不作参照。

    fun backFromSettingsCategory() {
        settingsCategoryKey = if (settingsCategoryKey == "__all__" ||
            settingsCategoryKey == "symbol_bars") null else "__all__"
    }
    Box(Modifier.fillMaxSize()) {
    Scaffold(
        // 透明底：极光背景由外层 GlassPageRoot 提供，玻璃卡才有东西可折射。
        containerColor = Color.Transparent,
        topBar = {
            if (selectedTab == HimeTab.HOME) {
                // 主页顶栏（对齐参考主页）：左侧品牌图标＋名称，右侧键盘试打与搜索两枚玻璃圆钮。
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(start = 16.dp, end = 12.dp, top = 8.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.AutoAwesome,
                        contentDescription = null,
                        tint = prismColors.label,
                        modifier = Modifier.size(22.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.home_brand_title),
                        style = prismType.title3,
                        fontWeight = FontWeight.SemiBold,
                        color = prismColors.label,
                        modifier = Modifier.weight(1f),
                    )
                    PrismIconButton(
                        icon = Icons.Filled.Keyboard,
                        contentDescription = stringResource(R.string.test_input_title),
                        onClick = { testInputState.open() },
                    )
                    Spacer(Modifier.width(6.dp))
                    PrismIconButton(
                        icon = Icons.Filled.Search,
                        contentDescription = stringResource(R.string.main_search_hint),
                        onClick = { searchOpen = true },
                    )
                }
            } else {
            // Jime 页签页顶栏：标题居中、17sp 半粗、次级层色（不是左对齐大标题）。
            CenterAlignedTopAppBar(
                // 透明顶栏：极光要透上来；scrolled 态也要透明，
                // 否则滚动后顶栏切到 surfaceContainer 盖出一条深色带。
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    scrolledContainerColor = Color.Transparent,
                ),
                navigationIcon = {
                    if (selectedTab == HimeTab.SETTINGS && settingsCategoryKey != null) {
                        Box(Modifier.padding(start = 12.dp)) {
                            PrismBackButton(
                                contentDescription = stringResource(R.string.back),
                                onClick = { backFromSettingsCategory() },
                            )
                        }
                    }
                },
                title = {
                    // 标题＝当前页签名（主页／设置／文件／工具／关于），页签切换时跟着换。
                    Text(
                        text = when {
                            settingsCategory != null -> stringResource(settingsCategory.titleRes)
                            settingsCategoryKey == "__all__" -> stringResource(R.string.settings_landing_heading)
                            else -> pageTitles()[selectedTab] ?: stringResource(R.string.hero_app_name)
                        },
                        style = prismType.title2.copy(fontSize = ScreenComponent.barFontSize),
                        fontWeight = FontWeight.SemiBold,
                        color = prismColors.label,
                        textAlign = TextAlign.Center,
                    )
                },
                // 页签根页没有返回箭头（五个页签就是顶层）；
                // Hime 原先挂了一个回「使用前设置」的箭头，与页签导航重复。
                actions = {
                    // 右侧只有主页放东西：键盘试打入口是 Hime 自有功能，
                    // 只保留在主页；其余四个页签顶栏右侧留空。
                    // 主页右上钮与子页顶栏同芯（组 D 续）：38dp 玻璃
                    // 真圆／48dp 命中（PrismIconButton），不再是
                    // 34dp 描边圆环＋34dp 可点区（两页大小不一、
                    // 命中低于 48dp 下限）。右缩 12dp 与脚手架
                    // 动作槽同口径。
                    val testInputTitle = stringResource(R.string.test_input_title)
                    if (selectedTab == HimeTab.HOME) {
                        Box(Modifier.padding(end = 12.dp)) {
                            PrismIconButton(
                                icon = Icons.Filled.Keyboard,
                                contentDescription = testInputTitle,
                                onClick = { testInputState.open() },
                            )
                        }
                    }
                    if (selectedTab == HimeTab.SETTINGS && settingsCategoryKey == null) {
                        Box(Modifier.padding(end = 12.dp)) {
                            com.jobeen.hime.ui.theme.prism.PrismMoreButton(
                                contentDescription = stringResource(R.string.settings_landing_heading),
                                onClick = { settingsMenuOpen = true },
                            )
                        }
                    }
                    // 2026-11-12 Jobeen 明说去掉：右上角 ⋮ 菜单整个删除——
                    // 菜单里只有同步／部署两项，与 FAB 的同步／部署完全重叠；
                    // 同步／部署只走 FAB。
                },
            )
            }
        },
        // 底栏不在这里：Jime 把底栏挂在 Activity 层（ImeActivity），任何页面都在。
        // Hime 照搬同一位置——见 ImeActivity.onCreate 的 LiquidPrismDock。
        // 这样底栏采样的是「极光＋整页内容」那份背板，滚动时行文字会真的
        // 从玻璃内部穿过；挂在 Scaffold 的 bottomBar 上则只留一条空带，
        // 玻璃背后什么都没有，看起来就是一块纯色板。
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .onSizeChanged { containerSize = it },
        ) {
            // 点空白收起 FAB（W14-1）：收起探测挂在内容列本身。
            // 此前收起层放在内容列之下，Compose 点按不落到下面的
            // 兄弟层，该层自始至终收不到点按（已删）。列级点按只
            // 在无子项消费时触发：设置行点按仍导航，拖动仍滚动；
            // 仅主页展开时生效（子页／搜索页不在本次范围）。
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(
                        if (searchOpen) searchScroll else homeScroll,
                    )
                    .padding(horizontal = 16.dp)
                    // 底部留出 FAB 与底栏的高度：底栏浮在内容之上（Jime 的
                    // 列表从玻璃下面滚过去），这里只留尾部安全区，保证滚到底
                    // 时最后一行能露在底栏之上。
                    .padding(bottom = 88.dp + SettingsDockReserve)
                    .then(
                        if (fabExpanded && !searchOpen) {
                            Modifier.clickable(
                                interactionSource = fabDismissInteraction,
                                indication = null,
                            ) { fabExpanded = false }
                                // 第七遍 G3-P3-5：全屏关闭层须有无障碍语义
                                // （不 clearAndSetSemantics：那会连首页内容一起对 TalkBack 隐藏）。
                                .semantics {
                                    contentDescription = fabDismissText
                                    role = Role.Button
                                }
                        } else {
                            Modifier
                        },
                    ),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
            Spacer(Modifier.height(4.dp))

            // 切换输入法红条：仅当 Hime 不是当前输入法时出现；已是当前时
            // 整条不存在（不是隐藏占位）。点按调出系统输入法选择器。
            if (!isImeConfigured && !searchOpen) {
                // 液态玻璃：提示条用强调色玻璃（与 WarningCard 同档），
                // 点按仍走整条 clickable。
                val bannerDark = MaterialTheme.colorScheme.background.luminanceH() < 0.35f
                GlassSurface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpenImePicker),
                    cornerRadius = PrismCorner.listGroup,
                    style = GlassStyle.tinted(
                        MaterialTheme.colorScheme.errorContainer,
                        bannerDark,
                    ).copy(
                        tint = MaterialTheme.colorScheme.errorContainer
                            .copy(alpha = if (bannerDark) 0.62f else 0.78f),
                    ),
                ) {
                    Text(
                        text = stringResource(R.string.ime_not_current_switch),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(horizontal = PrismMetrics.listRowHorizontalPadding, vertical = 14.dp),
                    )
                }
                Spacer(Modifier.height(12.dp))
            }

            // 搜索页：返回钮＋输入框＋跨目录结果（标题＋面包屑路径），
            // 点结果打开目标页并定位到项（键盘行定位到所在分类行）。
            // 页签页：一张卡，直接列出本页签的设置页入口；关于页签换成
            // hero 卡＋设置卡（见 AboutTabContent）。FAB 只在页签根页出现，
            // 搜索页不出现。顶栏不随搜索态变化（避开顶栏文件面），
            // 返回走内容列首行的玻璃返回钮与系统返回。
            if (searchOpen) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PrismBackButton(
                        contentDescription = stringResource(R.string.back),
                        onClick = { searchOpen = false },
                    )
                    Spacer(Modifier.width(8.dp))
                    PrismTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        modifier = Modifier
                            .weight(1f)
                            .focusRequester(searchFocusRequester),
                        placeholder = { Text(stringResource(R.string.main_search_hint)) },
                        leadingIcon = {
                            Icon(Icons.Filled.Search, contentDescription = null)
                        },
                        trailingIcon = if (searchQuery.isNotEmpty()) {
                            {
                                PrismIconButton(
                                    icon = Icons.Filled.Clear,
                                    contentDescription = stringResource(R.string.clear_search),
                                    onClick = { searchQuery = "" },
                                )
                            }
                        } else {
                            null
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                    )
                }
                Spacer(Modifier.height(12.dp))
                if (searchQuery.isNotBlank()) {
                    if (searchResults.isEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = stringResource(R.string.main_search_empty),
                                style = MaterialTheme.typography.bodyMedium,
                                color = prismColors.label,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = stringResource(R.string.main_search_empty_hint),
                                style = MaterialTheme.typography.bodyMedium,
                                color = prismColors.secondaryLabel,
                            )
                        }
                    } else {
                        GroupCard {
                            searchResults.forEachIndexed { index, result ->
                                NavRow(
                                    title = result.title,
                                    subtitle = result.path,
                                    onClick = {
                                        searchOpen = false
                                        // 只给真正消费定位请求的页写标题——
                                        // 不消费的页会让标题残留到下一个设置页；
                                        // 不消费时清掉残留标题。分段标题与定位
                                        // 标题一起写、一起消费：目标行隐藏时
                                        // 脚手架退而定位到分段。
                                        if (result.focusTitle != null &&
                                            result.pageKey in FOCUS_CONSUMING_PAGE_KEYS
                                        ) {
                                            PendingFocus.title = result.focusTitle
                                            PendingFocus.sectionTitle = result.sectionTitle
                                        } else {
                                            PendingFocus.title = null
                                            PendingFocus.sectionTitle = null
                                        }
                                        // 分段行直达父页内分段（sectionKey），
                                        // 其余走行点击映射。
                                        val section = result.sectionKey
                                        if (section != null) {
                                            onOpenSection(result.pageKey, section)
                                        } else {
                                            rowClicks.getValue(result.pageKey)()
                                        }
                                    },
                                )
                                if (index < searchResults.lastIndex) {
                                    GroupDivider()
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            } else {
                // 测试输入面板：覆盖式底部面板（不占主页布局），打开即聚焦并调键盘。
                if (testInputState.isOpen) {
                    TestInputPanelSheet(
                        isImeConfigured = isImeConfigured,
                        mode = testInputState.mode,
                        onModeChange = { testInputState.mode = it },
                        onSwitchIme = onOpenImePicker,
                        onClose = {
                            keyboardController?.hide()
                            testInputState.close()
                        },
                    )
                }
                // 设置页先按八个任务分类展示；进入分类后再列出实际设置页。
                // 其余页签仍使用各自的入口列表。
                // 用 GroupCard 而不是裸 GlassSurface：行内的横向 24dp 留白由它提供，
                // 裸玻璃面会让行文字直接贴到卡片左沿（16dp 页边距上）。
                if (selectedTab == HimeTab.ABOUT) {
                    // 关于页签不是「一列入口」，是 hero 卡 + 设置卡（见 AboutTabContent）。
                    AboutTabContent(
                        onOpenTheme = { rowClicks.getValue("theme")() },
                        onOpenLogs = { rowClicks.getValue("logs")() },
                        onOpenLicenses = { rowClicks.getValue("licenses")() },
                    )
                } else if (selectedTab == HimeTab.HOME) {
                    HomeDashboard(
                        onOpenSchema = onOpenSchemaSettings,
                        onDeploy = onDeploy,
                        onSync = onSync,
                        deploying = deployRunning,
                        syncing = syncRunning,
                        onOpenStats = onOpenInputStats,
                        onOpenSkin = onOpenKeyboardTheme,
                        onTryKeyboard = { testInputState.open() },
                    )
                } else if (selectedTab == HimeTab.SETTINGS) {
                    if (settingsCategoryKey == null) {
                        GroupCard {
                            NavRow(
                                title = stringResource(R.string.keyboard_settings),
                                subtitle = stringResource(R.string.settings_keyboard_entry_desc),
                                icon = Icons.Outlined.Tune,
                                iconTint = prismColors.secondaryLabel,
                                onClick = onOpenKeyboardSettings,
                            )
                            GroupDivider(startInset = 40.dp)
                            NavRow(
                                title = stringResource(R.string.kb_cat_behavior),
                                subtitle = stringResource(R.string.settings_behavior_entry_desc),
                                icon = Icons.Outlined.TextFields,
                                iconTint = prismColors.secondaryLabel,
                                onClick = { rowClicks.getValue("input_behavior")() },
                            )
                            GroupDivider(startInset = 40.dp)
                            NavRow(
                                title = stringResource(R.string.settings_sound_haptics),
                                subtitle = stringResource(R.string.settings_sound_haptics_desc),
                                icon = Icons.Outlined.VolumeUp,
                                iconTint = prismColors.secondaryLabel,
                                onClick = { rowClicks.getValue("sound_haptics")() },
                            )
                            GroupDivider(startInset = 40.dp)
                            NavRow(
                                title = stringResource(R.string.keyboard_fonts),
                                subtitle = stringResource(R.string.settings_fonts_entry_desc),
                                icon = Icons.Outlined.TextFormat,
                                iconTint = prismColors.secondaryLabel,
                                onClick = onOpenAppearanceFonts,
                            )
                            GroupDivider(startInset = 40.dp)
                            NavRow(
                                title = stringResource(R.string.toolbar_title),
                                subtitle = stringResource(R.string.settings_toolbar_entry_desc),
                                icon = Icons.Outlined.GridView,
                                iconTint = prismColors.secondaryLabel,
                                onClick = { rowClicks.getValue("toolbar")() },
                            )
                            GroupDivider(startInset = 40.dp)
                            NavRow(
                                title = stringResource(R.string.keyboard_menu_title),
                                subtitle = stringResource(R.string.settings_menu_entry_desc),
                                icon = Icons.Outlined.Menu,
                                iconTint = prismColors.secondaryLabel,
                                onClick = onOpenKeyboardMenu,
                            )
                            GroupDivider(startInset = 40.dp)
                            NavRow(
                                title = stringResource(R.string.settings_symbols),
                                subtitle = stringResource(R.string.settings_symbols_desc),
                                icon = Icons.Outlined.TextFields,
                                iconTint = prismColors.secondaryLabel,
                                onClick = { settingsCategoryKey = "symbol_bars" },
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        GroupCard {
                            NavRow(
                                title = stringResource(R.string.catalog_candidates_title),
                                subtitle = stringResource(R.string.entry_candidates_desc),
                                icon = Icons.Outlined.Spellcheck,
                                iconTint = prismColors.secondaryLabel,
                                onClick = { rowClicks.getValue("candidates")() },
                            )
                            GroupDivider(startInset = 40.dp)
                            NavRow(
                                title = stringResource(R.string.layout_editor_title),
                                subtitle = stringResource(R.string.entry_layout_editor_desc),
                                icon = Icons.Outlined.Dashboard,
                                iconTint = prismColors.secondaryLabel,
                                onClick = { rowClicks.getValue("layout_editor")() },
                            )
                            GroupDivider(startInset = 40.dp)
                            NavRow(
                                title = stringResource(R.string.kb_extra_title),
                                subtitle = stringResource(R.string.settings_extra_entry_desc),
                                icon = Icons.Outlined.Tune,
                                iconTint = prismColors.secondaryLabel,
                                onClick = { rowClicks.getValue("keyboard_extra")() },
                            )
                        }
                    } else if (settingsCategoryKey == "__all__") {
                        settingsCategories().forEach { category ->
                            SettingsCategoryCard(
                                category = category,
                                onClick = {
                                    fabExpanded = false
                                    testInputState.onNavigateAway()
                                    settingsCategoryKey = category.key
                                },
                            )
                            // 卡片之间补 10dp：滚动列整体 spacedBy(4dp)，不加只有 4dp 缝。
                            Spacer(Modifier.height(10.dp))
                        }
                    } else if (settingsCategory != null) {
                        if (settingsCategory.key == "symbol_bars") {
                            // 外部皮肤「符号栏设置」页（符号类型/布局偏好/背景色/长按提示颜色/高度/内距）。
                            SymbolBarSettingsPage(
                                onBack = { settingsCategoryKey = null },
                                onOpenKind = { kind ->
                                    testInputState.onNavigateAway()
                                    rowClicks.getValue(
                                        if (kind == com.jobeen.hime.skin.symbol.SymbolBarKind.T9) {
                                            "symbol_bar_t9"
                                        } else {
                                            "symbol_bar_number"
                                        },
                                    )()
                                },
                            )
                        } else {
                            SettingsCategoryOverview(category = settingsCategory)
                            Spacer(Modifier.height(12.dp))
                            GroupCard {
                                settingsCategory.entries.forEachIndexed { index, entry ->
                                    NavRow(
                                        title = stringResource(entry.titleRes),
                                        subtitle = entry.subtitleRes?.let { stringResource(it) },
                                        icon = entry.icon,
                                        iconTint = prismColors.secondaryLabel,
                                        iconSize = 24.dp,
                                        onClick = {
                                            testInputState.onNavigateAway()
                                            rowClicks.getValue(entry.key)()
                                        },
                                    )
                                    if (index < settingsCategory.entries.lastIndex) GroupDivider(startInset = 48.dp)
                                }
                            }
                        }
                    }
                } else if (selectedTab == HimeTab.FILES) {
                    // 文件页签按参考分为「文件与传输」「数据管理」两组卡片，
                    // 每组带组标题，行内图标＋标题＋副标题＋›，与设置分类页同形。
                    val transferKeys = setOf("files", "net_storage", "scheme_update")
                    val transfer = visiblePages.filter { it.key in transferKeys }
                    val data = visiblePages.filter { it.key !in transferKeys }
                    if (transfer.isNotEmpty()) {
                        SettingsGroup(title = stringResource(R.string.files_group_transfer)) {
                            transfer.forEachIndexed { index, page ->
                                NavRow(
                                    title = stringResource(page.titleRes),
                                    subtitle = page.subtitleRes?.let { stringResource(it) },
                                    icon = page.icon,
                                    iconTint = prismColors.secondaryLabel,
                                    iconSize = 24.dp,
                                    onClick = {
                                        fabExpanded = false
                                        testInputState.onNavigateAway()
                                        rowClicks.getValue(page.key)()
                                    },
                                )
                                if (index < transfer.lastIndex) GroupDivider(startInset = 48.dp)
                            }
                        }
                    }
                    if (data.isNotEmpty()) {
                        SettingsGroup(title = stringResource(R.string.files_group_data)) {
                            data.forEachIndexed { index, page ->
                                NavRow(
                                    title = stringResource(page.titleRes),
                                    subtitle = page.subtitleRes?.let { stringResource(it) },
                                    icon = page.icon,
                                    iconTint = prismColors.secondaryLabel,
                                    iconSize = 24.dp,
                                    onClick = {
                                        fabExpanded = false
                                        testInputState.onNavigateAway()
                                        rowClicks.getValue(page.key)()
                                    },
                                )
                                if (index < data.lastIndex) GroupDivider(startInset = 48.dp)
                            }
                        }
                    }
                } else {
                    GroupCard {
                        visiblePages.forEachIndexed { index, page ->
                            NavRow(
                                title = stringResource(page.titleRes),
                                subtitle = page.subtitleRes?.let { stringResource(it) },
                                icon = page.icon,
                                // 页签列表（Jime PrismHubScreen → PrismRow）：
                                // 字形取次级文字色、24dp，不是强调色——强调色留给
                                // 子页里真正可操作的入口。
                                iconTint = prismColors.secondaryLabel,
                                iconSize = 24.dp,
                                onClick = {
                                    fabExpanded = false
                                    testInputState.onNavigateAway()
                                    rowClicks.getValue(page.key)()
                                },
                            )
                            if (index < visiblePages.lastIndex) {
                                // Jime PrismHubScreen：线从图标右缘起（24 卡内 + 24 图标槽），
                                // 不切过字形列。
                                GroupDivider(startInset = 48.dp)
                            }
                        }
                    }
                }

                // 底部留白 96dp：悬浮 FAB 区（60dp 钮＋16dp 边距）上方
                // 不遮挡末行，滚动到底时末行仍可完整点按。
                Spacer(Modifier.height(96.dp))
            }
            }

            // 悬浮钮覆盖层（内容之上）：扇出在钮的上方或下方，
            // 钮本身可拖动；收起层在内容之下，不影响钮的点按。
            // 只在「主页」页签出现：Jime 的 FAB 栈挂在主页（部署／同步是
            // 主页的事），其余四页没有 FAB；各页也各自留了
            // 底部安全区，飘一个钮在右下角只会挡住末行。
            // 部署/同步已内联到主页方案卡（对齐参考），主页不再飘悬浮球，避免遮挡键盘预览。
            if (false && !searchOpen && selectedTab == HimeTab.HOME &&
                containerSize != IntSize.Zero
            ) {
                val fanoutX = displayX + (fabSizePx - with(density) { 52.dp.toPx() }) / 2
                val fanoutY = if (expandDown) {
                    displayY + fabSizePx + with(density) { 12.dp.toPx() }
                } else {
                    displayY - fanoutHeightPx - with(density) { 12.dp.toPx() }
                }
                AnimatedVisibility(
                    visible = fabExpanded,
                    enter = expandVertically(
                        expandFrom = if (expandDown) Alignment.Top else Alignment.Bottom,
                    ) + fadeIn(),
                    exit = shrinkVertically(
                        shrinkTowards = if (expandDown) Alignment.Top else Alignment.Bottom,
                    ) + fadeOut(),
                    modifier = Modifier.offset {
                        IntOffset(fanoutX.roundToInt(), fanoutY.roundToInt())
                    },
                ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.onSizeChanged { fanoutHeightPx = it.height },
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                FabAction(
                                    label = stringResource(R.string.fab_deploy),
                                    glyph = FabGlyph.DEPLOY,
                                    running = deployRunning,
                                    enabled = !fabAnyRunning,
                                    onClick = {
                                        touch()
                                        fabExpanded = false
                                        onDeploy()
                                    },
                                )
                                FabAction(
                                    label = stringResource(R.string.fab_sync),
                                    glyph = FabGlyph.SYNC,
                                    running = syncRunning,
                                    enabled = !fabAnyRunning,
                                    onClick = {
                                        touch()
                                        fabExpanded = false
                                        onSync()
                                    },
                                )
                            }
                        }
                    }
                Box(
                    modifier = Modifier
                        .offset { IntOffset(displayX.roundToInt(), displayY.roundToInt()) }
                        .size(60.dp)
                        .alpha(fabAlpha)
                        .pointerInput(containerSize) {
                            detectDragGestures(
                                onDragStart = {
                                    touch()
                                    fabExpanded = false
                                    dragging = true
                                },
                                onDragEnd = {
                                    dragging = false
                                    settleFab()
                                },
                                onDragCancel = {
                                    dragging = false
                                    settleFab()
                                },
                                onDrag = { change, dragAmount ->
                                    dragOffset += dragAmount
                                    change.consume()
                                },
                            )
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    // 主钮（2026-11-12 他定）：蓝绿圆钮＋米白八臂星芒。
                    // 不用 FloatingActionButton——它在钮面另画一层白色八角；
                    // 也不用玻璃／渐变——浅色页上看不见。实心圆钮，星芒是
                    // Canvas 画的 8 条臂（每条末端一个圆点），与他给的图一致。
                    // 星芒平时静止，点按后转一圈（360°）；旋转角度在页顶持有
                    //（U-L4），不在此处 remember，否则离页即归零。
                    val fabInteractionSource = remember { MutableInteractionSource() }
                    // G3-P2-3：TalkBack 标签文案在组合期一次解析，语义块里只用
                    // 已解析的值（Lint LocalContextGetResourceValueCall：不许
                    // 在组合外调 context.getString）。
                    val fabActionsText = stringResource(R.string.main_fab_actions)
                    val fabRunningText = stringResource(R.string.main_fab_running)
                    val asteriskRotation by animateFloatAsState(
                        targetValue = spinDegrees,
                        animationSpec = tween(durationMillis = FAB_SPIN_DURATION_MS, easing = FastOutSlowInEasing),
                        label = "fabAsteriskSpin",
                    )
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .background(FabTeal, CircleShape)
                            // G3-P2-3：主 FAB 是手绘星芒的 clickable Box，
                            // 无内置 contentDescription——显式给 TalkBack
                            // 语义（描述＋Role.Button），文案进 strings。
                            .semantics {
                                contentDescription = if (fabAnyRunning) fabRunningText else fabActionsText
                                role = Role.Button
                            }
                            // 去涟漪：默认涟漪按 56dp 方形裁剪，点按会在圆圈外露一圈
                            // 方形阴影；点按反馈只留星芒转一圈。
                            .clickable(
                                indication = null,
                                interactionSource = fabInteractionSource,
                            ) {
                                touch()
                                val next = nextFabMainState(spinDegrees, fabExpanded, fabAnyRunning)
                                spinDegrees = next.spinDegrees
                                fabExpanded = next.expanded
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (fabAnyRunning) {
                            // 运行态只留旋转弧：默认底圈会在钮上画成实心白块，置透明去掉。
                            CircularProgressIndicator(
                                modifier = Modifier.size(26.dp),
                                color = Color.White,
                                strokeWidth = 2.dp,
                                trackColor = Color.Transparent,
                            )
                        } else {
                            Canvas(
                                modifier = Modifier
                                    .size(32.dp)
                                    .rotate(asteriskRotation),
                            ) {
                                val cream = FabCream
                                val c = androidx.compose.ui.geometry.Offset(
                                    size.width / 2f,
                                    size.height / 2f,
                                )
                                val dotR = 12.2.dp.toPx()
                                val dotRadius = 2.3.dp.toPx()
                                val armWidth = 2.5.dp.toPx()
                                for (i in 0 until FAB_ASTERISK_ARM_COUNT) {
                                    val (dx, dy) = fabAsteriskArmEnd(i, dotR)
                                    val end = androidx.compose.ui.geometry.Offset(c.x + dx, c.y + dy)
                                    drawLine(
                                        color = cream,
                                        start = c,
                                        end = end,
                                        strokeWidth = armWidth,
                                        cap = androidx.compose.ui.graphics.StrokeCap.Round,
                                    )
                                    drawCircle(
                                        color = cream,
                                        radius = dotRadius,
                                        center = end,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    com.jobeen.hime.ui.theme.prism.PrismGlassMenu(
        expanded = settingsMenuOpen,
        onDismiss = { settingsMenuOpen = false },
        offset = com.jobeen.hime.ui.theme.prism.topBarMenuOffset(),
        items = listOf(
            // 外部皮肤「更多」下拉四项：重置应用设置／导入应用设置／导出应用设置／重置应用图标。
            com.jobeen.hime.ui.theme.prism.PrismGlassMenuItem(stringResource(R.string.about_reset)) {
                if (!resetting) resetStep = 1
            },
            com.jobeen.hime.ui.theme.prism.PrismGlassMenuItem(stringResource(R.string.main_more_import_settings)) {
                testInputState.onNavigateAway()
                rowClicks.getValue("backup")()
            },
            com.jobeen.hime.ui.theme.prism.PrismGlassMenuItem(stringResource(R.string.main_more_export_settings)) {
                testInputState.onNavigateAway()
                rowClicks.getValue("backup")()
            },
            com.jobeen.hime.ui.theme.prism.PrismGlassMenuItem(stringResource(R.string.main_more_reset_icon)) {
                com.jobeen.hime.ui.theme.LauncherIcon.setSelected(
                    moreContext,
                    com.jobeen.hime.ui.theme.LauncherIcon.DEFAULT_SLUG,
                )
                android.widget.Toast.makeText(
                    moreContext,
                    resetIconDoneText,
                    android.widget.Toast.LENGTH_SHORT,
                ).show()
            },
        ),
    )
    // 重置应用设置两步确认（与关于页同一组件、同一逻辑）。
    ScreenComponent.ResetConfirmDialogs(
        step = resetStep,
        onStepChange = { resetStep = it },
        onConfirmed = {
            if (!resetting) {
                resetting = true
                moreScope.launch {
                    val result = com.jobeen.hime.data.manager.AppReset.resetToInitialState(moreContext)
                    resetting = false
                    result.onSuccess {
                        val intent = Intent(moreContext, com.jobeen.hime.ui.MainActivity::class.java).apply {
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                        }
                        moreContext.startActivity(intent)
                        (moreContext as? android.app.Activity)?.finish()
                    }.onFailure {
                        android.widget.Toast.makeText(
                            moreContext,
                            resetFailedText,
                            android.widget.Toast.LENGTH_SHORT,
                        ).show()
                    }
                }
            }
        },
    )
    }

    // 面板为底部面板时由面板自身处理返回（下滑／返回收起），主页返回链不再收面板。
    BackHandler(enabled = settingsMenuOpen || searchOpen || fabExpanded ||
        (selectedTab == HimeTab.SETTINGS && settingsCategoryKey != null)
    ) {
        when {
            settingsMenuOpen -> settingsMenuOpen = false
            searchOpen -> searchOpen = false
            selectedTab == HimeTab.SETTINGS && settingsCategoryKey != null -> backFromSettingsCategory()
            else -> fabExpanded = false
        }
    }
}

/**
 * 测试输入面板：覆盖式底部面板，样式走 Hime 自身外观体系（MaterialTheme 配色）。
 * 打开即聚焦输入框并调起键盘；关闭按钮、下滑与返回键均收起面板（面板自身处理返回）。
 * 三 chip 切输入类型（文本／数字／密码），键盘布局跟随当前布局与输入类型；
 * 当前输入法不是 Hime 时，面板内给一行提示＋切换入口，不静默
 * 假装调起的是 Hime。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TestInputPanelSheet(
    isImeConfigured: Boolean,
    mode: TestInputMode,
    onModeChange: (TestInputMode) -> Unit,
    onSwitchIme: () -> Unit,
    onClose: () -> Unit,
) {
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    var text by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
        keyboardController?.show()
    }
    ModalBottomSheet(
        onDismissRequest = {
            keyboardController?.hide()
            onClose()
        },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        // 容器交给玻璃面：M3 默认容器是不透明 surface，弹出来是一块实色板。
        containerColor = Color.Transparent,
        tonalElevation = 0.dp,
        // 遮罩压薄，极光才透得上来。
        scrimColor = Color.Black.copy(alpha = 0.18f),
    ) {
        val sheetDark = MaterialTheme.colorScheme.background.luminanceH() < 0.35f
        GlassSurface(
            modifier = Modifier.fillMaxWidth(),
            // 上圆角、下直角：贴屏幕底边的那一侧不该有圆角。
            shape = RoundedCornerShape(
                topStart = PrismCorner.sheet,
                topEnd = PrismCorner.sheet,
            ),
            style = GlassStyle.menu(sheetDark),
        ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.test_input_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = prismColors.label,
                )
                Spacer(Modifier.weight(1f))
                // Jime 口径：页内动作不用 Material IconButton（48dp 触摸区
                // 会把图标顶到边缘），手写 48dp 盒 + 20dp 字形 + 次级层色。
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clickable {
                            keyboardController?.hide()
                            onClose()
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = stringResource(R.string.test_input_close),
                        tint = prismColors.secondaryLabel,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (entry in TestInputMode.entries) {
                    PrismChip(
                        selected = mode == entry,
                        onClick = { onModeChange(entry) },
                        label = {
                            Text(
                                stringResource(
                                    when (entry) {
                                        TestInputMode.TEXT -> R.string.test_input_mode_text
                                        TestInputMode.NUMBER -> R.string.test_input_mode_number
                                        TestInputMode.PASSWORD -> R.string.test_input_mode_password
                                    },
                                ),
                            )
                        },
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            PrismTextField(
                value = text,
                onValueChange = { text = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester),
                placeholder = { Text(stringResource(R.string.test_input_hint)) },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                keyboardOptions = KeyboardOptions(
                    keyboardType = when (mode) {
                        TestInputMode.TEXT -> KeyboardType.Text
                        TestInputMode.NUMBER -> KeyboardType.Number
                        TestInputMode.PASSWORD -> KeyboardType.Password
                    },
                ),
                visualTransformation = if (mode == TestInputMode.PASSWORD) {
                    PasswordVisualTransformation()
                } else {
                    VisualTransformation.None
                },
            )
            if (!isImeConfigured) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.test_input_not_current),
                    style = MaterialTheme.typography.bodyMedium,
                    color = prismColors.secondaryLabel,
                )
                PrismTextButton(
                    text = stringResource(R.string.test_input_switch_ime),
                    onClick = onSwitchIme,
                )
            }
            Spacer(Modifier.height(16.dp))
        }
        }
    }
}

/**
 * FAB 最终态的可测模型（S-L6）：主钮点按后的状态推导，与 MainScreen 内联
 * onClick 同口径——点按恒转一圈（spinDegrees += 360f），展开只在空闲时
 * 切换；运行态下旋转照常累加（Canvas 已被进度弧取代，转动等运行结束
 * 才兑现一次），展开态不动（不重复展开）。Compose 主机无截图手段，
 * 星芒坐标／600ms tween／点按转一圈由此处的纯函数钉住，星芒与旋转
 * 手感仍须真机验收。
 */
internal const val FAB_SPIN_STEP_DEGREES = 360f
internal const val FAB_SPIN_DURATION_MS = 600
internal const val FAB_ASTERISK_ARM_COUNT = 8

internal data class FabMainClickResult(val spinDegrees: Float, val expanded: Boolean)

internal fun nextFabMainState(
    spinDegrees: Float,
    expanded: Boolean,
    anyRunning: Boolean,
): FabMainClickResult = FabMainClickResult(
    spinDegrees = spinDegrees + FAB_SPIN_STEP_DEGREES,
    expanded = if (anyRunning) expanded else !expanded,
)

/** 星芒第 i 臂的角度（度）：首臂朝上（-90°），每臂 45°，共 8 臂。 */
internal fun fabAsteriskArmAngleDegrees(index: Int): Double = index * 45.0 - 90.0

/**
 * 星芒第 i 臂末端相对圆心的偏移（dotR 为末端圆点到圆心的距离，
 * 单位与调用方一致；定稿 dotR=12.2dp、圆点半径 2.3dp、臂宽 2.5dp、
 * 画布 32dp、米白 #DBD9C5）。
 */
internal fun fabAsteriskArmEnd(index: Int, dotR: Float): Pair<Float, Float> {
    val angle = Math.toRadians(fabAsteriskArmAngleDegrees(index))
    return (dotR * kotlin.math.cos(angle)).toFloat() to
        (dotR * kotlin.math.sin(angle)).toFloat()
}

/** FAB 栈展开后的单个动作：实心蓝绿圆钮（52dp）＋小字标签在下；
 * 图标 32dp，米白箭头。两动作字形为等尺寸圆箭头 PNG
 *（内容 120×120，128 框）：部署单向、同步双向。 */
/** Home uses the same scheme/status/keyboard sequence as the reference hub. */
@Composable
private fun HomeDashboard(
    onOpenSchema: () -> Unit,
    onDeploy: () -> Unit,
    onSync: () -> Unit,
    deploying: Boolean,
    syncing: Boolean,
    onOpenStats: () -> Unit,
    onOpenSkin: () -> Unit,
    onTryKeyboard: () -> Unit,
) {
    val context = LocalContext.current
    val directory = remember(context) { SchemeDirs.currentDirName(context) }
    var today by remember { mutableStateOf<InputStats.PeriodStats?>(null) }
    var streakDays by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) {
        val loaded = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            InputStats.snapshot(InputStats.Period.DAY) to InputStats.homeStreakDays()
        }
        today = loaded.first
        streakDays = loaded.second
    }
    // 主页深浅切换与皮肤页颜色模式同一落盘键（skin_library/color_mode）：
    // 太阳=LIGHT、月亮=DARK，选中态随实际深浅，预览调色板随模式重算。
    var colorMode by remember { mutableStateOf(SkinLibraryPrefs.getColorMode(context)) }
    val palette = remember(colorMode) { miniPreviewPalette(KeyboardColors.resolve(context)) }
    val keyboardDark = remember(colorMode) {
        com.jobeen.hime.skin.runtime.SkinColorMode.isDark(context)
    }

    // 1) 方案卡（对齐参考主页首卡）：左图标＋方案名/目录，右侧两枚胶囊按钮。
    GroupCard {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier.weight(1f).clickable(onClick = onOpenSchema),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .background(Color(0xFF9CC7F5), RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "→",
                        color = Color(0xFF1B3A6B),
                        style = prismType.title3,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (directory == SchemeDirs.INITIAL_DIR) {
                            stringResource(R.string.home_default_scheme)
                        } else {
                            directory
                        },
                        style = prismType.body,
                        fontWeight = FontWeight.SemiBold,
                        color = prismColors.label,
                        maxLines = 1,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = stringResource(R.string.home_current_scheme_dir) + " ›",
                        style = prismType.subheadline,
                        color = prismColors.secondaryLabel,
                        maxLines = 1,
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            HomePillButton(
                text = stringResource(if (deploying) R.string.home_deploying else R.string.fab_deploy),
                enabled = !deploying && !syncing,
                onClick = onDeploy,
            )
            Spacer(Modifier.width(8.dp))
            HomePillButton(
                text = stringResource(if (syncing) R.string.home_syncing else R.string.fab_sync),
                enabled = !deploying && !syncing,
                onClick = onSync,
            )
        }
    }
    Spacer(Modifier.height(12.dp))

    // 2) 输入统计卡（对齐参考第二卡）：标题＋有效时长徽标，大数字＋上屏徽标，
    //    分隔线下四列指标（均速/击键/码长/键准·回改）。
    val total = today?.total
    val chars = (total?.chars ?: 0L).toDouble()
    val keys = (total?.keypresses ?: 0L).toDouble()
    val typingSec = ((total?.typingMs ?: 0L) / 1000.0)
    GroupCard(modifier = Modifier.clickable(onClick = onOpenStats)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.home_today_input),
                style = prismType.subheadline,
                color = prismColors.secondaryLabel,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = stringResource(R.string.home_active_duration, (total?.typingMs ?: 0L) / 1000L, streakDays),
                style = prismType.caption1,
                color = prismColors.secondaryLabel,
                modifier = Modifier
                    .background(prismColors.fill, RoundedCornerShape(50))
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            )
            Spacer(Modifier.width(6.dp))
            PrismChevron()
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = (total?.chars ?: 0L).toString(),
                style = prismType.largeTitle,
                fontWeight = FontWeight.Bold,
                color = prismColors.label,
            )
            Text(
                text = stringResource(R.string.home_characters),
                style = prismType.body,
                color = prismColors.label,
                modifier = Modifier.padding(start = 4.dp, top = 8.dp),
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = stringResource(R.string.home_commit_count, total?.commits ?: 0L),
                style = prismType.caption1,
                color = prismColors.secondaryLabel,
                modifier = Modifier
                    .background(prismColors.fill, RoundedCornerShape(50))
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
        Spacer(Modifier.height(12.dp))
        GroupDivider()
        Row(modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp)) {
            HomeMetric(
                title = stringResource(R.string.home_average_speed),
                value = today?.avgSpeed?.let { "%.0f".format(it) } ?: "—",
                unit = stringResource(R.string.home_speed_unit),
                modifier = Modifier.weight(1f),
            )
            HomeMetric(
                title = stringResource(R.string.home_keypress_rate),
                value = if (typingSec > 0) "%.2f".format(keys / typingSec) else "—",
                unit = stringResource(R.string.home_keypress_unit),
                modifier = Modifier.weight(1f),
            )
            HomeMetric(
                title = stringResource(R.string.home_code_length),
                value = if (chars > 0) "%.2f".format(keys / chars) else "—",
                unit = stringResource(R.string.home_codelen_unit),
                modifier = Modifier.weight(1f),
            )
            HomeMetric(
                title = stringResource(R.string.home_accuracy),
                value = today?.accuracy?.let { "%.0f%%".format(it * 100.0) } ?: "—",
                unit = stringResource(R.string.home_accuracy_unit, total?.corrections ?: 0L),
                modifier = Modifier.weight(1f),
            )
        }
    }
    Spacer(Modifier.height(12.dp))

    // 3) 我的键盘卡（对齐参考第三卡）：标题＋完整体验，键盘预览，底部当前使用＋明暗切换。
    GroupCard {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 14.dp, bottom = 10.dp)
                .clickable(onClick = onTryKeyboard),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.home_my_keyboard),
                style = prismType.body,
                fontWeight = FontWeight.SemiBold,
                color = prismColors.label,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = stringResource(R.string.home_full_experience),
                style = prismType.subheadline,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Medium,
            )
            Spacer(Modifier.width(4.dp))
            PrismChevron()
        }
        HomeKeyboardPreview(
            palette = palette,
            modifier = Modifier.fillMaxWidth().clickable(onClick = onTryKeyboard),
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(
                    R.string.home_current_using,
                    stringResource(R.string.home_default_scheme),
                ),
                style = prismType.footnote,
                color = prismColors.secondaryLabel,
                modifier = Modifier.weight(1f),
            )
            Row(
                modifier = Modifier
                    .background(prismColors.fill, RoundedCornerShape(50))
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .background(
                            if (!keyboardDark) Color.White.copy(alpha = 0.18f)
                            else Color.Transparent,
                            RoundedCornerShape(50),
                        )
                        .clickable {
                            SkinLibraryPrefs.setColorMode(context, SkinColorMode.LIGHT)
                            colorMode = SkinColorMode.LIGHT
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Outlined.LightMode,
                        contentDescription = stringResource(R.string.color_mode_light),
                        tint = if (!keyboardDark) prismColors.label
                        else prismColors.secondaryLabel,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .background(
                            if (keyboardDark) Color.White.copy(alpha = 0.18f)
                            else Color.Transparent,
                            RoundedCornerShape(50),
                        )
                        .clickable {
                            SkinLibraryPrefs.setColorMode(context, SkinColorMode.DARK)
                            colorMode = SkinColorMode.DARK
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Outlined.DarkMode,
                        contentDescription = stringResource(R.string.color_mode_dark),
                        tint = if (keyboardDark) prismColors.label
                        else prismColors.secondaryLabel,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
    Spacer(Modifier.height(16.dp))

    // 4) 键盘皮肤区：标题＋入口卡（参考为皮肤网格，先保留入口行）。
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 6.dp)
            .clickable(onClick = onOpenSkin),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.keyboard_theme),
            style = prismType.body,
            fontWeight = FontWeight.SemiBold,
            color = prismColors.label,
            modifier = Modifier.weight(1f),
        )
        PrismChevron()
    }
    // 参考为两列皮肤卡网格：当前皮肤缩略卡＋进入皮肤库卡。
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        GlassSurface(
            modifier = Modifier.weight(1f).clickable(onClick = onOpenSkin),
            cornerRadius = 18.dp,
            style = GlassStyle.regular(prismColors.isDark),
        ) {
            Column(modifier = Modifier.fillMaxWidth().padding(10.dp)) {
                SkinMiniPreview(palette = palette, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.home_default_scheme),
                    style = prismType.footnote,
                    fontWeight = FontWeight.Medium,
                    color = prismColors.label,
                )
            }
        }
        GlassSurface(
            modifier = Modifier.weight(1f).clickable(onClick = onOpenSkin),
            cornerRadius = 18.dp,
            style = GlassStyle.regular(prismColors.isDark),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().height(112.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Style,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(28.dp),
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.home_skin_entry_desc),
                    style = prismType.footnote,
                    color = prismColors.secondaryLabel,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    modifier = Modifier.padding(horizontal = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun HomeMetric(title: String, value: String, unit: String?, modifier: Modifier = Modifier) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, style = prismType.footnote, color = prismColors.secondaryLabel, maxLines = 1)
        Spacer(Modifier.height(4.dp))
        Text(value, style = prismType.title3, color = prismColors.label, fontWeight = FontWeight.SemiBold, maxLines = 1)
        if (unit != null) {
            Spacer(Modifier.height(2.dp))
            Text(unit, style = prismType.caption1, color = prismColors.secondaryLabel, maxLines = 1)
        }
    }
}

@Composable
private fun HomePillButton(text: String, enabled: Boolean, onClick: () -> Unit) {
    GlassSurface(
        modifier = Modifier.clickable(enabled = enabled, onClick = onClick),
        cornerRadius = 20.dp,
        style = GlassStyle.pill(prismColors.isDark),
    ) {
        Text(
            text = text,
            style = prismType.subheadline,
            fontWeight = FontWeight.Medium,
            color = if (enabled) prismColors.label else prismColors.tertiaryLabel,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        )
    }
}

/** 主页键盘预览：按当前皮肤调色板画工具栏＋四行按键，替代原来的 72dp 条形缩略图。 */
@Composable
private fun HomeKeyboardPreview(palette: MiniPreviewPalette, modifier: Modifier = Modifier) {
    val keyShape = RoundedCornerShape(9.dp)
    Column(
        modifier = modifier
            .background(palette.background, RoundedCornerShape(16.dp))
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            listOf(
                Icons.Outlined.Apps,
                Icons.Outlined.EmojiEmotions,
                Icons.Outlined.Edit,
                Icons.Outlined.ContentPaste,
                Icons.Outlined.ContentPaste,
                Icons.Outlined.KeyboardArrowDown,
            ).forEach { icon ->
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = palette.keyText.copy(alpha = 0.92f),
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        PreviewKeyRow(listOf("，", "1 @/.", "2 ABC", "3 DEF", "⌫"), special = setOf(0, 4), weights = listOf(0.8f, 1f, 1f, 1f, 1f), palette = palette, keyShape = keyShape)
        PreviewKeyRow(listOf("。", "4 GHI", "5 JKL", "6 MNO", "换行"), special = setOf(0, 4), weights = listOf(0.8f, 1f, 1f, 1f, 1f), palette = palette, keyShape = keyShape)
        PreviewKeyRow(listOf("？", "7 PQRS", "8 TUV", "9 WXYZ", "发送"), special = setOf(0, 4), weights = listOf(0.8f, 1f, 1f, 1f, 1f), palette = palette, keyShape = keyShape)
        PreviewKeyRow(listOf("！", "123", "Hime", "中/英"), special = setOf(0, 1, 3), weights = listOf(0.8f, 1f, 2.2f, 1f), palette = palette, keyShape = keyShape, accent = setOf(2))
    }
}

@Composable
private fun PreviewKeyRow(
    labels: List<String>,
    special: Set<Int>,
    weights: List<Float>,
    palette: MiniPreviewPalette,
    keyShape: androidx.compose.ui.graphics.Shape,
    accent: Set<Int> = emptySet(),
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        labels.forEachIndexed { index, label ->
            val isSpecial = index in special
            val isAccent = index in accent
            Box(
                modifier = Modifier
                    .weight(weights.getOrNull(index) ?: 1f)
                    .height(34.dp)
                    .background(
                        when {
                            isAccent -> Color(0xFF6FE3C8)
                            isSpecial -> palette.special
                            else -> palette.key
                        },
                        keyShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = prismType.caption1,
                    fontWeight = FontWeight.Medium,
                    color = when {
                        isAccent -> Color(0xFF0B3B33)
                        isSpecial -> palette.specialText
                        else -> palette.keyText
                    },
                    maxLines = 1,
                )
            }
        }
    }
}

/** Settings hub tile: a separate live-glass card, matching the grouped panels used inside settings. */
@Composable
private fun SettingsCategoryCard(
    category: SettingsCategory,
    onClick: () -> Unit,
) {
    val dark = prismColors.isDark
    GlassSurface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        cornerRadius = 22.dp,
        style = GlassStyle.regular(dark),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 15.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .background(prismColors.secondaryLabel.copy(alpha = 0.12f), RoundedCornerShape(15.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = category.icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp),
                )
            }
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(category.titleRes),
                    style = prismType.body,
                    fontWeight = FontWeight.SemiBold,
                    color = prismColors.label,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = stringResource(category.subtitleRes),
                    style = prismType.subheadline,
                    color = prismColors.secondaryLabel,
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(
                text = "›",
                style = prismType.title2,
                color = prismColors.tertiaryLabel,
            )
        }
    }
}

/** Small context panel at the top of a category page; the actual options stay grouped below it. */
@Composable
private fun SettingsCategoryOverview(category: SettingsCategory) {
    val dark = prismColors.isDark
    GlassSurface(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 22.dp,
        style = GlassStyle.regular(dark),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = category.icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(28.dp),
            )
            Spacer(Modifier.width(14.dp))
            Text(
                text = stringResource(category.subtitleRes),
                style = prismType.subheadline,
                color = prismColors.secondaryLabel,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = stringResource(R.string.settings_entry_count, category.entries.size),
                style = prismType.caption1,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

private enum class FabGlyph { DEPLOY, SYNC }

@Composable
private fun FabAction(
    label: String,
    glyph: FabGlyph,
    running: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    // 动作钮（2026-11-12 他定）：与主钮同一套，52dp 实心蓝绿圆钮＋米白箭头，
    // 点按也不留涟漪，与主钮一致。
    val actionInteractionSource = remember { MutableInteractionSource() }
    Column(
        modifier = Modifier
            .clickable(
                enabled = enabled,
                indication = null,
                interactionSource = actionInteractionSource,
                onClick = onClick,
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .background(FabTeal, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (running) {
                // 运行态只留旋转弧：默认底圈会在钮上画成实心白块，置透明去掉。
                CircularProgressIndicator(
                    modifier = Modifier.size(26.dp),
                    color = Color.White,
                    strokeWidth = 2.dp,
                    trackColor = Color.Transparent,
                )
            } else {
                val glyphColor = FabCream
                Image(
                    painter = painterResource(
                        if (glyph == FabGlyph.DEPLOY) R.drawable.ic_fab_deploy
                        else R.drawable.ic_fab_sync,
                    ),
                    contentDescription = null,
                    modifier = Modifier.size(32.dp),
                    colorFilter = ColorFilter.tint(glyphColor, BlendMode.SrcIn),
                )
            }
        }
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            style = prismType.caption2,
            color = prismColors.secondaryLabel,
        )
    }
}

/** 底栏页签文案：与参考五页签逐字一致。 */
private fun dockLabels(): Map<HimeTab, String> = himeDockLabels()

/**
 * 页签页顶栏标题。Jime 的底栏写「关于」、页标题写「关于我们」——
 * 两者不是同一串文案，所以单独给一份，不能复用 [dockLabels]。
 */
private fun pageTitles(): Map<HimeTab, String> = dockLabels() + (HimeTab.ABOUT to "关于")

/** 搜索面包屑兜底组名；目录页优先使用八个设置分类。 */
@Composable
private fun groupTitle(group: MainSettingGroup): String = when (group) {
    MainSettingGroup.HOME -> stringResource(R.string.main_group_home)
    MainSettingGroup.SETTINGS -> stringResource(R.string.main_group_settings)
    MainSettingGroup.FILES -> stringResource(R.string.main_group_files)
    MainSettingGroup.TOOLS -> stringResource(R.string.main_group_tools)
    MainSettingGroup.ABOUT -> stringResource(R.string.main_group_about)
}
