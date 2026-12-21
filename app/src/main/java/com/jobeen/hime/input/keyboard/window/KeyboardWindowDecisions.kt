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



// 自 KeyboardWindowView.kt 拆出（god 文件拆分，行为不变）。

/**
 * 配色刷新门控的纯决策（[KeyboardWindowView.refreshColorsIfChanged] 的
 * 纯决策部分，可单测；与 decideReattach / decideWindowReset 同口径）。
 * 仅当解析出的配色与当前缓存不一致、方向变化、或背景资产变化时才全量
 * 刷新（主题/跟随系统深浅变化等场景）。2026-10-27 第一组旋转加固：
 * 方向变化同样触发全量刷新——配色相等不代表布局相等。
 * C3：用户覆盖图不在配色内，配色相等时仍须比有效背景资产——否则选图／
 * 清图后下次开键盘不刷新。只认覆盖相关的变化：有覆盖时比覆盖 id，
 * 未设覆盖且上次应用的是用户图时（刚清掉）必刷新回落主题图；其余情况
 * 沿用旧门控，不多一次重建。
 * 风景首帧（2026-12-10）：新鲜实例上 cachedColors 构造时已是当前主题，
 * 配色相等会把“背景图从未应用过”误判为无变化——applyWindowBackground
 * 从未跑过，解码请求从未发出。有效背景资产（用户覆盖 ?: 主题图）非空
 * 但从未应用过时同样刷新；应用过一次后 windowBackgroundAsset 非空，
 * 不再重复触发（解码失败亦不重试，与既有口径一致）。
 */
internal fun decideRefreshColors(
    resolved: KeyboardColors.ColorScheme,
    cached: KeyboardColors.ColorScheme,
    orientationChanged: Boolean,
    userOverride: String?,
    windowBackgroundAsset: String?,
    windowBackgroundIsUserOverride: Boolean,
): Boolean {
    val backgroundChanged = if (userOverride != null) {
        userOverride != windowBackgroundAsset
    } else {
        windowBackgroundIsUserOverride
    }
    val effectiveAsset = KeyboardColors.effectiveWindowBackgroundAsset(
        userOverride, resolved.backgroundImageAsset,
    )
    val backgroundNeverApplied = effectiveAsset != null && windowBackgroundAsset == null
    return resolved != cached || orientationChanged || backgroundChanged || backgroundNeverApplied
}
