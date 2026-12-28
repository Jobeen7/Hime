package com.jobeen.hime.mieskin.host

import android.content.Context
import android.view.ContextThemeWrapper
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.jobeen.hime.input.ImeInputMethodService
import com.jobeen.hime.mieskin.bar.InputBarDelegate
import com.jobeen.hime.mieskin.broadcast.EnterKeyDisplayDelegate
import com.jobeen.hime.mieskin.broadcast.InputBroadcaster
import com.jobeen.hime.mieskin.candidates.compact.CompactCandidateDelegate
import com.jobeen.hime.mieskin.composition.PreeditDelegate
import com.jobeen.hime.mieskin.core.InputView
import com.jobeen.hime.mieskin.core.SkinInputMethodService
import com.jobeen.hime.mieskin.keyboard.CommonKeyboardActionListener
import com.jobeen.hime.mieskin.keyboard.KeyboardWindow
import com.jobeen.hime.mieskin.keymap.CustomKeyboards
import com.jobeen.hime.mieskin.keymap.KeyBindingOverrides
import com.jobeen.hime.mieskin.keymap.ToolbarOverrides
import com.jobeen.hime.mieskin.theme.FontOverrides
import com.jobeen.hime.mieskin.voice.VoiceSettings
import com.jobeen.hime.mieskin.db.CategoryHelper
import com.jobeen.hime.mieskin.db.ClipboardHelper
import com.jobeen.hime.mieskin.db.CollectionHelper
import com.jobeen.hime.mieskin.stats.InputStats
import com.jobeen.hime.mieskin.popup.PopupDelegate
import com.jobeen.hime.mieskin.prefs.AppPrefs
import com.jobeen.hime.mieskin.symbol.LiquidWindow
import com.jobeen.hime.mieskin.theme.ColorManager
import com.jobeen.hime.mieskin.theme.Theme
import com.jobeen.hime.mieskin.theme.ThemeManager
import com.jobeen.hime.mieskin.theme.ThemeScope
import com.jobeen.hime.mieskin.window.BoardWindowManager
import org.kodein.di.DI
import org.kodein.di.bindInstance
import org.kodein.di.bindSingleton
import org.kodein.di.instance
import timber.log.Timber

/**
 * Host wiring: mounts the transplanted skin system (toolbar bar +
 * keyboard window, with popup/switches/symbol/clipboard windows via
 * BoardWindowManager) as a whole-face replacement inside the Hime
 * keyboard host. DI bindings mirror the source InputView module.
 */
class SkinHostViews(
    private val service: ImeInputMethodService,
) {
    private var container: LinearLayout? = null
    private var di: DI? = null
    private var windowManager: BoardWindowManager? = null
    private var inputBar: InputBarDelegate? = null
    private var initialized = false
    var broadcaster: InputBroadcaster? = null
        private set

    val isMounted: Boolean get() = container?.parent != null
    val barView: View? get() = inputBar?.view

    fun sync(host: FrameLayout): Boolean {
        return runCatching {
            ensureInit(service)
            val c = container ?: buildContainer(service)
            if (c.parent !== host) {
                (c.parent as? android.view.ViewGroup)?.removeView(c)
                host.addView(
                    c,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT,
                    ),
                )
            }
            c.visibility = View.VISIBLE
            true
        }.onFailure { Timber.e(it, "skin host mount failed") }.getOrDefault(false)
    }

    fun unmount(host: FrameLayout) {
        container?.let { c ->
            (c.parent as? android.view.ViewGroup)?.removeView(c)
        }
    }

    fun measureBar(width: Int, height: Int) {
        inputBar?.view?.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
        )
    }

    fun layoutBar(left: Int, top: Int, right: Int, bottom: Int) {
        // Bar lives inside the mounted container (whole-face); the
        // host strip rect is not used separately.
    }

    private fun ensureInit(context: Context) {
        SkinHost.appContext = context.applicationContext
        if (initialized) return
        // Source Application order: prefs, helpers, key bindings,
        // custom keyboards (seeds builtin layouts + custom mode),
        // toolbar/font/voice, then theme. Theme before keyboards
        // resolves an empty standalone theme with no preset keyboards.
        runCatching {
            AppPrefs.initDefault(
                context.getSharedPreferences("skin_prefs", Context.MODE_PRIVATE),
            )
        }.onFailure { Timber.e(it, "skin prefs init failed") }
        runCatching { ClipboardHelper.init(context) }.onFailure { Timber.e(it, "clipboard init failed") }
        runCatching { CollectionHelper.init(context) }.onFailure { Timber.e(it, "collection init failed") }
        runCatching { CategoryHelper.init(context) }.onFailure { Timber.e(it, "category init failed") }
        runCatching { InputStats.init(context) }.onFailure { Timber.e(it, "stats init failed") }
        runCatching { KeyBindingOverrides.init(context) }.onFailure { Timber.e(it, "key binding init failed") }
        runCatching { CustomKeyboards.init(context) }.onFailure { Timber.e(it, "custom keyboards init failed") }
        runCatching { ToolbarOverrides.init(context) }.onFailure { Timber.e(it, "toolbar overrides init failed") }
        runCatching { FontOverrides.init(context) }.onFailure { Timber.e(it, "font overrides init failed") }
        runCatching { VoiceSettings.init(context) }.onFailure { Timber.e(it, "voice settings init failed") }
        runCatching { ThemeManager.init(context.resources.configuration) }
            .onFailure { Timber.e(it, "theme init failed") }
        initialized = true
    }

    private fun buildContainer(service: ImeInputMethodService): LinearLayout {
        val wrapper = SkinInputMethodService(service)
        val themed = ContextThemeWrapper(service, android.R.style.Theme_DeviceDefault)
        val scope: ThemeScope = ColorManager.currentScope()
            ?: error("theme scope not initialized")
        val inputView = InputView(service)
        val module = DI {
            bindInstance<InputView> { inputView }
            bindInstance<ContextThemeWrapper> { themed }
            bindInstance<ThemeScope> { scope }
            bindInstance<Theme> { scope.theme }
            bindInstance<SkinInputMethodService> { wrapper }
            bindInstance<RimeSession> { RimeDaemon.getFirstSessionOrNull() }
            bindSingleton { InputBroadcaster() }
            bindSingleton { PopupDelegate(di) }
            bindSingleton { EnterKeyDisplayDelegate(di) }
            bindSingleton { PreeditDelegate(di) }
            bindSingleton { CommonKeyboardActionListener(di) }
            bindSingleton { BoardWindowManager(di) }
            bindSingleton { InputBarDelegate(di) }
            bindSingleton { CompactCandidateDelegate(di) }
            bindSingleton { KeyboardWindow(di) }
            bindSingleton { LiquidWindow(di) }
        }
        di = module
        val wm: BoardWindowManager by module.instance()
        val bar: InputBarDelegate by module.instance()
        windowManager = wm
        inputBar = bar
        val bc: InputBroadcaster by module.instance()
        broadcaster = bc
        val root = LinearLayout(service).apply {
            orientation = LinearLayout.VERTICAL
            addView(
                bar.view,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ),
            )
            addView(
                wm.view,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    0,
                    1f,
                ),
            )
        }
        container = root
        // Source InputView init: register broadcast receivers, cache
        // resident windows, then attach the keyboard window by key.
        val keyboardWindow: KeyboardWindow by module.instance()
        val liquidWindow: LiquidWindow by module.instance()
        val popup: PopupDelegate by module.instance()
        val enterKeyDisplay: EnterKeyDisplayDelegate by module.instance()
        val preedit: PreeditDelegate by module.instance()
        val commonListener: CommonKeyboardActionListener by module.instance()
        val candidates: CompactCandidateDelegate by module.instance()
        listOf(bar, candidates, preedit, popup, enterKeyDisplay, commonListener)
            .forEach { bc.addReceiver(it) }
        wm.cacheResidentWindow(keyboardWindow, createView = true)
        wm.cacheResidentWindow(liquidWindow)
        wm.attachWindow(KeyboardWindow)
        return root
    }
}
