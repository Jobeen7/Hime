package com.jobeen.hime.ui.screen

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Gesture
import androidx.compose.material.icons.filled.Style
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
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
import androidx.compose.ui.unit.sp
import com.jobeen.hime.R
import com.jobeen.hime.base.feedback.InputFeedbacks
import com.jobeen.hime.data.manager.KeyboardManager
import com.jobeen.hime.data.merge.MergeFeatureGate
import com.jobeen.hime.data.merge.MergeWiring
import com.jobeen.hime.input.AutoPunctPrefs
import com.jobeen.hime.input.SymbolPairingPrefs
import com.jobeen.hime.ui.screen.ScreenComponent.GroupCard
import com.jobeen.hime.input.keyboard.window.OneHandMode
import com.jobeen.hime.skin.layout.SplitConfiguration
import com.jobeen.hime.ui.screen.ScreenComponent.SettingsGroup
import com.jobeen.hime.ui.screen.ScreenComponent.SingleChoiceDialog
import com.jobeen.hime.ui.screen.ScreenComponent.SliderRow
import com.jobeen.hime.ui.theme.prism.PrismRow
import com.jobeen.hime.ui.theme.prism.PrismSwitch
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
                        .ifEmpty { "bin" }
                }
                val file = java.io.File(context.filesDir, "custom_key_sound.$ext")
                file.writeBytes(out.toByteArray())
                file.absolutePath
            }
        }.getOrNull()
        if (imported != null) {
            val old = customSoundPath
            if (old.isNotEmpty() && old != imported) runCatching { java.io.File(old).delete() }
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
    if (shuangpinOpen) {
        ShuangpinHintsScreen(
            onBack = {
                shuangpinOpen = false
                shuangpinRefresh++
            },
        )
        return
    }

    SettingsPageScaffold(
        title = stringResource(R.string.keyboard_settings),
        onBack = { if (category != null) category = null else onBack() },
    ) {
        val open = category
        if (open == null) {
            GroupCard {
                KeyboardCategory.entries.forEach { cat ->
                    PrismRow(
                        title = categoryTitle(cat),
                        subtitle = categorySubtitle(cat),
                        modifier = Modifier.rowAnchor(categoryTitle(cat)),
                        onClick = { category = cat },
                        leading = {
                            Icon(
                                imageVector = categoryIcon(cat),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp),
                            )
                        },
                    )
                }
            }
            Spacer(Modifier.height(20.dp))
        } else {
            SettingsGroup(title = categoryTitle(open)) {
                when (open) {
                        KeyboardCategory.SOUND -> {
                            val onKeySoundEnabledChange: (Boolean) -> Unit = {
                                keySoundEnabled = it
                                KeyboardManager.Keyboard.Feedback.setSoundEnabled(context, it)
                            }
                            PrismRow(
                                title = stringResource(R.string.key_sound),
                                modifier = Modifier.rowAnchor(stringResource(R.string.key_sound)),
                                onClick = { onKeySoundEnabledChange(!keySoundEnabled) },
                                showChevron = false,
                                trailing = {
                                    PrismSwitch(
                                        checked = keySoundEnabled,
                                        onCheckedChange = onKeySoundEnabledChange,
                                    )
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
                            val onCustomSoundEnabledChange: (Boolean) -> Unit = {
                                customSoundEnabled = it
                                KeyboardManager.Keyboard.Feedback.setCustomSoundEnabled(context, it)
                            }
                            PrismRow(
                                title = stringResource(R.string.key_custom_sound),
                                modifier = Modifier.rowAnchor(stringResource(R.string.key_custom_sound)),
                                onClick = { onCustomSoundEnabledChange(!customSoundEnabled) },
                                showChevron = false,
                                enabled = keySoundEnabled,
                                trailing = {
                                    PrismSwitch(
                                        checked = customSoundEnabled,
                                        onCheckedChange = onCustomSoundEnabledChange,
                                        enabled = keySoundEnabled,
                                    )
                                },
                            )
                            PrismRow(
                                title = stringResource(R.string.key_custom_sound_pick),
                                subtitle = if (customSoundPath.isNotEmpty()) {
                                    java.io.File(customSoundPath).name
                                } else {
                                    stringResource(R.string.key_custom_sound_none)
                                },
                                modifier = Modifier.rowAnchor(stringResource(R.string.key_custom_sound_pick)),
                                showChevron = false,
                                trailing = {
                                    Button(
                                        onClick = { soundPicker.launch(arrayOf("audio/*")) },
                                        enabled = keySoundEnabled && customSoundEnabled,
                                        shape = MaterialTheme.shapes.large,
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                    ) {
                                        Text(
                                            stringResource(R.string.key_custom_sound_pick),
                                            fontSize = 13.sp,
                                            maxLines = 1,
                                        )
                                    }
                                },
                            )
                            if (customSoundPath.isNotEmpty()) {
                                PrismRow(
                                    title = stringResource(R.string.key_custom_sound_clear),
                                    modifier = Modifier.rowAnchor(stringResource(R.string.key_custom_sound_clear)),
                                    showChevron = false,
                                    trailing = {
                                        Button(
                                            onClick = {
                                                runCatching { java.io.File(customSoundPath).delete() }
                                                customSoundPath = ""
                                                KeyboardManager.Keyboard.Feedback.setCustomSoundPath(context, "")
                                            },
                                            shape = MaterialTheme.shapes.large,
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                        ) {
                                            Text(
                                                stringResource(R.string.key_custom_sound_clear),
                                                fontSize = 13.sp,
                                                maxLines = 1,
                                            )
                                        }
                                    },
                                )
                            }
                            PrismRow(
                                title = stringResource(R.string.key_sound_preview),
                                modifier = Modifier.rowAnchor(stringResource(R.string.key_sound_preview)),
                                showChevron = false,
                                trailing = {
                                    Button(
                                        onClick = { InputFeedbacks.previewSoundEffect(context) },
                                        enabled = keySoundEnabled,
                                        shape = MaterialTheme.shapes.large,
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                    ) {
                                        Text(
                                            stringResource(R.string.key_sound_preview),
                                            fontSize = 13.sp,
                                            maxLines = 1,
                                        )
                                    }
                                },
                            )
                            if (customSoundError) {
                                Text(
                                    text = stringResource(R.string.key_custom_sound_error),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                        KeyboardCategory.HAPTICS -> {
                            val onKeyVibrationEnabledChange: (Boolean) -> Unit = {
                                keyVibrationEnabled = it
                                KeyboardManager.Keyboard.Feedback.setVibrationEnabled(context, it)
                            }
                            PrismRow(
                                title = stringResource(R.string.key_vibration),
                                modifier = Modifier.rowAnchor(stringResource(R.string.key_vibration)),
                                onClick = { onKeyVibrationEnabledChange(!keyVibrationEnabled) },
                                showChevron = false,
                                trailing = {
                                    PrismSwitch(
                                        checked = keyVibrationEnabled,
                                        onCheckedChange = onKeyVibrationEnabledChange,
                                    )
                                },
                            )
                            val onVibrationFollowSystemChange: (Boolean) -> Unit = {
                                vibrationFollowSystem = it
                                KeyboardManager.Keyboard.Feedback.setVibrationFollowSystem(context, it)
                            }
                            PrismRow(
                                title = stringResource(R.string.key_vibration_follow_system),
                                modifier = Modifier.rowAnchor(stringResource(R.string.key_vibration_follow_system)),
                                onClick = { onVibrationFollowSystemChange(!vibrationFollowSystem) },
                                showChevron = false,
                                enabled = keyVibrationEnabled,
                                trailing = {
                                    PrismSwitch(
                                        checked = vibrationFollowSystem,
                                        onCheckedChange = onVibrationFollowSystemChange,
                                        enabled = keyVibrationEnabled,
                                    )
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
                            val onReleaseVibrationEnabledChange: (Boolean) -> Unit = {
                                releaseVibrationEnabled = it
                                KeyboardManager.Keyboard.Feedback.setReleaseVibrationEnabled(context, it)
                            }
                            PrismRow(
                                title = stringResource(R.string.key_release_vibration),
                                modifier = Modifier.rowAnchor(stringResource(R.string.key_release_vibration)),
                                onClick = { onReleaseVibrationEnabledChange(!releaseVibrationEnabled) },
                                showChevron = false,
                                enabled = keyVibrationEnabled,
                                trailing = {
                                    PrismSwitch(
                                        checked = releaseVibrationEnabled,
                                        onCheckedChange = onReleaseVibrationEnabledChange,
                                        enabled = keyVibrationEnabled,
                                    )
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
                            val onSpaceCursorDragEnabledChange: (Boolean) -> Unit = {
                                spaceCursorDragEnabled = it
                                MergeWiring.setSpaceCursorDragEnabled(context, it)
                            }
                            PrismRow(
                                title = stringResource(R.string.space_cursor_drag),
                                subtitle = stringResource(R.string.space_cursor_drag_desc),
                                modifier = Modifier.rowAnchor(stringResource(R.string.space_cursor_drag)),
                                onClick = { onSpaceCursorDragEnabledChange(!spaceCursorDragEnabled) },
                                showChevron = false,
                                trailing = {
                                    PrismSwitch(
                                        checked = spaceCursorDragEnabled,
                                        onCheckedChange = onSpaceCursorDragEnabledChange,
                                    )
                                },
                            )
                        }
                        KeyboardCategory.DISPLAY -> {
                            val onMnemonicEnabledChange: (Boolean) -> Unit = {
                                mnemonicEnabled = it
                                KeyboardManager.Keyboard.Mnemonic.setEnabled(context, it)
                            }
                            PrismRow(
                                title = stringResource(R.string.mnemonic_hints),
                                modifier = Modifier.rowAnchor(stringResource(R.string.mnemonic_hints)),
                                onClick = { onMnemonicEnabledChange(!mnemonicEnabled) },
                                showChevron = false,
                                trailing = {
                                    PrismSwitch(
                                        checked = mnemonicEnabled,
                                        onCheckedChange = onMnemonicEnabledChange,
                                    )
                                },
                            )
                            val onDecorationEnabledChange: (Boolean) -> Unit = {
                                decorationEnabled = it
                                KeyboardManager.Keyboard.Decoration.setEnabled(context, it)
                            }
                            PrismRow(
                                title = stringResource(R.string.decoration_effects),
                                modifier = Modifier.rowAnchor(stringResource(R.string.decoration_effects)),
                                onClick = { onDecorationEnabledChange(!decorationEnabled) },
                                showChevron = false,
                                trailing = {
                                    PrismSwitch(
                                        checked = decorationEnabled,
                                        onCheckedChange = onDecorationEnabledChange,
                                    )
                                },
                            )
                            val onRippleEnabledChange: (Boolean) -> Unit = {
                                rippleEnabled = it
                                KeyboardManager.Keyboard.RippleEffect.setEnabled(context, it)
                            }
                            PrismRow(
                                title = stringResource(R.string.key_ripple_effect),
                                modifier = Modifier.rowAnchor(stringResource(R.string.key_ripple_effect)),
                                onClick = { onRippleEnabledChange(!rippleEnabled) },
                                showChevron = false,
                                trailing = {
                                    PrismSwitch(
                                        checked = rippleEnabled,
                                        onCheckedChange = onRippleEnabledChange,
                                    )
                                },
                            )
                            val onKeyBorderEnabledChange: (Boolean) -> Unit = {
                                keyBorderEnabled = it
                                KeyboardManager.Keyboard.KeyBorderStroke.setEnabled(context, it)
                            }
                            PrismRow(
                                title = stringResource(R.string.key_border_show),
                                modifier = Modifier.rowAnchor(stringResource(R.string.key_border_show)),
                                onClick = { onKeyBorderEnabledChange(!keyBorderEnabled) },
                                showChevron = false,
                                trailing = {
                                    PrismSwitch(
                                        checked = keyBorderEnabled,
                                        onCheckedChange = onKeyBorderEnabledChange,
                                    )
                                },
                            )
                            val onExpandBorderChange: (Boolean) -> Unit = {
                                expandBorder = it
                                KeyboardManager.Keyboard.ExpandBorder.setEnabled(context, it)
                            }
                            PrismRow(
                                title = stringResource(R.string.expand_border),
                                modifier = Modifier.rowAnchor(stringResource(R.string.expand_border)),
                                onClick = { onExpandBorderChange(!expandBorder) },
                                showChevron = false,
                                trailing = {
                                    PrismSwitch(
                                        checked = expandBorder,
                                        onCheckedChange = onExpandBorderChange,
                                    )
                                },
                            )
                            val onHideSymbolChange: (Boolean) -> Unit = {
                                hideSymbol = it
                                KeyboardManager.Keyboard.Display.setHideSymbol(context, it)
                            }
                            PrismRow(
                                title = stringResource(R.string.display_hide_symbol),
                                modifier = Modifier.rowAnchor(stringResource(R.string.display_hide_symbol)),
                                onClick = { onHideSymbolChange(!hideSymbol) },
                                showChevron = false,
                                trailing = {
                                    PrismSwitch(
                                        checked = hideSymbol,
                                        onCheckedChange = onHideSymbolChange,
                                    )
                                },
                            )
                            val onHideHintChange: (Boolean) -> Unit = {
                                hideHint = it
                                KeyboardManager.Keyboard.Display.setHideHint(context, it)
                            }
                            PrismRow(
                                title = stringResource(R.string.display_hide_hint),
                                modifier = Modifier.rowAnchor(stringResource(R.string.display_hide_hint)),
                                onClick = { onHideHintChange(!hideHint) },
                                showChevron = false,
                                trailing = {
                                    PrismSwitch(
                                        checked = hideHint,
                                        onCheckedChange = onHideHintChange,
                                    )
                                },
                            )
                            Text(
                                text = stringResource(R.string.display_hide_symbol_note),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = stringResource(R.string.display_hide_hint_note),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                            PrismRow(
                                title = stringResource(R.string.shuangpin_hints_title),
                                subtitle = shuangpinEntrySubtitle,
                                modifier = Modifier.rowAnchor(stringResource(R.string.shuangpin_hints_title)),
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
                            val onIgnoreInsetsChange: (Boolean) -> Unit = {
                                ignoreInsets = it
                                KeyboardManager.Keyboard.setIgnoreInsets(context, it)
                            }
                            PrismRow(
                                title = stringResource(R.string.ignore_system_insets),
                                modifier = Modifier.rowAnchor(stringResource(R.string.ignore_system_insets)),
                                onClick = { onIgnoreInsetsChange(!ignoreInsets) },
                                showChevron = false,
                                trailing = {
                                    PrismSwitch(
                                        checked = ignoreInsets,
                                        onCheckedChange = onIgnoreInsetsChange,
                                    )
                                },
                            )
                        }
                        KeyboardCategory.BEHAVIOR -> {
                            val onSymbolPairingEnabledChange: (Boolean) -> Unit = {
                                symbolPairingEnabled = it
                                SymbolPairingPrefs.setEnabled(context, it)
                            }
                            PrismRow(
                                title = stringResource(R.string.symbol_pairing),
                                subtitle = stringResource(R.string.symbol_pairing_desc),
                                modifier = Modifier.rowAnchor(stringResource(R.string.symbol_pairing)),
                                onClick = { onSymbolPairingEnabledChange(!symbolPairingEnabled) },
                                showChevron = false,
                                trailing = {
                                    PrismSwitch(
                                        checked = symbolPairingEnabled,
                                        onCheckedChange = onSymbolPairingEnabledChange,
                                    )
                                },
                            )
                            val onSymbolPairingHalfWidthChange: (Boolean) -> Unit = {
                                symbolPairingHalfWidth = it
                                SymbolPairingPrefs.setHalfWidth(context, it)
                            }
                            PrismRow(
                                title = stringResource(R.string.symbol_pairing_half_width),
                                subtitle = stringResource(R.string.symbol_pairing_half_width_desc),
                                modifier = Modifier.rowAnchor(stringResource(R.string.symbol_pairing_half_width)),
                                onClick = { onSymbolPairingHalfWidthChange(!symbolPairingHalfWidth) },
                                showChevron = false,
                                enabled = symbolPairingEnabled,
                                trailing = {
                                    PrismSwitch(
                                        checked = symbolPairingHalfWidth,
                                        onCheckedChange = onSymbolPairingHalfWidthChange,
                                        enabled = symbolPairingEnabled,
                                    )
                                },
                            )
                            val onSymbolPairingFullWidthChange: (Boolean) -> Unit = {
                                symbolPairingFullWidth = it
                                SymbolPairingPrefs.setFullWidth(context, it)
                            }
                            PrismRow(
                                title = stringResource(R.string.symbol_pairing_full_width),
                                subtitle = stringResource(R.string.symbol_pairing_full_width_desc),
                                modifier = Modifier.rowAnchor(stringResource(R.string.symbol_pairing_full_width)),
                                onClick = { onSymbolPairingFullWidthChange(!symbolPairingFullWidth) },
                                showChevron = false,
                                enabled = symbolPairingEnabled,
                                trailing = {
                                    PrismSwitch(
                                        checked = symbolPairingFullWidth,
                                        onCheckedChange = onSymbolPairingFullWidthChange,
                                        enabled = symbolPairingEnabled,
                                    )
                                },
                            )
                            val onAutoPunctEnabledChange: (Boolean) -> Unit = {
                                autoPunctEnabled = it
                                AutoPunctPrefs.setEnabled(context, it)
                            }
                            PrismRow(
                                title = stringResource(R.string.auto_punct),
                                subtitle = stringResource(R.string.auto_punct_desc),
                                modifier = Modifier.rowAnchor(stringResource(R.string.auto_punct)),
                                onClick = { onAutoPunctEnabledChange(!autoPunctEnabled) },
                                showChevron = false,
                                trailing = {
                                    PrismSwitch(
                                        checked = autoPunctEnabled,
                                        onCheckedChange = onAutoPunctEnabledChange,
                                    )
                                },
                            )
                        }
                    }
                }
            }
            // 上屏回退（E01，G09）：手势分类下独立一组，总开关＋
            // 单次最多回退滑杆＋说明行；滑杆拖动只改显示，确定才落盘。
            if (open == KeyboardCategory.GESTURE) {
                SettingsGroup(title = stringResource(R.string.commit_rollback_group)) {
                    val onCommitRollbackEnabledChange: (Boolean) -> Unit = {
                        commitRollbackEnabled = it
                        MergeWiring.setCommitRollbackEnabled(context, it)
                    }
                    PrismRow(
                        title = stringResource(R.string.commit_rollback_enable),
                        subtitle = stringResource(R.string.commit_rollback_enable_desc),
                        modifier = Modifier.rowAnchor(stringResource(R.string.commit_rollback_enable)),
                        onClick = { onCommitRollbackEnabledChange(!commitRollbackEnabled) },
                        showChevron = false,
                        trailing = {
                            PrismSwitch(
                                checked = commitRollbackEnabled,
                                onCheckedChange = onCommitRollbackEnabledChange,
                            )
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
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            // 悬浮与分体（F07，G05）：布局分类下独立一组，悬浮总开关＋
            // 分体三档／单手三档／横屏居中开关；点下立即生效，行副标题同步当前档。
            if (open == KeyboardCategory.LAYOUT) {
                SettingsGroup(title = stringResource(R.string.split_layout_group)) {
                    // 悬浮总开关（原合并页分流）。
                    MergedGateRow(MergeFeatureGate.Feature.FLOATING)
                    PrismRow(
                        title = stringResource(R.string.split_activation),
                        subtitle = splitOptions[splitValues.indexOf(splitActivation)],
                        modifier = Modifier.rowAnchor(stringResource(R.string.split_activation)),
                        onClick = { showSplitDialog = true },
                    )
                    PrismRow(
                        title = stringResource(R.string.one_hand_mode),
                        subtitle = oneHandOptions[oneHandValues.indexOf(oneHandMode)],
                        modifier = Modifier.rowAnchor(stringResource(R.string.one_hand_mode)),
                        onClick = { showOneHandDialog = true },
                    )
                    val onLandscapeCenteredChange: (Boolean) -> Unit = {
                        landscapeCentered = it
                        MergeWiring.setLandscapeCentered(context, it)
                    }
                    PrismRow(
                        title = stringResource(R.string.landscape_center),
                        subtitle = stringResource(R.string.landscape_center_desc),
                        modifier = Modifier.rowAnchor(stringResource(R.string.landscape_center)),
                        onClick = { onLandscapeCenteredChange(!landscapeCentered) },
                        showChevron = false,
                        trailing = {
                            PrismSwitch(
                                checked = landscapeCentered,
                                onCheckedChange = onLandscapeCenteredChange,
                            )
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

@Composable
private fun categorySubtitle(category: KeyboardCategory): String = when (category) {
    KeyboardCategory.SOUND -> stringResource(R.string.kb_cat_sound_desc)
    KeyboardCategory.HAPTICS -> stringResource(R.string.kb_cat_haptics_desc)
    KeyboardCategory.GESTURE -> stringResource(R.string.kb_cat_gesture_desc)
    KeyboardCategory.DISPLAY -> stringResource(R.string.kb_cat_display_desc)
    KeyboardCategory.LAYOUT -> stringResource(R.string.kb_cat_layout_desc)
    KeyboardCategory.BEHAVIOR -> stringResource(R.string.kb_cat_behavior_desc)
}

private fun categoryIcon(category: KeyboardCategory): ImageVector = when (category) {
    KeyboardCategory.SOUND -> Icons.Filled.VolumeUp
    KeyboardCategory.HAPTICS -> Icons.Filled.Vibration
    KeyboardCategory.GESTURE -> Icons.Filled.Gesture
    KeyboardCategory.DISPLAY -> Icons.Filled.Style
    KeyboardCategory.LAYOUT -> Icons.Filled.AspectRatio
    KeyboardCategory.BEHAVIOR -> Icons.Filled.Tune
}
