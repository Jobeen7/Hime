package com.jobeen.hime.ui.screen

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AspectRatio
import androidx.compose.material.icons.outlined.Dialpad
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Gesture
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Vibration
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.jobeen.hime.R
import com.jobeen.hime.base.feedback.InputFeedbacks
import com.jobeen.hime.data.keyboard.theme.NamedSets
import com.jobeen.hime.data.manager.KeyboardManager
import com.jobeen.hime.ui.theme.prism.PrismTextField
import com.jobeen.hime.data.merge.MergeFeatureGate
import com.jobeen.hime.data.merge.MergeWiring
import com.jobeen.hime.input.AutoPunctPrefs
import com.jobeen.hime.input.SymbolPairingPrefs
import com.jobeen.hime.skin.symbol.SymbolBarKind
import com.jobeen.hime.ui.screen.ScreenComponent.ActionRow
import com.jobeen.hime.ui.screen.ScreenComponent.GroupCard
import com.jobeen.hime.input.keyboard.window.KeyboardStateManager
import com.jobeen.hime.input.keyboard.window.OneHandMode
import com.jobeen.hime.skin.effects.KeyEffectPrefs
import com.jobeen.hime.skin.effects.KeyFaceLight
import com.jobeen.hime.skin.effects.KeyGapEvent
import com.jobeen.hime.skin.effects.KeyGapLightStyle
import com.jobeen.hime.skin.effects.KeyboardTopStyle
import com.jobeen.hime.skin.layout.SplitConfiguration
import com.jobeen.hime.ui.screen.ScreenComponent.NavRow
import com.jobeen.hime.ui.screen.ScreenComponent.SettingsGroup
import com.jobeen.hime.ui.screen.ScreenComponent.SingleChoiceDialog
import com.jobeen.hime.ui.screen.ScreenComponent.SliderRow
import com.jobeen.hime.ui.screen.ScreenComponent.SwitchRow
import com.jobeen.hime.ui.theme.prism.PrismSmallButton
import com.jobeen.hime.ui.theme.prism.prismColors
import kotlin.math.roundToInt

/** 键盘设置内部分类（2026-10-29 批量第 3 项）：原“按键设置”大组按
 * 参考分类拆为 6 类，先列分类、点进分类页；偏好键与回调一律不动。 */
private enum class KeyboardCategory {
    SOUND, HAPTICS, GESTURE, DISPLAY, LAYOUT, BEHAVIOR,
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KeyboardSettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current

    var keySoundEnabled by remember {
        mutableStateOf(KeyboardManager.Keyboard.Feedback.getSoundEnabled(context))
    }
    var keyVibrationEnabled by remember {
        mutableStateOf(KeyboardManager.Keyboard.Feedback.getVibrationEnabled(context))
    }
    var vibrationFollowSystem by remember {
        mutableStateOf(KeyboardManager.Keyboard.Feedback.getVibrationFollowSystem(context))
    }
    var vibrationAmplitude by remember {
        mutableFloatStateOf(KeyboardManager.Keyboard.Feedback.getVibrationAmplitude(context).toFloat())
    }
    var swipeThreshold by remember {
        mutableFloatStateOf(KeyboardManager.Keyboard.SwipeThreshold.getDp(context))
    }
    val symbolPairingSettings = remember { SymbolPairingPrefs.load(context) }
    var symbolPairingEnabled by remember {
        mutableStateOf(symbolPairingSettings.enabled)
    }
    var symbolPairingHalfWidth by remember {
        mutableStateOf(symbolPairingSettings.halfWidth)
    }
    var symbolPairingFullWidth by remember {
        mutableStateOf(symbolPairingSettings.fullWidth)
    }
    // 自动标点（E06）：总开关，默认关；模型未装时开了也不触发。
    var autoPunctEnabled by remember {
        mutableStateOf(AutoPunctPrefs.load(context).enabled)
    }
    // 按方案记忆键盘布局：机制在 KeyboardStateManager，默认开。
    var schemeKeyboardMemoryEnabled by remember {
        mutableStateOf(KeyboardStateManager.isSchemeKeyboardMemoryEnabled())
    }
    var mnemonicEnabled by remember {
        mutableStateOf(KeyboardManager.Keyboard.Mnemonic.isEnabled(context))
    }
    var decorationEnabled by remember {
        mutableStateOf(KeyboardManager.Keyboard.Decoration.isEnabled(context))
    }
    var keyBorderEnabled by remember {
        mutableStateOf(KeyboardManager.Keyboard.KeyBorderStroke.isEnabled(context))
    }
    var keyXGap by remember {
        mutableFloatStateOf(KeyboardManager.Keyboard.Gap.getHorizontalDp(context).toFloat())
    }
    var keyYGap by remember {
        mutableFloatStateOf(KeyboardManager.Keyboard.Gap.getVerticalDp(context).toFloat())
    }
    var keyboardHeight by remember {
        mutableFloatStateOf(KeyboardManager.Keyboard.getHeightPercent(context).toFloat())
    }
    var keyboardHeightLandscape by remember {
        mutableFloatStateOf(KeyboardManager.Keyboard.getHeightPercentLandscape(context).toFloat())
    }
    var horizontalPadding by remember {
        mutableFloatStateOf(KeyboardManager.Keyboard.Padding.getHorizontalDp(context).toFloat())
    }
    var bottomPadding by remember {
        mutableFloatStateOf(KeyboardManager.Keyboard.Padding.getBottomDp(context).toFloat())
    }
    var ignoreInsets by remember {
        mutableStateOf(KeyboardManager.Keyboard.getIgnoreInsets(context))
    }
    var keyRadius by remember {
        mutableFloatStateOf(KeyboardManager.Keyboard.KeyRadius.getDp(context).toFloat())
    }
    var rippleEnabled by remember {
        mutableStateOf(KeyboardManager.Keyboard.RippleEffect.isEnabled(context))
    }
    var expandBorder by remember {
        mutableStateOf(KeyboardManager.Keyboard.ExpandBorder.isEnabled(context))
    }
    var soundVolume by remember {
        mutableFloatStateOf(KeyboardManager.Keyboard.Feedback.getSoundVolume(context).toFloat())
    }
    var customSoundEnabled by remember {
        mutableStateOf(KeyboardManager.Keyboard.Feedback.isCustomSoundEnabled(context))
    }
    var customSoundPath by remember {
        mutableStateOf(KeyboardManager.Keyboard.Feedback.getCustomSoundPath(context))
    }
    var customSoundError by remember { mutableStateOf(false) }
    var soundSets by remember { mutableStateOf(NamedSets.soundSets(context)) }
    var showSaveSoundSet by remember { mutableStateOf(false) }
    var soundSetName by remember { mutableStateOf("") }
    var vibrationDurationMs by remember {
        mutableFloatStateOf(KeyboardManager.Keyboard.Feedback.getVibrationDurationMs(context).toFloat())
    }
    var releaseVibrationEnabled by remember {
        mutableStateOf(KeyboardManager.Keyboard.Feedback.isReleaseVibrationEnabled(context))
    }
    var swipeVelocity by remember {
        mutableFloatStateOf(KeyboardManager.Keyboard.Gesture.getMinSwipeVelocityPxPerSec(context).toFloat())
    }
    var longPressTimeoutMs by remember {
        mutableFloatStateOf(KeyboardManager.Keyboard.Gesture.getLongPressTimeoutMs(context).toFloat())
    }
    var repeatIntervalMs by remember {
        mutableFloatStateOf(KeyboardManager.Keyboard.Gesture.getRepeatIntervalMs(context).toFloat())
    }
    var doubleTapTimeoutMs by remember {
        mutableFloatStateOf(KeyboardManager.Keyboard.Gesture.getDoubleTapTimeoutMs(context).toFloat())
    }
    var slideStepChars by remember {
        mutableFloatStateOf(KeyboardManager.Keyboard.Gesture.getSlideStepChars(context).toFloat())
    }
    // 空格滑行移光标（C20，G10）：默认开，与现状行为一致。
    var spaceCursorDragEnabled by remember {
        mutableStateOf(MergeWiring.isSpaceCursorDragEnabled(context))
    }
    // 上屏回退（E01，G09）：总开关默认开；单次最多回退默认 500 码点。
    var commitRollbackEnabled by remember {
        mutableStateOf(MergeWiring.isCommitRollbackEnabled(context))
    }
    var rollbackMax by remember {
        mutableFloatStateOf(MergeWiring.commitRollbackMaxCodePoints(context).toFloat())
    }
    val rollbackMaxFormat = stringResource(R.string.commit_rollback_max_format)
    // 悬浮与分体（F07，G05）：分体激活态／单手模式／横屏居中。
    var splitActivation by remember {
        mutableStateOf(MergeWiring.splitConfiguration(context).activation)
    }
    var oneHandMode by remember { mutableStateOf(MergeWiring.oneHandMode(context)) }
    var landscapeCentered by remember {
        mutableStateOf(MergeWiring.isLandscapeCentered(context))
    }
    var showSplitDialog by remember { mutableStateOf(false) }
    var showOneHandDialog by remember { mutableStateOf(false) }
    val splitAutoText = stringResource(R.string.split_activation_auto)
    val splitOnText = stringResource(R.string.split_activation_on)
    val splitOffText = stringResource(R.string.split_activation_off)
    val oneHandOffText = stringResource(R.string.one_hand_off)
    val oneHandLeftText = stringResource(R.string.one_hand_left)
    val oneHandRightText = stringResource(R.string.one_hand_right)
    val splitOptions = listOf(splitAutoText, splitOnText, splitOffText)
    val splitValues = listOf(
        SplitConfiguration.Activation.AUTOMATIC,
        SplitConfiguration.Activation.ALWAYS,
        SplitConfiguration.Activation.OFF,
    )
    val oneHandOptions = listOf(oneHandOffText, oneHandLeftText, oneHandRightText)
    val oneHandValues = listOf(OneHandMode.OFF, OneHandMode.LEFT, OneHandMode.RIGHT)
    // 双拼提示独立页（C19，G01）：入口在显示分类，副标题写当前预设名；
    // 回页时刷新一次快照，副标题与开关态同步。
    var shuangpinOpen by remember { mutableStateOf(false) }
    // 左侧符号栏自定义：入口在输入行为分类底部两行（数字键盘符号／
    // 中文九键符号各进各的），就地子页共用同一编辑器。
    var symbolBarKind by remember { mutableStateOf<SymbolBarKind?>(null) }
    var shuangpinRefresh by remember { mutableIntStateOf(0) }
    val shuangpinSnapshot = remember(shuangpinRefresh) {
        MergeWiring.shuangpinSnapshot(context)
    }
    val shuangpinEntryPreset =
        shuangpinSnapshot.preset(shuangpinSnapshot.selectedPresetId)
    val shuangpinPresetCountFormat = stringResource(R.string.shuangpin_hints_preset_count)
    val shuangpinEntrySubtitle = shuangpinEntryPreset?.let {
        shuangpinPresetCountFormat.format(it.name, it.hints.size)
    } ?: stringResource(R.string.shuangpin_hints_no_preset)
    var hideSymbol by remember {
        mutableStateOf(KeyboardManager.Keyboard.Display.isHideSymbol(context))
    }
    var hideHint by remember {
        mutableStateOf(KeyboardManager.Keyboard.Display.isHideHint(context))
    }
    // 顶部样式三选 / 键面光效分项 / 键缝动效（显示分类唯一入口）。
    var effectState by remember { mutableStateOf(KeyEffectPrefs.load(context)) }
    var showTopStyleDialog by remember { mutableStateOf(false) }
    var showFaceLightDialog by remember { mutableStateOf(false) }
    var showGapStyleDialog by remember { mutableStateOf(false) }

    // 自定义音效文件选择：复制进应用私有目录（不持有外部 uri 权限），≤5MB
    val soundPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        customSoundError = false
        val imported = runCatching {
            val input = context.contentResolver.openInputStream(uri) ?: return@runCatching null
            input.use { stream ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var total = 0L
                var overflow = false
                while (true) {
                    val n = stream.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > 5L * 1024 * 1024) {
                        overflow = true
                        break
                    }
                    out.write(buf, 0, n)
                }
                if (overflow) return@runCatching null
                val mime = context.contentResolver.getType(uri)
                val ext = when (mime) {
                    "audio/mpeg" -> "mp3"
                    "audio/wav", "audio/x-wav" -> "wav"
                    "audio/ogg" -> "ogg"
                    else -> uri.lastPathSegment
                        ?.substringAfterLast('.', "")
                        ?.lowercase()
                        .orEmpty()
                        .takeIf { it.matches(Regex("[a-z0-9]{1,5}")) }
                        ?: "bin"
                }
                val file = java.io.File(context.filesDir, "custom_key_sound.$ext")
                file.writeBytes(out.toByteArray())
                file.absolutePath
            }
        }.getOrNull()
        if (imported != null) {
            val old = customSoundPath
            if (old.isNotEmpty() && old != imported) deleteCustomSoundFile(context.filesDir, old)
            customSoundPath = imported
            KeyboardManager.Keyboard.Feedback.setCustomSoundPath(context, imported)
        } else {
            customSoundError = true
        }
    }

    var category by remember { mutableStateOf<KeyboardCategory?>(null) }
    BackHandler(enabled = category != null) { category = null }

    // 双拼提示独立页（C19，G01）：与 AboutScreen 嵌 LicenseScreen
    // 同款就地子页（无新 Activity／路由），回页即刷新入口副标题。
    symbolBarKind?.let { kind ->
        SymbolBarSettingsScreen(onBack = { symbolBarKind = null }, kind = kind)
        return
    }
    if (shuangpinOpen) {
        ShuangpinHintsScreen(
            onBack = {
                shuangpinOpen = false
                shuangpinRefresh++
            },
        )
        return
    }

    if (showSaveSoundSet) {
        SettingsDialog(
            onDismissRequest = { showSaveSoundSet = false },
            title = stringResource(R.string.sound_set_save_current),
            body = {
                PrismTextField(
                    value = soundSetName,
                    onValueChange = { soundSetName = it },
                    label = { Text(stringResource(R.string.sound_set_name)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
            },
            actions = listOf(
                SettingsDialogAction(
                    text = stringResource(R.string.cancel),
                    onClick = { showSaveSoundSet = false },
                ),
                SettingsDialogAction(
                    text = stringResource(R.string.save),
                    onClick = {
                        if (NamedSets.saveSoundSet(
                                context, soundSetName,
                                NamedSets.SoundSet(
                                    enabled = keySoundEnabled,
                                    volume = soundVolume.toInt(),
                                    customEnabled = customSoundEnabled,
                                    customPath = customSoundPath,
                                ),
                            )
                        ) {
                            soundSets = NamedSets.soundSets(context)
                        }
                        showSaveSoundSet = false
                    },
                ),
            ),
        )
    }

    SettingsPageScaffold(
        title = stringResource(R.string.keyboard_settings),
        onBack = { if (category != null) category = null else onBack() },
    ) {
        val open = category
        if (open == null) {
            GroupCard {
                KeyboardCategory.entries.forEach { cat ->
                    NavRow(
                        title = categoryTitle(cat),
                        onClick = { category = cat },
                        icon = categoryIcon(cat),
                    )
                }
            }
            Spacer(Modifier.height(20.dp))
        } else {
            SettingsGroup(title = categoryTitle(open)) {
                when (open) {
                        KeyboardCategory.SOUND -> {
                            SwitchRow(
                                title = stringResource(R.string.key_sound),
                                checked = keySoundEnabled,
                                onCheckedChange = {
                                    keySoundEnabled = it
                                    KeyboardManager.Keyboard.Feedback.setSoundEnabled(context, it)
                                },
                            )
                            SliderRow(
                                title = stringResource(R.string.key_sound_volume),
                                value = soundVolume,
                                defaultValue = 100f,
                                valueLabel = "${soundVolume.toInt()}%",
                                range = 0f..100f,
                                enabled = keySoundEnabled,
                                onValueChange = {
                                    soundVolume = it
                                    KeyboardManager.Keyboard.Feedback.setSoundVolume(context, it.toInt())
                                },
                            )
                            SwitchRow(
                                title = stringResource(R.string.key_custom_sound),
                                checked = customSoundEnabled,
                                enabled = keySoundEnabled,
                                onCheckedChange = {
                                    customSoundEnabled = it
                                    KeyboardManager.Keyboard.Feedback.setCustomSoundEnabled(context, it)
                                },
                            )
                            ActionRow(
                                title = stringResource(R.string.key_custom_sound_pick),
                                subtitle = if (customSoundPath.isNotEmpty()) {
                                    java.io.File(customSoundPath).name
                                } else {
                                    stringResource(R.string.key_custom_sound_none)
                                },
                                trailing = {
                                    PrismSmallButton(
                                        text = stringResource(R.string.key_custom_sound_pick),
                                        onClick = { soundPicker.launch(arrayOf("audio/*")) },
                                        enabled = keySoundEnabled && customSoundEnabled,
                                    )
                                },
                            )
                            if (customSoundPath.isNotEmpty()) {
                                ActionRow(
                                    title = stringResource(R.string.key_custom_sound_clear),
                                    trailing = {
                                        PrismSmallButton(
                                            text = stringResource(R.string.key_custom_sound_clear),
                                            onClick = {
                                                deleteCustomSoundFile(context.filesDir, customSoundPath)
                                                customSoundPath = ""
                                                KeyboardManager.Keyboard.Feedback.setCustomSoundPath(context, "")
                                            },
                                        )
                                    },
                                )
                            }
                            ActionRow(
                                title = stringResource(R.string.key_sound_preview),
                                trailing = {
                                    PrismSmallButton(
                                        text = stringResource(R.string.key_sound_preview),
                                        onClick = { InputFeedbacks.previewSoundEffect(context) },
                                        enabled = keySoundEnabled,
                                    )
                                },
                            )
                            NavRow(
                                title = stringResource(R.string.sound_set_save_current),
                                onClick = { soundSetName = ""; showSaveSoundSet = true },
                            )
                            for ((setName, set) in soundSets) {
                                NavRow(
                                    title = setName,
                                        trailing = {
                                        PrismSmallButton(
                                            text = stringResource(R.string.named_set_delete),
                                            onClick = {
                                                NamedSets.deleteSoundSet(context, setName)
                                                soundSets = NamedSets.soundSets(context)
                                            },
                                        )
                                    },
                                    onClick = {
                                        keySoundEnabled = set.enabled
                                        soundVolume = set.volume.toFloat()
                                        customSoundEnabled = set.customEnabled
                                        customSoundPath = set.customPath
                                        val fb = KeyboardManager.Keyboard.Feedback
                                        fb.setSoundEnabled(context, set.enabled)
                                        fb.setSoundVolume(context, set.volume)
                                        fb.setCustomSoundEnabled(context, set.customEnabled)
                                        fb.setCustomSoundPath(context, set.customPath)
                                    },
                                )
                            }
                            if (customSoundError) {
                                Text(
                                    text = stringResource(R.string.key_custom_sound_error),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                        KeyboardCategory.HAPTICS -> {
                            SwitchRow(
                                title = stringResource(R.string.key_vibration),
                                checked = keyVibrationEnabled,
                                onCheckedChange = {
                                    keyVibrationEnabled = it
                                    KeyboardManager.Keyboard.Feedback.setVibrationEnabled(context, it)
                                },
                            )
                            SwitchRow(
                                title = stringResource(R.string.key_vibration_follow_system),
                                checked = vibrationFollowSystem,
                                enabled = keyVibrationEnabled,
                                onCheckedChange = {
                                    vibrationFollowSystem = it
                                    KeyboardManager.Keyboard.Feedback.setVibrationFollowSystem(context, it)
                                },
                            )
                            SliderRow(
                                title = stringResource(R.string.key_vibration_amplitude),
                                value = vibrationAmplitude,
                                defaultValue = 100f,
                                valueLabel = "${vibrationAmplitude.toInt()}%",
                                range = 1f..100f,
                                enabled = keyVibrationEnabled && !vibrationFollowSystem,
                                onValueChange = {
                                    vibrationAmplitude = it
                                    KeyboardManager.Keyboard.Feedback.setVibrationAmplitude(context, it.toInt())
                                },
                            )
                            SliderRow(
                                title = stringResource(R.string.key_vibration_duration),
                                value = vibrationDurationMs,
                                defaultValue = 15f,
                                valueLabel = "${vibrationDurationMs.toInt()} ms",
                                range = 5f..100f,
                                enabled = keyVibrationEnabled,
                                onValueChange = {
                                    vibrationDurationMs = it
                                    KeyboardManager.Keyboard.Feedback.setVibrationDurationMs(context, it.toInt())
                                },
                            )
                            SwitchRow(
                                title = stringResource(R.string.key_release_vibration),
                                checked = releaseVibrationEnabled,
                                enabled = keyVibrationEnabled,
                                onCheckedChange = {
                                    releaseVibrationEnabled = it
                                    KeyboardManager.Keyboard.Feedback.setReleaseVibrationEnabled(context, it)
                                },
                            )
                        }
                        KeyboardCategory.GESTURE -> {
                            SliderRow(
                                title = stringResource(R.string.swipe_trigger_distance),
                                value = swipeThreshold,
                                defaultValue = 36f,
                                valueLabel = "${swipeThreshold.toInt()}dp",
                                range = 16f..80f,
                                onValueChange = {
                                    swipeThreshold = it
                                    KeyboardManager.Keyboard.SwipeThreshold.setDp(context, it)
                                },
                            )
                            SliderRow(
                                title = stringResource(R.string.gesture_swipe_velocity),
                                value = swipeVelocity,
                                defaultValue = 0f,
                                valueLabel = if (swipeVelocity.toInt() == 0) {
                                    stringResource(R.string.gesture_swipe_velocity_unlimited)
                                } else {
                                    "${swipeVelocity.toInt()} px/s"
                                },
                                range = 0f..5000f,
                                onValueChange = {
                                    swipeVelocity = it
                                    KeyboardManager.Keyboard.Gesture.setMinSwipeVelocityPxPerSec(context, it.toInt())
                                },
                            )
                            SliderRow(
                                title = stringResource(R.string.gesture_long_press_timeout),
                                value = longPressTimeoutMs,
                                defaultValue = 250f,
                                valueLabel = "${longPressTimeoutMs.toInt()} ms",
                                range = 100f..1000f,
                                onValueChange = {
                                    longPressTimeoutMs = it
                                    KeyboardManager.Keyboard.Gesture.setLongPressTimeoutMs(context, it.toInt())
                                },
                            )
                            SliderRow(
                                title = stringResource(R.string.gesture_repeat_interval),
                                value = repeatIntervalMs,
                                defaultValue = 100f,
                                valueLabel = "${repeatIntervalMs.toInt()} ms",
                                range = 50f..500f,
                                onValueChange = {
                                    repeatIntervalMs = it
                                    KeyboardManager.Keyboard.Gesture.setRepeatIntervalMs(context, it.toInt())
                                },
                            )
                            SliderRow(
                                title = stringResource(R.string.gesture_double_tap_timeout),
                                value = doubleTapTimeoutMs,
                                defaultValue = 250f,
                                valueLabel = "${doubleTapTimeoutMs.toInt()} ms",
                                range = 100f..1000f,
                                onValueChange = {
                                    doubleTapTimeoutMs = it
                                    KeyboardManager.Keyboard.Gesture.setDoubleTapTimeoutMs(context, it.toInt())
                                },
                            )
                            SliderRow(
                                title = stringResource(R.string.gesture_slide_step),
                                value = slideStepChars,
                                defaultValue = 1f,
                                valueLabel = stringResource(R.string.gesture_slide_step_unit, slideStepChars.toInt()),
                                range = 1f..5f,
                                onValueChange = {
                                    slideStepChars = it
                                    KeyboardManager.Keyboard.Gesture.setSlideStepChars(context, it.toInt())
                                },
                            )
                            SwitchRow(
                                title = stringResource(R.string.space_cursor_drag),
                                checked = spaceCursorDragEnabled,
                                onCheckedChange = {
                                    spaceCursorDragEnabled = it
                                    MergeWiring.setSpaceCursorDragEnabled(context, it)
                                },
                            )
                        }
                        KeyboardCategory.DISPLAY -> {
                            SwitchRow(
                                title = stringResource(R.string.mnemonic_hints),
                                checked = mnemonicEnabled,
                                onCheckedChange = {
                                    mnemonicEnabled = it
                                    KeyboardManager.Keyboard.Mnemonic.setEnabled(context, it)
                                },
                            )
                            SwitchRow(
                                title = stringResource(R.string.decoration_effects),
                                checked = decorationEnabled,
                                onCheckedChange = {
                                    decorationEnabled = it
                                    KeyboardManager.Keyboard.Decoration.setEnabled(context, it)
                                },
                            )
                            SwitchRow(
                                title = stringResource(R.string.key_ripple_effect),
                                checked = rippleEnabled,
                                onCheckedChange = {
                                    rippleEnabled = it
                                    KeyboardManager.Keyboard.RippleEffect.setEnabled(context, it)
                                },
                            )
                            NavRow(
                                title = stringResource(R.string.keyboard_top_style),
                                subtitle = stringResource(
                                    when (effectState.topStyle(glass = true)) {
                                        KeyboardTopStyle.ROUNDED -> R.string.keyboard_top_rounded
                                        KeyboardTopStyle.SQUARE -> R.string.keyboard_top_square
                                        KeyboardTopStyle.SOFT -> R.string.keyboard_top_soft
                                    },
                                ),
                                onClick = { showTopStyleDialog = true },
                            )
                            NavRow(
                                title = stringResource(R.string.key_face_light),
                                subtitle = stringResource(
                                    when (effectState.faceLight) {
                                        KeyFaceLight.OFF -> R.string.key_face_light_off
                                        KeyFaceLight.HIGHLIGHT -> R.string.key_face_light_highlight
                                        KeyFaceLight.GLOW -> R.string.key_face_light_glow
                                    },
                                ),
                                onClick = { showFaceLightDialog = true },
                            )
                            SwitchRow(
                                title = stringResource(R.string.key_cap_animation),
                                checked = effectState.animation,
                                onCheckedChange = {
                                    KeyEffectPrefs.setAnimation(context, it)
                                    effectState = effectState.copy(animation = it)
                                },
                            )
                            SwitchRow(
                                title = stringResource(R.string.key_gap_light),
                                checked = effectState.gap.enabled,
                                onCheckedChange = {
                                    val gap = effectState.gap.copy(enabled = it)
                                    KeyEffectPrefs.saveGap(context, gap)
                                    effectState = effectState.copy(gap = gap)
                                },
                            )
                            if (effectState.gap.enabled) {
                                NavRow(
                                    title = stringResource(R.string.key_gap_style),
                                    subtitle = stringResource(
                                        when (effectState.gap.style) {
                                            KeyGapLightStyle.TRACE -> R.string.key_gap_style_trace
                                            KeyGapLightStyle.FRAME -> R.string.key_gap_style_frame
                                            KeyGapLightStyle.DIAMOND -> R.string.key_gap_style_diamond
                                        },
                                    ),
                                    onClick = { showGapStyleDialog = true },
                                )
                                SliderRow(
                                    title = stringResource(R.string.key_gap_speed),
                                    value = effectState.gap.speed,
                                    defaultValue = 1f,
                                    valueLabel = "%.2f".format(effectState.gap.speed),
                                    range = KeyEffectPrefs.SPEED_RANGE,
                                    onValueChange = {
                                        val gap = effectState.gap.copy(speed = it)
                                        KeyEffectPrefs.saveGap(context, gap)
                                        effectState = effectState.copy(gap = gap)
                                    },
                                )
                                SliderRow(
                                    title = stringResource(R.string.key_gap_reach),
                                    value = effectState.gap.reach,
                                    defaultValue = 2f,
                                    valueLabel = "%.1f".format(effectState.gap.reach),
                                    range = KeyEffectPrefs.REACH_RANGE,
                                    onValueChange = {
                                        val gap = effectState.gap.copy(reach = it)
                                        KeyEffectPrefs.saveGap(context, gap)
                                        effectState = effectState.copy(gap = gap)
                                    },
                                )
                                SliderRow(
                                    title = stringResource(R.string.key_gap_width),
                                    value = effectState.gap.widthDp,
                                    defaultValue = 2f,
                                    valueLabel = "%.1f".format(effectState.gap.widthDp),
                                    range = KeyEffectPrefs.WIDTH_RANGE,
                                    onValueChange = {
                                        val gap = effectState.gap.copy(widthDp = it)
                                        KeyEffectPrefs.saveGap(context, gap)
                                        effectState = effectState.copy(gap = gap)
                                    },
                                )
                                SliderRow(
                                    title = stringResource(R.string.key_gap_brightness),
                                    value = effectState.gap.brightness,
                                    defaultValue = 0.9f,
                                    valueLabel = "${(effectState.gap.brightness * 100).roundToInt()}%",
                                    range = KeyEffectPrefs.BRIGHTNESS_RANGE,
                                    onValueChange = {
                                        val gap = effectState.gap.copy(brightness = it)
                                        KeyEffectPrefs.saveGap(context, gap)
                                        effectState = effectState.copy(gap = gap)
                                    },
                                )
                                SliderRow(
                                    title = stringResource(R.string.key_gap_tail),
                                    value = effectState.gap.tail,
                                    defaultValue = 0.6f,
                                    valueLabel = "${(effectState.gap.tail * 100).roundToInt()}%",
                                    range = KeyEffectPrefs.TAIL_RANGE,
                                    onValueChange = {
                                        val gap = effectState.gap.copy(tail = it)
                                        KeyEffectPrefs.saveGap(context, gap)
                                        effectState = effectState.copy(gap = gap)
                                    },
                                )
                                SliderRow(
                                    title = stringResource(R.string.key_gap_layers),
                                    value = effectState.gap.layers.toFloat(),
                                    defaultValue = 2f,
                                    valueLabel = "${effectState.gap.layers}",
                                    range = 1f..3f,
                                    onValueChange = {
                                        val gap = effectState.gap.copy(layers = it.roundToInt())
                                        KeyEffectPrefs.saveGap(context, gap)
                                        effectState = effectState.copy(gap = gap)
                                    },
                                )
                                KeyGapEvent.entries.forEach { event ->
                                    SwitchRow(
                                        title = stringResource(
                                            when (event) {
                                                KeyGapEvent.TYPING -> R.string.key_gap_event_typing
                                                KeyGapEvent.DELETE -> R.string.key_gap_event_delete
                                                KeyGapEvent.COMMIT -> R.string.key_gap_event_commit
                                                KeyGapEvent.SWITCH -> R.string.key_gap_event_switch
                                                KeyGapEvent.HOLD -> R.string.key_gap_event_hold
                                                KeyGapEvent.SPACE -> R.string.key_gap_event_space
                                                KeyGapEvent.VOICE -> R.string.key_gap_event_voice
                                            },
                                        ),
                                        checked = effectState.gap.eventOn(event),
                                        onCheckedChange = {
                                            KeyEffectPrefs.setGapEvent(context, event, it)
                                            effectState = effectState.copy(
                                                gap = effectState.gap.withEvent(event, it),
                                            )
                                        },
                                    )
                                }
                            }
                            SwitchRow(
                                title = stringResource(R.string.key_border_show),
                                checked = keyBorderEnabled,
                                onCheckedChange = {
                                    keyBorderEnabled = it
                                    KeyboardManager.Keyboard.KeyBorderStroke.setEnabled(context, it)
                                },
                            )
                            SwitchRow(
                                title = stringResource(R.string.expand_border),
                                checked = expandBorder,
                                onCheckedChange = {
                                    expandBorder = it
                                    KeyboardManager.Keyboard.ExpandBorder.setEnabled(context, it)
                                },
                            )
                            SwitchRow(
                                title = stringResource(R.string.display_hide_symbol),
                                checked = hideSymbol,
                                onCheckedChange = {
                                    hideSymbol = it
                                    KeyboardManager.Keyboard.Display.setHideSymbol(context, it)
                                },
                            )
                            SwitchRow(
                                title = stringResource(R.string.display_hide_hint),
                                checked = hideHint,
                                onCheckedChange = {
                                    hideHint = it
                                    KeyboardManager.Keyboard.Display.setHideHint(context, it)
                                },
                            )
                            Text(
                                text = stringResource(R.string.display_hide_symbol_note),
                                style = MaterialTheme.typography.bodyMedium,
                                color = prismColors.secondaryLabel,
                            )
                            Text(
                                text = stringResource(R.string.display_hide_hint_note),
                                style = MaterialTheme.typography.bodyMedium,
                                color = prismColors.secondaryLabel,
                            )
                            SliderRow(
                                title = stringResource(R.string.key_corner_radius),
                                value = keyRadius,
                                defaultValue = 9f,
                                valueLabel = "${keyRadius.toInt()} dp",
                                range = 0f..32f,
                                onValueChange = {
                                    keyRadius = it
                                    KeyboardManager.Keyboard.KeyRadius.setDp(context, it.toInt())
                                },
                            )
                            SliderRow(
                                title = stringResource(R.string.key_x_gap),
                                value = keyXGap,
                                defaultValue = 4f,
                                valueLabel = "${keyXGap.toInt()} dp",
                                range = 0f..16f,
                                onValueChange = {
                                    keyXGap = it
                                    KeyboardManager.Keyboard.Gap.setHorizontalDp(context, it.toInt())
                                },
                            )
                            SliderRow(
                                title = stringResource(R.string.key_y_gap),
                                value = keyYGap,
                                defaultValue = 3f,
                                valueLabel = "${keyYGap.toInt()} dp",
                                range = 0f..16f,
                                onValueChange = {
                                    keyYGap = it
                                    KeyboardManager.Keyboard.Gap.setVerticalDp(context, it.toInt())
                                },
                            )
                            NavRow(
                                title = stringResource(R.string.shuangpin_hints_title),
                                subtitle = shuangpinEntrySubtitle,
                                onClick = { shuangpinOpen = true },
                            )
                        }
                        KeyboardCategory.LAYOUT -> {
                            SliderRow(
                                title = stringResource(R.string.keyboard_height),
                                value = keyboardHeight,
                                defaultValue = 24f,
                                valueLabel = "${keyboardHeight.toInt()}%",
                                range = 20f..50f,
                                onValueChange = {
                                    keyboardHeight = it
                                    KeyboardManager.Keyboard.setHeightPercent(context, it.toInt())
                                },
                            )
                            SliderRow(
                                title = stringResource(R.string.keyboard_height_landscape),
                                value = keyboardHeightLandscape,
                                defaultValue = 44f,
                                valueLabel = "${keyboardHeightLandscape.toInt()}%",
                                range = 30f..70f,
                                onValueChange = {
                                    keyboardHeightLandscape = it
                                    KeyboardManager.Keyboard.setHeightPercentLandscape(context, it.toInt())
                                },
                            )
                            SliderRow(
                                title = stringResource(R.string.horizontal_padding),
                                value = horizontalPadding,
                                defaultValue = 4f,
                                valueLabel = "${horizontalPadding.toInt()} dp",
                                range = 0f..20f,
                                onValueChange = {
                                    horizontalPadding = it
                                    KeyboardManager.Keyboard.Padding.setHorizontalDp(context, it.toInt())
                                },
                            )
                            SliderRow(
                                title = stringResource(R.string.bottom_padding),
                                value = bottomPadding,
                                defaultValue = 4f,
                                valueLabel = "${bottomPadding.toInt()} dp",
                                range = 0f..40f,
                                onValueChange = {
                                    bottomPadding = it
                                    KeyboardManager.Keyboard.Padding.setBottomDp(context, it.toInt())
                                },
                            )
                            SwitchRow(
                                title = stringResource(R.string.ignore_system_insets),
                                checked = ignoreInsets,
                                onCheckedChange = {
                                    ignoreInsets = it
                                    KeyboardManager.Keyboard.setIgnoreInsets(context, it)
                                },
                            )
                        }
                        KeyboardCategory.BEHAVIOR -> {
                            SwitchRow(
                                title = stringResource(R.string.symbol_pairing),
                                checked = symbolPairingEnabled,
                                onCheckedChange = {
                                    symbolPairingEnabled = it
                                    SymbolPairingPrefs.setEnabled(context, it)
                                },
                            )
                            SwitchRow(
                                title = stringResource(R.string.symbol_pairing_half_width),
                                checked = symbolPairingHalfWidth,
                                onCheckedChange = {
                                    symbolPairingHalfWidth = it
                                    SymbolPairingPrefs.setHalfWidth(context, it)
                                },
                                enabled = symbolPairingEnabled,
                            )
                            SwitchRow(
                                title = stringResource(R.string.symbol_pairing_full_width),
                                checked = symbolPairingFullWidth,
                                onCheckedChange = {
                                    symbolPairingFullWidth = it
                                    SymbolPairingPrefs.setFullWidth(context, it)
                                },
                                enabled = symbolPairingEnabled,
                            )
                            SwitchRow(
                                title = stringResource(R.string.auto_punct),
                                checked = autoPunctEnabled,
                                onCheckedChange = {
                                    autoPunctEnabled = it
                                    AutoPunctPrefs.setEnabled(context, it)
                                },
                            )
                            SwitchRow(
                                title = stringResource(R.string.scheme_keyboard_memory),
                                checked = schemeKeyboardMemoryEnabled,
                                onCheckedChange = {
                                    schemeKeyboardMemoryEnabled = it
                                    KeyboardStateManager.setSchemeKeyboardMemoryEnabled(it)
                                },
                            )
                            NavRow(
                                title = stringResource(R.string.symbol_bar_number_title),
                                onClick = { symbolBarKind = SymbolBarKind.NUMBER },
                                icon = Icons.Outlined.Dialpad,
                            )
                            NavRow(
                                title = stringResource(R.string.symbol_bar_t9_title),
                                onClick = { symbolBarKind = SymbolBarKind.T9 },
                                icon = Icons.Outlined.GridView,
                            )
                        }
                    }
                }
            }
            // 上屏回退（E01，G09）：手势分类下独立一组，总开关＋
            // 单次最多回退滑杆＋说明行；滑杆拖动只改显示，确定才落盘。
            if (open == KeyboardCategory.GESTURE) {
                SettingsGroup(title = stringResource(R.string.commit_rollback_group)) {
                    SwitchRow(
                        title = stringResource(R.string.commit_rollback_enable),
                        checked = commitRollbackEnabled,
                        onCheckedChange = {
                            commitRollbackEnabled = it
                            MergeWiring.setCommitRollbackEnabled(context, it)
                        },
                    )
                    SliderRow(
                        title = stringResource(R.string.commit_rollback_max),
                        value = rollbackMax,
                        defaultValue = 500f,
                        valueLabel = rollbackMaxFormat.format(rollbackMax.toInt()),
                        range = 50f..1000f,
                        steps = 18,
                        enabled = commitRollbackEnabled,
                        onValueChange = { rollbackMax = it },
                        onValueChangeFinished = {
                            val snapped = ((rollbackMax / 50f).roundToInt() * 50)
                                .coerceIn(50, 1000)
                            rollbackMax = snapped.toFloat()
                            MergeWiring.setCommitRollbackMaxCodePoints(context, snapped)
                        },
                    )
                    if (!commitRollbackEnabled) {
                        Text(
                            text = stringResource(R.string.commit_rollback_disabled_reason),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    Text(
                        text = stringResource(
                            R.string.commit_rollback_note,
                            stringResource(R.string.commit_rollback_empty),
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = prismColors.secondaryLabel,
                    )
                }
            }
            // 悬浮与分体（F07，G05）：布局分类下独立一组，悬浮总开关＋
            // 分体三档／单手三档／横屏居中开关；点下立即生效，行副标题同步当前档。
            if (open == KeyboardCategory.LAYOUT) {
                SettingsGroup(title = stringResource(R.string.split_layout_group)) {
                    // 悬浮总开关（原合并页分流）。
                    MergedGateRow(MergeFeatureGate.Feature.FLOATING)
                    NavRow(
                        title = stringResource(R.string.split_activation),
                        subtitle = splitOptions[splitValues.indexOf(splitActivation)],
                        onClick = { showSplitDialog = true },
                    )
                    NavRow(
                        title = stringResource(R.string.one_hand_mode),
                        subtitle = oneHandOptions[oneHandValues.indexOf(oneHandMode)],
                        onClick = { showOneHandDialog = true },
                    )
                    SwitchRow(
                        title = stringResource(R.string.landscape_center),
                        checked = landscapeCentered,
                        onCheckedChange = {
                            landscapeCentered = it
                            MergeWiring.setLandscapeCentered(context, it)
                        },
                    )
                }
            }
            if (showSplitDialog) {
                SingleChoiceDialog(
                    title = stringResource(R.string.split_activation),
                    options = splitOptions,
                    selectedIndex = splitValues.indexOf(splitActivation),
                    onSelect = { index ->
                        val value = splitValues[index]
                        splitActivation = value
                        MergeWiring.setSplitActivation(context, value)
                        showSplitDialog = false
                    },
                    onDismiss = { showSplitDialog = false },
                )
            }
            if (showTopStyleDialog) {
                SingleChoiceDialog(
                    title = stringResource(R.string.keyboard_top_style),
                    options = listOf(
                        stringResource(R.string.keyboard_top_rounded),
                        stringResource(R.string.keyboard_top_square),
                        stringResource(R.string.keyboard_top_soft),
                    ),
                    selectedIndex = KeyboardTopStyle.entries.indexOf(
                        effectState.topStyle(glass = true),
                    ),
                    onSelect = { index ->
                        val style = KeyboardTopStyle.entries[index]
                        KeyEffectPrefs.setTopStyle(context, style)
                        effectState = effectState.copy(
                            roundedTop = style.roundedTop,
                            softTopEdge = style.softTopEdge,
                        )
                        showTopStyleDialog = false
                    },
                    onDismiss = { showTopStyleDialog = false },
                )
            }
            if (showFaceLightDialog) {
                SingleChoiceDialog(
                    title = stringResource(R.string.key_face_light),
                    options = listOf(
                        stringResource(R.string.key_face_light_off),
                        stringResource(R.string.key_face_light_highlight),
                        stringResource(R.string.key_face_light_glow),
                    ),
                    selectedIndex = KeyFaceLight.entries.indexOf(effectState.faceLight),
                    onSelect = { index ->
                        val light = KeyFaceLight.entries[index]
                        KeyEffectPrefs.setFaceLight(context, light)
                        effectState = effectState.copy(
                            highlight = light.highlight,
                            glow = light.glow,
                        )
                        showFaceLightDialog = false
                    },
                    onDismiss = { showFaceLightDialog = false },
                )
            }
            if (showGapStyleDialog) {
                SingleChoiceDialog(
                    title = stringResource(R.string.key_gap_style),
                    options = listOf(
                        stringResource(R.string.key_gap_style_trace),
                        stringResource(R.string.key_gap_style_frame),
                        stringResource(R.string.key_gap_style_diamond),
                    ),
                    selectedIndex = KeyGapLightStyle.entries.indexOf(effectState.gap.style),
                    onSelect = { index ->
                        val gap = effectState.gap.copy(
                            style = KeyGapLightStyle.entries[index],
                        )
                        KeyEffectPrefs.saveGap(context, gap)
                        effectState = effectState.copy(gap = gap)
                        showGapStyleDialog = false
                    },
                    onDismiss = { showGapStyleDialog = false },
                )
            }
            if (showOneHandDialog) {
                SingleChoiceDialog(
                    title = stringResource(R.string.one_hand_mode),
                    options = oneHandOptions,
                    selectedIndex = oneHandValues.indexOf(oneHandMode),
                    onSelect = { index ->
                        val value = oneHandValues[index]
                        oneHandMode = value
                        MergeWiring.setOneHandMode(context, value)
                        showOneHandDialog = false
                    },
                    onDismiss = { showOneHandDialog = false },
                )
            }
    }
}

@Composable
private fun categoryTitle(category: KeyboardCategory): String = when (category) {
    KeyboardCategory.SOUND -> stringResource(R.string.kb_cat_sound)
    KeyboardCategory.HAPTICS -> stringResource(R.string.kb_cat_haptics)
    KeyboardCategory.GESTURE -> stringResource(R.string.kb_cat_gesture)
    KeyboardCategory.DISPLAY -> stringResource(R.string.kb_cat_display)
    KeyboardCategory.LAYOUT -> stringResource(R.string.keyboard_layout)
    KeyboardCategory.BEHAVIOR -> stringResource(R.string.kb_cat_behavior)
}

private fun categoryIcon(category: KeyboardCategory): ImageVector = when (category) {
    KeyboardCategory.SOUND -> Icons.Outlined.VolumeUp
    KeyboardCategory.HAPTICS -> Icons.Outlined.Vibration
    KeyboardCategory.GESTURE -> Icons.Outlined.Gesture
    KeyboardCategory.DISPLAY -> Icons.Outlined.Palette
    KeyboardCategory.LAYOUT -> Icons.Outlined.AspectRatio
    KeyboardCategory.BEHAVIOR -> Icons.Outlined.Tune
}

/** 存储的自定义键音路径是否确为本应用在 filesDir 下创建的文件（皮肤绑定可写任意路径，删除前必须验）。 */
internal fun isAppCustomSoundFile(filesDir: java.io.File, path: String): Boolean {
    if (path.isBlank()) return false
    val file = runCatching { java.io.File(path).canonicalFile }.getOrNull() ?: return false
    val root = runCatching { filesDir.canonicalFile }.getOrNull() ?: return false
    return file.parentFile == root && file.name.startsWith("custom_key_sound.")
}

private fun deleteCustomSoundFile(filesDir: java.io.File, path: String) {
    if (isAppCustomSoundFile(filesDir, path)) runCatching { java.io.File(path).delete() }
}
