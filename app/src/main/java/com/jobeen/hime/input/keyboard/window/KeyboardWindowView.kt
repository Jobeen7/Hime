package com.jobeen.hime.input.keyboard.window

import android.annotation.SuppressLint
import android.Manifest
import android.content.Context
import android.content.SharedPreferences
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.util.TypedValue
import android.view.Choreographer
import android.graphics.Outline
import android.graphics.Path
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.widget.FrameLayout
import java.io.File
import com.jobeen.hime.input.keyboard.KeyPressOrder
import com.jobeen.hime.input.keyboard.impl.IKeyboard
import com.jobeen.hime.input.keyboard.impl.ISubCollectionPageable
import com.jobeen.hime.input.keyboard.impl.ISidePanelKeyboard
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isGone
import com.jobeen.hime.R
import com.jobeen.hime.data.keyboard.theme.GlobalFonts
import com.jobeen.hime.skin.runtime.GlassMaterialPolicy
import com.jobeen.hime.skin.effects.KeyEffectPrefs
import com.jobeen.hime.skin.effects.KeyboardTopStyle
import com.jobeen.hime.data.keyboard.theme.KeyboardColors
import com.jobeen.hime.skin.image.BackgroundRenderView
import com.jobeen.hime.skin.image.BackgroundStudioLogic
import com.jobeen.hime.skin.image.BackgroundStudioStore
import com.jobeen.hime.data.keyboard.theme.MonetMappingPrefs
import com.jobeen.hime.skin.image.SkinImageStore
import com.jobeen.hime.skin.image.VideoBackgroundView
import com.jobeen.hime.skin.image.UserBackgroundStore
import com.jobeen.hime.skin.library.SkinLibraryPrefs
import com.jobeen.hime.skin.perf.PerfMonitor
import com.jobeen.hime.skin.layout.CompactLayoutGenerator
import com.jobeen.hime.data.manager.CandidateLinePolicy
import com.jobeen.hime.data.merge.FloatingKeyboard
import com.jobeen.hime.data.manager.CandidateManager
import com.jobeen.hime.data.merge.GlossaryStore
import com.jobeen.hime.data.merge.LanguageLearning
import com.jobeen.hime.data.merge.LanguageLearningPrefs
import com.jobeen.hime.data.merge.MergeFeatureGate
import com.jobeen.hime.data.merge.MergeWiring
import com.jobeen.hime.data.merge.SyllableStrip
import com.jobeen.hime.input.panel.GlossaryStripView
import com.jobeen.hime.data.manager.SchemaManager
import com.jobeen.hime.data.manager.KeyboardManager
import com.jobeen.hime.input.panel.toolbar.ToolbarUserStore
import com.jobeen.hime.engine.data.CandidateFrameGate
import com.jobeen.hime.engine.data.CandidatePinYin
import com.jobeen.hime.engine.data.EngineMessage
import com.jobeen.hime.engine.data.candidatesContentEqual
import com.jobeen.hime.skin.model.DynamicTextSource
import com.jobeen.hime.input.keyboard.impl.EmojiKeyboard
import com.jobeen.hime.base.log.DiagLog
import com.jobeen.hime.input.keyboard.impl.FloatPanelKeyboard
import com.jobeen.hime.input.keyboard.impl.LayoutSwitchKeyboard
import com.jobeen.hime.input.keyboard.impl.NumberKeyboard
import com.jobeen.hime.input.keyboard.impl.PanelKeyboard
import com.jobeen.hime.input.keyboard.impl.QwertyKeyboard
import com.jobeen.hime.input.keyboard.impl.ReturnPathKeyboard
import com.jobeen.hime.input.keyboard.impl.SymbolKeyboard
import com.jobeen.hime.input.keyboard.impl.T9Keyboard
import com.jobeen.hime.input.keyboard.key.KeyActionListener
import com.jobeen.hime.input.keyboard.key.KeyboardAction
import com.jobeen.hime.input.panel.KawaiiPanel
import com.jobeen.hime.input.pinner.PreeditPinner
import com.jobeen.hime.input.speech.SpeechOverlayView
import com.jobeen.hime.base.speech.SherpaSpeechClient
import com.jobeen.hime.base.speech.SpeechUiBridge
import com.jobeen.hime.base.speech.VoiceInputSwitchStore
import com.jobeen.hime.base.speech.VoiceToAi
import com.jobeen.hime.base.speech.VoiceToAiPrefs
import com.jobeen.hime.data.ai.VoiceAiEngineChain
import com.jobeen.hime.base.speech.cloud.BuiltinPlugins
import com.jobeen.hime.base.speech.cloud.CloudSessionFailure
import com.jobeen.hime.base.speech.cloud.CloudVoiceGate
import com.jobeen.hime.base.speech.cloud.CloudVoiceGateResult
import com.jobeen.hime.base.speech.cloud.CloudVoiceGeneration
import com.jobeen.hime.base.speech.cloud.CloudVoiceSession
import com.jobeen.hime.base.speech.cloud.KeystoreSecretStore
import com.jobeen.hime.base.speech.cloud.PluginStore
import com.jobeen.hime.base.speech.cloud.SecretStore
import com.jobeen.hime.base.speech.cloud.ServiceTextSink
import com.jobeen.hime.base.speech.cloud.SharedPrefsStore
import com.jobeen.hime.base.speech.cloud.VoiceRecorderAdapter
import com.jobeen.hime.base.speech.failover.AsrEngineRef
import com.jobeen.hime.base.speech.failover.AsrFailoverChain
import com.jobeen.hime.base.speech.failover.AsrFailoverSession
import com.jobeen.hime.base.speech.failover.BackupCandidate
import com.jobeen.hime.base.speech.failover.resolveBackupPluginId
import com.jobeen.hime.base.speech.failover.toAsrFailureKind
import com.jobeen.hime.base.util.TraditionalConverter
import com.jobeen.hime.input.CombineActionDispatcher
import com.jobeen.hime.input.ImeInputMethodService
import com.jobeen.hime.input.InputKeyGate
import com.jobeen.hime.input.InputKeyGateResult
import com.jobeen.hime.input.TypedUndoLedger
import com.jobeen.hime.input.ImeInputConnection
import com.jobeen.hime.input.dialog.SchemaPickerDialog
import com.jobeen.hime.input.keyboard.impl.GenericLayoutKeyboard
import com.jobeen.hime.skin.compat.CustomLayoutStore
import com.jobeen.hime.skin.layout.LayoutKeyDefBuilder
import com.jobeen.hime.skin.layout.LayoutModel
import com.jobeen.hime.skin.pack.LayoutPackStore
import com.jobeen.hime.skin.model.OptionLabelResolver
import com.jobeen.hime.skin.model.OptionStateMapper
import com.jobeen.hime.skin.runtime.BuiltinFallbackLayout
import com.jobeen.hime.skin.runtime.LayoutTypeRouting
import com.jobeen.hime.skin.appearance.AppearanceStore
import com.jobeen.hime.skin.runtime.SkinColorMode
import com.jobeen.hime.skin.store.SkinSnapshotStore
import com.jobeen.hime.base.util.appScope
import com.jobeen.hime.engine.EngineFactory
import com.jobeen.hime.engine.rime.core.IRimeJob
import com.jobeen.hime.engine.rime.core.RimeSchema
import com.jobeen.hime.engine.rime.util.OptionsApplier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.jobeen.hime.input.keyboard.impl.T14Keyboard
import com.jobeen.hime.input.keyboard.impl.T15Keyboard
import com.jobeen.hime.input.keyboard.impl.T17Keyboard
import com.jobeen.hime.input.keyboard.impl.T18Keyboard
import com.jobeen.hime.input.panel.PanelListener
import kotlin.math.roundToInt

/**
 * 底部 Insets 决议状态（纯逻辑，可单测；对照来源仓「分发值唯一
 * 权威」）：系统分发给 IME 窗口的值是唯一权威，主题刷新/配置
 * 变化不得清掉它——清掉后自算（currentWindowMetrics，非分发
 * 来源）会算出小一截的值并被缓存坐实，系统 Insets 没变不会
 * 重新分发，错位一直留到收起重开。自算只作从未收到分发时的
 * 临时值且不回写；分发值合法为 0（手势导航）与未分发用
 * null 区分，不用 0 哨兵。
 */
internal class BottomInsetState {
    private var dispatched: Int? = null

    /** 记分发值；变化（含首次）返回 true，调用方据此重排。 */
    fun onDispatched(bottom: Int): Boolean {
        if (dispatched == bottom) return false
        dispatched = bottom
        return true
    }

    fun resolve(ignoreInsets: Boolean, computed: () -> Int): Int {
        if (ignoreInsets) return 0
        return dispatched ?: computed()
    }
}

@SuppressLint("ViewConstructor")
class KeyboardWindowView(
    context: Context,
    private val keyboardStateManager: KeyboardStateManager,
    private val panelListener: PanelListener? = null,
) : FrameLayout(context), IManagedView {

    companion object {
        /** 选项态刷新竞态重试上限（切方案/会话未就绪时重读次数）。 */
        private const val OPTION_REFRESH_RETRIES = 3

        /** 选项态刷新竞态重试间隔（毫秒）。 */
        private const val OPTION_REFRESH_RETRY_DELAY_MS = 200L

        const val PANEL_HEIGHT_DP = 48

        /** 配色刷新防抖窗口：窗口内的多次设置变更合并为一次全量刷新 */
        const val REFRESH_COLORS_DEBOUNCE_MS = 200L

        /**
         * m8/m-12：窗口背景解码回调的去留判定（纯函数，JVM 可单测）。
         * - 位图为 null → 解码失败（不重试，见 #330 设计口径）；
         * - 请求资产 ≠ 当前资产或 ≠ 有效资产 → 过期结果；
         * - 其余 → 应用。
         */
        internal fun decideWindowBackgroundApply(
            bitmapNull: Boolean,
            requestedAsset: String?,
            currentAsset: String?,
            effectiveAsset: String?,
        ): WindowBackgroundDecision {
            if (bitmapNull) return WindowBackgroundDecision.DECODE_FAILED
            if (requestedAsset != currentAsset || requestedAsset != effectiveAsset) {
                return WindowBackgroundDecision.STALE
            }
            return WindowBackgroundDecision.APPLY
        }
    }

    /** m8/m-12：窗口背景解码回调的去留判定结果。 */
    internal enum class WindowBackgroundDecision { APPLY, DECODE_FAILED, STALE }

    private var cachedColors: KeyboardColors.ColorScheme = KeyboardColors.resolve(context)

    /**
     * 内联自动填充条区覆盖层（Android 11+）：密码管理器胶囊的宿主，覆盖在
     * 条区矩形上；默认 GONE。条区视图本身从不 GONE，隐藏本层即恢复正常条区。
     */
    private val inlineAutofillBar = InlineAutofillBar(context)

    /** 内联自动填充会话有效标志：onStartInput 置真，onFinishInputView 置假。 */
    private var inlineFieldActive: Boolean = false

    /**
     * 内联自动填充待重放缓存（R-2）：组字中到达被门控拦掉的建议暂存于此，
     * 组字结束时由 updateDynamicPreedit 重放一次。主线程独占：showInlineAutofill
     * （服务经 mainHandler post）、updateDynamicPreedit（引擎消息流跑在服务
     * Main 作用域）、onStartInput／onFinishInputView（输入法生命周期回调）、
     * onDetach（窗口回调）全在主线程，故不加同步。
     */
    private var pendingInlineAutofill: Pair<List<View>, List<View>>? = null

    // GIF 背景：首帧位图走既有解码链（摆放/镜像/回落），动图层
    // 经 SkinImageStore.requestAnimated 盖在卡内渲染层循环播放
    // （Android 9+；低版本/解码失败只显示首帧）。

    /** 当前已应用的背景图资产 id；解码完成前为请求中的 id，位图到手后不变。 */
    private var windowBackgroundAsset: String? = null
    /** C3：上次应用的背景是否来自用户覆盖（refreshColorsIfChanged 门控用）。 */
    private var windowBackgroundIsUserOverride: Boolean = false
    private var windowBackgroundBitmap: android.graphics.Bitmap? = null
    /** 当前动图层对应的资产 id（防重复请求；换图即清）。 */
    private var animatedBackgroundAsset: String? = null
    /**
     * 背景图效果变换后的位图缓存（C1+C2）：原图仍在
     * windowBackgroundBitmap；变换（模糊/亮度）只在主题刷新时做一次，
     * 键 = 资产 + 半径 + 亮度（见 [BackgroundImageEffect.effectCacheKey]），
     * 不进按键热路径。无效果时本字段恒 null，直接挂原图。
     */
    private var windowBackgroundEffectKey: String? = null
    private var windowBackgroundTransformedBitmap: android.graphics.Bitmap? = null
    /**
     * 背景渲染层（摆放/动态/镜像/轮播淡入）：垫在键盘卡最底，
     * 玻璃时挂 RenderEffect 模糊、非玻璃时挂变换位图，两路同层。
     * 卡外镜像层垫在根视图键盘卡之下（单手窄卡两侧/下方延伸）。
     * 视频层与渲染层互斥显示。内存上限：当前位图＋淡出上一张
     * ＋变换位图，各一份，解码尺寸按键盘框（SkinImageStore）。
     */
    private val backgroundRenderView = BackgroundRenderView(context)
    private val backgroundMirrorView = BackgroundRenderView(context)
    private val videoBackgroundView = VideoBackgroundView(context)

    /** 背景工作室设置缓存（applyWindowBackground 时重读，时钟 tick 用）。 */
    private var studioSettings: BackgroundStudioStore.Settings =
        BackgroundStudioStore.Settings()
    private var studioUserOverride: String? = null

    /** 动态背景时钟：已走毫秒（收起停住、再弹出接着走，不跳）。 */
    private var motionElapsedMs: Long = 0L
    private var motionSlideIndex: Int = 0
    private var motionClockRunning: Boolean = false
    private var slideFadeStartMs: Long = -1L
    private var videoErrorFallback: Boolean = false
    private var lastVideoAsset: String? = null

    private val motionTick = object : Runnable {
        override fun run() {
            if (!motionClockRunning) return
            // 输入法不可见即停钟（不留后台定时器）；再可见时由
            // onWindowVisibilityChanged/applyWindowBackground 重启。
            if (!isShown || windowVisibility != View.VISIBLE) {
                motionClockRunning = false
                return
            }
            val settings = studioSettings
            if (settings.videoAsset != null && !videoErrorFallback) {
                // 视频门控每秒复查（省电/关动画即暂停）。
                videoBackgroundView.refreshGate()
                postDelayed(this, 1000L)
                return
            }
            val hasImage = backgroundRenderView.bitmap != null
            val powerSave = (context.getSystemService(Context.POWER_SERVICE)
                as? android.os.PowerManager)?.isPowerSaveMode == true
            val animationsOn = android.provider.Settings.Global.getFloat(
                context.contentResolver,
                android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) != 0f
            if (!BackgroundStudioLogic.gateAllows(
                    settings.motionEnabled, visible = true,
                    powerSave, animationsOn, hasImage,
                )
            ) {
                // 省电/关动画/无图：静止显示，1 秒复查门控（可见期间）。
                if (backgroundRenderView.motion !=
                    BackgroundStudioLogic.MotionTransform.Identity
                ) {
                    backgroundRenderView.motion =
                        BackgroundStudioLogic.MotionTransform.Identity
                    backgroundMirrorView.motion =
                        BackgroundStudioLogic.MotionTransform.Identity
                    backgroundRenderView.invalidate()
                    backgroundMirrorView.invalidate()
                }
                postDelayed(this, 1000L)
                return
            }
            val shotMs = settings.speed.shotMs
            val interval = BackgroundStudioLogic.nextFrameIntervalMs(
                settings.effect, motionElapsedMs, shotMs,
                kbHost.width.toFloat().coerceAtLeast(1f),
                kbHost.height.toFloat().coerceAtLeast(1f),
            )
            motionElapsedMs += interval
            // 轮播换图：每圈结束换下一张，旧图淡出 800ms。
            val assets = carouselAssets(settings)
            if (assets.size >= 2) {
                val index = BackgroundStudioLogic.slideIndex(
                    settings.effect, motionElapsedMs, shotMs, assets.size,
                )
                if (index != motionSlideIndex) {
                    motionSlideIndex = index
                    loadCarouselSlide(assets[index])
                }
            }
            if (slideFadeStartMs >= 0L) {
                val fade = ((motionElapsedMs - slideFadeStartMs).toFloat() /
                    BackgroundStudioLogic.SLIDE_FADE_MS).coerceIn(0f, 1f)
                backgroundRenderView.fadeAlpha = fade
                backgroundMirrorView.fadeAlpha = fade
                if (fade >= 1f) {
                    slideFadeStartMs = -1L
                    backgroundRenderView.previousBitmap = null
                    backgroundMirrorView.previousBitmap = null
                }
            }
            val transform = BackgroundStudioLogic.transformAt(
                settings.effect, motionElapsedMs, shotMs,
            )
            backgroundRenderView.motion = transform
            backgroundMirrorView.motion = transform
            backgroundRenderView.invalidate()
            backgroundMirrorView.invalidate()
            postDelayed(
                this,
                if (slideFadeStartMs >= 0L) {
                    BackgroundStudioLogic.FRAME_INTERVAL_MS
                } else {
                    interval
                },
            )
        }
    }

    /** 轮播资产表：主图在前＋轮播图（动态开且有主图时才轮播）。 */
    private fun carouselAssets(
        settings: BackgroundStudioStore.Settings,
    ): List<String> {
        val main = studioUserOverride ?: return emptyList()
        if (!settings.motionEnabled || settings.slides.isEmpty()) {
            return listOf(main)
        }
        return listOf(main) + settings.slides
    }

    private fun startMotionClock() {
        if (motionClockRunning) return
        if (!isShown || windowVisibility != View.VISIBLE) return
        motionClockRunning = true
        removeCallbacks(motionTick)
        post(motionTick)
    }

    private fun stopMotionClock() {
        motionClockRunning = false
        removeCallbacks(motionTick)
    }

    /** 轮播换图：异步解码下一张（按键盘框尺寸），旧图留作淡出。 */
    private fun loadCarouselSlide(assetId: String) {
        val previous = windowBackgroundBitmap
        val previousPlacement = backgroundRenderView.placement
        windowBackgroundAsset = assetId
        val reqW = kbHost.width.takeIf { it > 0 }
            ?: resources.displayMetrics.widthPixels.takeIf { it > 0 } ?: 1080
        val reqH = kbHost.height.takeIf { it > 0 } ?: 480
        SkinImageStore.request(context, assetId, reqW, reqH) { bitmap ->
            if (bitmap == null || windowBackgroundAsset != assetId) {
                // 解码失败/已过期：保留旧图静止，不空白、不重试本张。
                DiagLog.d(
                    "skin-image", "carousel_slide_decode_failed",
                    mapOf("assetId" to assetId),
                )
                return@request
            }
            windowBackgroundBitmap = bitmap
            backgroundRenderView.previousBitmap = previous
            backgroundRenderView.previousPlacement = previousPlacement
            backgroundMirrorView.previousBitmap = previous
            backgroundMirrorView.previousPlacement = previousPlacement
            backgroundRenderView.fadeAlpha = 0f
            backgroundMirrorView.fadeAlpha = 0f
            slideFadeStartMs = motionElapsedMs
            applyBackgroundBitmap(
                bitmap,
                cachedColors.glassEnabled,
                cachedColors.backgroundImageMode,
                studioBaseColor(),
                cachedColors.backgroundBlurRadiusDp,
                cachedColors.backgroundBrightness,
            )
        }
    }

    private fun studioBaseColor(): Int {
        val scheme = cachedColors
        return if (scheme.glassEnabled) {
            android.graphics.Color.argb(
                110,
                android.graphics.Color.red(scheme.background),
                android.graphics.Color.green(scheme.background),
                android.graphics.Color.blue(scheme.background),
            )
        } else {
            scheme.background
        }
    }

    /**
     * 键盘卡（悬浮形态的载体）：普通态铺满根视图（与原全宽键盘等价），
     * 悬浮态只占根视图内的一块矩形并靠平移定位。键盘子视图全部挂在
     * kbHost 上，度量与布局坐标系不变；根视图只负责装卡与把手。
     * 根视图恒透明，背景与圆角归卡，悬浮时卡外区域透出宿主应用。
     */
    private val kbHost = object : FrameLayout(context) {
        // 子视图由父视图按旧口径手动度量与布局（普通态与悬浮态同一套），
        // 本卡只记录父视图给定的尺寸，不再走 FrameLayout 的默认度量/布局，
        // 否则子视图会被默认规则覆盖成全宽或盖在左上角。
        override fun onMeasure(wms: Int, hms: Int) {
            setMeasuredDimension(
                android.view.View.MeasureSpec.getSize(wms),
                android.view.View.MeasureSpec.getSize(hms),
            )
        }

        override fun onLayout(
            changed: Boolean,
            left: Int,
            top: Int,
            right: Int,
            bottom: Int,
        ) {
            // 子视图位置已由父视图 layoutKb() 按坐标逐个摆好，这里不重排。
        }

        override fun dispatchDraw(canvas: android.graphics.Canvas) {
            if (!softTopFeatherOn || width <= 0) {
                super.dispatchDraw(canvas)
                return
            }
            // 柔化顶部边缘：上沿 16dp 内整卡由透明渐变到满（6 级口径的
            // 连续等价），不再一刀切。离屏层只开顶部一条，关时零开销。
            val featherPx = KeyEffectPrefs.SOFT_TOP_FEATHER_DP *
                resources.displayMetrics.density
            val layer = canvas.saveLayer(0f, 0f, width.toFloat(), height.toFloat(), null)
            super.dispatchDraw(canvas)
            if (featherShaderWidth != width) {
                featherShaderWidth = width
                featherPaint.shader = android.graphics.LinearGradient(
                    0f, 0f, 0f, featherPx,
                    android.graphics.Color.BLACK, android.graphics.Color.TRANSPARENT,
                    android.graphics.Shader.TileMode.CLAMP,
                )
            }
            canvas.drawRect(0f, 0f, width.toFloat(), featherPx, featherPaint)
            canvas.restoreToCount(layer)
        }
    }

    /** 柔化顶部边缘是否生效（玻璃开 + 直角 + 非悬浮，applyWindowCorners 定）。 */
    private var softTopFeatherOn: Boolean = false
    private var featherShaderWidth: Int = -1
    private val featherPaint = android.graphics.Paint().apply {
        xfermode = android.graphics.PorterDuffXfermode(
            android.graphics.PorterDuff.Mode.DST_OUT,
        )
    }

    /** 悬浮把手：顶部移动条、右侧缩放提手、底部缩放提手（仅悬浮态可见）。 */
    private val moveHandle = View(context)
    private val resizeRightHandle = View(context)
    private val resizeBottomHandle = View(context)

    /** 当前是否悬浮形态；由设置开关在挂载/每次输入开始时重读。 */
    private var floatingOn: Boolean = false
    private var floatingLockedBySkin: Boolean = false
    /** F07 单手/横屏放置：键盘卡在根内的左缘 x（onMeasure 算、onLayout 用；默认 0）。 */
    private var kbPlacementX: Int = 0

    /** 当前悬浮帧（null = 普通全宽形态）；拖动只改平移，缩放按帧合并提交。 */
    private var floatingFrame: FloatingKeyboard.Frame? = null

    private var floatDragAnchorRawX: Float = 0f
    private var floatDragAnchorRawY: Float = 0f
    private var floatDragAnchorFrame: FloatingKeyboard.Frame? = null
    private var floatResizeAnchorRawX: Float = 0f
    private var floatResizeAnchorRawY: Float = 0f
    private var floatResizeAnchorFrame: FloatingKeyboard.Frame? = null
    private var floatResizePendingW: Int = 0
    private var floatResizePendingH: Int = 0
    private var floatResizeQueued: Boolean = false
    private var floatTouchApplied: Boolean = false

    private val moveTouchListener = View.OnTouchListener { _, ev -> onFloatMoveTouch(ev) }
    private val rightResizeTouchListener =
        View.OnTouchListener { _, ev -> onFloatResizeTouch(ev, horizontal = true) }
    private val bottomResizeTouchListener =
        View.OnTouchListener { _, ev -> onFloatResizeTouch(ev, horizontal = false) }

    /**
     * 缩放按帧合并提交：MOVE 只写 pending 尺寸并排一次提交，真正改尺寸
     * 只在帧回调里发生（每帧至多一次重排）；松手时先清排队再立即刷一次。
     */
    private val floatResizeCommit = Runnable {
        floatResizeQueued = false
        val anchor = floatResizeAnchorFrame ?: return@Runnable
        val w = if (floatResizePendingW > 0) floatResizePendingW else anchor.width
        val h = if (floatResizePendingH > 0) floatResizePendingH else anchor.height
        val rootW = width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
        floatingFrame = FloatingKeyboard.clamp(anchor.x, anchor.y, w, h, rootW, fullScreenHeight())
        requestLayout()
    }

    /**
     * 键盘顶角（2026-10-29 外观轮全局样式）：贴底键盘只论顶角——
     * 上方两角按全局值倒圆，下方两角保持直角；未设为直角（现行行为）。
     * 轮廓提供器常驻（半径 0 时路径即矩形），裁剪只在半径＞0 时开。
     */
    private var windowTopCornerRadiusPx: Float = 0f
    @Suppress("DEPRECATION")
    private val topCornerOutlineProvider = object : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) {
            val w = view.width
            val h = view.height
            if (w <= 0 || h <= 0) return
            val r = windowTopCornerRadiusPx.coerceIn(0f, minOf(w / 2f, h / 2f))
            val path = Path().apply {
                moveTo(0f, h.toFloat())
                lineTo(0f, r)
                quadTo(0f, 0f, r, 0f)
                lineTo(w - r, 0f)
                quadTo(w.toFloat(), 0f, w.toFloat(), r)
                lineTo(w.toFloat(), h.toFloat())
                close()
            }
            outline.setConvexPath(path)
        }
    }

    private fun applyWindowCorners() {
        // 键盘顶部样式三选（圆角/直角/柔化）：圆角半径 16dp；
        // 柔化仅玻璃开着、顶部直角、非悬浮时生效，悬浮键盘不受影响。
        val state = runCatching { KeyEffectPrefs.load(context) }.getOrNull()
        val style = state?.topStyle(cachedColors.glassEnabled)
            ?: KeyboardTopStyle.SQUARE
        windowTopCornerRadiusPx = if (!floatingOn && style == KeyboardTopStyle.ROUNDED) {
            KeyEffectPrefs.TOP_CORNER_RADIUS_DP * resources.displayMetrics.density
        } else {
            0f
        }
        softTopFeatherOn = !floatingOn && style == KeyboardTopStyle.SOFT
        if (kbHost.outlineProvider !== topCornerOutlineProvider) {
            kbHost.outlineProvider = topCornerOutlineProvider
        }
        kbHost.clipToOutline = windowTopCornerRadiusPx > 0f
        kbHost.invalidateOutline()
        kbHost.invalidate()
    }

    // 实测：语音拖拽时 UP 事件到不了空格按键的 onTouchUpListener（MOVE 能到，
    // UP/CANCEL 都到不了）。在父容器直接拦截，触发语音拖拽松手逻辑。
    // 只认启动语音的那根手指（voicePointerId，长按触发瞬间由
    // VoiceInputAction 穿线带入，录音开始即已认领，不再等首次 MOVE）：
    // 其他手指的抬起不得结束本次录音。id 未知（工具栏锁定启动等无指针
    // 场景）时保持旧行为，任意 UP 可结束。
    // ACTION_CANCEL 无条件结束：手势是被系统打断的，事件里的指针 id
    // 不可靠（可能取不到或不是启动手指），再做 id 比对会漏掉收尾。
    // 锁定录音时不拦截：浮层空白处点按不应结束录音。
    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        if (isVoiceRecording && !voiceOverlay.isLocked) {
            when (ev.actionMasked) {
                android.view.MotionEvent.ACTION_CANCEL -> {
                    transformed(KeyboardAction.VoiceDragUp)
                }

                android.view.MotionEvent.ACTION_UP,
                android.view.MotionEvent.ACTION_POINTER_UP -> {
                    val upPointerId =
                        runCatching { ev.getPointerId(ev.actionIndex) }.getOrDefault(-1)
                    if (voicePointerId == -1 || upPointerId == voicePointerId) {
                        transformed(KeyboardAction.VoiceDragUp)
                    }
                }
            }
        }
        // 底栏系统导航区点击转发（v0.0.1.32 真机：右下收起、
        // 左下切换输入法点击无反应）：键盘卡含 bottomInset、
        // 底图铺进导航区，点击落进 IME 窗口被吞；区内左右两端
        // 抬手转回系统动作（决议见 bottomNavAction）。系统若
        // 已处理该点击，本分支根本收不到事件，无双触发。
        if (ev.actionMasked == android.view.MotionEvent.ACTION_UP) {
            val navAction = bottomNavAction(
                x = ev.x,
                y = ev.y,
                width = width,
                height = height,
                bottomInset = resolveBottomInset(),
                ignoreInsets = KeyboardManager.Keyboard.getIgnoreInsets(context),
            )
            when (navAction) {
                BottomNavAction.Hide -> {
                    transformed(KeyboardAction.HideKeyboardAction)
                    return true
                }
                BottomNavAction.SwitchIme -> {
                    // 与 KeyActionHandler 的 LangSwitchAction 同落点。
                    @SuppressLint("NewApi")
                    (context as ImeInputMethodService).switchToNextInputMethod(false)
                    return true
                }
                BottomNavAction.None -> Unit
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    val panel = KawaiiPanel(
        context = context,
        listener = panelListener,
    )

    // CSKIN 宿主通电：激活皮肤为 CSKIN 时主键盘/面板/悬浮切既有
    // CSKIN 宿主（CskinHostWiring 路由），非 CSKIN 原路径不变。
    private var cskinUppercased: Boolean = false
    private val cskinHosts = CskinHostViews(
        context = context,
        onAction = { name, action -> onCskinAction(name, action) },
        onCandidate = { index, _ -> onCskinCandidate(index) },
        onCandidateMenu = { index, _, item ->
            if (CskinHostRouting.candidateMenuDispatch(item) != null) {
                onCskinCandidate(index)
            }
        },
    )

    private fun cskinState(preediting: Boolean = lastComposing != null) =
        CskinHostRouting.inputState(
            uppercased = cskinUppercased,
            preediting = preediting,
            activeOptions = lastKnownOptionValues.filterValues { it }.keys,
            skinStates = com.jobeen.hime.skin.runtime.SkinStateStore.snapshot(),
            returnKeyType = ReturnKeyTypeText.packValueFor(
                keyboardStateManager.currentReturnKeyAction(),
            ),
            returnKeyLabel = keyboardStateManager.currentReturnKeyLabel(),
        )

    /** CSKIN 挂载同步：皮肤/类型/深浅/方向变化时调（show/change/refresh）。 */
    private fun syncCskinHosts() {
        val transition = runCatching {
            runCatching {
                com.jobeen.hime.skin.store.SkinSnapshotFactory.configure(
                    com.jobeen.hime.data.App.skinLibraryDir,
                )
            }
            val type = keyboardStateManager.currentKeyboardType
            val active = com.jobeen.hime.skin.store.SkinSnapshotFactory.peekActive()
            val cskinType = CskinHostRouting.cskinTypeFor(type)
            if (active == null || cskinType == null ||
                !CskinHostRouting.shouldMount(active.source, type)
            ) {
                return@runCatching cskinHosts.sync(
                    kbHost, currentKeyboard as? View, panel.view,
                    null, null, null, null, cskinState(),
                )
            }
            val dark = SkinColorMode.isDark(context)
            val orientation =
                if (resources.configuration.orientation ==
                    Configuration.ORIENTATION_LANDSCAPE
                ) {
                    "landscape"
                } else {
                    "portrait"
                }
            val device =
                if (resources.configuration.smallestScreenWidthDp >= 600) {
                    "pad"
                } else {
                    "phone"
                }
            val factory = com.jobeen.hime.skin.store.SkinSnapshotFactory
            val keyboardDoc = factory.cskinDocumentFor(
                active.skinId, device, orientation, dark, cskinType,
            )
            // 面板工具栏/横向候选声明在主布局页，面板渲染器与主键盘同文档；
            // panel 页是悬浮布局页，只在 floatKeyboardType 时加载。
            val route = keyboardDoc?.let {
                CskinMountRoute(active.skinId, it.stem, it.dark, cskinType)
            }
            val scheme = keyboardStateManager.getCurrentSchema()
            cskinHosts.sync(
                kbHost, currentKeyboard as? View, panel.view,
                route, keyboardDoc?.document, keyboardDoc?.document,
                active, cskinState(), dark,
                scheme?.name?.takeIf { it.isNotBlank() } ?: scheme?.id.orEmpty(),
            )
            keyboardDoc?.document?.let { kbDoc ->
                cskinHosts.applyPreeditAppearance(preeditPinner.view, null, kbDoc, dark)
            }
        }.getOrElse { e ->
            DiagLog.w(
                "skin", "cskin_host_sync_failed",
                mapOf("error" to "${e.javaClass.simpleName}: ${e.message}"),
            )
            cskinHosts.sync(
                kbHost, currentKeyboard as? View, panel.view,
                null, null, null, null, cskinState(),
            )
        }
        if (cskinHosts.isMounted) {
            cskinHosts.setCandidates(
                lastCandidateList?.map { it.text }.orEmpty(),
            )
        }
        if (transition != CskinMountTransition.NONE) requestLayout()
    }

    /** CSKIN 按键/工具栏动作派发（点击/划动抬起同路）。 */
    private fun onCskinAction(
        name: String,
        action: com.jobeen.hime.input.keyboard.impl.CskinKeyAction,
    ) {
        when (val dispatch = CskinHostRouting.dispatch(action)) {
            is CskinDispatch.Key -> {
                if (dispatch.action == KeyboardAction.CapsAction) {
                    cskinUppercased = !cskinUppercased
                }
                keyActionListener.onKeyAction(dispatch.action)
                // 大小写/输入中状态变化后刷新宿主求值（分体/深浅
                // 走 refreshColors 同步，不在按键热路径读皮肤包）。
                cskinHosts.updateState(cskinState())
            }
            is CskinDispatch.Float -> toggleCskinFloat(dispatch.type)
            is CskinDispatch.OpenUrl ->
                keyActionListener.onKeyAction(KeyboardAction.OpenUrlAction(dispatch.url))
            CskinDispatch.Blocked, CskinDispatch.None ->
                DiagLog.w("skin", "cskin_action_dropped", mapOf("button" to name))
        }
    }

    private fun toggleCskinFloat(
        type: com.jobeen.hime.input.keyboard.impl.CskinFloatType,
    ) {
        runCatching {
            val active = com.jobeen.hime.skin.store.SkinSnapshotFactory.peekActive()
                ?: return
            val dark = SkinColorMode.isDark(context)
            val device =
                if (resources.configuration.smallestScreenWidthDp >= 600) {
                    "pad"
                } else {
                    "phone"
                }
            val docType = if (
                type == com.jobeen.hime.input.keyboard.impl.CskinFloatType.PANEL
            ) {
                "panel"
            } else {
                CskinHostRouting.cskinTypeFor(
                    keyboardStateManager.currentKeyboardType,
                ) ?: "pinyin"
            }
            val loaded = com.jobeen.hime.skin.store.SkinSnapshotFactory
                .cskinDocumentFor(active.skinId, device, "floating", dark, docType)
                ?: return
            val scheme = keyboardStateManager.getCurrentSchema()
            cskinHosts.toggleFloat(
                kbHost, loaded.document, type, active, cskinState(), dark,
                scheme?.name?.takeIf { it.isNotBlank() } ?: scheme?.id.orEmpty(),
            )
            if (type == com.jobeen.hime.input.keyboard.impl.CskinFloatType.PANEL) {
                // 菜单页（PanelPortrait）显示节点。
                DiagLog.i(
                    "CskinRoute", "panel_renderer",
                    mapOf(
                        "renderer" to
                            if (cskinHosts.floatState.showing) {
                                "CskinPanelRenderer"
                            } else {
                                "legacy"
                            },
                        "node" to "panel_portrait_show",
                        "stem" to loaded.stem,
                    ),
                )
            }
            requestLayout()
        }.onFailure { e ->
            DiagLog.w(
                "skin", "cskin_float_failed",
                mapOf("error" to "${e.javaClass.simpleName}: ${e.message}"),
            )
        }
    }

    private fun onCskinCandidate(index: Int) {
        val list = lastCandidateList ?: return
        val valid = CskinHostRouting.candidateIndexOrNull(index, list.size)
            ?: return
        panel.listener?.onCandidateSelected(list[valid])
    }

    // E04 外语学习条：候选栏上方的一组释义行（默认 GONE，不占高）。
    // 点一行即单独上屏该词，与点候选药丸同一通道（PanelListener）。
    private val glossaryStripView = GlossaryStripView(context).apply {
        visibility = View.GONE
        setOnEntryClickListener { index ->
            lastCandidateList?.getOrNull(index)?.let { panel.listener?.onCandidateSelected(it) }
        }
    }

    /** 学习条上一次显示内容的签名（词=释义拼接）：相同则不重建、不重排。 */
    private var lastGlossarySignature: String? = null

    // 接线轮 R1/R2：选项偏好监听与运行态变化监听（init 内注册，
    // 故声明必须在 init 之前；onDetachedFromWindow 内注销）。
    private val optionPrefs =
        context.getSharedPreferences(CandidateManager.PREFS_NAME, Context.MODE_PRIVATE)
    private var optionPrefsListenerRegistered = false
    private val optionPrefsListener =
        SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            // 菜单开关改偏好 → 引擎偏好监听同批应用选项；本刷新经
            // 引擎作业队列读值，天然排在应用作业之后，不读到旧值。
            if (key != null && OptionsApplier.isOptionDependency(key)) refreshOptionStateAsync()
        }

    init {
        panel.onRecordingStop = {
            if (cloudVoiceActive) {
                stopCloudVoice(discard = true)
            } else {
                isVoiceRecording = false
                panel.recording = false
                SherpaSpeechClient.stopHoldSession(discard = true)
                voiceOverlay.hide()
            }
        }
    }

    private val preeditPinner = PreeditPinner(context)

    private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    private val voiceOverlay = SpeechOverlayView(context).apply {
        onSpeechActionListener = object : SpeechOverlayView.OnSpeechActionListener {
            override fun onClose() {
                stopVoiceInput()
            }

            override fun onLockStateChanged(isLocked: Boolean) {
                // 点击解锁 = 免提录音结束：没有手指再按着，继续录下去只能靠关按钮收尾，
                // 语义上等同松手——结束并上屏。锁定（点锁）时不做处理，录音继续。
                if (!isLocked && isVoiceRecording) {
                    stopVoiceInput(discard = false)
                }
            }
        }
    }

    // 云端语音会话（严格可选）：与离线共用 isVoiceRecording 旗标与
    // 浮层，退出一律经 stopCloudVoice；离线路径不受任何影响。
    private var cloudVoiceSession: CloudVoiceSession? = null

    /** 云端会话世代门：每次启动新会话递增，旧会话迟到结果凭此丢弃。 */
    private val cloudVoiceGeneration = CloudVoiceGeneration()
    private var cloudVoiceActive = false

    /**
     * 云端会话是否已开始录音（onStarted 到达）：中途失败回落本地的
     * 判定依据——已开始录音才回落；启动失败（无网络／录音器初始化
     * 失败，onStarted 未到）不回落，只提示。
     */
    private var cloudVoiceStarted = false

    private var isVoiceRecording = false
        set(value) {
            field = value
            // 录音一结束，启动手势令牌随之失效，下次录音重新认领
            if (!value) voicePointerId = -1
        }

    /** 启动本次语音的指针 id（长按触发瞬间经 VoiceInputAction 穿线带入）；
     * -1 表示未知（工具栏锁定启动等无指针场景），松手判定回退为任意 UP */
    private var voicePointerId = -1

    private val addPhraseLayer = InputBoxLayerView(context).apply {
        visibility = View.GONE
    }

    private val imeToastView = ImeToastView(context)

    var keyActionListener: KeyActionListener
        get() = keyboardStateManager.keyActionListener
        set(value) {
            // 组合动作（G3-M1）：与分发层共用 CombineActionDispatcher
            // 做 delay 切分与延时续发，子动作在实际分发时点逐个经
            // transformed（布局切换/返回/语音等拦截照常生效，嵌套
            // combine 同路）；旧实现窗口层立即展开，delay 被静默丢弃。
            // 延时中换输入框（纪元推进）时丢弃余部，与分发层同口径。
            val gate = InputKeyGate()
            val combineDispatcher = CombineActionDispatcher(
                dispatch = { sub ->
                    transformed(sub)?.let { value.onKeyAction(it) }
                },
                schedule = { delayMs, block ->
                    val capturedEpoch = gate.capture()
                    appScope.launch {
                        delay(delayMs)
                        if (gate.check(capturedEpoch, "combine_delayed")
                            !is InputKeyGateResult.Allow
                        ) {
                            return@launch
                        }
                        block()
                    }
                },
            )
            keyboardStateManager.keyActionListener = KeyActionListener { action ->
                if (action is KeyboardAction.CombineAction) {
                    combineDispatcher.dispatchCombine(action.actions)
                } else {
                    transformed(action)?.let { value.onKeyAction(it) }
                }
            }
        }

    fun transformed(action: KeyboardAction): KeyboardAction? {
        val transformed: KeyboardAction? = when (action) {
            is KeyboardAction.RotateSchema -> {
                val schemeId = keyboardStateManager.rotateSchema()
                return KeyboardAction.SelectSchema(schemeId)
            }

            is KeyboardAction.SwitchSchemaByValue -> {
                val resolved = SchemaTargetResolver.resolve(
                    action.value,
                    keyboardStateManager.getSchemas().map {
                        SchemaTargetResolver.SchemaRef(it.id, it.name)
                    },
                )
                if (resolved == null) {
                    DiagLog.w(
                        "keymap", "switch_schema_unresolved",
                        mapOf("target" to action.value),
                    )
                    return null
                }
                return KeyboardAction.SelectSchema(resolved)
            }

            is KeyboardAction.LayoutSwitchAction -> {
                // F06：切向自创布局（custom:<id>）直接按名切换，不经
                // 类型解析——类型解析只认内置名，custom: 名会被解析回
                // 出厂主键盘（类型分支的既有行为），自创布局将永远到不了。
                if (LayoutTypeRouting.layoutIdOf(action.target) != null) {
                    keyboardStateManager.switchTo(action.target)
                    return null
                }
                // Wave-4 类型一致：布局切换键同步类型状态——表内绑定
                // 或内置名可反查类型时走类型切换（类型解析含内置回
                // 退，永不空白）；查不到时沿用旧按名切换（类型不动，
                // 语义与旧路径一致）。
                val type = LayoutTypeRouting.typeForLayoutName(action.target)
                if (type != null) {
                    // 按名直达+同步类型：拼音五钮同属 pinyin，
                    // 只切类型会丢弃目标名全回方案默认面。
                    keyboardStateManager.switchToNamedKeyboard(action.target, type)
                } else {
                    keyboardStateManager.switchTo(action.target)
                }
                null
            }

            is KeyboardAction.ToggleT9SplitNumbersSideAction -> {
                // §3.2-19 九键分体中缝对调：数字/字母两半换边并记住，
                // 重建九键即生效（只在分体九键上出现该按钮）。
                MergeWiring.setT9SplitNumbersRight(
                    context,
                    !MergeWiring.isT9SplitNumbersRight(context),
                )
                keyboardStateManager.switchTo(T9Keyboard.NAME)
                null
            }

            is KeyboardAction.ResumeAction -> {
                // Wave-4：显式返回键 = 回主键盘（returnPrimary 口径）；
                // 主类型未确立时退旧按方案布局返回。
                keyboardStateManager.resumeToPrimary()
                null
            }

            // 收起键盘（审计 E：dismissKeyboard）：此前 HideKeyboardAction
            // 无任何接应（transformed 直通、分发层 else 吞掉），此处拦截。
            is KeyboardAction.HideKeyboardAction -> {
                (context as ImeInputMethodService).requestHideSelf(0)
                null
            }

            // 候选序号选择（审计 E：#次选/#三选）：凭窗口上一帧候选
            // 表解析，表外序号或无候选帧时丢弃（不下发引擎）。
            is KeyboardAction.SelectCandidateIndexAction -> {
                lastCandidateList?.getOrNull(action.index)?.let { candidate ->
                    EngineFactory.current()?.selectCandidate(candidate)
                }
                null
            }

            // 打开常用语（审计 E：#showPhraseView）：复用面板加词层
            // 入口（桥接输入连接，与面板 AddPhrase 同源）。
            is KeyboardAction.ShowPhraseViewAction -> {
                enterAddPhraseMode((context as ImeInputMethodService).virtualInputConnection)
                null
            }

            // 候选栏展开/收起切换（审计 E：#candidatesBarStateToggle）。
            is KeyboardAction.CandidatesBarToggleAction -> {
                panel.view.setExpanded(!panel.view.isExpanded)
                null
            }

            // 打开剪贴板面板（P1-4：#showPasteboardView）：与菜单
            // 剪贴板入口同目的地；面板不在前台时亦可达（按键路径）。
            is KeyboardAction.ShowPasteboardAction -> {
                panel.showClipboard()
                null
            }

            // 打开性能面板（P2-10：#keyboardPerformance）：与菜单
            // 性能入口同目的地。
            is KeyboardAction.ShowPerformanceAction -> {
                panel.showPerformance()
                null
            }

            // 二级集合翻页（P1-5：#subCollectionPageUp/Down）：
            // 只在符号／表情板上翻当前子类；其他键盘或页内无更多
            // 时空操作（不换键盘、不下发引擎）。
            is KeyboardAction.SubCollectionPageUpAction -> {
                (currentKeyboard as? ISubCollectionPageable)?.pageSubCollection(true)
                null
            }

            is KeyboardAction.SubCollectionPageDownAction -> {
                (currentKeyboard as? ISubCollectionPageable)?.pageSubCollection(false)
                null
            }

            // 键盘菜单开关（#keyboardMenu）：面板菜单态与空闲态往返。
            is KeyboardAction.KeyboardMenuAction -> {
                panel.toggleMenu()
                null
            }

            // 命令面板开关：打开键盘命令面板（指令列表态）。
            is KeyboardAction.ToggleCommandViewAction -> {
                panel.showCommandPanel()
                null
            }

            is KeyboardAction.BoardCommitReturnAction -> {
                keyboardStateManager.returnFromBoardAfterCommit()
                null
            }

            is KeyboardAction.ShowInputMethodPickerAction -> {
                val dialog = SchemaPickerDialog.build(
                    context = context,
                    schemas = keyboardStateManager.getSchemas(),
                    currentSchemaId = keyboardStateManager.getCurrentSchema()?.id,
                    colors = cachedColors,
                    onSchemaSelected = { schemaId -> keyboardStateManager.selectSchema(schemaId) })
                // 关闭收尾经 showDialog 注册给服务侧单一监听转调，不再
                // 由弹窗自己 setOnDismissListener（会被服务侧覆盖）；
                // 方案弹窗不压暗非弹层区域，dim 传 false
                (context as ImeInputMethodService).showDialog(dialog, dim = false) {
                    SchemaPickerDialog.handleDismiss(dialog)
                }
                null
            }

            is KeyboardAction.StopVoiceInputAction -> {
                stopVoiceInput()
                null
            }

            is KeyboardAction.VoiceDragPosition -> {
                if (isVoiceRecording) {
                    // 启动指针已在长按触发时经 VoiceInputAction 认领；这里仅
                    // 兜底旧路径（id 仍未知时以首次 MOVE 上报的指针补认领）
                    if (voicePointerId == -1) voicePointerId = action.pointerId
                    voiceOverlay.onDragPosition(action.rawX, action.rawY)
                }
                null
            }

            is KeyboardAction.VoiceDragUp -> {
                if (isVoiceRecording) {
                    when (voiceOverlay.currentDragTarget) {
                        SpeechOverlayView.DragTarget.CLOSE -> {
                            stopVoiceInput(discard = true)
                        }

                        SpeechOverlayView.DragTarget.LOCK -> {
                            voiceOverlay.setDragLocked()
                        }

                        SpeechOverlayView.DragTarget.NONE -> {
                            stopVoiceInput(discard = false)
                        }
                    }
                }
                null
            }

            is KeyboardAction.VoiceInputAction -> {
                if (isVoiceRecording) {
                    stopVoiceInput()
                } else {
                    // 穿线带入的启动指针 id 随启动一并记下（见 startVoiceInput）
                    startVoiceInput(action.pointerId)
                }
                null
            }

            is KeyboardAction.VoiceToAiAction -> {
                if (isVoiceRecording) {
                    stopVoiceInput()
                } else {
                    // E10：与纯语音同一条按住录音链路（波纹与提示不变），
                    // 只多带 voiceToAi 旗标——松手后识别结果直交 AI。
                    startVoiceInput(action.pointerId, voiceToAi = true)
                }
                null
            }

            else -> action
        }
        return transformed
    }

    fun onConfigChanged(key: String) {
        // 绑定覆盖层变化（三修）：图标/字体/布局/音效覆盖不进
        // 配色解析，普通配色路会被门控挡下，须 force 全量刷新
        // （含工具栏染色 paints 更新）。
        if (key.startsWith("override.")) {
            scheduleRefreshDisplaySettings()
            return
        }
        when (key) {
            SchemaManager.KEY_ENABLED_IDS -> keyboardStateManager.onConfigChanged(key)
            KeyboardManager.Keyboard.KEY_HEIGHT, KeyboardManager.Keyboard.KEY_HEIGHT_LANDSCAPE, KeyboardManager.Keyboard.Padding.KEY_HORIZONTAL, KeyboardManager.Keyboard.Padding.KEY_BOTTOM, KeyboardManager.Keyboard.KEY_IGNORE_INSETS -> post {
                panel.view.updateHorizontalPadding(
                    KeyboardManager.Keyboard.Padding.getHorizontalDp(context).toFloat()
                )
                requestLayout()
            }

            // SK-N5：主题切换时采一次内存（键盘进程内采样，聚合进本
            // 进程 PerfMonitor，性能面板即读；诊断门控 + 5s 限速，
            // 关时零调用）。风景/莫奈/默认/重置各激活口都经偏好监听
            // 走到此处，不必在各激活口重复采样。
            KeyboardManager.Keyboard.KEY_THEME, KeyboardManager.Keyboard.KEY_FOLLOW_SYSTEM, KeyboardManager.Keyboard.KEY_LIGHT_THEME, KeyboardManager.Keyboard.KEY_DARK_THEME, SkinColorMode.KEY, AppearanceStore.KEY_ACTIVE_ID, UserBackgroundStore.KEY_OVERRIDE_ASSET, MonetMappingPrefs.KEY_REVISION -> {
                PerfMonitor.sampleMemoryIfDue(context)
                scheduleRefreshColors()
            }

            // 家族切换（三修）：绑定图标/字体/布局与工具栏染色
            // 不在配色门控内（外观层叠加时配色甚至不变），走
            // force 路全量刷新，不再只比配色跳过整轮。
            SkinLibraryPrefs.KEY_ACTIVE_PACK_FAMILY -> {
                PerfMonitor.sampleMemoryIfDue(context)
                scheduleRefreshDisplaySettings()
            }

            KeyboardManager.Keyboard.KeyRadius.KEY, KeyboardManager.Keyboard.Gap.KEY_HORIZONTAL, KeyboardManager.Keyboard.Gap.KEY_VERTICAL -> scheduleRefreshColors()

            // BL-6：图标主题切换不改配色（resolve 不读图标主题），
            // 普通配色路会被“配色未变”门控整份挡下；须走 force 路
            // 全量刷新（refreshColors 内重建键盘，新实例的 lazy
            // 解析器绑定新主题），否则已建键盘键面图标直到进程
            // 重建才变。
            SkinLibraryPrefs.KEY_ACTIVE_ICON_THEME,
            SkinLibraryPrefs.KEY_ICON_THEME_REVISION -> scheduleRefreshDisplaySettings()

            // 背景摆放/动态/轮播/视频/镜像：不进配色解析，走 force
            // 路直达 refreshColors（内含 applyWindowBackground 重挂）。
            in BackgroundStudioStore.ALL_KEYS -> scheduleRefreshDisplaySettings()

            in KeyEffectPrefs.ALL_KEYS -> post {
                applyWindowCorners()
                // 高亮/炫光/动画/键缝在键盘构建时注入，重建才生效。
                scheduleRefreshDisplaySettings()
            }

            KeyboardManager.Keyboard.RippleEffect.KEY -> post {
                keyboardStateManager.setRippleEnabled(
                    KeyboardManager.Keyboard.RippleEffect.isEnabled(context)
                )
            }

            KeyboardManager.Keyboard.KeyBorderStroke.KEY,
            KeyboardManager.Keyboard.KeyBorderOutline.KEY,
            KeyboardManager.Keyboard.ExpandBorder.KEY,
            KeyboardManager.Keyboard.Mnemonic.KEY,
            KeyboardManager.Keyboard.Decoration.KEY,
            CandidateManager.KEY_BORDER,
            CandidateManager.KEY_SHOW_INDEX,
            CandidateManager.KEY_SHOW_COMMENT,
            // 刷新环补全：候选五键、手势/滑动、隐藏符号/提示、
            // 空格移光标与键盘页开关——消费都在建键/画笔期取值，
            // 不进表改完须进程重启才生效。force 路重建即时生效。
            com.jobeen.hime.input.KeyboardPagePrefs.KEY_PREEDIT_FONT_PERCENT,
            com.jobeen.hime.input.KeyboardPagePrefs.KEY_INDEX_FONT_PERCENT,
            com.jobeen.hime.input.KeyboardPagePrefs.KEY_COMMENT_FONT_PERCENT,
            com.jobeen.hime.input.KeyboardPagePrefs.KEY_CARET,
            com.jobeen.hime.input.KeyboardPagePrefs.KEY_DISPLAY_VERTICAL,
            com.jobeen.hime.input.KeyboardPagePrefs.KEY_KEY_BUBBLE,
            com.jobeen.hime.input.KeyboardPagePrefs.KEY_SHIFT_LOCK,
            com.jobeen.hime.input.KeyboardPagePrefs.KEY_SWIPE_PREEDIT_CURSOR,
            CandidateManager.KEY_CANDIDATE_SCALE,
            CandidateManager.KEY_CANDIDATE_SPACING,
            // 内嵌输入模式：消费在候选帧现读，不进表时键盘开着
            // 改开关要等下一候选帧悬浮药丸才变（复测 B）。
            CandidateManager.KEY_INLINE_INPUT_MODE,
            CandidateManager.KEY_INLINE_SUGGESTION,
            KeyboardManager.Keyboard.SwipeThreshold.KEY,
            KeyboardManager.Keyboard.Gesture.KEY_MIN_SWIPE_VELOCITY,
            KeyboardManager.Keyboard.Gesture.KEY_LONG_PRESS_TIMEOUT,
            KeyboardManager.Keyboard.Gesture.KEY_REPEAT_INTERVAL,
            KeyboardManager.Keyboard.Gesture.KEY_DOUBLE_TAP_TIMEOUT,
            KeyboardManager.Keyboard.Gesture.KEY_SLIDE_STEP_CHARS,
            KeyboardManager.Keyboard.Display.KEY_HIDE_SYMBOL,
            KeyboardManager.Keyboard.Display.KEY_HIDE_HINT,
            com.jobeen.hime.data.merge.MergePrefs.KEY_SPACE_CURSOR_DRAG,
                -> scheduleRefreshDisplaySettings()

            // 外观轮全局字体：版本＋1 时解析缓存已清，强制刷新
            // 重建按键与面板画笔（字体不在配色内，普通路会被挡下）。
            in GlobalFonts.ALL_KEYS -> scheduleRefreshDisplaySettings()

        }
    }

    private val bottomInsetState = BottomInsetState()

    fun addKeyboardView(keyboard: IKeyboard) {
        val view = keyboard as View
        (view.parent as? ViewGroup)?.removeView(view)
        if (view.parent == null) {
            // 键盘本体垫在背景渲染/视频层之上（两层恒在卡底）。
            kbHost.addView(
                view, 2, FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
                )
            )
        }
    }

    fun removeKeyboardView(keyboard: IKeyboard) {
        val view = keyboard as View
        (view.parent as? ViewGroup)?.removeView(view)
    }

    /**
     * 当前键盘所用的布局模型（D 项）：切换回调（onShowKeyboard／
     * onKeyboardChanged）按键盘名解析后赋值，收起回调
     * （onHideKeyboard）清零；内置出厂键盘／解析失败时为 null。
     * contentHeight 读它取布局总高分档。按名解析而不用构建时
     * 赋值：键盘实例有缓存，切回已建键盘不重建（create 不走
     * factory），构建时赋值会在切回时丢档；切换回调每次切换都
     * 到，缓存命中也不漏。分档值本身与方向无关（四档全在模型
     * 里），旋转只重测不重建时仍有效。
     */
    private var currentLayoutModel: LayoutModel? = null

    /**
     * 按键盘名解析布局模型（D 项）：与 buildCustomKeyboard 同一条
     * 回退链（快照 → 预置布局包 → 编辑器存盘 → 附加预设），只取
     * 模型不建键盘；非自创布局名返回 null。切换时调一次，不进
     * onMeasure 热路径。
     */
    private fun layoutModelForHeight(name: String): LayoutModel? {
        com.jobeen.hime.skin.runtime.KeyboardSkinRuntime.snapshotFor(context, name)?.layout?.let { return it }
        val layoutId = LayoutTypeRouting.layoutIdOf(name) ?: return null
        runCatching {
            com.jobeen.hime.data.App.skinLibraryDir
        }.onSuccess { libraryDir ->
            com.jobeen.hime.skin.store.SkinSnapshotFactory.configure(libraryDir)
        }
        com.jobeen.hime.skin.store.SkinSnapshotFactory.peek(layoutId)?.layout?.let { return it }
        LayoutPackStore.ensureLoaded(context)
        LayoutPackStore.model(layoutId)?.let { return it }
        CustomLayoutStore.loadModel(context, layoutId)?.model?.let { return it }
        return com.jobeen.hime.skin.layout.ExtraLayouts.byId(layoutId)
    }

    private fun createKeyboard(name: String): IKeyboard {
        val b = try {
            when {
                // 自创布局在 else 兜底之前显式认领（B3 §3.3）：认领失败
                // 走 buildCustomKeyboard 的回退链，绝不静默变 Qwerty 而不留痕
                name.startsWith(LayoutTypeRouting.PREFIX) -> buildCustomKeyboard(name)
                else -> when (name) {
                    T14Keyboard.NAME -> T14Keyboard(context, cachedColors)
                    T18Keyboard.NAME -> T18Keyboard(context, cachedColors)
                    T15Keyboard.NAME -> T15Keyboard(context, cachedColors)
                    T17Keyboard.NAME -> T17Keyboard(context, cachedColors)
                    T9Keyboard.NAME -> T9Keyboard(context, cachedColors)
                    SymbolKeyboard.NAME -> SymbolKeyboard(context, cachedColors)
                    EmojiKeyboard.NAME -> EmojiKeyboard(context, cachedColors)
                    // 数字面配色照来源仓 resolve：只认内置主题+莫奈+
                    // 用户圆角/键距，不吃 cachedColors 的皮肤快照/
                    // 草稿/主题包/外观叠加层（2026-12-14 真机截图
                    // 数字面皮肤与主题全部错误）。其余面仍走全层口径。
                    NumberKeyboard.NAME ->
                        NumberKeyboard(context, KeyboardColors.resolveBuiltin(context))
                    LayoutSwitchKeyboard.NAME -> LayoutSwitchKeyboard(context, cachedColors)
                    ReturnPathKeyboard.NAME -> ReturnPathKeyboard(context, cachedColors)
                    FloatPanelKeyboard.NAME -> FloatPanelKeyboard(context, cachedColors)
                    PanelKeyboard.NAME -> PanelKeyboard(context, cachedColors)
                    QwertyKeyboard.NAME -> QwertyKeyboard(context, cachedColors)
                    else -> {
                        // 未知键盘名不静默变 26 键：记日志再回退。
                        DiagLog.w(
                            "layout", "unknown_keyboard_name",
                            mapOf("layout" to name),
                        )
                        QwertyKeyboard(context, cachedColors)
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 内置最后一层（K-M4，上游式 builtin）：出厂键盘构建失败时
            // （默认布局本身缺失／无效，如皮肤覆写装配、偏好读取抛错）
            // 回退硬编码内置布局，键盘仍可用，绝不空白／崩溃。
            DiagLog.e(
                "layout", "layout_keyboard_build_failed",
                mapOf(
                    "layout" to name,
                    "stage" to "builtin_fallback",
                    "error" to "${e.javaClass.simpleName}: ${e.message}",
                ),
            )
            GenericLayoutKeyboard(
                context, cachedColors,
                BuiltinFallbackLayout.NAME, BuiltinFallbackLayout.layout(),
            )
        }
        b.setRippleEnabled(
            runCatching {
                KeyboardManager.Keyboard.RippleEffect.isEnabled(context)
            }.getOrDefault(false),
        )
        return b
    }

    /**
     * 自创布局键盘构建：优先走皮肤快照（`SkinSnapshotFactory.peek`，
     * `LayoutModel → LayoutKeyDefBuilder → GenericLayoutKeyboard`，
     * 与出厂同一构建路径）；快照未命中时走 F05b 预置布局包
     * （`LayoutPackStore.model` → 同一构建器）；再走 F06 编辑器存的
     * [LayoutModel]（`CustomLayoutStore.loadModel` → 同一构建器）；再回落旧形状
     * [CompatLayout]（[CustomLayoutStore.keyDefs]）；都没有才记日志并
     * 回退方案默认键盘，绝不空白。自创布局名即运行时名
     * `custom:<layoutId>`，name 契约与缓存按名一致。
     */
    /** variants 条件判定用的输入状态快照（构建自创布局时取一次）。 */
    private fun inputStateSnapshot() =
        com.jobeen.hime.skin.runtime.InputStateSnapshot(
            composing = lastComposing != null,
            asciiMode = lastKnownOptionValues["ascii_mode"] == true,
            options = lastKnownOptionValues.filterValues { it }.keys,
            returnKeyType = keyboardStateManager.currentReturnKeyType(),
            skinStates = com.jobeen.hime.skin.runtime.SkinStateStore.snapshot(),
            schemaName = keyboardStateManager.getCurrentSchema()
                ?.let { it.name.takeIf { n -> n.isNotBlank() } ?: it.id }
                .orEmpty(),
            splitActive = runCatching {
                com.jobeen.hime.data.merge.MergeWiring.splitConfiguration(context).activation !=
                    com.jobeen.hime.skin.layout.SplitConfiguration.Activation.OFF
            }.getOrDefault(false),
        )

    private fun buildCustomKeyboard(name: String): IKeyboard {
        com.jobeen.hime.skin.runtime.KeyboardSkinRuntime.snapshotFor(context, name)?.let { snapshot ->
            val rows = com.jobeen.hime.skin.runtime.KeyboardSkinRuntime.rowsFor(snapshot, inputStateSnapshot())
            if (rows.isNotEmpty()) {
                return GenericLayoutKeyboard(
                    context, cachedColors, name, rows,
                    LayoutKeyDefBuilder.toSidePanelDefs(snapshot.layout),
                    rowHeightWeights = snapshot.layout.rowHeightWeights?.map { it.toFloat() },
                )
            }
        }
        val layoutId = LayoutTypeRouting.layoutIdOf(name)
        if (layoutId != null) {
            runCatching {
                com.jobeen.hime.data.App.skinLibraryDir
            }.onSuccess { libraryDir ->
                com.jobeen.hime.skin.store.SkinSnapshotFactory.configure(libraryDir)
            }
            val snapshot = com.jobeen.hime.skin.store.SkinSnapshotFactory.peek(layoutId)
            if (snapshot != null) {
                val keyDefs = com.jobeen.hime.skin.editor.KeyAnimationApplier.applyToRows(
                    com.jobeen.hime.skin.editor.KeyFaceImageResolver.applyToRows(
                        com.jobeen.hime.skin.layout.LayoutKeyDefBuilder.toKeyDefs(snapshot.layout, inputStateSnapshot()),
                        snapshot.style.keyStyles,
                    ),
                    // SK-N2：快照样式里的主题级动效规格/动效表解到键外观槽
                    // 位（无动效声明时原样返回同一对象，零开销）。降级门控
                    // 尚未有现成信号（见 KeyAnimationApplier 头注），先默认
                    // 启用；F05b 包模型/F06 编辑器存布局无快照样式，不解动效。
                    snapshot.style,
                )
                if (keyDefs.isNotEmpty()) {
                    val keyboard = GenericLayoutKeyboard(
                        context, cachedColors, name, keyDefs,
                        com.jobeen.hime.skin.layout.LayoutKeyDefBuilder.toSidePanelDefs(snapshot.layout),
                        rowHeightWeights = snapshot.layout.rowHeightWeights?.map { it.toFloat() },
                    )
                    return keyboard
                }
                DiagLog.e(
                    "layout", "layout_keyboard_build_failed",
                    mapOf("layout" to name, "stage" to "snapshot_empty_layout"),
                )
            }
            // F05b 预置布局包（快照未命中时）：内置包模型经同一构建器建键盘。
            LayoutPackStore.ensureLoaded(context)
            val packModel = LayoutPackStore.model(layoutId)
            if (packModel != null) {
                val keyDefs = LayoutKeyDefBuilder.toKeyDefs(packModel, inputStateSnapshot())
                if (keyDefs.isNotEmpty() && keyDefs.any { it.isNotEmpty() }) {
                    return GenericLayoutKeyboard(
                        context, cachedColors, name, keyDefs,
                        LayoutKeyDefBuilder.toSidePanelDefs(packModel),
                        rowHeightWeights = packModel.rowHeightWeights?.map { it.toFloat() },
                    )
                }
                DiagLog.e(
                    "layout", "layout_keyboard_build_failed",
                    mapOf("layout" to name, "stage" to "layout_pack_empty"),
                )
            }
            // F06 编辑器存的 LayoutModel（快照未命中时）：同一构建器建键盘。
            val decoded = CustomLayoutStore.loadModel(context, layoutId)
            val model = decoded?.model
            if (model != null) {
                val keyDefs = LayoutKeyDefBuilder.toKeyDefs(model, inputStateSnapshot())
                if (keyDefs.isNotEmpty() && keyDefs.any { it.isNotEmpty() }) {
                    if (decoded.issues.isNotEmpty()) {
                        DiagLog.w(
                            "layout", "layout_file_issues",
                            mapOf(
                                "layout" to name,
                                "issues" to decoded.issues.take(3).joinToString("; "),
                            ),
                        )
                    }
                    return GenericLayoutKeyboard(
                        context, cachedColors, name, keyDefs,
                        LayoutKeyDefBuilder.toSidePanelDefs(model),
                        rowHeightWeights = model.rowHeightWeights?.map { it.toFloat() },
                    )
                }
            }
            // C21 附加布局预设（快照／用户文件未命中时）：同一构建器
            // 建键盘。用户文件优先——同 id 文件存在时上面已返回，
            // 预设永不覆盖用户编辑过的内容。
            val preset = com.jobeen.hime.skin.layout.ExtraLayouts.byId(layoutId)
            if (preset != null) {
                val keyDefs = LayoutKeyDefBuilder.toKeyDefs(preset, inputStateSnapshot())
                if (keyDefs.isNotEmpty() && keyDefs.any { it.isNotEmpty() }) {
                    return GenericLayoutKeyboard(
                        context, cachedColors, name, keyDefs,
                        LayoutKeyDefBuilder.toSidePanelDefs(preset),
                        rowHeightWeights = preset.rowHeightWeights?.map { it.toFloat() },
                    )
                }
            }
        }
        val layout = layoutId?.let { CustomLayoutStore.load(context, it) }
        val keyDefs = layout?.let { CustomLayoutStore.keyDefs(it) }
        if (layout != null && !keyDefs.isNullOrEmpty()) {
            val keyboard = GenericLayoutKeyboard(context, cachedColors, name, keyDefs)
            // 皮肤包背景：与快照分支同口径走 SkinImageStore 异步采样
            // 解码（P2-12：旧实现在主线程全分辨率 decodeByteArray，
            // 1MB 文件可解出数十 MB 位图；此处先留颜色底，解完再挂图）。
            layout.style.backgroundPath?.let { bgName ->
                val bgBytes = layoutId?.let { CustomLayoutStore.loadBackground(context, it) }
                if (bgBytes != null) {
                    val reqW = resources.displayMetrics.widthPixels.takeIf { it > 0 } ?: 1080
                    SkinImageStore.requestBytes(bgBytes, reqW, 480) { bitmap ->
                        if (bitmap != null) {
                            // M-R7：自创布局背景同样经主背景管线的效果变换
                            //（模糊／亮度，见 effectedBackgroundBitmap），
                            // 不再直接挂原图；仍挂键盘视图（布局背景优先
                            // 于主题背景图，见主路 kbHost 层级）。
                            (keyboard as android.view.View).background =
                                android.graphics.drawable.BitmapDrawable(
                                    resources,
                                    effectedBackgroundBitmap(
                                        bitmap,
                                        cachedColors.backgroundBlurRadiusDp,
                                        cachedColors.backgroundBrightness,
                                    ),
                                )
                        }
                    }
                }
            }
            return keyboard
        }
        DiagLog.e(
            "layout", "layout_keyboard_build_failed",
            mapOf("layout" to name, "stage" to "custom_store_miss"),
        )
        val schemaDefault = keyboardStateManager.getCurrentSchema()?.layout
        val fallback = schemaDefault?.takeIf {
            !it.startsWith(LayoutTypeRouting.PREFIX)
        } ?: QwertyKeyboard.NAME
        return createKeyboard(fallback)
    }


    private val keyboardFactory: (String) -> IKeyboard = { name -> createKeyboard(name) }

    /**
     * 紧凑键盘分组推送（14/17/18 键侧栏拼音路由）：引擎本身不知道键盘，
     * 切键盘时把当前分组推给引擎；T14/T17/T18 按出厂分组（与键盘自身
     * buildLayout 用的 groupingFor 同值），其他键盘推 null 清除
     * （T9 走 native 表、26 键走全拼，都不走紧凑展开）。
     */
    private fun pushCompactGrouping(keyboard: IKeyboard) {
        val grouping = when (keyboard.name()) {
            T14Keyboard.NAME -> CompactLayoutGenerator.groupingFor(14)
            T17Keyboard.NAME -> CompactLayoutGenerator.groupingFor(17)
            T18Keyboard.NAME -> CompactLayoutGenerator.groupingFor(18)
            else -> null
        }
        (context as? ImeInputMethodService)?.engine?.setCompactGrouping(grouping)
    }

    fun onShowKeyboard(keyboard: IKeyboard) {
        currentLayoutModel = layoutModelForHeight(keyboard.name())
        pushCompactGrouping(keyboard)
        addKeyboardView(keyboard)
        syncCskinHosts()
        pushDynamicTexts()
        logCskinRoute("keyboard_show")
        feedSchemeAndReturnKeyEvents()
    }

    /**
     * 路由日志三行口径（Lee 2026-12-26）：导入行
     * `[CskinRoute] import ...`（SkinImporter/主题页），键盘行
     * `[CskinRoute] keyboard_renderer renderer=...`，面板行
     * `[CskinRoute] panel_renderer renderer=...`。以实际挂载态
     * 为准（非意图），诊断包一眼可辨新渲染器是否命中。
     */
    private fun logCskinRoute(node: String) {
        val mounted = cskinHosts.isMounted
        DiagLog.i(
            "CskinRoute", "keyboard_renderer",
            mapOf(
                "renderer" to if (mounted) "CskinLayoutKeyboard" else "legacy",
                "node" to node,
            ),
        )
        DiagLog.i(
            "CskinRoute", "panel_renderer",
            mapOf(
                "renderer" to if (mounted) "CskinPanelRenderer" else "legacy",
                "node" to node,
            ),
        )
    }

    fun onHideKeyboard(keyboard: IKeyboard) {
        currentLayoutModel = null
        removeKeyboardView(keyboard)
        // 收起即卸载 CSKIN 宿主并恢复原面板；原键盘已移除不复活可见。
        cskinHosts.sync(
            kbHost, null, panel.view, null, null, null, null, cskinState(),
        )
    }

    fun onKeyboardChanged(keyboard: IKeyboard) {
        currentLayoutModel = layoutModelForHeight(keyboard.name())
        pushCompactGrouping(keyboard)
        addKeyboardView(keyboard)
        syncCskinHosts()
        pushDynamicTexts()
        logCskinRoute("keyboard_changed")
        feedSchemeAndReturnKeyEvents()
        // G1/G2 面板按类型刷新：键盘按类型切换时面板共享不重建，
        // 此处把当前类型喂给面板（颜色 + 区域按类型样式集/区域集取）。
        val type = keyboardStateManager.currentKeyboardType
        panel.refreshTheme(type)
        preeditPinner.panelType = type
        preeditPinner.refreshTheme(context)
    }

    init {
        keyboardStateManager.setKeyboardFactory(keyboardFactory)
        ViewCompat.setOnApplyWindowInsetsListener(this) { view, insets ->
            val bottom = maxOf(
                insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom,
                insets.getInsets(WindowInsetsCompat.Type.mandatorySystemGestures()).bottom,
                insets.getInsets(WindowInsetsCompat.Type.systemGestures()).bottom,
            )
            if (bottomInsetState.onDispatched(bottom)) {
                view.requestLayout()
            }
            insets
        }

        voiceOverlay.applyColors(
            cachedColors.background,
            cachedColors.specialKeyBackground,
            cachedColors.specialKeyPressed,
            cachedColors.specialKeyText,
            cachedColors.accentKeyBackground,
            cachedColors.accentKeyText
        )

        setBackgroundColor(android.graphics.Color.TRANSPARENT)
        kbHost.setBackgroundColor(cachedColors.background)
        // 卡外镜像层垫在键盘卡之下；卡内背景渲染/视频层垫在卡底
        // （键盘本体 addKeyboardView 插到这两层之上）。
        backgroundMirrorView.visibility = View.GONE
        addView(
            backgroundMirrorView,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT),
        )
        backgroundRenderView.visibility = View.GONE
        kbHost.addView(
            backgroundRenderView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ),
        )
        videoBackgroundView.visibility = View.GONE
        videoBackgroundView.onError = {
            // 视频解码失败回落图片/纯色背景（永不空白），本次会话不再重试。
            videoErrorFallback = true
            applyWindowBackground()
        }
        kbHost.addView(
            videoBackgroundView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ),
        )
        addView(kbHost, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        // 悬浮把手挂在根视图（键盘卡外层），这样卡片平移/缩放不牵动把手坐标系。
        val handleColor = cachedColors.specialKeyBackground
        moveHandle.background = android.graphics.drawable.GradientDrawable().apply {
            shape = android.graphics.drawable.GradientDrawable.RECTANGLE
            cornerRadius = dpToPx(12).toFloat()
            setColor(handleColor)
        }
        resizeRightHandle.background = android.graphics.drawable.GradientDrawable().apply {
            shape = android.graphics.drawable.GradientDrawable.RECTANGLE
            cornerRadius = dpToPx(10).toFloat()
            setColor(handleColor)
        }
        resizeBottomHandle.background = android.graphics.drawable.GradientDrawable().apply {
            shape = android.graphics.drawable.GradientDrawable.RECTANGLE
            cornerRadius = dpToPx(10).toFloat()
            setColor(handleColor)
        }
        moveHandle.isClickable = true
        resizeRightHandle.isClickable = true
        resizeBottomHandle.isClickable = true
        moveHandle.visibility = View.GONE
        resizeRightHandle.visibility = View.GONE
        resizeBottomHandle.visibility = View.GONE
        moveHandle.setOnTouchListener(moveTouchListener)
        resizeRightHandle.setOnTouchListener(rightResizeTouchListener)
        resizeBottomHandle.setOnTouchListener(bottomResizeTouchListener)
        addView(moveHandle, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(resizeRightHandle, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        addView(resizeBottomHandle, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))

        kbHost.addView(panel.view, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        // E04：学习条挂在候选条正上方（后加＝画在条区视图之上无冲突，
        // 布局位置见 layoutKb；默认 GONE）。
        kbHost.addView(glossaryStripView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        // 内联自动填充覆盖层：后加＝画在条区视图之上，矩形与条区相同。
        kbHost.addView(inlineAutofillBar, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        kbHost.addView(
            panel.candidateGrid, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        )
        kbHost.addView(
            panel.textEditingView,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        )
        kbHost.addView(
            panel.clipboardView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        )
        kbHost.addView(
            panel.performanceView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        )
        kbHost.addView(
            panel.menuGridView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        )
        kbHost.addView(
            panel.confirmOverlay, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        )

        kbHost.addView(
            addPhraseLayer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        )
        kbHost.addView(imeToastView, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))

        addPhraseLayer.onConfirm = { panelListener?.onAddPhraseSave(it) }
        addPhraseLayer.onClose = { panelListener?.onAddPhraseCancel() }
    }

    fun toggleMenu() {
        logCskinRoute("panel_portrait_show")
        panel.toggleMenu()
    }

    /**
     * 快捷面板开关（W19-6，工具栏 MENU 槽位）：已在面板上则回主键盘，
     * 否则切到面板。面板由名直达（resolveSwitchTarget 对非主布局名
     * 原样放行，createKeyboard 按名建板）。
     */
    fun toggleShortcutPanel() {
        if (currentKeyboard?.name() == PanelKeyboard.NAME) {
            keyboardStateManager.resumeToPrimary()
        } else {
            switchKeyboard(PanelKeyboard.NAME)
        }
    }

    var addPhraseActive = false
        private set

    fun enterAddPhraseMode(buffer: ImeInputConnection) {
        addPhraseActive = true
        addPhraseLayer.refreshTheme(cachedColors)
        addPhraseLayer.title = context.getString(R.string.phrase_add_title)
        addPhraseLayer.hint = context.getString(R.string.phrase_input_hint)
        addPhraseLayer.bind(buffer)
        addPhraseLayer.show()
        requestLayout()
    }

    fun exitAddPhraseMode() {
        if (!addPhraseActive) return
        addPhraseActive = false
        addPhraseLayer.hide()
        requestLayout()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        registerOptionPrefsListener()
        // 对照来源仓 attach 时索要 Insets：换视图/重挂后系统不
        // 主动重分发，不索要则监听器无机会回填分发值。
        ViewCompat.requestApplyInsets(this)
        refreshToolbarHidden()
        applyWindowCorners()
        applyFloatingMode()
        // 性能埋点（2026-10-29 item-1 B）：冷启动结算（仅首个
        // 窗口）＋掉帧计数（帧间隔＞100ms 记一次，回调本身只做
        // 一次减法比较，不进热路径）。
        com.jobeen.hime.skin.perf.PerfMonitor.noteFirstFrame()
        lastFrameMs = -1L
        // C-3：诊断关时不注册帧回调（零每帧唤醒）；开关变化即时启停。
        com.jobeen.hime.skin.perf.PerfMonitor.addDiagnosticListener(diagnosticListener)
        if (com.jobeen.hime.skin.perf.PerfMonitor.diagnosticEnabled) {
            Choreographer.getInstance().postFrameCallback(frameCallback)
        }
    }

    /**
     * 掉帧探针：vsync 回调时间差即帧间隔；超阈值记一次。
     * detach 时注销，挂接期间每帧自续（isAttachedToWindow 门）。
     */
    private var lastFrameMs: Long = -1L
    private val diagnosticListener: (Boolean) -> Unit = { enabled ->
        post {
            Choreographer.getInstance().removeFrameCallback(frameCallback)
            lastFrameMs = -1L
            if (enabled && isAttachedToWindow) {
                Choreographer.getInstance().postFrameCallback(frameCallback)
            }
        }
    }
    private val frameCallback: Choreographer.FrameCallback =
        Choreographer.FrameCallback { frameTimeNanos ->
        val ms = frameTimeNanos / 1_000_000L
        if (lastFrameMs > 0L) {
            com.jobeen.hime.skin.perf.PerfMonitor.noteFrameInterval(ms - lastFrameMs)
        }
        // 细化探针（2026-12-09）：vsync 迟到（主线程忙），超 16ms 才记。
        com.jobeen.hime.skin.perf.PerfMonitor.noteFrameLag(ms)
        lastFrameMs = ms
        if (isAttachedToWindow &&
            com.jobeen.hime.skin.perf.PerfMonitor.diagnosticEnabled
        ) {
            Choreographer.getInstance().postFrameCallback(frameCallback)
        }
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        // 动态背景/视频：不可见停钟停播，可见恢复（位置保留不跳）。
        if (visibility == View.VISIBLE) {
            startMotionClock()
            videoBackgroundView.refreshGate()
        } else {
            stopMotionClock()
            videoBackgroundView.setActive(false)
        }
        // 隐藏/切后台期间 Choreographer 停帧：恢复后首帧间隔含
        // 后台间隙，不是掉帧。可见性一变就重置帧锚点，
        // SLOW_FRAME 只记真正显示期间的帧间隔。
        lastFrameMs = -1L
    }

    override fun onDetachedFromWindow() {
        stopMotionClock()
        videoBackgroundView.releasePlayer()
        Choreographer.getInstance().removeFrameCallback(frameCallback)
        com.jobeen.hime.skin.perf.PerfMonitor.removeDiagnosticListener(diagnosticListener)
        // 输入统计（2026-10-29 item-1 C）：窗口 detach 时落盘一次
        // （平时 5s 防抖写，detach 是兜底 flush）。
        com.jobeen.hime.input.stats.InputStats.flush()
        unregisterOptionPrefsListener()
        panel.onFinishInputView(true)
        // 方案选择弹窗挂在本窗口的 token 上，窗口销毁时一并关掉，
        // 避免弹窗残留在已销毁的窗口上（单例在 build 覆盖前也会自关）
        SchemaPickerDialog.dismiss()
        // 设置变化的配色刷新若还挂在防抖窗口里，销毁后不必再执行
        removeCallbacks(pendingRefresh)
        removeCallbacks(floatResizeCommit)
        floatResizeQueued = false
        // 全高缓存随窗口生命周期结束失效，重建/重新挂载时重新查询
        cachedFullScreenHeight = -1
        // 语音桥回调在销毁时置空（桥内已是弱引用后备，这里再显式清一遍，双保险）
        SpeechUiBridge.clear()
        preeditPinner.detach(wm)
        super.onDetachedFromWindow()
    }

    /** View may be detached and reused when the IME is hidden; re-arm its listener on each attach. */
    private fun registerOptionPrefsListener() {
        if (optionPrefsListenerRegistered) return
        optionPrefs.registerOnSharedPreferenceChangeListener(optionPrefsListener)
        optionPrefsListenerRegistered = true
    }

    private fun unregisterOptionPrefsListener() {
        if (!optionPrefsListenerRegistered) return
        optionPrefs.unregisterOnSharedPreferenceChangeListener(optionPrefsListener)
        optionPrefsListenerRegistered = false
    }

    // 工具栏隐藏开关缓存：全局偏好（toolbar_user.json 顶层 hideToolbar，
    // 不分皮肤）。文件读只在刷新点，不进 onMeasure 热路径；开关改动
    // 在工具栏下次刷新时生效（与工具栏编辑同口径）。
    private var toolbarHiddenCached: Boolean = false

    private fun refreshToolbarHidden() {
        // 皮肤压制（区域门控）与用户隐藏偏好取或：任一成立即藏
        // 中间按钮区（条区视图本身仍 VISIBLE，候选照常画）。
        // 皮肤 v3 死壳删除后快照恒为 null，皮肤压制恒 false。
        val skinSuppressed = false
        val hidden = skinSuppressed || runCatching {
            ToolbarUserStore.load(File(context.filesDir, ToolbarUserStore.FILE_NAME)).data.hideToolbar
        }.getOrDefault(false)
        if (hidden != toolbarHiddenCached) {
            toolbarHiddenCached = hidden
            // 只藏中间按钮区：条区视图常 VISIBLE（组字时同一条区画候选，
            // GONE 会连候选一起藏）；条高也不归零，见 onMeasure/onLayout。
            panel.view.toolbarHidden = hidden
        }
    }

    /**
     * 内联自动填充：新建议到达（服务在主线程回调）。
     * 空列表到达（R-1：新一轮全部膨胀失败）时先清待重放缓存再隐藏，
     * 不让旧胶囊继续显示过期内容；门控通过时显示并清缓存（新一轮取代
     * 旧缓存）；门控拦掉时只缓存组字中的（组字中且会话有效），会话无效
     * 拦掉的直接丢弃；缓存的建议在组字结束时由 updateDynamicPreedit
     * 重放一次。显示时本层以窗口底色盖住条区，条区视图本身不动，
     * 隐藏即恢复正常条区。点击由系统直接填入，不走 commitText。
     */
    fun showInlineAutofill(pinned: List<View>, scrollable: List<View>) {
        when (inlineAutofillArrival(
            pinned.isNotEmpty() || scrollable.isNotEmpty(),
            lastComposing != null,
            inlineFieldActive,
        )) {
            InlineAutofillArrival.HIDE -> {
                pendingInlineAutofill = null
                hideInlineAutofill()
            }
            InlineAutofillArrival.SHOW -> {
                pendingInlineAutofill = null
                inlineAutofillBar.setBackgroundColor(cachedColors.background)
                inlineAutofillBar.setSuggestions(pinned, scrollable)
                inlineAutofillBar.visibility = View.VISIBLE
                // 条区仲裁：胶囊占用条区，剪贴板提示让位（见 KawaiiPanel）。
                panel.setInlineAutofillVisible(true)
                requestLayout()
            }
            InlineAutofillArrival.CACHE -> {
                pendingInlineAutofill = pinned to scrollable
                // 组字中旧胶囊先收起，不盖候选条；组字结束重放新批。
                hideInlineAutofill()
            }
            InlineAutofillArrival.DISCARD -> {
                // 会话无效拦掉的直接丢弃，不缓存；已显示的旧胶囊一并
                // 收起，不让上一字段的账号标识残留到新会话。
                hideInlineAutofill()
            }
        }
    }

    /** 内联自动填充隐藏：清空胶囊、恢复正常条区；已隐藏时无操作。 */
    fun hideInlineAutofill() {
        if (inlineAutofillBar.visibility == View.GONE) return
        inlineAutofillBar.clear()
        inlineAutofillBar.visibility = View.GONE
        // 条区仲裁：胶囊消失，被压的剪贴板提示按新鲜度恢复或过期。
        panel.setInlineAutofillVisible(false)
        requestLayout()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        if (!floatingOn) {
            val rootW = android.view.View.MeasureSpec.getSize(widthMeasureSpec)
            // F07 单手/横屏放置：单手 > 横屏封顶居中 > 全宽；两者都关时
            // (0, rootW)，与旧口径一致。异常回全宽，绝不拖垮输入进程。
            val placement = runCatching {
                KeyboardPlacement.resolve(
                    MergeWiring.oneHandMode(context),
                    MergeWiring.isLandscapeCentered(context),
                    rootW,
                    fullScreenHeight(),
                    resources.displayMetrics.density,
                )
            }.getOrDefault(KeyboardPlacement.Placement(0, rootW))
            kbPlacementX = placement.x
            val neededH = measureKb(placement.width)
            kbHost.measure(
                android.view.View.MeasureSpec.makeMeasureSpec(placement.width, android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(neededH, android.view.View.MeasureSpec.EXACTLY),
            )
            moveHandle.visibility = View.GONE
            resizeRightHandle.visibility = View.GONE
            resizeBottomHandle.visibility = View.GONE
            traceKeyboardHeight(neededH, neededH)
            setMeasuredDimension(rootW, neededH)
            return
        }
        // 悬浮态：根视图占满全屏（卡外区域透明透出宿主应用），键盘卡按
        // 当前帧度量；高度不小于内容所需，避免搜索条区等被裁。
        val rootW = android.view.View.MeasureSpec.getSize(widthMeasureSpec)
            .takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
        val rootH = fullScreenHeight()
        val frame = floatingFrame ?: FloatingGeometry.frame(
            MergeWiring.floatingStore(context),
            rootW,
            rootH,
            contentHeight() + panelBarHeightPx(resources.displayMetrics.density),
        ).also { floatingFrame = it }
        val neededH = measureKb(frame.width)
        val kbH = maxOf(frame.height, neededH)
        kbHost.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(frame.width, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(kbH, android.view.View.MeasureSpec.EXACTLY),
        )
        measureHandles(frame.width)
        traceKeyboardHeight(rootH, kbH)
        setMeasuredDimension(rootW, rootH)
    }

    private var lastHeightTraceName: String? = null
    private var lastHeightTraceWindow = -1
    private var lastHeightTraceCard = -1
    private var lastHeightTraceScreen = -1
    private var lastHeightTraceFloating = false

    /** Record changed measurements only; diagnostics must distinguish a fullscreen
     * floating host from a keyboard card whose height was actually enlarged. */
    private fun traceKeyboardHeight(windowHeight: Int, cardHeight: Int) {
        val name = currentKeyboard?.name()
        val screenHeight = fullScreenHeight()
        if (lastHeightTraceName == name && lastHeightTraceWindow == windowHeight &&
            lastHeightTraceCard == cardHeight && lastHeightTraceScreen == screenHeight &&
            lastHeightTraceFloating == floatingOn
        ) return
        lastHeightTraceName = name
        lastHeightTraceWindow = windowHeight
        lastHeightTraceCard = cardHeight
        lastHeightTraceScreen = screenHeight
        lastHeightTraceFloating = floatingOn
        val landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val tablet = resources.configuration.smallestScreenWidthDp >= 600
        DiagLog.d(
            "keyboard-layout", "height_measured",
            mapOf(
                "keyboard" to name,
                "windowHeightPx" to windowHeight,
                "cardHeightPx" to cardHeight,
                "screenHeightPx" to screenHeight,
                "floating" to floatingOn,
                "landscape" to landscape,
                "tablet" to tablet,
                "layoutPercent" to currentLayoutModel?.heightPercentFor(tablet, landscape),
                "themePercent" to cachedColors.keyboardHeight?.percentFor(tablet, landscape),
                "minimumHeightPx" to minimumHeight,
            ),
        )
    }

    /**
     * 键盘子视图度量（原 onMeasure 的子视图部分，坐标系归 kbHost）：
     * 按 kbW 度量全部键盘子视图，返回卡内内容所需高度；尺寸由调用方
     * 决定（普通态即所需高度，悬浮态取帧高度与所需高度的较大值）。
     */
    private fun measureKb(kbW: Int): Int {
        val density = resources.displayMetrics.density
        // S5：左右内边距按侧生效（皮肤值优先于全局水平边距）。
        val lPad = dpToPx(effectiveLeftInsetDp())
        val rPad = dpToPx(effectiveRightInsetDp())
        val tPad = dpToPx(effectiveTopInsetDp())
        val bPad = dpToPx(effectiveBottomInsetDp())
        // 隐藏时条高不变：条区仍在，只空中间按钮区（首尾固定槽与候选
        // 仍可显示）；覆盖层（剪贴板／菜单等）不受影响（各自仍按内容高布局）。
        val barH = panelBarHeightPx(density)
        val cHeight = contentHeight()
        val bottomInset = resolveBottomInset()
        val contentW = (kbW - lPad - rPad).coerceAtLeast(0)

        val stripH = if (addPhraseActive) (fullScreenHeight() * 0.20f).roundToInt() else 0

        panel.view.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(kbW, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(barH, android.view.View.MeasureSpec.EXACTLY),
        )
        // CSKIN 面板与原面板同条区矩形（48dp 守门见 panelBarHeightPx）。
        cskinHosts.panelView?.takeIf { !it.isGone }?.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(kbW, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(barH, android.view.View.MeasureSpec.EXACTLY),
        )
        cskinHosts.floatView?.takeIf { !it.isGone }?.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(contentW, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(cHeight + barH, android.view.View.MeasureSpec.EXACTLY),
        )

        // E04：学习条可见时按内容高（最多 4 行）度量，计入窗口总高；
        // GONE 时 0，不影响既有高度口径。宽度按布局宽 contentW 度量
        // （与 layoutKb 一致），否则释义换行数会对不上实测高。
        val glossaryH = if (!glossaryStripView.isGone) {
            glossaryStripView.measure(
                android.view.View.MeasureSpec.makeMeasureSpec(contentW, android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(0, android.view.View.MeasureSpec.UNSPECIFIED),
            )
            glossaryStripView.measuredHeight
        } else {
            0
        }

        // 搜索态多出一段结果列表区（键盘全尺寸不变，窗口总高相应拉高）
        val clipStripH = clipSearchStripHeight(cHeight, barH, bPad, bottomInset)
        for (i in 0 until kbHost.childCount) {
            val child = kbHost.getChildAt(i)
            if (child === panel.view || child === glossaryStripView || child === inlineAutofillBar || child === panel.textEditingView || child === panel.clipboardView || child === panel.performanceView || child === panel.menuGridView || child === panel.confirmOverlay || child === addPhraseLayer || child === imeToastView || child === backgroundRenderView || child === videoBackgroundView || cskinHosts.isPanelOrFloat(child) || child.isGone) continue
            child.measure(
                android.view.View.MeasureSpec.makeMeasureSpec(contentW, android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(cHeight, android.view.View.MeasureSpec.EXACTLY),
            )
        }

        // 内联自动填充覆盖层：与条区同尺寸（全宽×条高），GONE 时不度量。
        if (!inlineAutofillBar.isGone) {
            inlineAutofillBar.measure(
                android.view.View.MeasureSpec.makeMeasureSpec(kbW, android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(barH, android.view.View.MeasureSpec.EXACTLY),
            )
        }

        // 覆盖层大多时候是 GONE 的：旧实现每次度量都连 GONE 的一起
        // 全量测一遍，逐个加可见性守卫（布局阶段对 GONE 子视图同样跳过）
        if (!panel.textEditingView.isGone) {
            panel.textEditingView.measure(
                android.view.View.MeasureSpec.makeMeasureSpec(contentW, android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(cHeight, android.view.View.MeasureSpec.EXACTLY),
            )
        }

        if (!panel.clipboardView.isGone) {
            val clipH = if (clipStripH > 0) clipStripH else cHeight
            panel.clipboardView.measure(
                android.view.View.MeasureSpec.makeMeasureSpec(contentW, android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(clipH, android.view.View.MeasureSpec.EXACTLY),
            )
        }

        if (!panel.menuGridView.isGone) {
            panel.menuGridView.measure(
                android.view.View.MeasureSpec.makeMeasureSpec(contentW, android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(cHeight, android.view.View.MeasureSpec.EXACTLY),
            )
        }

        if (!panel.performanceView.isGone) {
            panel.performanceView.measure(
                android.view.View.MeasureSpec.makeMeasureSpec(contentW, android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(cHeight, android.view.View.MeasureSpec.EXACTLY),
            )
        }

        if (!panel.confirmOverlay.isGone) {
            panel.confirmOverlay.measure(
                android.view.View.MeasureSpec.makeMeasureSpec(contentW, android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(cHeight, android.view.View.MeasureSpec.EXACTLY),
            )
        }

        if (addPhraseActive && !addPhraseLayer.isGone) {
            addPhraseLayer.measure(
                android.view.View.MeasureSpec.makeMeasureSpec(kbW, android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(stripH, android.view.View.MeasureSpec.EXACTLY),
            )
        }

        if (!imeToastView.isGone) {
            imeToastView.measure(
                android.view.View.MeasureSpec.makeMeasureSpec(contentW, android.view.View.MeasureSpec.AT_MOST),
                android.view.View.MeasureSpec.makeMeasureSpec(cHeight, android.view.View.MeasureSpec.AT_MOST),
            )
        }

        // 背景渲染/视频层按整卡尺寸度量（layoutKb 铺满整卡）。
        val cardH = tPad + stripH + glossaryH + barH + clipStripH + cHeight + bPad + bottomInset
        backgroundRenderView.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(kbW, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(cardH, android.view.View.MeasureSpec.EXACTLY),
        )
        videoBackgroundView.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(kbW, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(cardH, android.view.View.MeasureSpec.EXACTLY),
        )
        // S5：顶部内边距计入窗口总高（整块键盘下移，见 layoutKb 的 y0）。
        return cardH
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        // 卡外镜像层铺满根，卡矩形随单手放置/悬浮帧更新；悬浮态
        // 卡外须透出宿主应用，镜像层隐藏（applyWindowBackground 同判）。
        backgroundMirrorView.layout(0, 0, right - left, bottom - top)
        if (!floatingOn) {
            val kbW = kbHost.measuredWidth
            val kbH = kbHost.measuredHeight
            layoutKb(0, 0, kbW, kbH)
            // F07 单手/横屏放置：键盘卡按 onMeasure 算出的左缘偏移（默认 0，全宽旧口径）
            kbHost.layout(kbPlacementX, 0, kbPlacementX + kbW, kbH)
            kbHost.translationX = 0f
            kbHost.translationY = 0f
            backgroundMirrorView.outsideCard = android.graphics.RectF(
                kbPlacementX.toFloat(), 0f,
                (kbPlacementX + kbW).toFloat(), kbH.toFloat(),
            )
            moveHandle.visibility = View.GONE
            resizeRightHandle.visibility = View.GONE
            resizeBottomHandle.visibility = View.GONE
            return
        }
        val frame = floatingFrame ?: return
        val kbW = kbHost.measuredWidth
        val kbH = kbHost.measuredHeight
        layoutKb(0, 0, kbW, kbH)
        // 卡片恒布局在根原点，位置只靠平移：拖动期间改平移即可，
        // 不走整窗重排（性能/稳定性口径）。
        kbHost.layout(0, 0, kbW, kbH)
        kbHost.translationX = frame.x.toFloat()
        kbHost.translationY = frame.y.toFloat()
        backgroundMirrorView.outsideCard = android.graphics.RectF(
            frame.x.toFloat(), frame.y.toFloat(),
            (frame.x + kbW).toFloat(), (frame.y + kbH).toFloat(),
        )
        backgroundMirrorView.visibility = View.GONE
        layoutHandles(frame, kbW, kbH)
    }

    /** 键盘子视图布局（原 onLayout，坐标系归 kbHost：宽高即卡内尺寸）。 */
    private fun layoutKb(left: Int, top: Int, right: Int, bottom: Int) {
        // S5：左右内边距按侧生效，顶部内边距整块下移（与 measureKb 同值）。
        val lPad = dpToPx(effectiveLeftInsetDp())
        val rPad = dpToPx(effectiveRightInsetDp())
        val tPad = dpToPx(effectiveTopInsetDp())
        val barH = panelBarHeightPx(resources.displayMetrics.density)
        val cHeight = contentHeight()
        val baseLeft = lPad
        val contentW = right - left - lPad - rPad
        val stripH = if (addPhraseActive) (fullScreenHeight() * 0.20f).roundToInt() else 0
        // E04：学习条高（GONE 时 0；可见时取度量高），候选条与键盘其余
        // 部分随 y0 一并下移，与 measureKb 的总高口径一致。
        val glossaryH = if (!glossaryStripView.isGone) glossaryStripView.measuredHeight else 0
        val y0 = tPad + stripH + glossaryH + barH

        // 背景渲染/视频层铺满整卡（含条区与底部导航区）。
        backgroundRenderView.layout(0, 0, right - left, bottom - top)
        videoBackgroundView.layout(0, 0, right - left, bottom - top)
        glossaryStripView.layout(baseLeft, tPad + stripH, baseLeft + contentW, tPad + stripH + glossaryH)
        panel.view.layout(baseLeft, tPad + stripH + glossaryH, baseLeft + contentW, tPad + stripH + glossaryH + barH)
        // CSKIN 面板占同一条区矩形；悬浮宿主按规格缩放居中于键盘区。
        cskinHosts.panelView?.takeIf { !it.isGone }?.layout(
            baseLeft, tPad + stripH + glossaryH,
            baseLeft + contentW, tPad + stripH + glossaryH + barH,
        )
        cskinHosts.floatView?.takeIf { !it.isGone }?.let { floatView ->
            val spec = cskinHosts.floatState.spec
            val floatW = spec?.widthFor(contentW) ?: floatView.measuredWidth
            val floatH = spec?.heightFor(cHeight + barH) ?: floatView.measuredHeight
            val floatX = baseLeft + ((contentW - floatW) / 2).coerceAtLeast(0)
            val floatY = (y0 - barH + ((cHeight + barH - floatH) / 2))
                .coerceAtLeast(tPad + stripH + glossaryH)
            floatView.layout(floatX, floatY, floatX + floatW, floatY + floatH)
        }

        // 内联自动填充覆盖层：与条区同矩形，画在条区视图之上。
        inlineAutofillBar.layout(baseLeft, tPad + stripH + glossaryH, baseLeft + contentW, tPad + stripH + glossaryH + barH)

        // 搜索态：键盘整体下移一段（结果列表区在上），尺寸与行高不变
        val clipStripH = clipSearchStripHeight(
            cHeight, barH, dpToPx(KeyboardManager.Keyboard.Padding.getBottomDp(context)),
            resolveBottomInset()
        )
        for (i in 0 until kbHost.childCount) {
            val child = kbHost.getChildAt(i)
            if (child === panel.view || child === glossaryStripView || child === inlineAutofillBar || child === panel.candidateGrid || child === panel.textEditingView || child === panel.clipboardView || child === panel.performanceView || child === panel.menuGridView || child === panel.confirmOverlay || child === addPhraseLayer || child === imeToastView || child === backgroundRenderView || child === videoBackgroundView || cskinHosts.isPanelOrFloat(child) || child.isGone) continue
            if (clipStripH > 0 && child !== panel.candidateGrid) {
                child.layout(baseLeft, y0 + clipStripH, baseLeft + contentW, y0 + clipStripH + cHeight)
            } else {
                child.layout(baseLeft, y0, baseLeft + contentW, y0 + cHeight)
            }
        }

        // 候选栏行策略（2026-10-29 批量第 4 项）：展开网格按行策略定高，
        // 内容不足且自动收缩时缩到内容高度，键盘区其余部分照常显示
        val candidateGrid = panel.candidateGrid
        val gridH = CandidateLinePolicy.resolveGridHeight(
            candidateGrid.contentRowCount(), candidateGrid.lineMax,
            candidateGrid.lineLimitEnabled, candidateGrid.lineAutoShrink,
            candidateGrid.naturalRowHeightPx(), cHeight,
        )
        // 合并接线（悬浮门控）：门控开时候选栏按悬浮缩放宽收窄并左内缩；
        // 关时原全宽布局。各布局测一次门控节流同步（2s），热路径不读偏好。
        runCatching { MergeWiring.refreshIfStale(context) }
        val floatFrame = runCatching {
            MergeWiring.floatingCandidateLayout(
                gateOn = MergeFeatureGate.isEnabled(MergeFeatureGate.Feature.FLOATING),
                scale = MergeWiring.floatingScale(context),
                gridH = gridH,
                windowW = right - left,
                windowH = bottom - top,
                anchorY = y0,
            )
        }.getOrNull()
        if (floatFrame != null) {
            candidateGrid.layout(
                floatFrame.x, floatFrame.y,
                floatFrame.x + floatFrame.width, floatFrame.y + floatFrame.height,
            )
        } else {
            candidateGrid.layout(baseLeft, y0, baseLeft + contentW, y0 + gridH)
        }
        panel.textEditingView.layout(baseLeft, y0, baseLeft + contentW, y0 + cHeight)
        panel.clipboardView.layout(
            baseLeft, y0, baseLeft + contentW,
            y0 + if (clipStripH > 0) clipStripH else cHeight
        )
        panel.menuGridView.layout(baseLeft, y0, baseLeft + contentW, y0 + cHeight)
        panel.performanceView.layout(baseLeft, y0, baseLeft + contentW, y0 + cHeight)
        panel.confirmOverlay.layout(baseLeft, y0, baseLeft + contentW, y0 + cHeight)
        addPhraseLayer.layout(0, tPad, right - left, tPad + stripH)
        val toastLeft = ((right - left) - imeToastView.measuredWidth) / 2
        val bottomPadding = dpToPx(KeyboardManager.Keyboard.Padding.getBottomDp(context))
        val toastBottom = bottom - top - bottomPadding - resolveBottomInset() - dpToPx(12)
        imeToastView.layout(
            toastLeft,
            toastBottom - imeToastView.measuredHeight,
            toastLeft + imeToastView.measuredWidth,
            toastBottom,
        )
    }

    /**
     * 悬浮形态应用（挂载与每次输入开始时调用）：读开关真值，
     * 开则按比例存取算悬浮帧并占满全屏根，关则回普通全宽键盘。
     * 状态无变化时不触发重排；异常回普通形态，绝不拖垮输入进程。
     */
    private var decorationsView: android.view.View? = null
    private var decorationsKey: List<com.jobeen.hime.skin.model.CskinSkinLayer>? = null

    /** Keyboard-level decoration layers from the active skin page, over the keys. */
    private fun refreshDecorations() {
        val snapshot = com.jobeen.hime.input.panel.panelSkinSnapshot(
            context, keyboardStateManager.currentKeyboardType,
        )
        val schemeName = keyboardStateManager.getCurrentSchema()
            ?.let { it.name.takeIf { n -> n.isNotBlank() } ?: it.id }
            .orEmpty()
        val layers = snapshot?.style?.decorations.orEmpty().map { layer ->
            layer.copy(
                text = layer.text?.let {
                    com.jobeen.hime.skin.model.resolveSchemaNameVariable(
                        it, schemeName,
                    )
                },
            )
        }
        if (layers == decorationsKey) return
        decorationsKey = layers
        decorationsView?.let { kbHost.removeView(it) }
        decorationsView = null
        if (layers.isEmpty()) return
        val view = com.jobeen.hime.input.keyboard.key.CskinLayersView(
            context, layers,
            { ref, _, onDrawable ->
                SkinImageStore.request(context, ref.file, 512, 512) { bitmap ->
                    onDrawable(bitmap?.let {
                        android.graphics.drawable.BitmapDrawable(resources, it)
                    })
                }
            },
            snapshot,
        ).apply { this.schemeName = schemeName }
        decorationsView = view
        kbHost.addView(view, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT,
        ))
    }

    fun onFloatingToggled() {
        applyFloatingMode()
        refreshColors()
        requestLayout()
    }

    private fun applyFloatingMode() {
        refreshDecorations()
        val on = runCatching { MergeWiring.isFloatingOn(context) }.getOrDefault(false)
        var frame: FloatingKeyboard.Frame? = null
        if (on) {
            val rootW = width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
            val rootH = fullScreenHeight()
            val approxH = contentHeight() + panelBarHeightPx(resources.displayMetrics.density)
            frame = runCatching {
                FloatingGeometry.frame(MergeWiring.floatingStore(context), rootW, rootH, approxH)
            }.getOrNull()
            if (frame == null) {
                floatingOn = false
                floatingFrame = null
                setBackgroundColor(android.graphics.Color.TRANSPARENT)
                // 背景图与纯色同走 applyWindowBackground：此处直刷纯色会
                // 盖掉已挂上的背景位图，且门控以为已应用、永不重挂。
                applyWindowBackground()
                requestLayout()
                return
            }
            // F07 最小宽度比：悬浮键盘宽不得低于短边 40% 与 160dp 取大者
            frame = frame?.let { f ->
                val density = resources.displayMetrics.density
                val minW = FloatingSurface.effectiveMinWidthPx(minOf(rootW, rootH), density)
                if (f.width < minW) {
                    FloatingKeyboard.clamp(f.x, f.y, minW, f.height, rootW, rootH)
                } else {
                    f
                }
            }
        }
        val skinPanel = com.jobeen.hime.input.panel.panelSkinSnapshot(
            context, keyboardStateManager.currentKeyboardType,
        )?.style?.externalPanel
        if (on && frame != null && (skinPanel?.floatingScaleX != null || skinPanel?.floatingScaleY != null)) {
            val rootW = width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
            val rootH = fullScreenHeight()
            val w = (rootW * (skinPanel.floatingScaleX ?: 1f)).toInt().coerceAtLeast(1)
            val h = (frame.height * (skinPanel.floatingScaleY ?: 1f)).toInt().coerceAtLeast(1)
            frame = FloatingKeyboard.clamp(frame.x, frame.y, w, h, rootW, rootH)
        }
        kbHost.alpha = if (on) skinPanel?.floatingAlpha ?: 1f else 1f
        val locked = on && skinPanel?.floatingLocked == true
        floatingLockedBySkin = locked
        if (locked) {
            moveHandle.visibility = View.GONE
            resizeRightHandle.visibility = View.GONE
            resizeBottomHandle.visibility = View.GONE
        }
        val changed = on != floatingOn || frame != floatingFrame
        floatingOn = on
        floatingFrame = frame
        // F07 三层 Z：悬浮态键盘卡 elevation 8dp（键盘层），普通态归零
        kbHost.elevation = if (on) {
            FloatingSurface.KEYBOARD_ELEVATION_DP * resources.displayMetrics.density
        } else {
            0f
        }
        setBackgroundColor(android.graphics.Color.TRANSPARENT)
        // 同上：每次输入开始都经此处，直刷纯色会盖掉背景图（风景 7 套
        // 选了不生效的根因）；统一走背景挂载口，缓存位图直接重挂。
        applyWindowBackground()
        if (!floatTouchApplied || changed) {
            floatTouchApplied = true
            requestLayout()
        }
    }

    /** 把手度量（悬浮态）：移动条与卡同宽，两个缩放提手为固定触摸尺寸。 */
    private fun measureHandles(kbW: Int) {
        val moveH = dpToPx(24)
        val gripW = dpToPx(28)
        val gripH = dpToPx(72)
        val bottomW = dpToPx(96)
        val bottomH = dpToPx(28)
        moveHandle.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(kbW, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(moveH, android.view.View.MeasureSpec.EXACTLY),
        )
        resizeRightHandle.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(gripW, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(gripH, android.view.View.MeasureSpec.EXACTLY),
        )
        resizeBottomHandle.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(bottomW, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(bottomH, android.view.View.MeasureSpec.EXACTLY),
        )
    }

    /** 把手布局（根坐标，沿卡片边走；顶空不足时移动条翻到卡下沿）。 */
    private fun layoutHandles(frame: FloatingKeyboard.Frame, kbW: Int, kbH: Int) {
        if (!floatingOn || floatingLockedBySkin) {
            moveHandle.visibility = View.GONE
            resizeRightHandle.visibility = View.GONE
            resizeBottomHandle.visibility = View.GONE
            return
        }
        moveHandle.visibility = View.VISIBLE
        resizeRightHandle.visibility = View.VISIBLE
        resizeBottomHandle.visibility = View.VISIBLE
        val moveH = dpToPx(24)
        val gap = dpToPx(8)
        val need = moveH + gap
        val above = FloatingGeometry.moveHandleAbove(frame.y, kbH, fullScreenHeight(), need, need)
        val moveY = if (above) (frame.y - need).coerceAtLeast(0) else frame.y + kbH + gap
        moveHandle.layout(frame.x, moveY, frame.x + kbW, moveY + moveH)
        val rW = dpToPx(28)
        val rH = dpToPx(72)
        val rx = (frame.x + kbW - rW).coerceAtLeast(0)
        val ry = (frame.y + kbH / 2 - rH / 2).coerceAtLeast(0)
        resizeRightHandle.layout(rx, ry, rx + rW, ry + rH)
        val bW = dpToPx(96)
        val bH = dpToPx(28)
        val bx = (frame.x + kbW / 2 - bW / 2).coerceAtLeast(0)
        val by = (frame.y + kbH - bH).coerceAtLeast(0)
        resizeBottomHandle.layout(bx, by, bx + bW, by + bH)
    }

    /** 拖动后只挪把手（尺寸不变，不走度量/重排）。 */
    private fun positionHandlesOnly() {
        val frame = floatingFrame ?: return
        layoutHandles(frame, kbHost.measuredWidth, kbHost.measuredHeight)
    }

    /**
     * 移动把手触摸：DOWN 锚定，MOVE 只改键盘卡平移（帧已钳制在屏内），
     * UP 把比例落盘。坐标用原始屏幕坐标，视图自身位移不影响增量。
     */
    private fun onFloatMoveTouch(ev: android.view.MotionEvent): Boolean {
        val rootW = width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
        val rootH = fullScreenHeight()
        return when (ev.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> {
                floatDragAnchorRawX = ev.rawX
                floatDragAnchorRawY = ev.rawY
                floatDragAnchorFrame = floatingFrame
                true
            }
            android.view.MotionEvent.ACTION_MOVE -> {
                val anchor = floatDragAnchorFrame ?: return true
                val dx = (ev.rawX - floatDragAnchorRawX).toInt()
                val dy = (ev.rawY - floatDragAnchorRawY).toInt()
                val frame = FloatingGeometry.dragFrame(anchor, dx, dy, rootW, rootH)
                floatingFrame = frame
                kbHost.translationX = frame.x.toFloat()
                kbHost.translationY = frame.y.toFloat()
                positionHandlesOnly()
                true
            }
            android.view.MotionEvent.ACTION_UP,
            android.view.MotionEvent.ACTION_CANCEL,
            -> {
                val frame = floatingFrame
                if (frame != null) {
                    runCatching {
                        MergeWiring.saveFloatingStore(
                            context,
                            FloatingGeometry.storeOf(frame, rootW, rootH),
                        )
                    }
                }
                floatDragAnchorFrame = null
                true
            }
            else -> false
        }
    }

    /**
     * 缩放提手触摸：MOVE 只记录待提交尺寸并按帧合并提交（见
     * floatResizeCommit），UP 先刷一次再落盘比例。
     */
    private fun onFloatResizeTouch(ev: android.view.MotionEvent, horizontal: Boolean): Boolean {
        val rootW = width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
        val rootH = fullScreenHeight()
        return when (ev.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> {
                floatResizeAnchorRawX = ev.rawX
                floatResizeAnchorRawY = ev.rawY
                floatResizeAnchorFrame = floatingFrame
                val frame = floatingFrame
                if (frame != null) {
                    floatResizePendingW = frame.width
                    floatResizePendingH = frame.height
                }
                true
            }
            android.view.MotionEvent.ACTION_MOVE -> {
                val anchor = floatResizeAnchorFrame ?: return true
                val dx = (ev.rawX - floatResizeAnchorRawX).toInt()
                val dy = (ev.rawY - floatResizeAnchorRawY).toInt()
                if (horizontal) {
                    // F07 最小宽度比：横向缩放不得低于短边 40% 与 160dp 取大者
                    val minW = FloatingSurface.effectiveMinWidthPx(
                        minOf(rootW, rootH), resources.displayMetrics.density,
                    )
                    floatResizePendingW = maxOf(
                        FloatingGeometry.resizeWidth(anchor, dx, rootW), minW,
                    )
                } else {
                    val reserved = dpToPx(24) + dpToPx(28) + dpToPx(8)
                    floatResizePendingH = FloatingGeometry.resizeHeight(anchor, dy, rootH, reserved)
                }
                if (!floatResizeQueued) {
                    floatResizeQueued = true
                    post(floatResizeCommit)
                }
                true
            }
            android.view.MotionEvent.ACTION_UP,
            android.view.MotionEvent.ACTION_CANCEL,
            -> {
                removeCallbacks(floatResizeCommit)
                floatResizeQueued = false
                floatResizeCommit.run()
                val frame = floatingFrame
                if (frame != null) {
                    runCatching {
                        MergeWiring.saveFloatingStore(
                            context,
                            FloatingGeometry.storeOf(frame, rootW, rootH),
                        )
                    }
                }
                floatResizeAnchorFrame = null
                true
            }
            else -> false
        }
    }

    /**
     * 剪贴板文本输入态（搜索/条目编辑）的结果列表区高度（拉高
     * 形态）：点搜索后整个窗口往上拉高到宿主标题栏下方（顶部预留约
     * 136dp 给状态栏+标题，即「放在名字下面」），工具栏（搜索框）之下、
     * 键盘之上是一段独立的结果列表区，键盘保持全尺寸不变。结果在该区
     * 内滚动看全部，不需要收起键盘。非输入态为 0（列表与键盘同框叠放，
     * 同旧行为）。
     */
    private fun clipSearchStripHeight(
        cHeight: Int, barH: Int, bPad: Int, bottomInset: Int,
    ): Int {
        if (!panel.clipSearchActive && !panel.clipEditActive) return 0
        val topReserve = (136f * resources.displayMetrics.density).roundToInt()
        val keyboardBlock = barH + cHeight + bPad + bottomInset
        val target = fullScreenHeight() - topReserve - keyboardBlock
        // 兜底：不小于原来的 55% 段高，也不吃掉整个屏幕
        return target.coerceIn((cHeight * 0.55f).roundToInt(), fullScreenHeight())
    }

    /** 当前输入框是否为密码框（onStartInput 时更新）：密码框禁用语音与粘贴横幅。 */
    private var passwordField = false

    fun onStartInput(info: EditorInfo, fieldChanged: Boolean = false) {
        // 换框时云端会话须停（I-M3）：restarting 型换框不经任何
        // FINISH 回调，服务侧只停了本地录音；云端会话若继续录，
        // ServiceTextSink 会凭“当前连接已不是捕获的连接”丢弃全部
        // 写入——整段白录。字段未变（同框重启）时会话属于本框，不断。
        // 停会话的条件不只依赖复位门（V-中1）：复位门是 LatinIME
        // 公式（WO32），restarting=true＋同 inputType 时为假；但
        // 四项身份确变的换框（如字段 id／包名变了）仍须停。本处另
        // 吃一路独立信号——onStartInput 锁存的四项身份变化（服务
        // 侧 FieldIdentityChangeLatch）：两路任一为真即停。复位
        // 本身仍只由 fieldChanged 驱动（下行 startInput），本信号
        // 不进复位逻辑。锁存与复位门同限：微信各会话四项全同的
        // restarting 型切换两路都判不变，仍停不到——那是四项口径
        // 本身的盲区（见 FieldIdentityChangeLatch），不是本处漏消费。
        val identityChanged =
            (context as? ImeInputMethodService)?.consumeFieldIdentityChangeForCloudVoice()
                ?: false
        if ((fieldChanged || identityChanged) && cloudVoiceSession != null) {
            stopCloudVoice(discard = true)
        }
        if (fieldChanged || identityChanged) {
            panel.cancelCommandRunForFieldChange()
            com.jobeen.hime.input.neural.NeuralRerankContext.clear()
            clearCandidateComposingState()
        }
        // 新输入会话：旧字段的内联胶囊过期，先清；待重放缓存同属旧会话，一并清；
        // 会话标志随即置真。
        hideInlineAutofill()
        pendingInlineAutofill = null
        inlineFieldActive = true
        passwordField = com.jobeen.hime.base.util.InputFieldPolicy.isPasswordField(info)
        panel.suppressCopyBanner = passwordField
        panel.view.setExpanded(false)
        // 隐藏工具栏开关重读点：从设置页回聊天时窗口已挂载、无颜色／
        // 通知变化，旧三个刷新点（挂载／颜色／通知）都不触发，唯有
        // onStartInput 必经；在此重读 hideToolbar，开关当次回聊天即生效。
        refreshToolbarHidden()
        applyFloatingMode()
        panel.onStartInputView()
        keyboardStateManager.startInput(info, fieldChanged)
    }

    private fun clearCandidateComposingState() {
        lastCandidateList = null
        lastCandidateFirst = null
        lastCandidateComment = null
        lastComposing = null
        runCatching { hideGlossaryStrip() }
        pushDynamicTexts()
    }

    /** 输入结束（服务 finishInputView 转发）。 */
    fun onFinishInputView() {
        // 输入视图结束即停云端录音并清候选/组字残留，不跨框保留。
        if (cloudVoiceActive) stopCloudVoice(discard = true)
        panel.cancelCommandRunForFieldChange()
        com.jobeen.hime.input.neural.NeuralRerankContext.clear()
        clearCandidateComposingState()
        inlineFieldActive = false
        pendingInlineAutofill = null
        hideInlineAutofill()
        // §3.1-12 多指 hold 追踪：输入结束即无手指按着；复位计数，
        // 兜底 ACTION_CANCEL 未走抬手回调造成的漏计数。
        KeyPressOrder.reset()
    }

    // 设置变化触发的配色刷新走防抖合并（清点 Q4 起两条通道并成一条带
    // force 标志的调度，语义两路不变）：主题类设置常成串变更（主题包
    // 一次写多项、跟随系统切换连带多 key），每次都全量重建键盘纯浪费；
    // 短窗口内只执行最后一次。高度类的即时 requestLayout 分流不在此列。
    // 普通路（force=false）到点后仍要过变化门控：防抖窗口（200ms）盖
    // 不住跨度更长的成串写入，且半径/间距类设置根本不改配色——解析
    // 结果与缓存一致时整轮跳过，不再无条件全量重建。
    // 显示开关（按键描边/展开边框/候选边框/序号/注释）不进配色解析，
    // 走普通路会被「解析结果与缓存一致」的门控整份挡下、改了永不生效
    // （K1 回归）；它们走 force 路直达 refreshColors()——其内的键盘
    // 重建与面板显示设置失效会让各视图重新读取这些开关。窗口内两路
    // 混合调度时 force 取或：任一路要求直达，本轮即直达。
    private var pendingRefreshForce = false

    private val pendingRefresh = Runnable {
        val force = pendingRefreshForce
        pendingRefreshForce = false
        if (force) refreshColors() else refreshColorsIfChanged()
    }

    private fun scheduleRefresh(force: Boolean) {
        pendingRefreshForce = pendingRefreshForce || force
        removeCallbacks(pendingRefresh)
        postDelayed(pendingRefresh, REFRESH_COLORS_DEBOUNCE_MS)
    }

    private fun scheduleRefreshColors() = scheduleRefresh(force = false)

    private fun scheduleRefreshDisplaySettings() = scheduleRefresh(force = true)

    /**
     * 上次全量刷新时记录的方向（2026-10-27 第一组旋转加固）：
     * 纯方向变化不改变配色解析结果，旧 refreshColorsIfChanged
     * 只比配色会把旋转漏掉——自创布局的横屏结构（横屏专属
     * 绑定 / 横屏权重变体）只在键盘重建时选取，旧键盘会一
     * 直沿用竖屏结构。本字段让方向变化本身成为重建触发条件。
     */
    private var lastOrientation: Int = resources.configuration.orientation

    /**
     * P-06：上次全量刷新时记录的字体缩放与密度。字体缩放改的是 sp 换算、
     * 密度改的是 dp 换算，配色不变——旧门控只比配色会把两者漏掉，键文字号
     * stale 直到下一次配色变化；两者变化本身成为重建触发条件。
     */
    private var lastFontScale: Float = resources.configuration.fontScale
    private var lastDensityDpi: Int = resources.configuration.densityDpi

    /**
     * P-03：全量刷新（门控命中／force 直达）。[resolved] 非空时复用门控已算出
     * 的配色，不再重调 `ensureLoaded()` + `resolve()`（单次主题变化只解析
     * 一次）；force 路（显示设置变更）无参调用，仍走全量加载 + 解析重建。
     */
    fun refreshColors(resolved: KeyboardColors.ColorScheme? = null) {
        // 全量刷新会重建键盘。全高缓存失效待重算；底部边距不失效
        // ——它由系统分发决定、不随主题变，清掉后自算值（非分发
        // 来源）会小一截且系统不会重新分发，底部条被压薄错位
        // （主题切换错位定案）。边距真变时监听自会回填；另索要
        // 一次重分发加固（对照来源仓 attach 索要口径）。
        cachedFullScreenHeight = -1
        ViewCompat.requestApplyInsets(this)
        lastOrientation = resources.configuration.orientation
        lastFontScale = resources.configuration.fontScale
        lastDensityDpi = resources.configuration.densityDpi
        panel.view.setExpanded(false)
        // 主题编辑器覆盖层：先保证当前主题快照已加载（有覆盖层
        // 且 stamp 变化时重建；无变化时只做一次文件 stat），再解
        // 配色——否则编辑器「应用」后本窗口仍用旧快照。P-03：门控
        // 已加载并解出配色时直接复用，不再重算。
        if (resolved == null) {
            runCatching {
                SkinSnapshotStore.ensureLoaded(
                    context, KeyboardColors.themeFor(context).id,
                )
            }
        }
        cachedColors = resolved ?: KeyboardColors.resolve(context)
        applyWindowBackground()
        applyWindowCorners()
        panel.refreshTheme(keyboardStateManager.currentKeyboardType)
        preeditPinner.panelType = keyboardStateManager.currentKeyboardType
        refreshToolbarHidden()
        addPhraseLayer.refreshTheme(cachedColors)
        imeToastView.refreshTheme(cachedColors)
        preeditPinner.refreshTheme(context)
        keyboardStateManager.rebuild()
        syncCskinHosts()
        if (!skinShowsComposition()) preeditPinner.hide(wm)
        voiceOverlay.applyColors(
            cachedColors.background,
            cachedColors.specialKeyBackground,
            cachedColors.specialKeyPressed,
            cachedColors.specialKeyText,
            cachedColors.accentKeyBackground,
            cachedColors.accentKeyText
        )
    }

    /**
     * 窗口背景（皮肤 v3 详设 §2.7；背景绘制点即本类，无独立背景层）：
     * 有已解码的预处理背景位图时以位图为窗口背景（位图内已含
     * 模糊与色罩合成），否则回退快照/主题的纯色背景（八.3 不空白）。
     */
    private fun applyWindowBackground() {
        // GIF 背景动图层见 refreshAnimatedBackground。
        // 原生皮肤：玻璃（半透明底 + 背景层模糊）与背景图（异步解码、
        // 失败/无图回落纯色底）。背景位图只在主题刷新时请求，不进按键热路径。
        // 背景工作室：视频背景优先（来源互斥）；图片路含摆放/动态
        // 轮播/镜像，渲染层 BackgroundRenderView 一层画完。
        val scheme = cachedColors
        val glass = scheme.glassEnabled
        val baseColor = studioBaseColor()
        val settings = BackgroundStudioStore.read(context)
        studioSettings = settings
        // C3：用户自选背景优先于主题自带图（同一解码／挂载路径）。
        val userOverride = UserBackgroundStore.getOverrideAssetId(context)
        studioUserOverride = userOverride
        if (settings.videoAsset != lastVideoAsset) {
            lastVideoAsset = settings.videoAsset
            videoErrorFallback = false
        }
        val videoAsset = settings.videoAsset
        if (videoAsset != null && !videoErrorFallback) {
            val videoFile = BackgroundStudioStore.videoFile(context, videoAsset)
            if (videoFile != null) {
                hideGlassLayer()
                kbHost.background = null
                kbHost.setBackgroundColor(baseColor)
                if (!floatingOn) setBackgroundColor(baseColor)
                refreshAnimatedBackground(null)
                videoBackgroundView.videoPath = videoFile.absolutePath
                videoBackgroundView.visibility = View.VISIBLE
                videoBackgroundView.refreshGate()
                startMotionClock()
                return
            }
        }
        // 图片路：关视频层释放解码器（内存上限，互斥来源）。
        if (videoBackgroundView.visibility != View.GONE) {
            videoBackgroundView.visibility = View.GONE
            videoBackgroundView.setActive(false)
            videoBackgroundView.videoPath = null
        }
        val assets = carouselAssets(settings)
        val assetId = if (assets.isNotEmpty()) {
            val index = if (settings.motionEnabled && assets.size >= 2) {
                BackgroundStudioLogic.slideIndex(
                    settings.effect, motionElapsedMs,
                    settings.speed.shotMs, assets.size,
                )
            } else {
                0
            }
            motionSlideIndex = index
            assets[index]
        } else {
            KeyboardColors.effectiveWindowBackgroundAsset(
                userOverride, scheme.backgroundImageAsset,
            )
        }
        if (assetId == null) {
            refreshAnimatedBackground(null)
            windowBackgroundAsset = null
            windowBackgroundIsUserOverride = false
            windowBackgroundBitmap = null
            clearTransformedBackground()
            hideGlassLayer()
            kbHost.background = null
            kbHost.setBackgroundColor(baseColor)
            if (!floatingOn) setBackgroundColor(baseColor)
            scheme.backgroundGradient?.let { gradient ->
                backgroundRenderView.baseColor = baseColor
                backgroundRenderView.gradient = gradient
                backgroundRenderView.visibility = View.VISIBLE
            }
            return
        }
        val cachedBitmap = windowBackgroundBitmap
        if (assetId == windowBackgroundAsset && cachedBitmap != null) {
            refreshAnimatedBackground(assetId)
            applyBackgroundBitmap(
                cachedBitmap,
                glass,
                scheme.backgroundImageMode,
                baseColor,
                scheme.backgroundBlurRadiusDp,
                scheme.backgroundBrightness,
            )
            startMotionClock()
            return
        }
        windowBackgroundAsset = assetId
        windowBackgroundIsUserOverride = userOverride != null
        windowBackgroundBitmap = null
        clearTransformedBackground()
        hideGlassLayer()
        // 先铺底色，避免异步解码期间空白（背景归键盘卡，悬浮根保持透明）
        kbHost.background = null
        kbHost.setBackgroundColor(baseColor)
        if (!floatingOn) setBackgroundColor(baseColor)
        val reqW = width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels.takeIf { it > 0 } ?: 1080
        val reqH = height.takeIf { it > 0 } ?: 480
        SkinImageStore.request(context, assetId, reqW, reqH) { bitmap ->
            // 回调恒主线程；资产已变化（主题切换／用户改图／轮播换图）时丢弃。
            // 去留由纯函数 decideWindowBackgroundApply 判定并记 DiagLog。
            when (
                decideWindowBackgroundApply(
                    bitmapNull = bitmap == null,
                    requestedAsset = assetId,
                    currentAsset = windowBackgroundAsset,
                    effectiveAsset = effectiveBackgroundAssetId(cachedColors.backgroundImageAsset),
                )
            ) {
                WindowBackgroundDecision.APPLY -> {
                    refreshAnimatedBackground(assetId)
                    windowBackgroundBitmap = bitmap!!
                    applyBackgroundBitmap(
                        bitmap,
                        cachedColors.glassEnabled,
                        cachedColors.backgroundImageMode,
                        baseColor,
                        cachedColors.backgroundBlurRadiusDp,
                        cachedColors.backgroundBrightness,
                    )
                    startMotionClock()
                }
                WindowBackgroundDecision.DECODE_FAILED -> DiagLog.d(
                    "skin-image", "window_background_decode_failed",
                    mapOf("assetId" to assetId),
                )
                WindowBackgroundDecision.STALE -> DiagLog.d(
                    "skin-image", "window_background_stale",
                    mapOf("assetId" to assetId),
                )
            }
        }
    }

    /**
     * GIF 动图层刷新：资产是 .gif 时异步解动图挂卡内渲染层；
     * 非 GIF/无图/视频时清掉并停播。迟到结果按资产 id 丢弃。
     */
    private fun refreshAnimatedBackground(assetId: String?) {
        if (assetId == animatedBackgroundAsset) return
        animatedBackgroundAsset = assetId
        backgroundRenderView.animatedDrawable = null
        if (assetId == null ||
            !com.jobeen.hime.skin.image.SkinImageStoreLogic.isGifAsset(assetId)
        ) {
            return
        }
        com.jobeen.hime.skin.image.SkinImageStore.requestAnimated(
            context, assetId,
        ) { drawable ->
            if (animatedBackgroundAsset == assetId) {
                backgroundRenderView.animatedDrawable = drawable
            }
        }
    }

    /** 当前资产的摆放：用户图（主图/轮播）默认铺满，主题图走旧 mode。 */
    private fun currentPlacement(): BackgroundStudioLogic.Placement? {
        val asset = windowBackgroundAsset ?: return null
        studioSettings.placements[asset]?.let { return it }
        val isUserAsset = asset == studioUserOverride ||
            asset in studioSettings.slides
        return if (isUserAsset) BackgroundStudioLogic.Placement.DEFAULT else null
    }

    /** 把位图与摆放/镜像/底色喂给卡内渲染层与卡外镜像层。 */
    private fun configureRenderViews(
        bitmap: android.graphics.Bitmap,
        mode: String,
        baseColor: Int,
        glassCrop: Boolean,
    ) {
        val placement = currentPlacement()
        for (layer in listOf(backgroundRenderView, backgroundMirrorView)) {
            layer.gradient = null
            layer.bitmap = bitmap
            layer.placement = placement
            layer.legacyMode = mode
            layer.legacyGlassCrop = glassCrop
            layer.imageVerticalAlignment = cachedColors.backgroundImageAlign.takeUnless {
                windowBackgroundIsUserOverride || windowBackgroundAsset in studioSettings.slides
            }
            layer.baseColor = baseColor
            layer.mirrorEnabled = studioSettings.mirrorEnabled
        }
        backgroundRenderView.visibility = View.VISIBLE
        // 悬浮态卡外透出宿主应用，不镜像；普通态窄卡才有卡外区域。
        backgroundMirrorView.visibility =
            if (studioSettings.mirrorEnabled && !floatingOn) {
                View.VISIBLE
            } else {
                View.GONE
            }
        backgroundRenderView.invalidate()
        backgroundMirrorView.invalidate()
    }

    /**
     * 背景位图挂载（C1+C2）：玻璃开启且 Android 12+ 时，图片只上独立背景层并
     * 挂 RenderEffect 模糊（只作用背景层，不进按键热路径）；其余直接
     * 设视图背景。低版本玻璃请调用方传 glass=false 走半透明回落。
     * 背景图效果：主题模糊半径 > 0 时玻璃层用主题半径（= 0 时保留原有
     * 写死 18px 玻璃半径）；亮度走色滤镜；非玻璃路在主题刷新时一次
     * 生成变换位图（缓存见 windowBackgroundTransformedBitmap），
     * 无效果时直接挂原图（旧行为逐字节一致）。
     */
    private fun applyBackgroundBitmap(
        bitmap: android.graphics.Bitmap,
        glass: Boolean,
        mode: String,
        baseColor: Int,
        blurRadiusDp: Float,
        brightness: Float,
    ) {
        val blurRadiusPx = BackgroundImageEffect.blurRadiusPx(
            blurRadiusDp, resources.displayMetrics.density,
        )
        val normalizedBrightness = BackgroundImageEffect.normalizeBrightness(brightness)
        if (glass && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // 玻璃层自带 RenderEffect 模糊，不用变换位图；旧变换结果
            // 不再展示即回收，不空占一份背景图内存。
            clearTransformedBackground()
            kbHost.background = null
            kbHost.setBackgroundColor(baseColor)
            if (!floatingOn) setBackgroundColor(baseColor)
            showGlassLayer(bitmap, mode, blurRadiusPx, normalizedBrightness)
        } else {
            val display = if (BackgroundImageEffect.needsTransform(blurRadiusDp, normalizedBrightness)) {
                transformedBackgroundBitmap(bitmap, blurRadiusPx, normalizedBrightness)
            } else {
                clearTransformedBackground()
                bitmap
            }
            kbHost.background = null
            kbHost.setBackgroundColor(baseColor)
            if (!floatingOn) setBackgroundColor(baseColor)
            configureRenderViews(display, mode, baseColor, glassCrop = false)
            clearGlassEffect()
        }
    }

    /**
     * 背景位图效果变换（M-R7，与主路 [applyBackgroundBitmap] 共用同一
     * [BackgroundImageEffect]）：无缓存版——供自创布局背景（字节无稳定
     * 资产 id，不进变换缓存；键盘重建时随解码重算一次，低频）。
     * 无效果时返回原图（旧行为逐字节一致）。
     */
    private fun effectedBackgroundBitmap(
        bitmap: android.graphics.Bitmap,
        blurRadiusDp: Float,
        brightness: Float,
    ): android.graphics.Bitmap {
        val blurRadiusPx = BackgroundImageEffect.blurRadiusPx(
            blurRadiusDp, resources.displayMetrics.density,
        )
        val normalizedBrightness = BackgroundImageEffect.normalizeBrightness(brightness)
        return if (BackgroundImageEffect.needsTransform(blurRadiusDp, normalizedBrightness)) {
            BackgroundImageEffect.transformBitmap(bitmap, blurRadiusPx, normalizedBrightness)
        } else {
            bitmap
        }
    }

    /**
     * 背景图效果变换位图（C1+C2）：键命中即复用原变换结果，键变化
     * 时旧图回收后重算；只在主题刷新调用的 applyBackgroundBitmap
     * 内触发，不进按键热路径。
     */
    private fun transformedBackgroundBitmap(
        bitmap: android.graphics.Bitmap,
        blurRadiusPx: Float,
        brightness: Float,
    ): android.graphics.Bitmap {
        val key = BackgroundImageEffect.effectCacheKey(windowBackgroundAsset, blurRadiusPx, brightness)
        val cached = windowBackgroundTransformedBitmap
        if (cached != null && !cached.isRecycled && windowBackgroundEffectKey == key) return cached
        clearTransformedBackground()
        val transformed = BackgroundImageEffect.transformBitmap(bitmap, blurRadiusPx, brightness)
        windowBackgroundEffectKey = key
        windowBackgroundTransformedBitmap = transformed
        return transformed
    }

    /** 回收效果变换位图（C1+C2）：回收前查 isRecycled；无效果时字段恒 null。 */
    private fun clearTransformedBackground() {
        val transformed = windowBackgroundTransformedBitmap
        if (transformed != null && !transformed.isRecycled && transformed !== windowBackgroundBitmap) {
            transformed.recycle()
        }
        windowBackgroundTransformedBitmap = null
        windowBackgroundEffectKey = null
    }

    /** 玻璃模糊背景层：渲染层挂 RenderEffect 模糊，只作用背景层。 */
    private fun showGlassLayer(
        bitmap: android.graphics.Bitmap,
        mode: String,
        blurRadiusPx: Float,
        brightness: Float,
    ) {
        configureRenderViews(
            bitmap, mode, studioBaseColor(), glassCrop = true,
        )
        // C1+C2 亮度：色滤镜只作用背景层（按键层不受影响）；
        // 亮度 = 1 时清除滤镜（旧行为一致）。
        for (layer in listOf(backgroundRenderView, backgroundMirrorView)) {
            if (brightness != 1f) {
                layer.colorFilter = android.graphics.ColorMatrixColorFilter(
                    android.graphics.ColorMatrix(
                        BackgroundImageEffect.brightnessColorMatrix(brightness),
                    ),
                )
            } else {
                layer.clearColorFilter()
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // F09 玻璃材质策略：模糊后端由 GlassMaterialPolicy 决策，
            // 半径经 effectiveBlurRadius 计算（拖动降半）。拖动态钩子
            // 未接窗口拖动层，isDragging 恒 false，半径恒全值。
            // C1+C2：主题模糊半径 > 0 时用主题半径（dp 已转 px），
            // = 0 时保留原有写死 18px 玻璃半径（玻璃路径语义不变）。
            val backend = GlassMaterialPolicy.blurBackend(
                Build.VERSION.SDK_INT,
                hasSystemBlur = true,
            )
            if (backend != GlassMaterialPolicy.BlurBackend.NONE) {
                val radiusPx = if (blurRadiusPx > 0f) {
                    blurRadiusPx
                } else {
                    GlassMaterialPolicy.effectiveBlurRadius(
                        isDragging = false,
                        fullRadiusPx = 18,
                    ).toFloat()
                }
                for (layer in listOf(backgroundRenderView, backgroundMirrorView)) {
                    layer.setRenderEffect(
                        android.graphics.RenderEffect.createBlurEffect(
                            radiusPx,
                            radiusPx,
                            android.graphics.Shader.TileMode.CLAMP,
                        ),
                    )
                }
            }
        }
        backgroundRenderView.visibility = View.VISIBLE
    }

    /** 清玻璃模糊与亮度滤镜（非玻璃路挂载前）。 */
    private fun clearGlassEffect() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            backgroundRenderView.setRenderEffect(null)
            backgroundMirrorView.setRenderEffect(null)
        }
        backgroundRenderView.clearColorFilter()
        backgroundMirrorView.clearColorFilter()
    }

    private fun hideGlassLayer() {
        clearGlassEffect()
        backgroundRenderView.visibility = View.GONE
        backgroundMirrorView.visibility = View.GONE
        backgroundRenderView.bitmap = null
        backgroundMirrorView.bitmap = null
        backgroundRenderView.gradient = null
        backgroundMirrorView.gradient = null
        backgroundRenderView.previousBitmap = null
        backgroundMirrorView.previousBitmap = null
    }

    /** 底部安全间距生效值：皮肤 presence 指定时取皮肤值，否则全局偏好（定稿四.3）。 */
    private fun skinOuterInsets() = com.jobeen.hime.input.panel.panelSkinSnapshot(
        context, keyboardStateManager.currentKeyboardType,
    )?.style?.externalPanel?.outerInsets

    private fun effectiveBottomInsetDp(): Int {
        return skinOuterInsets()?.bottom?.toInt()
            ?: KeyboardManager.Keyboard.Padding.getBottomDp(context)
    }

    /**
     * 容器内边距生效值（S5）：皮肤 presence 指定时取皮肤值，
     * 否则左右沿用全局水平边距、顶部为 0（无皮肤值时布局与旧版一致）。
     */
    private fun effectiveTopInsetDp(): Int {
        return skinOuterInsets()?.top?.toInt() ?: 0
    }

    private fun effectiveLeftInsetDp(): Int {
        return skinOuterInsets()?.left?.toInt()
            ?: KeyboardManager.Keyboard.Padding.getHorizontalDp(context)
    }

    private fun effectiveRightInsetDp(): Int {
        return skinOuterInsets()?.right?.toInt()
            ?: KeyboardManager.Keyboard.Padding.getHorizontalDp(context)
    }

    /** Measurement and layout share the bounded imported strip height; ordinary Hime stays 48dp. */
    private fun panelBarHeightPx(density: Float): Int {
        // CSKIN 挂载时条高恒 48dp，不吃皮肤声明条高。
        if (cskinHosts.isMounted) return CskinHostRouting.panelBarHeightPx(density)
        val external = com.jobeen.hime.input.panel.panelSkinSnapshot(
            context, keyboardStateManager.currentKeyboardType,
        )?.style?.externalPanel
        return (com.jobeen.hime.skin.model.ExternalCandidateGeometry.barHeightDp(
            external, PANEL_HEIGHT_DP.toFloat(),
        ) * density).roundToInt()
    }

    private fun skinShowsComposition(): Boolean =
        com.jobeen.hime.input.panel.panelSkinSnapshot(context, keyboardStateManager.currentKeyboardType)
            ?.style?.externalPanel?.compositionVisible != false


    // 仅当解析出的配色与当前缓存不一致时才全量刷新（主题/跟随系统深浅变化等场景）。
    // 2026-10-27 第一组旋转加固：方向变化同样触发全量刷新——
    // 配色相等不代表布局相等：自创布局横屏结构、键盘高度百分比
    // （竖/横屏分别取）都随方向变，只比配色会漏重建。P-06：字体缩放／
    // 密度变化同样触发全量刷新（键文字号随 sp／dp 换算变，只比配色会漏重建）。
    // 服务侧 onConfigurationChanged 与本视图 onConfigurationChanged
    // 可能各调一次：首调在 refreshColors() 内更新 lastOrientation，
    // 次调方向已一致、配色已一致，自然 no-op，不重复重建。
    fun refreshColorsIfChanged() {
        // 同 refreshColors：先加载覆盖层快照，否则比较用的仍是旧
        // 配色、应用后的变化会被误判为“无变化”而跳过刷新。
        runCatching {
            SkinSnapshotStore.ensureLoaded(
                context, KeyboardColors.themeFor(context).id,
            )
        }
        val resolved = KeyboardColors.resolve(context)
        val orientationChanged = resources.configuration.orientation != lastOrientation
        // P-06：字体缩放／密度变化本身触发重建（配色不变也会重建取新字号）。
        val fontScaleChanged = resources.configuration.fontScale != lastFontScale
        val densityChanged = resources.configuration.densityDpi != lastDensityDpi
        val userOverride = UserBackgroundStore.getOverrideAssetId(context)
        if (decideRefreshColors(
                resolved, cachedColors, orientationChanged, userOverride,
                windowBackgroundAsset, windowBackgroundIsUserOverride,
            ) || fontScaleChanged || densityChanged
        ) {
            // 几何缓存的失效在 refreshColors() 内统一做，这里只管门控。
            // P-03：把门控已算出的 resolved 传进全量刷新，不再重算。
            refreshColors(resolved)
        }
    }

    /**
     * C3 用户自选背景的有效资产 id：用户图优先于主题自带图，走同一条
     * 解码／挂载路径（C1+C2 的模糊／亮度也对其生效）；未设置回落主题图。
     */
    private fun effectiveBackgroundAssetId(schemeAsset: String?): String? {
        // 轮播中当前张即有效资产（解码回调过期判定用）；其余同旧口径。
        val assets = carouselAssets(studioSettings)
        if (assets.isNotEmpty()) {
            return assets[motionSlideIndex.coerceIn(0, assets.size - 1)]
        }
        return KeyboardColors.effectiveWindowBackgroundAsset(
            UserBackgroundStore.getOverrideAssetId(context), schemeAsset,
        )
    }

    fun refreshLayout() = requestLayout()

    /**
     * D7：当前键盘只读派生值——唯一事实源是 KeyboardStateManager
     * （全部切换入口汇入 switchToResolvedWithType 这一条漏斗）；
     * 本窗口不再另存一份可写副本，杜绝多份状态漂移。回调时刻
     * （onShow/onKeyboardChanged）管理器名已先置位，派生值即本次
     * 键盘；收起后管理器名已清，派生值即 null。
     */
    private val currentKeyboard: IKeyboard?
        get() = keyboardStateManager.currentKeyboard?.let { keyboardStateManager.get(it) }

    /** G1 动态文字运行时跟随：最新候选首项与组字串（无值 = null，刷新时回落静态文本）。 */
    private var lastCandidateFirst: String? = null
    private var lastComposing: String? = null

    /** 首候选注释（重点候选 8-8；空注释不推送，键回落静态文本）。 */
    private var lastCandidateComment: String? = null

    /**
     * 选项标签供给钩子（重点候选 8-8）：调用方按当前方案 switches
     * ＋引擎选项值算出（OptionLabelResolver），键为动态键全名
     * （如 `optionLabel$ascii_mode`）；未设置时选项标签键回落
     * 静态 label。本窗口不直接读引擎（避免同步阻塞与异步竞态）。
     */
    var optionLabelValues: Map<String, String> = emptyMap()

    /**
     * 接线轮 R1/R2/R3：通知与条件运行态喂给（去重标记——同值
     * 重复事件不重复喂入；预编辑文本只作变化比较，绝不记日志）。
     */
    private var lastFedSchemaId: String? = null
    private var lastFedReturnKeyType: String? = null
    private var lastFedPreedit: String? = null
    private var lastKnownOptionValues: Map<String, Boolean> = emptyMap()
    private var optionRefreshSeq = 0
    private var lastFaceConditionSignature: String? = null


    /** 接线轮 R1：方案／回车类型变化时喂给通知状态（变化才喂）。 */
    private fun feedSchemeAndReturnKeyEvents() {
        val schema = keyboardStateManager.getCurrentSchema()
        val schemaId = schema?.id
        if (schemaId != lastFedSchemaId) {
            lastFedSchemaId = schemaId
            refreshOptionStateAsync()
        }
        val returnType = keyboardStateManager.currentReturnKeyType()
        if (returnType != lastFedReturnKeyType) {
            lastFedReturnKeyType = returnType
        }
        refreshSkinFaceConditionsIfChanged()
    }

    /** Rebuild once when a source skin's visual face selector changes. */
    fun onReturnKeyTypeChanged(returnKeyType: String) {
        lastFedReturnKeyType = returnKeyType
        // 回车文案随编辑框动作刷新 CSKIN 宿主（发送/换行/搜索/完成）。
        if (cskinHosts.isMounted) cskinHosts.updateState(cskinState())
        refreshSkinFaceConditionsIfChanged(returnKeyType)
    }

    private fun refreshSkinFaceConditionsIfChanged(returnKeyType: String = keyboardStateManager.currentReturnKeyType()) {
        val optionNames = com.jobeen.hime.skin.runtime.KeyboardSkinRuntime.conditionOptionNames(context)
        val usesReturnKeyType = com.jobeen.hime.skin.runtime.KeyboardSkinRuntime.hasReturnKeyFaceConditions(context)
        if (optionNames.isEmpty() && !usesReturnKeyType) {
            lastFaceConditionSignature = null
            return
        }
        val signature = buildString {
            append(SkinLibraryPrefs.getActivePackFamily(context)).append('|')
            optionNames.sorted().forEach { name -> append(name).append('=').append(lastKnownOptionValues[name] == true).append(';') }
            if (usesReturnKeyType) append("return=").append(returnKeyType.uppercase())
        }
        val previous = lastFaceConditionSignature
        lastFaceConditionSignature = signature
        if (previous != null && previous != signature) keyboardStateManager.rebuild()
    }

    /**
     * 接线轮 R2/R3：异步刷新选项态（方案变化／偏好开关／部署
     * 后调用）。经引擎作业队列一次读齐当前方案开关表与条件
     * 选项值；过期结果（中途又切方案）直接丢弃。
     *
     * - 选项值差分喂给 rime_option 通知（值取 "true"/"false"）；
     * - 条件现值写入运行态（rime$* 布尔＋符号锁定态：符号
     *   键盘为活动键盘时为真）；
     * - 选项标签经 OptionLabelResolver 算出填入 optionLabelValues
     *   并原地推送（无值／多选项开关／态标签不足回落静态 label）。
     * 读值失败（引擎未就绪等）静默跳过，不崩不记值。
     */
    fun refreshOptionStateAsync() {
        val seq = ++optionRefreshSeq
        val schemaId = keyboardStateManager.getCurrentSchema()?.id ?: return
        val conditionOptionNames = com.jobeen.hime.skin.runtime.KeyboardSkinRuntime.conditionOptionNames(context)
        appScope.launch {
            val engine = EngineFactory.current() as? IRimeJob ?: return@launch
            // 切方案竞态自愈（动态值刷新口径）：引擎切方案走 actions
            // 通道、本刷新读方案走 jobs 通道，两条串行通道之间无
            // 先后保证——首读可能读到旧方案（或会话未就绪读到
            // null）。旧口径此时静默丢弃，且 feed 的 schemaId 已
            // 推进（下次同方案附着不再触发），选项标签就此滞留旧值
            // 直到下次切方案/部署。改有界重试：方案不一致或读空时
            // 最多重读 3 次（间隔 200ms，成功路径零延迟）；期间有
            // 更新的刷新启动（seq 变化）即中止，不与新刷新打架；
            // 3 次仍不一致则放弃（与旧口径同效，等待下次触发）。
            var rimeSchema = engine.awaitJob<RimeSchema?>(null) { currentSchema() }
            var attempts = 0
            while ((rimeSchema == null || rimeSchema.schemaId != schemaId) &&
                seq == optionRefreshSeq && attempts < OPTION_REFRESH_RETRIES
            ) {
                delay(OPTION_REFRESH_RETRY_DELAY_MS)
                if (seq != optionRefreshSeq) return@launch
                rimeSchema = engine.awaitJob<RimeSchema?>(null) { currentSchema() }
                attempts++
            }
            val currentRimeSchema = rimeSchema
            if (currentRimeSchema == null || currentRimeSchema.schemaId != schemaId) return@launch
            val switches = currentRimeSchema.switches.map { sw ->
                OptionLabelResolver.Switch(sw.name, sw.options, sw.states)
            }
            val wanted = (switches.flatMap { it.optionNames } + conditionOptionNames).toSet()
            val values = if (wanted.isEmpty()) {
                emptyMap()
            } else {
                engine.awaitJob(emptyMap<String, Boolean>()) {
                    wanted.associateWith { getRuntimeOption(it) }
                }
            }
            if (seq != optionRefreshSeq) return@launch
            lastKnownOptionValues = values
            refreshSkinFaceConditionsIfChanged()
            // 接线轮 R3：选项标签经纯映射填入钩子并原地推送
            // （无值项缺席，键回落静态 label）。
            optionLabelValues = OptionStateMapper.mapOptionLabels(switches, values)
            pushDynamicTexts()
        }
    }

    /** 把最新动态值推给当前键盘原地刷新（无动态键时调用无影响）。 */
    private fun pushDynamicTexts() {
        val values = buildMap<String, String> {
            lastCandidateFirst?.let { put(DynamicTextSource.CANDIDATE_FIRST.jsonName, it) }
            lastComposing?.let { put(DynamicTextSource.COMPOSING.jsonName, it) }
            keyboardStateManager.getCurrentSchema()?.let { scheme ->
                put(
                    DynamicTextSource.SCHEME_NAME.jsonName,
                    scheme.name.takeIf { it.isNotBlank() } ?: scheme.id,
                )
            }
            put(
                DynamicTextSource.RETURN_KEY_TYPE.jsonName,
                keyboardStateManager.currentReturnKeyType(),
            )
            lastCandidateComment?.let { put(DynamicTextSource.CANDIDATE_COMMENT.jsonName, it) }
            optionLabelValues.forEach { (key, value) -> put(key, value) }
        }
        currentKeyboard?.updateDynamicTexts(values)
    }

    // 上一帧候选（内容拷贝）与 hasMore：无变化帧丢弃的比对基线。
    // score 不参与比对（见 candidatesContentEqual）；组字刷新走独立
    // DynamicPreedit 路径，丢弃候选帧不影响组字显示。
    private var lastCandidateList: List<EngineMessage.Candidate>? = null
    private var lastCandidateHasMore: Boolean = false
    private var lastCandidateHighlightedIndex: Int = 0
    private var lastCandidatePageNo: Int = 0
    private var lastCandidateIsLastPage: Boolean = false

    // 已应用的首屏候选帧代次门（自研模型）：窗口生命周期内 requestId
    // 单调递增；引擎重建后从头计，凭 epoch 检测放行新代次首帧
    // （.2 案），见 CandidateFrameGate。
    private val candidateFrameGate = CandidateFrameGate()

    fun setCandidates(
        list: List<EngineMessage.Candidate>,
        hasMore: Boolean = false,
        revision: Long = 0L,
        highlightedIndex: Int = 0,
        pageNo: Int = 0,
        isLastPage: Boolean = false,
        pagingMode: com.jobeen.hime.engine.CandidatePagingMode =
            com.jobeen.hime.engine.CandidatePagingMode.SWIPE,
    ) {
        // 代次门先行：未版本化恒放行；同代次重投凭帧指纹放行／丢弃；
        // 新引擎 epoch 首帧（revision 小于已应用）放行并复位基线。
        // 版本号通过后再比内容（P2）：内容等价帧同样丢弃。
        if (!candidateFrameGate.shouldApply(revision, pageNo, isLastPage, hasMore, list)) {
            return
        }
        // 无变化帧丢弃：同一候选表重复分发时跳过面板重绘（末尾无条件
        // invalidate）、动态文本推送与行内联想刷新——每键都有的开销。
        // 组字气泡的显隐由 DynamicPreedit 路径负责，本处不另补 show。
        // B-P-1/P-2：页号与末页也是帧身份的一部分——同内容不同页
        // （翻页后候选表相同）必须放行，否则页切换整帧被丢弃。
        val last = lastCandidateList
        if (last != null && hasMore == lastCandidateHasMore &&
            highlightedIndex == lastCandidateHighlightedIndex &&
            pageNo == lastCandidatePageNo &&
            isLastPage == lastCandidateIsLastPage &&
            candidatesContentEqual(last, list)
        ) {
            return
        }
        lastCandidateList = list.toList()
        lastCandidateHasMore = hasMore
        lastCandidateHighlightedIndex = highlightedIndex
        lastCandidatePageNo = pageNo
        lastCandidateIsLastPage = isLastPage
        // 细化探针（2026-12-09）：面板刷新起点；丢弃帧不记（门后才计时）。
        val panelStart = com.jobeen.hime.skin.perf.PerfMonitor.stageStart()
        // 候选恢复 v1.1.20 行为（a408a4d1，tag v1.1.20）：候选恒走
        // 内嵌栏。63a081cd（WO52 1.4）把内嵌开时的候选改道浮动窗并
        // 清空内嵌栏，但浮动窗自引入起就没正常显示过候选（.2 网格
        // 代次门、.3 网格 GONE、.4 位置落到键盘下方），三轮补丁未
        // 根治——改道撤销，候选回内嵌栏；浮动窗本体已随 WO52 1.4
        // 代码整体删除，不再保留。
        val embedded = CandidateManager.isInlineInputModeEnabled(context)
        panel.setCandidates(list, hasMore, highlightedIndex, pageNo, isLastPage, pagingMode)
        cskinHosts.setCandidates(list.map { it.text })
        cskinHosts.updateState(
            cskinState(preediting = lastComposing != null || list.isNotEmpty()),
        )
        // 细化探针（2026-12-09，Hime 适配）：对照实现的注记点在 preedit
        // pinner 分支之后；Hime 此处无该分支，阶段即 panel.setCandidates
        // 同步调用本身，紧随其后记。
        com.jobeen.hime.skin.perf.PerfMonitor.noteStage(
            com.jobeen.hime.skin.perf.PerfMonitor.Event.CANDIDATE_PANEL, panelStart,
        )
        // E04：候选帧到达即刷新学习条（门控关／无候选／无释义行时隐藏）。
        updateGlossaryStrip(list, highlightedIndex)
        lastCandidateFirst = list.firstOrNull()?.text
        lastCandidateComment = list.firstOrNull()?.comment?.takeIf { it.isNotEmpty() }
        pushDynamicTexts()
        // 内嵌输入模式：组字串已直送输入框，悬浮药丸（含行内联想幽灵文本）不显示。
        // （关中药丸半途切开时，候选到达先于下一次组字更新，此门把旧药丸挡下。）
        if (!embedded && skinShowsComposition()) {
            // 行内联想：首选到后刷新气泡幽灵文本；气泡正显示时重测宽重显
            refreshInlineSuggestion()
            if (preeditPinner.view.preeditItems.isNotEmpty()) {
                val hPad = dpToPx(KeyboardManager.Keyboard.Padding.getHorizontalDp(context))
                preeditPinner.show(context, wm, panel.view, hPad)
            }
        }
    }

    /**
     * E04 外语学习条更新（候选帧到达时）：门控关／无候选／无释义行时隐藏；
     * 否则按高亮窗口算条目并显示。词库未就绪时触发一次后台预加载，
     * 本次帧无条目（下一次候选帧到达时自然出现）。
     * 内容不变时不重建、不重排；任何异常都不许影响候选栏。
     */
    private fun updateGlossaryStrip(
        list: List<EngineMessage.Candidate>,
        highlightedIndex: Int,
    ) {
        try {
            if (!MergeFeatureGate.isEnabled(MergeFeatureGate.Feature.LANGUAGE_LEARNING)) {
                hideGlossaryStrip()
                return
            }
            if (list.isEmpty()) {
                hideGlossaryStrip()
                return
            }
            if (!GlossaryStore.ready()) {
                GlossaryStore.preloadAsync(context)
                hideGlossaryStrip()
                return
            }
            val hitsOnly = runCatching { LanguageLearningPrefs.isHitsOnly(context) }.getOrDefault(true)
            val entries = LanguageLearning.entries(
                list.map { it.text },
                highlightedIndex,
                hitsOnly,
            ) { GlossaryStore.lookupIfReady(it) }
            val signature = entries.joinToString("|") { "${it.word}=${it.definition}" }
            if (signature == lastGlossarySignature) return
            lastGlossarySignature = signature
            if (entries.isEmpty()) {
                hideGlossaryStrip()
                return
            }
            glossaryStripView.setEntries(entries)
            requestLayout()
        } catch (_: Exception) {
            runCatching { hideGlossaryStrip() }
        }
    }

    private fun hideGlossaryStrip() {
        if (!glossaryStripView.isGone) {
            glossaryStripView.clear()
            requestLayout()
        }
        lastGlossarySignature = null
    }

    /**
     * 追加页（I-S2）：版本号与首屏同源（引擎侧 revision 取批次号＝
     * 首屏 requestId），只合入与已应用首屏同一批次的页；迟到旧页
     * （新组字首屏已应用、版本号对不上）与无首屏可合的页一律丢弃。
     * 未版本化（revision 0，合成帧）恒放行——与首屏 revision 0
     * 口径一致。
     */
    fun appendCandidates(list: List<EngineMessage.Candidate>, total: Int, revision: Long = 0L) {
        if (!shouldApplyCandidateAppend(revision, candidateFrameGate.lastAppliedRevision)) return
        panel.appendCandidates(list, total)
    }

    fun onPossibleCandidatePinYin(pinyins: List<CandidatePinYin>) {
        panel.onPossibleCandidatePinYin(pinyins)
        (currentKeyboard as? ISidePanelKeyboard)?.onPossibleCandidatePinYin(pinyins)
    }


    /** 行内联想（2026-10-29 批量第 5 项）：开关开且组字非空时，
     *  首选候选（与组字拼接文本不同时才显示，避免重复显示同一文本）
     *  以淡色缀在组字气泡后；仅预览，不改输入、不改上屏。开关即时读偏好，
     *  设置页切换后下一次候选/组字更新即生效，无需重建键盘。 */
    private fun refreshInlineSuggestion() {
        val items = preeditPinner.view.preeditItems
        val ghost = if (CandidateManager.isInlineSuggestionEnabled(context) && items.isNotEmpty()) {
            val joined = items.joinToString("") { it.text }
            lastCandidateFirst?.takeIf { it.isNotEmpty() && it != joined }
        } else {
            null
        }
        preeditPinner.setInlineSuggestion(ghost)
    }

    fun updateDynamicPreedit(items: List<EngineMessage.DynamicPreedit.DynamicPreeditItem>) {
        // 藏 span 复位：任何一次组字呈现刷新都重建编辑器侧组字
        // 状态（内嵌分支重发 setComposingText，药丸分支重显药丸），
        // 藏态至此失效——不清会让下一次组字中下滑跳过藏步直走
        // 账本；重发本身不依赖文本是否变化，故无条件复位。
        TypedUndoLedger.clearComposingSpanHidden()
        // 用户开始组字：内联胶囊隐藏，恢复正常候选；组字中到达的新建议
        // 暂存待重放缓存（R-2），不依赖服务重发。
        if (items.isNotEmpty()) hideInlineAutofill()
        // 内嵌输入模式：组字串直送应用输入框（纯文本、无 span），不显示悬浮药丸；
        // 关时走现有药丸路径。开关即时读偏好，下一次组字更新即生效。
        // （主线程路径：引擎消息流跑在服务 Main 作用域，IC 调用与上屏同线程；
        // 经 activeInputConnection，与上屏走同一连接，桥接态下写虚拟连接。）
        if (CandidateManager.isInlineInputModeEnabled(context)) {
            val joined = inlinePreeditJoined(items)
            // 内嵌组字送进编辑器即污染本会话撤销栈（见 TypedUndoLedger）：
            // 此后组字清除会在编辑器栈里留下一条“清前含组字文本”的
            // 删除记录，下滑撤销绝不能再发 Ctrl+Z 去撤销它。
            if (joined.isNotEmpty()) TypedUndoLedger.markComposingSent()
            val ic = (context as? ImeInputMethodService)?.activeInputConnection()
            ic?.setComposingText(joined, 1)
            preeditPinner.hide(wm)
        } else {
            // F02 音节条：组字串切音节后随药丸一起显示（药丸顶行）；
            // 组字为空时切分为空、条随之隐藏。条与组字串重复（纯拼音
            // 组字）时隐藏，避免拼音在药丸里出现两遍（2026-12-08
            // 真机重影）。内嵌模式药丸不显示，音节条由 hide() 一并
            // 清空（与药丸同限，见 FeatureRegistry）。
            val joinedPreedit = inlinePreeditJoined(items)
            val segments = SyllableStrip.segmentsFor(joinedPreedit)
            preeditPinner.view.syllables =
                if (SyllableStrip.isDuplicateOfPreedit(segments, joinedPreedit)) emptyList()
                else segments
            preeditPinner.updateDynamicPreedit(items)
            refreshInlineSuggestion()
            if (passwordField || !skinShowsComposition()) {
                preeditPinner.hide(wm)
            } else if (items.isEmpty()) {
                preeditPinner.hide(wm)
            } else {
                val hPad = dpToPx(KeyboardManager.Keyboard.Padding.getHorizontalDp(context))
                preeditPinner.show(context, wm, panel.view, hPad)
            }
        }
        // 接线轮 R1：预编辑变化事件（只比较变化，不记文本内容；
        // A4：事件带空／非空布尔信号，matchKey 仍禁，文本绝不
        // 进入匹配与日志；精确变化检测去重，同空否重复事件不重建）。
        val joined = items.joinToString("") { it.text }
        // 藏 span 校验的比对基线（I-S4）：组字串以此为准，空串即清除。
        TypedUndoLedger.noteComposingText(joined)
        lastFedPreedit = joined
        lastComposing = if (passwordField) null else
            items.joinToString("") { it.text }.takeIf { it.isNotEmpty() }
        pushDynamicTexts()
        // R-2 重放：组字刚结束（items 为空 → lastComposing 变 null）时，
        // 取出组字中缓存的建议重放一次（先清缓存，只重放一次，不循环）；
        // 会话已失效则丢弃。showInlineAutofill 内会重检门控。
        if (items.isEmpty()) {
            val pending = pendingInlineAutofill
            pendingInlineAutofill = null
            if (inlineAutofillShouldReplay(pending != null, inlineFieldActive) &&
                pending != null
            ) {
                showInlineAutofill(pending.first, pending.second)
            }
        }
    }

    private fun contentHeight(): Int {
        // §3.2-19 半折铺满下半屏（翻盖机立在桌上）：横折痕半折时固定键盘
        // 高 = 折痕下沿到窗口底（去导航条）；悬浮/单手/横屏封顶不铺满
        // 窗口，不适用；读不到折痕时 null，走原高度百分比口径。
        if (!floatingOn &&
            MergeWiring.oneHandMode(context) == OneHandMode.OFF &&
            !MergeWiring.isLandscapeCentered(context)
        ) {
            val fold = KeyboardFoldState.fold
            val density = resources.displayMetrics.density.takeIf { it > 0f }
            if (fold != null && density != null) {
                val tabletopPx = FoldKeyboardGeometry.tabletopKeyboardHeight(
                    fold,
                    resolveBottomInset() / density,
                )?.let { dpToPx(it) }
                if (tabletopPx != null) return tabletopPx.coerceAtLeast(minimumHeight)
            }
        }
        // 高度百分比优先级（2026-10-28 布局专用高度加入；2026-11-01
        // 横屏专属高度加入；多主槽一期加入类型高度；D 项接通布局分档；
        // M-R5/M-Y3 接通主题四档）：
        // 0. 当前类型的表项高度（keyboards 表该类型该方向，横屏
        //    无专属值时回落竖屏值；无类型/无表项/无高度时跳过——
        //    类型表项至今未建，本级恒为 null，见 resolveHeightPercent）；
        // 1. 当前布局的布局专用高度（切换回调按键盘名解析的
        //    LayoutModel 四档分档，手机/平板 × 竖/横，未指定的档
        //    逐级回落，全未指定跳过）；
        // 2/3. 主题四档（当前方案 keyboardHeight，按设备/方向取一档；
        //    主题自身的四档回落已在 percentFor 内完成，故只占通用槽，
        //    横屏专属槽为 null；无主题高度时跳过）；
        // 4. 未指定时按方向读原有竖/横屏设置（读写已钳制到滑杆域，
        //    出口再按方向钳制到 20–50 / 20–70%，见 resolveHeightPercent）。
        // 当前键盘为空（尚未显示）时布局项取不到，安全回退到
        // App 设置，显示后重测即生效。
        // 当前键盘为空（尚未显示）时布局项取不到，安全回退到
        // App 设置，显示后重测即生效。
        // 类型取自状态管理器当前类型：场景键盘（数字/密码直达）
        // 不改类型，故场景键盘高度不受上一个类型高度牵连，仍走
        // 既有链；类型高度只在类型键盘显示时生效。
        val isLandscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        // 平板判定：最小宽度 ≥ 600dp（Android sw600dp 口径）。
        val isTablet = resources.configuration.smallestScreenWidthDp >= 600
        val layoutPercent = currentLayoutModel
            ?.heightPercentFor(isTablet, isLandscape)
            ?.roundToInt()
        // M-R5/M-Y3：主题四档按设备/方向取一档（四档回落已在
        // percentFor 内完成）；无主题高度时为 null，回落 App 设置。
        val themePercent = cachedColors.keyboardHeight
            ?.percentFor(isTablet, isLandscape)
            ?.roundToInt()
        val percent = resolveHeightPercent(
            layoutPercent,
            themePercent,
            null,
            isLandscape,
            KeyboardManager.Keyboard.getHeightPercent(context),
            KeyboardManager.Keyboard.getHeightPercentLandscape(context),
        )
        HeightDecision.last = HeightDecision.Snapshot(
            isLandscape, isTablet, layoutPercent, themePercent, percent,
        )
        val fullHeight = fullScreenHeight()
        return (fullHeight * percent / 100).coerceAtLeast(minimumHeight)
    }

    /** 窗口高度缓存：onMeasure/onLayout 一轮内会被多处反复调用，每次都查
     * WindowManager 是纯浪费；同一窗口生命周期内结果不变，缓存复用。
     * -1 表示未缓存；配置变化、窗口销毁、配色实际变化走全量刷新时失效。
     * 注意：这里是「当前窗口」高度（分屏下即分屏窗口高），不是整机最大
     * 高度——键盘高度百分比以此为基准，分屏下才不会被放大。函数名
     * fullScreenHeight 为历史名称，仅保留以减少调用点改动。 */
    private var cachedFullScreenHeight: Int = -1

    private fun fullScreenHeight(): Int {
        cachedFullScreenHeight.takeIf { it > 0 }?.let { return it }
        val height = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            wm.currentWindowMetrics.bounds.height()
        } else {
            val dm = android.util.DisplayMetrics()
            @Suppress("DEPRECATION") (context.getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.getMetrics(
                dm
            )
            dm.heightPixels
        }
        cachedFullScreenHeight = height
        return height
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // 旋转/分屏等配置变化后全高可能已变，缓存失效待下次查询
        // 重算；底部边距不失效（分发值唯一权威，见 BottomInsetState），
        // 索要重分发让监听按新配置回填真值。
        cachedFullScreenHeight = -1
        ViewCompat.requestApplyInsets(this)
        // 2026-10-27 第一组旋转加固：视图侧配置变化也走同一门控
        // （方向变化 → 全量重建，取新方向的布局与高度百分比；
        // 服务侧已先调过时本调自然 no-op）。视图是否收到本回调
        // 取决于窗口分发，不可靠——服务侧 onConfigurationChanged
        // 的 refreshColorsIfChanged 仍是主路径，本调只是补位。
        refreshColorsIfChanged()
    }

    private fun dpToPx(dp: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, dp.toFloat(), resources.displayMetrics
        ).toInt()
    }

    private fun resolveBottomInset(): Int =
        bottomInsetState.resolve(
            KeyboardManager.Keyboard.getIgnoreInsets(context),
        ) { computeBottomInset() }

    @SuppressLint("DiscouragedApi", "InternalInsetResource")
    private fun computeBottomInset(): Int {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val insets = WindowInsetsCompat.toWindowInsetsCompat(
                wm.currentWindowMetrics.windowInsets, this
            )
            val navBars = insets.getInsets(WindowInsetsCompat.Type.navigationBars())
            val mandatory = insets.getInsets(WindowInsetsCompat.Type.mandatorySystemGestures())
            val systemGestures = insets.getInsets(WindowInsetsCompat.Type.systemGestures())
            return maxOf(navBars.bottom, mandatory.bottom, systemGestures.bottom)
        }
        val resId = resources.getIdentifier("navigation_bar_height", "dimen", "android")
        return if (resId > 0) resources.getDimensionPixelSize(resId) else 0
    }

    override fun onAttach() = keyboardStateManager.onAttach()

    override fun onDetach() {
        // 窗口隐藏 = 本轮输入结束：动态值清零，动态键回落静态文本。
        lastCandidateFirst = null
        lastComposing = null
        pendingInlineAutofill = null
        // detach 后同视图 reattach 未经 onStartInput 时旧胶囊不得残留。
        inlineFieldActive = false
        hideInlineAutofill()
        pushDynamicTexts()
        if (cloudVoiceActive) {
            stopCloudVoice(discard = true)
        } else if (isVoiceRecording) {
            isVoiceRecording = false
            panel.recording = false
            SherpaSpeechClient.stopHoldSession(discard = true)
            voiceOverlay.hide()
        }
        keyboardStateManager.onDetach()
    }

    private fun ensureRecordAudioPermission(): Boolean {
        if (ContextCompat.checkSelfPermission(
                context, Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            return true
        }
        showMicPermissionPrompt()
        return false
    }

    private fun showMicPermissionPrompt() {
        panel.confirmOverlay.confirm(
            message = context.getString(R.string.voice_permission_message),
            onConfirm = {
                val intent = Intent(
                    context, com.jobeen.hime.base.speech.SpeechPermissionActivity::class.java
                ).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                runCatching { context.startActivity(intent) }
            },
            centerHorizontal = true,
            centerVertical = true,
        )
    }

    private fun showModelDownloadPrompt() {
        // 防御性重置：不依赖异步 onFailed 回调的时序，任何路径下先回到干净状态，
        // 避免工具栏 recording 变暗态残留。
        isVoiceRecording = false
        panel.recording = false
        voiceOverlay.hide()
        panel.confirmOverlay.confirm(
            message = context.getString(R.string.voice_model_missing_message),
            onConfirm = {
                val intent = Intent(
                    context, com.jobeen.hime.ui.VoiceSettingsActivity::class.java
                ).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    putExtra(
                        com.jobeen.hime.ui.VoiceSettingsActivity.EXTRA_AUTO_DOWNLOAD,
                        true,
                    )
                }
                runCatching { context.startActivity(intent) }
            },
            onCancel = null,
            centerHorizontal = true,
            centerVertical = true,
        )
    }

    // ---- 云端语音路由（严格可选；离线永远默认） ----
    /**
     * 云端路由：返回 true 表示本次按键已被云端侧消费（已启动云端
     * 会话，或已弹不可用提示），调用方不再走离线路径；返回 false
     * 表示未选云端，调用方原样走离线路径。
     *
     * 口径：只开启未选插件＝选择未完成，静默回离线；已选插件但
     * 不可用（缺失／密钥未填／超时停用／无网络）＝选择已破损，
     * 弹提示＋回落入口，不进录音态（绝不静默录离线）。
     */
    private fun tryStartCloudVoice(voiceToAi: Boolean = false): Boolean {
        val prefs = SharedPrefsStore(context, PluginStore.PREFS_NAME)
        val store = PluginStore(context.filesDir, prefs)
        val secrets = KeystoreSecretStore(prefs)
        // opt-in 前置（C-1）：未开启云端时语音键不付种子安装成本。
        if (!store.isOptIn()) return false
        // 内置插件路由前种子安装（缺失即补，失败不阻塞路由判定；
        // 已下架内置一并清除，含其密钥；进程内摘要缓存后近零成本）。
        runCatching {
            BuiltinPlugins.ensure(store, { name ->
                context.assets.open(name).use { it.readBytes() }
            }, secrets)
        }
        val preferred = store.getPreferred() ?: return false
        val installed = store.get(preferred)
        val secretsMissing = installed?.meta?.authHeaders
            ?.any { !secrets.has(preferred, it.field) } ?: true
        val gate = CloudVoiceGate.decide(
            optIn = true,
            preferredId = preferred,
            pluginInstalled = installed != null,
            budgetDisabled = store.isBudgetDisabled(preferred),
            secretsMissing = secretsMissing,
            networkAvailable = CloudVoiceGate.networkAvailable(context),
        )
        if (gate != CloudVoiceGateResult.Cloud) {
            showCloudUnavailablePrompt()
            return true
        }
        val plugin = installed ?: return false
        // D04 主备会话：主引擎即首选插件，备用取首个除主用外、未停用且
        // 密钥齐全的已装插件；没有即无备选（只剩本地兜底）。同一会话
        // 对象随备用会话复用（已试引擎与保留音频都在里面），不重建。
        val failover = AsrFailoverSession(
            AsrFailoverChain(
                primary = AsrEngineRef(plugin.meta.id, isLocal = false),
                backup = pickBackupCloudPlugin(store, secrets, plugin.meta.id)
                    ?.let { AsrEngineRef(it.meta.id, isLocal = false) },
            ),
        )
        failover.begin(failover.chain.primary)
        startCloudSession(store, plugin, secrets, failover, voiceToAi = voiceToAi)
        return true
    }

    /**
     * 备用云端插件（S7/D3）：用户指定的备用优先（须已装、未停用、
     * 密钥齐全，否则回落自动）；未指定或指定值失效时取首个除主
     * 用外、未停用且密钥齐全的已装插件（按 PluginStore.list 的
     * id 排序，确定性取首个）。没有即 null（只剩本地兜底）。
     */
    private fun pickBackupCloudPlugin(
        store: PluginStore,
        secrets: SecretStore,
        primaryId: String,
    ): PluginStore.InstalledPlugin? {
        val candidates = store.list().map { meta ->
            val installed = store.get(meta.id)
            val usable = installed != null &&
                !store.isBudgetDisabled(meta.id) &&
                installed.meta.authHeaders.none { !secrets.has(meta.id, it.field) }
            BackupCandidate(meta.id, usable)
        }
        val backupId = resolveBackupPluginId(
            primaryId = primaryId,
            storedBackupId = store.getBackupPluginId(),
            candidates = candidates,
        ) ?: return null
        return store.get(backupId)
    }

    /**
     * E10b：云端终稿发 AI 分流（与 SherpaSpeechClient.tryVoiceAiSend
     * 同口径）。决策为 Send 才接管（桥负责上屏与账本），返回 true；
     * 其余（未进模式／太短／从不发／连接已换／服务作用域已失效）
     * 返回 false，调用方走原 sink 上屏一字不改。只在终稿提交点
     * 调用，partial 预览不经过这里。
     */
    private fun tryCloudVoiceAiSend(
        service: ImeInputMethodService,
        capturedIc: InputConnection?,
        text: String,
    ): Boolean {
        val liveIc = service.activeInputConnection() ?: return false
        if (liveIc !== capturedIc) return false
        val scope = service.scope ?: return false
        val settings = runCatching { VoiceToAiPrefs.load(service) }.getOrNull()
            ?: return false
        val modes = VoiceToAi.modeSourceOverride ?: VoiceAiEngineChain.modes()
        val caller = VoiceToAi.callerOverride ?: VoiceAiEngineChain.caller(service)
        val decision = runCatching { VoiceToAi.decide(text, settings, modes) }
            .getOrNull() as? VoiceToAi.Decision.Send ?: return false
        VoiceToAi.handleSend(
            ic = liveIc,
            source = text,
            send = decision,
            settings = settings,
            caller = caller,
            scope = scope,
            isEditorCurrent = { service.activeInputConnection() === capturedIc },
            showToast = { msg -> showImeToast(msg) },
        )
        return true
    }

    private fun startCloudSession(
        store: PluginStore,
        installed: PluginStore.InstalledPlugin,
        secrets: KeystoreSecretStore,
        failover: AsrFailoverSession,
        voiceToAi: Boolean = false,
    ) {
        val service = context as ImeInputMethodService
        // E10b：终稿钩子的连接纪元与 ServiceTextSink 同一快照——
        // 换框后钩子拒绝接管，终稿按原 sink 口径丢弃，不写进新框。
        val capturedIc = service.activeInputConnection()
        val session = CloudVoiceSession(
            plugin = installed,
            settings = store.getSettings(installed.meta.id),
            secrets = secrets,
            sink = ServiceTextSink(service, capturedIc),
            // E10b：云端终稿同样走 VoiceToAi 桥；旗标关时钩子为
            // 空，会话行为与原来完全一致。失败回落本地的路径不
            // 变（onFailed 里旗标原样带回 startLocalVoiceInput）。
            onFinalText = if (!voiceToAi) {
                null
            } else {
                { text -> tryCloudVoiceAiSend(service, capturedIc, text) }
            },
            listener = object : CloudVoiceSession.Listener {
                override fun onStarted() {
                    cloudVoiceStarted = true
                    voiceOverlay.bringToFront()
                }

                override fun onAmplitude(amp: Float) {
                    voiceOverlay.updateAmplitude(amp)
                }

                override fun onDone() {
                    cloudVoiceActive = false
                    cloudVoiceSession = null
                    cloudVoiceStarted = false
                    isVoiceRecording = false
                    panel.recording = false
                    if (!voiceOverlay.isLocked) {
                        voiceOverlay.hide()
                    }
                }

                override fun onFailed(reason: CloudSessionFailure) {
                    // 先快照后清态：isVoiceRecording=false 会把
                    // voicePointerId 复位为 -1（见其 setter），回落本地
                    // 要用原指针 id，必须在清态前取。
                    val wasRecording = cloudVoiceStarted
                    val wasLocked = voiceOverlay.isLocked
                    val pointerId = voicePointerId
                    cloudVoiceActive = false
                    cloudVoiceSession = null
                    cloudVoiceStarted = false
                    isVoiceRecording = false
                    panel.recording = false
                    voiceOverlay.hide()
                    if (!wasRecording) {
                        // 尚未开始录音即失败：无已录音频可保，不自动切换，只提示。
                        showImeToast(context.getString(R.string.cloud_voice_failed))
                        return
                    }
                    // D04 主备切换：按策略取下一跳（断网直跳本地；否则先备
                    // 用云端、再本地；本地失败即终结）。同一会话对象复用，
                    // 保留音频随下一跳重放，不丢切换前的说话。
                    val failedEngine = failover.currentEngine ?: failover.chain.primary
                    val next = failover.nextAfterFailure(
                        failed = failedEngine,
                        kind = reason.toAsrFailureKind(),
                        networkAvailable = CloudVoiceGate.networkAvailable(context),
                    )
                    when {
                        next == null -> {
                            showImeToast(context.getString(R.string.cloud_voice_failed))
                        }
                        next.isLocal -> {
                            showImeToast(context.getString(R.string.cloud_voice_failed_fallback))
                            startLocalVoiceInput(
                                pointerId,
                                locked = wasLocked,
                                retainedAudio = failover.replayAudio(),
                                voiceToAi = voiceToAi,
                            )
                        }
                        else -> {
                            val backupPlugin = store.get(next.id)
                            if (backupPlugin == null) {
                                // 备选插件在会话期间被卸：退回本地兜底。
                                showImeToast(context.getString(R.string.cloud_voice_failed_fallback))
                                startLocalVoiceInput(
                                    pointerId,
                                    locked = wasLocked,
                                    retainedAudio = failover.replayAudio(),
                                    voiceToAi = voiceToAi,
                                )
                            } else {
                                showImeToast(context.getString(R.string.cloud_voice_failed_backup))
                                startCloudSession(store, backupPlugin, secrets, failover, voiceToAi = voiceToAi)
                            }
                        }
                    }
                }
            },
            markBudgetDisabled = { store.setBudgetDisabled(installed.meta.id, true) },
            recorderFactory = { onChunk, onAmplitude, onInitFailed, onCaptureFailed, onFocusLost ->
                VoiceRecorderAdapter(
                    context,
                    // D04：每块新录音频先入兜底缓冲（本引擎失败时随会话
                    // 重放给下一跳），再喂给当前宿主。
                    { chunk -> failover.recordAudio(chunk); onChunk(chunk) },
                    onAmplitude, onInitFailed, onCaptureFailed, onFocusLost,
                )
            },
            // D04：切备用后的会话带上切换前已录音频，宿主就绪后重放。
            retainedAudio = failover.replayAudio(),
            networkAvailable = { CloudVoiceGate.networkAvailable(context) },
            displayTransform = { text ->
                if (CandidateManager.isTraditionalChineseEnabled(context)) {
                    TraditionalConverter.toTraditional(text)
                } else {
                    text
                }
            },
            generationGate = cloudVoiceGeneration,
            generation = cloudVoiceGeneration.next(),
        )
        cloudVoiceSession = session
        cloudVoiceActive = true
        cloudVoiceStarted = false
        isVoiceRecording = true
        panel.recording = true
        voiceOverlay.unlock()
        voiceOverlay.applyColors(
            cachedColors.background,
            cachedColors.specialKeyBackground,
            cachedColors.specialKeyPressed,
            cachedColors.specialKeyText
        )
        if (voiceOverlay.parent == null) {
            kbHost.addView(voiceOverlay)
        }
        voiceOverlay.show()
        voiceOverlay.bringToFront()
        // 组字中启动语音先清组字态（见 startLocalVoiceInput 同款注释）：
        // 否则 Rime 旧组字残留，语音上屏后下一按键会续进旧组字。
        service.engine?.resetComposition()
        session.start()
    }

    /** 云端退出统一口：文本结算在会话内，界面收尾在这里。 */
    private fun stopCloudVoice(discard: Boolean) {
        cloudVoiceActive = false
        cloudVoiceStarted = false
        isVoiceRecording = false
        panel.recording = false
        cloudVoiceSession?.stop(discard)
        cloudVoiceSession = null
        voiceOverlay.hide()
    }

    private fun showCloudUnavailablePrompt() {
        isVoiceRecording = false
        panel.recording = false
        voiceOverlay.hide()
        panel.confirmOverlay.confirm(
            message = context.getString(R.string.cloud_voice_unavailable_message),
            onConfirm = {
                val intent = Intent(
                    context, com.jobeen.hime.ui.VoiceSettingsActivity::class.java
                ).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                runCatching { context.startActivity(intent) }
            },
            onCancel = null,
            centerHorizontal = true,
            centerVertical = true,
        )
    }

    // 语音桥回调实例：本视图字段强持有，SpeechUiBridge 内部弱引用后备，
    // 视图销毁后桥的槽位自动失效，不会反向强持已销毁的视图
    private val speechRecordingStartedCallback: () -> Unit = {
        // 浮层已在启动瞬间即显示（见 startVoiceInput：音频先行后录音
        // 本地立即开始，冷启动备引擎期间不再留「按了没反应」的空白）；
        // 就绪回调只负责确保浮层在最前。动画本体一律不动
        voiceOverlay.bringToFront()
    }
    private val speechAmplitudeCallback: (Float) -> Unit = { amp ->
        voiceOverlay.updateAmplitude(amp)
        currentKeyboard?.onVoiceAmplitude(amp)
    }
    private val speechDoneCallback: () -> Unit = {
        isVoiceRecording = false
        panel.recording = false
        if (!voiceOverlay.isLocked) {
            voiceOverlay.hide()
        }
    }
    private val speechFailedCallback: () -> Unit = {
        isVoiceRecording = false
        panel.recording = false
        voiceOverlay.hide()
        // 失败必须可见（旧实现静默收起，用户无从知道发生了什么）：
        // 客户端留了具体文案用文案，否则用通用文案
        showImeToast(SherpaSpeechClient.consumeStartFailureHint() ?: context.getString(R.string.voice_hint_start_failed))
    }
    private val speechModelMissingCallback: () -> Unit =
        { showModelDownloadPrompt() }

    private fun registerSpeechCallbacks() {
        SpeechUiBridge.clear()
        SpeechUiBridge.onRecordingStarted = speechRecordingStartedCallback
        SpeechUiBridge.onAmplitude = speechAmplitudeCallback
        SpeechUiBridge.onDone = speechDoneCallback
        SpeechUiBridge.onFailed = speechFailedCallback
        SpeechUiBridge.onModelMissing = speechModelMissingCallback
    }

    private fun startVoiceInput(pointerId: Int = -1, voiceToAi: Boolean = false) {
        if (isVoiceRecording) return
        // 密码框禁用语音输入
        if (passwordField) return
        // 语音总开关关闭时不启动（空格长按与语音键同经此口）。
        if (!VoiceInputSwitchStore.shared(
                File(context.filesDir, VoiceInputSwitchStore.FILE_NAME),
            ).enabled
        ) return
        if (!ensureRecordAudioPermission()) return
        // 云端已选且可用 → 走云端；云端已选但不可用 → 提示＋回落入口，
        // 不进录音态；未选云端 → 离线路径原样。云端终稿经 E10b 钩子
        // 同样走 VoiceToAi 桥（见 startCloudSession）；云端失败回落
        // 本地时旗标带回，仍进 AI。
        if (tryStartCloudVoice(voiceToAi)) {
            voicePointerId = pointerId
            return
        }
        startLocalVoiceInput(pointerId, voiceToAi = voiceToAi)
    }

    /**
     * 本地语音启动（Zipformer）：按住与锁定两入口共用，云端中途失败
     * 回落本地也走这里。调用前须已过全部守门（录音态／密码框／总开关／
     * 权限／云端路由）；模型缺失时弹下载提示、不进录音态。
     * pointerId：启动本次语音的指针 id；locked=true 时锁定浮层
     * （工具栏锁定启动／云端回落时保留锁定态）。
     */
    private fun startLocalVoiceInput(
        pointerId: Int,
        locked: Boolean = false,
        retainedAudio: List<ByteArray> = emptyList(),
        voiceToAi: Boolean = false,
    ) {
        // 模型缺失时直接弹下载提示，不进入录音态：
        // 避免工具栏闪一下变暗、语音动画又永远不出现。
        if (!SherpaSpeechClient.isModelReady(context)) {
            showModelDownloadPrompt()
            return
        }
        // 启动成功才记指针：前面的失败路径没进录音态，不留过期 id；
        // -1（无指针来源）保持父容器的回退语义——任意 UP 可结束
        voicePointerId = pointerId
        isVoiceRecording = true
        panel.recording = true
        voiceOverlay.unlock()
        voiceOverlay.applyColors(
            cachedColors.background,
            cachedColors.specialKeyBackground,
            cachedColors.specialKeyPressed,
            cachedColors.specialKeyText
        )
        if (voiceOverlay.parent == null) {
            kbHost.addView(voiceOverlay)
        }
        if (locked) voiceOverlay.setDragLocked()

        registerSpeechCallbacks()

        // 组字中启动语音先清组字态：Rime 旧组字（preedit）不随语音
        // 直写 InputConnection 而消失——SherpaSpeechClient 与
        // CloudVoiceSession 均不碰引擎，notifyInputChanged 又只在
        // 文本为空时调 onInputCleared（且 onInputCleared 只清候选／
        // 预测、不清 Rime 组字）。不清的后果：语音上屏后下一按键
        // 无条件续进旧组字（字母进 librime 续拼、空格／退格按旧组字
        // 分流），与用户刚说完的内容错位。用现有 resetComposition
        // （Action.Reset → clearComposition，与 onFinishInputView、
        // MultiReturnAction 同口径）；无组字时为空操作。jobs 串行，
        // 复位一定落在后续按键之前。
        (context as ImeInputMethodService).engine?.resetComposition()
        // D04：云端切本地时带上切换前已录音频（种子进保留队列回灌）；
        // 正常启动时为空，原样。
        SherpaSpeechClient.startHoldSession(
            context as ImeInputMethodService,
            retainedAudio,
            voiceToAi = voiceToAi,
        )
        // 启动即显示浮层：录音已在本地开始，引擎冷启动期间浮层先
        // 在（动画本体不变、不加任何文字），就绪后由回调带到最前
        voiceOverlay.show()
        voiceOverlay.bringToFront()
    }

    private fun stopVoiceInput(discard: Boolean = false) {
        // 云端会话经同一出口收尾（文本结算在会话内，界面收尾在这里）。
        if (cloudVoiceActive) {
            stopCloudVoice(discard = discard)
            return
        }
        // 按箭头撤销时，即使用户松手后录音已结束（isVoiceRecording=false），悬浮层也必须关闭，
        // 否则悬浮层会残留。stopHoldSession 内部有 CAS 保护，重复调用无害。
        isVoiceRecording = false
        panel.recording = false
        SherpaSpeechClient.stopHoldSession(discard = discard)
        voiceOverlay.hide()
    }

    fun toggleVoiceLocked() {
        if (isVoiceRecording) {
            stopVoiceInput()
        } else {
            startVoiceInputLocked()
        }
    }

    private fun startVoiceInputLocked() {
        if (isVoiceRecording) return
        // 密码框禁用语音输入
        if (passwordField) return
        // 语音总开关关闭时不启动（工具栏语音键与自定义语音按钮同经此口）。
        if (!VoiceInputSwitchStore.shared(
                File(context.filesDir, VoiceInputSwitchStore.FILE_NAME),
            ).enabled
        ) return
        if (!ensureRecordAudioPermission()) return
        // 云端路由与按住录音同一口径（见 startVoiceInput）。
        if (tryStartCloudVoice()) return
        // 本地启动与按住共用（锁定浮层）；指针 id 沿用现状（本入口
        // 原本不记指针，传现值即不改）。
        startLocalVoiceInput(voicePointerId, locked = true)
    }

    fun onInputChanged(
        info: EditorInfo?, text: String, virtualInputConnection: Boolean = false,
    ): Any {
        // 空探针 discard 只在本会话已出过 partial 后才成立：未出首个
        // partial 前探到光标前后为空是常态（空编辑器正是最常见的
        // 语音场景），宿主 App 在录音开始阶段发一次选区事件就会
        // 误杀刚起的会话（审计 W1）；已出 partial 后探空才视作
        // 编辑器内容被外部清空
        if (cloudVoiceActive && text.isEmpty() && cloudVoiceSession?.hasPartial == true) {
            stopCloudVoice(discard = true)
        } else if (isVoiceRecording && text.isEmpty() && SherpaSpeechClient.sessionHasPartial) {
            isVoiceRecording = false
            panel.recording = false
            SherpaSpeechClient.stopHoldSession(discard = true)
            voiceOverlay.hide()
        }
        panel.onInputChanged(text)
        keyboardStateManager.onInputChanged(info, text, virtualInputConnection)
        return Unit
    }

    fun showImeToast(message: CharSequence) {
        imeToastView.showToast(message, cachedColors)
        imeToastView.bringToFront()
    }

    fun switchKeyboard(name: String) = keyboardStateManager.switchTo(name)
}

/**
 * 背景图效果纯函数（C1+C2）：数值归一化、变换判定、亮度矩阵、
 * 变换缓存键、非玻璃路一次位图变换。数值部分 JVM 单测覆盖；
 * [transformBitmap] 涉 Bitmap，JVM 单测跑不起来（仓内禁
 * Robolectric），接线由 BackgroundBlurBrightnessTest 的源码
 * 护栏锁定。变换只在主题刷新时触发（见 KeyboardWindowView
 * 的 applyBackgroundBitmap），不进 onMeasure / 按键热路径。
 */
internal object BackgroundImageEffect {

    /** 背景图模糊半径上限（dp，与主题包格式 0–25 同口径）。 */
    const val MAX_BLUR_RADIUS_DP = 25f

    /** 背景图亮度乘子范围（1.0 = 不变）。 */
    const val MIN_BRIGHTNESS = 0f
    const val MAX_BRIGHTNESS = 2f

    /** 模糊半径归一化：NaN/负数 = 0（不模糊），越界钳制到 0–25dp。 */
    fun normalizeBlurRadiusDp(value: Float): Float =
        if (value.isNaN()) 0f else value.coerceIn(0f, MAX_BLUR_RADIUS_DP)

    /** 亮度归一化：NaN = 1（不变），越界钳制到 0–2。 */
    fun normalizeBrightness(value: Float): Float =
        if (value.isNaN()) 1f else value.coerceIn(MIN_BRIGHTNESS, MAX_BRIGHTNESS)

    /** 是否需要位图变换：半径 > 0 或亮度 ≠ 1 时才变换，否则直接挂原图。 */
    fun needsTransform(blurRadiusDp: Float, brightness: Float): Boolean =
        normalizeBlurRadiusDp(blurRadiusDp) > 0f ||
            normalizeBrightness(brightness) != 1f

    /** 是否应模糊（外部模型 shouldApplyBlur 同款判定）：有图且半径 > 0。 */
    fun shouldApplyBlur(hasImage: Boolean, blurRadiusDp: Float): Boolean =
        hasImage && normalizeBlurRadiusDp(blurRadiusDp) > 0f

    /** dp 半径转 px（RenderEffect / 下采样用 px）。 */
    fun blurRadiusPx(blurRadiusDp: Float, density: Float): Float =
        normalizeBlurRadiusDp(blurRadiusDp) * density

    /** 亮度矩阵（4x5）：RGB 同乘亮度，Alpha 不变，偏移全 0。 */
    fun brightnessColorMatrix(brightness: Float): FloatArray {
        val b = normalizeBrightness(brightness)
        return floatArrayOf(
            b, 0f, 0f, 0f, 0f,
            0f, b, 0f, 0f, 0f,
            0f, 0f, b, 0f, 0f,
            0f, 0f, 0f, 1f, 0f,
        )
    }

    /** 变换缓存键（含资产、半径、亮度；与外部模型模糊缓存键同款口径）。 */
    fun effectCacheKey(assetId: String?, blurRadiusPx: Float, brightness: Float): String =
        "blur|${assetId ?: ""}|$blurRadiusPx|$brightness"

    /**
     * 一次位图变换（非玻璃路，主题刷新时调用）：
     * 先下采样再放大近似模糊（半径越大下采样越狠），再以亮度
     * 矩阵画到新位图。返回恒为新位图（调用方可安全回收旧变换
     * 结果）；中间临时位图内部回收。源位图来自 SkinImageStore
     *（ARGB_8888 解码），不碰原图。
     */
    fun transformBitmap(
        src: android.graphics.Bitmap,
        blurRadiusPx: Float,
        brightness: Float,
    ): android.graphics.Bitmap {
        var working = src
        var small: android.graphics.Bitmap? = null
        var upscaled: android.graphics.Bitmap? = null
        if (blurRadiusPx > 0f) {
            val scale = (12f / blurRadiusPx).coerceIn(0.05f, 1f)
            val w = (src.width * scale).toInt().coerceAtLeast(1)
            val h = (src.height * scale).toInt().coerceAtLeast(1)
            val down = android.graphics.Bitmap.createScaledBitmap(src, w, h, true)
            small = down
            val up = android.graphics.Bitmap.createScaledBitmap(down, src.width, src.height, true)
            upscaled = up
            working = up
        }
        val out = android.graphics.Bitmap.createBitmap(
            src.width, src.height, android.graphics.Bitmap.Config.ARGB_8888,
        )
        val paint = android.graphics.Paint().apply {
            isFilterBitmap = true
            if (brightness != 1f) {
                colorFilter = android.graphics.ColorMatrixColorFilter(
                    android.graphics.ColorMatrix(brightnessColorMatrix(brightness)),
                )
            }
        }
        android.graphics.Canvas(out).drawBitmap(working, 0f, 0f, paint)
        // 中间位图只回收本次新建的实例（与源图同一实例时不回收）。
        if (upscaled != null && upscaled !== src) upscaled.recycle()
        if (small != null && small !== src && small !== upscaled) small.recycle()
        return out
    }
}
