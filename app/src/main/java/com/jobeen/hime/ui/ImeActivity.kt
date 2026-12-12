package com.jobeen.hime.ui

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import com.jobeen.hime.R
import com.jobeen.hime.base.util.AppLanguage
import com.jobeen.hime.ui.screen.HimeTab
import com.jobeen.hime.ui.screen.himeDockLabels
import com.jobeen.hime.ui.theme.AppAppearance
import com.jobeen.hime.ui.theme.AppAppearanceMode
import com.jobeen.hime.ui.theme.AppAppearanceState
import com.jobeen.hime.ui.theme.HimeThemeSettings
import com.jobeen.hime.ui.theme.ImeTheme
import com.jobeen.hime.ui.theme.TabAnimation
import com.jobeen.hime.ui.theme.prism.LiquidPrismDock
import com.jobeen.hime.ui.theme.prism.LocalGlassBackdrop
import com.jobeen.hime.ui.theme.prism.PrismBackdrop
import com.jobeen.hime.ui.theme.prism.PrismDockItem
import com.jobeen.hime.ui.theme.prism.PrismDockMemory
import com.jobeen.hime.ui.theme.prism.PrismMotion
import com.jobeen.hime.ui.theme.prism.rememberLifecycleGatedLayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop

/**
 * Activity 基类（WO42 §3-1）：21 个 Activity 复制的同一段模板只留一份——
 * 创建时记下外观模式，onResume 比对、变了才重建（返回即刷新）。
 * 只搬运，零行为变化：
 * - 各子类原 onCreate 的其余工作（状态恢复、启动器、偏好读取等）在
 *   [onCreateBeforeContent] 里做（记外观模式、调 edge-to-edge 之后、
 *   setContent 之前，与旧顺序一致）；WordCreation 的事后工作
 *   （loadDictList）在子类 onCreate 里、super.onCreate 之后做。
 * - 旧代码不调 enableEdgeToEdge 的 5 页覆写 [useEdgeToEdge] 为 false。
 * - onResume 有额外工作的 3 页覆写 [onResumeExtra]（顺序与旧代码一致：
 *   额外工作先、刷新判定后）。
 * - 主题字号一律取 [AppAppearance.themeMode] 现值。
 *
 * 2026-12-10：**页面骨架整段照搬 Jime `ImeActivity`**（1.1.21.18）。
 * 这一步是「底栏液态玻璃没做到」的真正解法：Jime 在 Activity 层录**两份**
 * 背板——`bgBackdrop` 只录极光（卡片采样它）、`contentBackdrop` 录
 * 「极光＋整页内容」（底栏采样它）。Hime 之前只有前者，底栏采到的区域
 * 是全透明的，shader 拿不到任何背景色可折射，于是退化成一块 48% 纯色
 * tint —— 不是参数抄错，是根本没有可折射的内容。同时底栏从 MainScreen
 * 上移到这一层，与 Jime 一样「任何页面都在」（含二级页，二级页只是
 * 没有选中项）。
 */
abstract class ImeActivity : ComponentActivity() {

    // 返回即刷新：创建时记下的外观模式；onResume 比对，变了才重建。
    private var createdAppearanceMode: AppAppearanceMode? = null

    /** 是否调用 enableEdgeToEdge：缺省 true；旧代码不调的 5 页覆写为 false。 */
    protected open val useEdgeToEdge: Boolean = true

    /**
     * onResume 额外工作（缺省无）：MainActivity（刷新 imeConfiguredState）、
     * SetupActivity（checkImeStatus）、UserDictActivity（字典重载＋同步显示刷新）
     * 在此做；执行顺序与旧代码一致（额外工作先、刷新判定后）。
     */
    protected open fun onResumeExtra() {}

    /**
     * onCreate 预备工作（缺省无）：在基类记外观模式、调 edge-to-edge
     * 之后、setContent 之前执行；顺序与旧代码一致。BackupActivity
     * （待办恢复＋观察者）、MainActivity（主题迁移＋启动器）、
     * SetupActivity（checkImeStatus）、UserDictActivity（偏好＋调度）
     * 在此做。
     */
    protected open fun onCreateBeforeContent(savedInstanceState: Bundle?) {}

    override fun attachBaseContext(base: Context) {
        // C10：应用语言包裹（基类覆盖全部 ImeActivity 子类）。
        super.attachBaseContext(AppLanguage.wrap(base))
    }

    @Composable
    protected abstract fun Content()

    /**
     * 底栏页签下标：只有 4 个页签页覆写，二级页一律 -1（不画选中胶囊）。
     *
     * Jime 的注释（原样保留这条教训）：不要拿 `javaClass.simpleName` 做子串
     * 匹配——`ToolbarActivity` 会命中 `startsWith("Tool")` 被判成「工具」页，
     * `FileBrowserActivity` 被 `contains("File")` 判成「文件」页，一进二级页
     * 底栏就高亮到别的页签。改成显式声明，谁都不靠猜。
     */
    open val dockIndex: Int get() = -1

    /**
     * 是否显示底栏。初始化/设置向导页覆写为 false：这两页是
     * for-result 启动，点底栏 finish 本页会让主页收到
     * RESULT_CANCELED 并自关退出应用（深审 A 组 P0-2）。
     */
    open val showDock: Boolean get() = true

    /**
     * 点底栏：默认＝回主页并落到该页签（二级页都走这条）。
     *
     * REORDER_TO_FRONT 复用栈里已有的 MainActivity（不重建、不叠栈），
     * SINGLE_TOP 保证 onNewIntent 能收到目标页签；随后 finish 本页，
     * 免得栈里攒下一串设置页（Jime P1-2 的同一个坑）。
     */
    protected open fun onDockSelect(index: Int) {
        // 起点＝你真正停着的那个页签。二级页上 dockIndex = -1，但它的父页签
        // 还记在 currentTab 里——从二级页点底栏时胶囊要从父页签滑过来，
        // 而不是凭空出现在目标格（Jime 注释原话）。
        val mem = PrismDockMemory
        val from = if (dockIndex >= 0) dockIndex else mem.currentTab
        mem.lastIndex = from
        mem.lastDirection = if (from >= 0 && index < from) -1 else 1
        mem.slideFrom = from
        mem.slideFor = index
        mem.enterFor = index
        mem.enterProgress = 0f

        val tab = HimeTab.entries.getOrNull(index) ?: return
        startActivity(
            Intent(this, MainActivity::class.java)
                .addFlags(
                    Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP,
                )
                .putExtra(MainActivity.EXTRA_TAB, tab.name),
        )
        // 窗口转场一律置零（Jime onDockSelect 同口径）：系统
        // slide_in_left/slide_out_right 会把整个窗口（含底栏）一起平移，
        // 底栏跟着滑走、玻璃背板断开再接上，看起来就是「玻璃没了」。
        // 换页动效交给内容层 enterProgress 做，底栏留在原位。
        // 注意 applyFadeTransition 在 API 34+ 走 overrideActivityTransition，
        // 只调 overridePendingTransition(0, 0) 压不住它——底栏切页会再叠
        // 一层 180ms 窗口淡入与内容滑动打架；两条路都置零。
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, 0, 0)
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        }
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applyFadeTransition()
        createdAppearanceMode = AppAppearance.getMode(this)
        if (useEdgeToEdge) enableEdgeToEdge()
        onCreateBeforeContent(savedInstanceState)
        setContent {
            // 订阅主题切换（AppAppearanceState 版本号）：在主题页点一下就原地换色，
            // 不必先退出再回来；onResume 的 recreate 仍保留，用于跨页返回的兜底。
            AppAppearanceState.observe()
            // Kyant0 Backdrop 的两份背板（录制子树里都不能包含采样它的面板）：
            // bgBackdrop      录「极光背景」，卡片、按钮、弹层采样它；
            // contentBackdrop 录「极光＋整页内容」，底栏（兄弟节点）采样它，
            //                 于是滚动时行文字会真的从底栏玻璃内部穿过。
            // 背板图层只在可见时存在——onStop 时离组释放显存，onStart 时重建。
            val bgBackdrop = rememberLifecycleGatedLayerBackdrop()
            val contentBackdrop = rememberLifecycleGatedLayerBackdrop()
            ImeTheme(
                themeMode = AppAppearance.themeMode(this),
                dynamicColor = AppAppearance.useDynamicColor(this),
            ) {
                Box(Modifier.fillMaxSize()) {
                    // 内容层：录进 contentBackdrop 供底栏采样。
                    // **极光背景必须录进同一层**：若 bgBackdrop 是 contentBackdrop
                    // 的兄弟节点，底栏采到的只是「内容层」——而内容层在底栏那块
                    // 区域是全透明的（alpha≈0），shader 拿不到任何背景色可折射。
                    Box(
                        Modifier
                            .fillMaxSize()
                            .then(
                                if (contentBackdrop != null) {
                                    Modifier.layerBackdrop(contentBackdrop)
                                } else {
                                    Modifier
                                },
                            ),
                    ) {
                        // 极光场再单独录一层 bgBackdrop，给内容里的玻璃卡采样
                        // （bgBackdrop 的子树里只有极光、没有卡片，不会递归）。
                        Box(
                            Modifier
                                .fillMaxSize()
                                .then(
                                    if (bgBackdrop != null) {
                                        Modifier.layerBackdrop(bgBackdrop)
                                    } else {
                                        Modifier
                                    },
                                ),
                        ) { PrismBackdrop() }

                        // 页签切换进场（照 Jime ImeActivity 现行版逐项对齐，
                        // 本地模型版把这段放在 MainScreen 本地 Animatable +
                        // graphicsLayer 里，与 Jime 不一致、实测有问题，不作参照）：
                        // - 进度放 PrismDockMemory.enterProgress，点击那一刻
                        //   置 0，目标页第一帧即 0，不闪一帧全亮（本地模型版
                        //   LaunchedEffect 里 snapTo(0)，先全亮一帧再跳回 0）；
                        // - SLIDE：TabSlideMs、alpha 0.6→1、位移 0.12 屏宽；
                        //   FADE：TabFadeMs、只淡入无位移；两档共用 TabEasing
                        //   （本地模型版两档都用 TabSlideMs）；
                        // - 用 alpha()/offset() 不用 graphicsLayer：后者把内容
                        //   缓存成 render node，底栏背板采样到旧贴图，内容
                        //   穿不过玻璃（Jime 实测）；
                        // - 减弱动效只去位移，alpha 仍 0.6→1（本地模型版改成
                        //   0→1 全淡）。
                        // 与 Jime 的唯一结构差：Hime 四页签同在一个
                        // MainActivity，原地切页签不走 onResume，effect 键
                        // 另加 myDockIndex 触发进场；数值与曲线不改。
                        val slideIn =
                            HimeThemeSettings.tabAnimation == TabAnimation.SLIDE
                        val pageWidthDp =
                            LocalConfiguration.current.screenWidthDp
                        val myDockIndex = dockIndex
                        val isEnterTarget = myDockIndex >= 0 &&
                            myDockIndex == PrismDockMemory.enterFor
                        val progress = if (isEnterTarget) {
                            PrismDockMemory.enterProgress
                        } else {
                            1f
                        }
                        LaunchedEffect(
                            PrismDockMemory.resumeTick,
                            isEnterTarget,
                            myDockIndex,
                        ) {
                            val mem = PrismDockMemory
                            if (!isEnterTarget || mem.enterProgress >= 1f) {
                                return@LaunchedEffect
                            }
                            animate(
                                initialValue = mem.enterProgress,
                                targetValue = 1f,
                                animationSpec = tween(
                                    durationMillis = if (slideIn) {
                                        PrismMotion.TabSlideMs
                                    } else {
                                        PrismMotion.TabFadeMs
                                    },
                                    easing = PrismMotion.TabEasing,
                                ),
                            ) { v, _ -> mem.enterProgress = v }
                        }
                        Box(
                            Modifier
                                .fillMaxSize()
                                .alpha(
                                    if (slideIn) {
                                        PrismMotion.tabSlideAlpha(progress)
                                    } else {
                                        progress
                                    },
                                )
                                .offset(
                                    x = if (slideIn) {
                                        PrismMotion.tabSlideOffsetX(
                                            progress,
                                            pageWidthDp.toFloat(),
                                            PrismDockMemory.lastDirection,
                                            PrismMotion.isReducedMotion(),
                                        ).dp
                                    } else {
                                        0.dp
                                    },
                                    y = 0.dp,
                                ),
                        ) {
                            CompositionLocalProvider(
                                LocalGlassBackdrop provides bgBackdrop,
                            ) { Content() }
                        }
                    }

                    // 全页底栏：悬浮玻璃胶囊，四个页签；初始化/向导页不挂。
                    val floating = HimeThemeSettings.floatingBar
                    if (showDock) LiquidPrismDock(
                        items = dockItems(),
                        selectedIndex = dockIndex,
                        onSelect = { idx -> onDockSelect(idx) },
                        glassBackdrop = contentBackdrop,
                        floating = floating,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .then(
                                // 悬浮：留 21dp 边距浮起来；停靠：通栏贴底。
                                // navigation_dock：_edgeMargin = 21（左右**和底部**）、
                                // _shadowRoom = 8（只有顶部留给投影）。
                                if (floating) {
                                    Modifier.padding(
                                        start = 21.dp,
                                        end = 21.dp,
                                        top = 8.dp,
                                        bottom = 21.dp,
                                    )
                                } else {
                                    Modifier
                                },
                            ),
                    )
                }
            }
        }
    }

    /**
     * 窗口转场：滑动 → 交叉淡入淡出（「视觉问题」的 B 方案）。
     *
     * 症状：从设置子页左滑返回主页时，录屏里能看到**两页并排**，而且
     * **两条底栏**一起平移——子页一条、主页一条。根因不是漏画背景
     * （每个 Activity 根部都被极光铺满、不透明），而是系统窗口转场把
     * 两个窗口按左右错位摆放，而底栏是画在每个 Activity 里的。
     *
     * A 方案是「把转场时长置零」（硬切）：两页确实不再并排，但页面切换
     * 变得生硬，也丢了系统返回手势的跟手感。B 方案保留过渡，只把位移
     * 换成透明度：两页叠在同一位置，两条底栏因为坐标完全重合，
     * 视觉上始终只有一条，同时仍有 180ms 的柔和过渡。
     *
     * API 34+ 用 overrideActivityTransition（对系统返回手势生效）；
     * 更低版本退到 overridePendingTransition。
     */
    private fun applyFadeTransition() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(
                OVERRIDE_TRANSITION_OPEN,
                R.anim.hime_fade_in,
                R.anim.hime_fade_out,
            )
            overrideActivityTransition(
                OVERRIDE_TRANSITION_CLOSE,
                R.anim.hime_fade_in,
                R.anim.hime_fade_out,
            )
        } else {
            @Suppress("DEPRECATION")
            overridePendingTransition(R.anim.hime_fade_in, R.anim.hime_fade_out)
        }
    }

    private fun dockItems(): List<PrismDockItem> {        val labels = himeDockLabels()
        return HimeTab.entries.map { PrismDockItem(it.icon, labels[it] ?: "") }
    }

    /**
     * 返回即刷新：从外观页返回时，若应用外观模式已变则重建本页，
     * 主题立即生效；模式未变不重建；重建后新模式即记录值，不循环。
     */
    override fun onResume() {
        super.onResume()
        // 记下「最后真正待过的页签」。二级页（dockIndex = -1）不覆盖它，
        // 所以从二级页点底栏时，胶囊能从父页签那一格起步滑过来。
        if (dockIndex >= 0) {
            PrismDockMemory.currentTab = dockIndex
        }
        // 页面重新可见 → 底栏强制对齐到本页页签：页签之间用 REORDER_TO_FRONT
        // 复用 Activity 实例，Compose 树不重建，胶囊会停在上一次被动画推过去
        // 的格子上；自增这个计数器让底栏重跑对齐。
        PrismDockMemory.resumeTick++
        onResumeExtra()
        val recordedAppearanceMode = createdAppearanceMode
        if (recordedAppearanceMode != null &&
            AppAppearance.appearanceModeChanged(recordedAppearanceMode, AppAppearance.getMode(this))
        ) {
            recreate()
        }
    }
}
