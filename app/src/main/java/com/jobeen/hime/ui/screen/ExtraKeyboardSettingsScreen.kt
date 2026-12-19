// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.jobeen.hime.R
import com.jobeen.hime.data.manager.KeyboardManager
import com.jobeen.hime.data.merge.MergeWiring
import com.jobeen.hime.input.keyboard.window.KeyboardStateManager
import com.jobeen.hime.input.keyboard.window.OneHandMode
import com.jobeen.hime.skin.effects.KeyEffectPrefs
import com.jobeen.hime.skin.effects.KeyFaceLight
import com.jobeen.hime.skin.effects.KeyGapEvent
import com.jobeen.hime.skin.effects.KeyGapLightStyle
import com.jobeen.hime.skin.layout.SplitConfiguration
import com.jobeen.hime.ui.theme.prism.PrismHairline
import com.jobeen.hime.ui.theme.prism.prismColors
import com.jobeen.hime.ui.theme.prism.prismType

/**
 * 更多键盘设置（Hime 独有功能的统一入口，按外部皮肤设置页视觉语言分组）：
 * 按键显示（装饰/助记/符号提示隐藏/波纹/边框/圆角/键面光效/键缝动效/顶部样式）／
 * 键盘布局（分体/单手/横屏居中/按方案记忆/键距/高度/边距/忽略安全区）／
 * 手势与输入（滑行步长/长按/连发/双击超时/空格移光标/上屏回退）。
 */
@Composable
fun ExtraKeyboardSettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var subPage by rememberSaveable { mutableStateOf<String?>(null) }

    if (subPage == "gap") {
        BackHandler { subPage = null }
        KeyGapLightScreen(onBack = { subPage = null })
        return
    }
    if (subPage == "shuangpin") {
        ShuangpinHintsScreen(onBack = { subPage = null })
        return
    }

    // ---- 按键显示 ----
    var decoration by remember { mutableStateOf(KeyboardManager.Keyboard.Decoration.isEnabled(context)) }
    var mnemonic by remember { mutableStateOf(KeyboardManager.Keyboard.Mnemonic.isEnabled(context)) }
    var hideSymbol by remember { mutableStateOf(KeyboardManager.Keyboard.Display.isHideSymbol(context)) }
    var hideHint by remember { mutableStateOf(KeyboardManager.Keyboard.Display.isHideHint(context)) }
    var ripple by remember { mutableStateOf(KeyboardManager.Keyboard.RippleEffect.isEnabled(context)) }
    var borderStroke by remember { mutableStateOf(KeyboardManager.Keyboard.KeyBorderStroke.isEnabled(context)) }
    var borderOutline by remember { mutableStateOf(KeyboardManager.Keyboard.KeyBorderOutline.isEnabled(context)) }
    var expandBorder by remember { mutableStateOf(KeyboardManager.Keyboard.ExpandBorder.isEnabled(context)) }
    var keyRadius by remember { mutableFloatStateOf(KeyboardManager.Keyboard.KeyRadius.getDp(context).toFloat()) }
    var effectState by remember { mutableStateOf(KeyEffectPrefs.load(context)) }
    var faceLight by remember { mutableStateOf(effectState.faceLight) }
    var topStyle by remember { mutableStateOf(effectState.topStyle(glass = true)) }
    var capAnimation by remember { mutableStateOf(effectState.animation) }

    // ---- 键盘布局 ----
    var splitActivation by remember {
        mutableStateOf(MergeWiring.splitConfiguration(context).activation)
    }
    var oneHand by remember { mutableStateOf(MergeWiring.oneHandMode(context)) }
    var landscapeCenter by remember { mutableStateOf(MergeWiring.isLandscapeCentered(context)) }
    var schemeMemory by remember { mutableStateOf(KeyboardStateManager.isSchemeKeyboardMemoryEnabled()) }
    var gapX by remember { mutableFloatStateOf(KeyboardManager.Keyboard.Gap.getHorizontalDp(context).toFloat()) }
    var gapY by remember { mutableFloatStateOf(KeyboardManager.Keyboard.Gap.getVerticalDp(context).toFloat()) }
    var heightLandscape by remember {
        mutableFloatStateOf(KeyboardManager.Keyboard.getHeightPercentLandscape(context).toFloat())
    }
    var paddingH by remember { mutableFloatStateOf(KeyboardManager.Keyboard.Padding.getHorizontalDp(context).toFloat()) }
    var paddingB by remember { mutableFloatStateOf(KeyboardManager.Keyboard.Padding.getBottomDp(context).toFloat()) }
    var ignoreInsets by remember { mutableStateOf(KeyboardManager.Keyboard.getIgnoreInsets(context)) }

    // ---- 手势与输入 ----
    var slideStep by remember {
        mutableFloatStateOf(KeyboardManager.Keyboard.Gesture.getSlideStepChars(context).toFloat())
    }
    var longPress by remember {
        mutableFloatStateOf(KeyboardManager.Keyboard.Gesture.getLongPressTimeoutMs(context).toFloat())
    }
    var repeatInterval by remember {
        mutableFloatStateOf(KeyboardManager.Keyboard.Gesture.getRepeatIntervalMs(context).toFloat())
    }
    var doubleTap by remember {
        mutableFloatStateOf(KeyboardManager.Keyboard.Gesture.getDoubleTapTimeoutMs(context).toFloat())
    }
    var spaceCursor by remember { mutableStateOf(MergeWiring.isSpaceCursorDragEnabled(context)) }
    var commitRollback by remember { mutableStateOf(MergeWiring.isCommitRollbackEnabled(context)) }
    var rollbackMax by remember {
        mutableFloatStateOf(MergeWiring.commitRollbackMaxCodePoints(context).toFloat())
    }

    val splitLabels = listOf(
        stringResource(R.string.split_activation_auto),
        stringResource(R.string.split_activation_on),
        stringResource(R.string.split_activation_off),
    )
    val oneHandLabels = listOf(
        stringResource(R.string.one_hand_off),
        stringResource(R.string.one_hand_left),
        stringResource(R.string.one_hand_right),
    )
    val faceLightLabels = listOf(
        stringResource(R.string.key_face_light_off),
        stringResource(R.string.key_face_light_highlight),
        stringResource(R.string.key_face_light_glow),
    )
    val topStyleLabels = listOf(
        stringResource(R.string.keyboard_top_rounded),
        stringResource(R.string.keyboard_top_square),
        stringResource(R.string.keyboard_top_soft),
    )

    SettingsPageScaffold(
        title = stringResource(R.string.kb_extra_title),
        onBack = onBack,
    ) {
        // ================= 按键显示 =================
        HcCard {
            HcHeaderRow(title = stringResource(R.string.kb_extra_display))
            HcSwitchRow(
                title = stringResource(R.string.decoration_effects),
                checked = decoration,
                onCheckedChange = {
                    decoration = it
                    KeyboardManager.Keyboard.Decoration.setEnabled(context, it)
                },
            )
            HcSwitchRow(
                title = stringResource(R.string.mnemonic_hints),
                checked = mnemonic,
                onCheckedChange = {
                    mnemonic = it
                    KeyboardManager.Keyboard.Mnemonic.setEnabled(context, it)
                },
            )
            HcSwitchRow(
                title = stringResource(R.string.display_hide_symbol),
                checked = hideSymbol,
                onCheckedChange = {
                    hideSymbol = it
                    KeyboardManager.Keyboard.Display.setHideSymbol(context, it)
                },
            )
            HcSwitchRow(
                title = stringResource(R.string.display_hide_hint),
                checked = hideHint,
                onCheckedChange = {
                    hideHint = it
                    KeyboardManager.Keyboard.Display.setHideHint(context, it)
                },
            )
            HcSwitchRow(
                title = stringResource(R.string.key_ripple_effect),
                checked = ripple,
                onCheckedChange = {
                    ripple = it
                    KeyboardManager.Keyboard.RippleEffect.setEnabled(context, it)
                },
            )
            HcSwitchRow(
                title = stringResource(R.string.key_border_show),
                checked = borderStroke,
                onCheckedChange = {
                    borderStroke = it
                    KeyboardManager.Keyboard.KeyBorderStroke.setEnabled(context, it)
                },
            )
            HcSwitchRow(
                title = stringResource(R.string.key_border_outline),
                checked = borderOutline,
                onCheckedChange = {
                    borderOutline = it
                    KeyboardManager.Keyboard.KeyBorderOutline.setEnabled(context, it)
                },
            )
            HcSwitchRow(
                title = stringResource(R.string.expand_border),
                checked = expandBorder,
                onCheckedChange = {
                    expandBorder = it
                    KeyboardManager.Keyboard.ExpandBorder.setEnabled(context, it)
                },
            )
            HcSliderBlock(
                title = "${stringResource(R.string.key_corner_radius)} · ${keyRadius.toInt()}dp",
                value = keyRadius,
                range = 0f..24f,
                steps = 11,
                startLabel = "",
                endLabel = "",
                onValueChange = {
                    keyRadius = it
                    KeyboardManager.Keyboard.KeyRadius.setDp(context, it.toInt())
                },
            )
            HcOptionRow(
                title = stringResource(R.string.key_face_light),
                value = faceLightLabels.getOrElse(faceLight.ordinal) { faceLightLabels[0] },
                onClick = {
                    val next = KeyFaceLight.entries[(faceLight.ordinal + 1) % KeyFaceLight.entries.size]
                    faceLight = next
                    KeyEffectPrefs.setFaceLight(context, next)
                    effectState = KeyEffectPrefs.load(context)
                },
            )
            HcSwitchRow(
                title = stringResource(R.string.key_cap_animation),
                checked = capAnimation,
                onCheckedChange = {
                    capAnimation = it
                    KeyEffectPrefs.setAnimation(context, it)
                },
            )
            HcOptionRow(
                title = stringResource(R.string.keyboard_top_style),
                value = topStyleLabels.getOrElse(topStyle.ordinal) { topStyleLabels[0] },
                onClick = {
                    val next = com.jobeen.hime.skin.effects.KeyboardTopStyle.entries[
                        (topStyle.ordinal + 1) % com.jobeen.hime.skin.effects.KeyboardTopStyle.entries.size
                    ]
                    topStyle = next
                    KeyEffectPrefs.setTopStyle(context, next)
                },
            )
            PrismHairline()
            HcOptionRow(
                title = stringResource(R.string.key_gap_light),
                value = stringResource(R.string.input_behavior_settings),
                valueColor = prismeAccent(),
                onClick = { subPage = "gap" },
            )
        }
        Spacer(Modifier.height(14.dp))

        // ================= 键盘布局 =================
        HcCard {
            HcHeaderRow(title = stringResource(R.string.kb_extra_layout))
            HcOptionRow(
                title = stringResource(R.string.split_activation),
                value = when (splitActivation) {
                    SplitConfiguration.Activation.AUTOMATIC -> splitLabels[0]
                    SplitConfiguration.Activation.ALWAYS -> splitLabels[1]
                    SplitConfiguration.Activation.OFF -> splitLabels[2]
                },
                onClick = {
                    val next = when (splitActivation) {
                        SplitConfiguration.Activation.AUTOMATIC -> SplitConfiguration.Activation.ALWAYS
                        SplitConfiguration.Activation.ALWAYS -> SplitConfiguration.Activation.OFF
                        SplitConfiguration.Activation.OFF -> SplitConfiguration.Activation.AUTOMATIC
                    }
                    splitActivation = next
                    MergeWiring.setSplitActivation(context, next)
                },
            )
            HcOptionRow(
                title = stringResource(R.string.one_hand_mode),
                value = oneHandLabels.getOrElse(oneHand.ordinal) { oneHandLabels[0] },
                onClick = {
                    val next = OneHandMode.entries[(oneHand.ordinal + 1) % OneHandMode.entries.size]
                    oneHand = next
                    MergeWiring.setOneHandMode(context, next)
                },
            )
            HcSwitchRow(
                title = stringResource(R.string.landscape_center),
                subtitle = stringResource(R.string.landscape_center_desc),
                checked = landscapeCenter,
                onCheckedChange = {
                    landscapeCenter = it
                    MergeWiring.setLandscapeCentered(context, it)
                },
            )
            HcSwitchRow(
                title = stringResource(R.string.scheme_keyboard_memory),
                checked = schemeMemory,
                onCheckedChange = {
                    schemeMemory = it
                    KeyboardStateManager.setSchemeKeyboardMemoryEnabled(it)
                },
            )
            HcSliderBlock(
                title = "${stringResource(R.string.key_x_gap)} · ${gapX.toInt()}dp",
                value = gapX,
                range = 0f..20f,
                steps = 19,
                startLabel = "",
                endLabel = "",
                onValueChange = {
                    gapX = it
                    KeyboardManager.Keyboard.Gap.setHorizontalDp(context, it.toInt())
                },
            )
            HcSliderBlock(
                title = "${stringResource(R.string.key_y_gap)} · ${gapY.toInt()}dp",
                value = gapY,
                range = 0f..20f,
                steps = 19,
                startLabel = "",
                endLabel = "",
                onValueChange = {
                    gapY = it
                    KeyboardManager.Keyboard.Gap.setVerticalDp(context, it.toInt())
                },
            )
            HcSliderBlock(
                title = "${stringResource(R.string.keyboard_height_landscape)} · ${heightLandscape.toInt()}%",
                value = heightLandscape,
                range = 30f..70f,
                steps = 39,
                startLabel = "",
                endLabel = "",
                onValueChange = {
                    heightLandscape = it
                    KeyboardManager.Keyboard.setHeightPercentLandscape(context, it.toInt())
                },
            )
            HcSliderBlock(
                title = "${stringResource(R.string.horizontal_padding)} · ${paddingH.toInt()}dp",
                value = paddingH,
                range = 0f..24f,
                steps = 23,
                startLabel = "",
                endLabel = "",
                onValueChange = {
                    paddingH = it
                    KeyboardManager.Keyboard.Padding.setHorizontalDp(context, it.toInt())
                },
            )
            HcSliderBlock(
                title = "${stringResource(R.string.bottom_padding)} · ${paddingB.toInt()}dp",
                value = paddingB,
                range = 0f..40f,
                steps = 39,
                startLabel = "",
                endLabel = "",
                onValueChange = {
                    paddingB = it
                    KeyboardManager.Keyboard.Padding.setBottomDp(context, it.toInt())
                },
            )
            HcSwitchRow(
                title = stringResource(R.string.ignore_system_insets),
                checked = ignoreInsets,
                onCheckedChange = {
                    ignoreInsets = it
                    KeyboardManager.Keyboard.setIgnoreInsets(context, it)
                },
            )
        }
        Spacer(Modifier.height(14.dp))

        // ================= 手势与输入 =================
        HcCard {
            HcHeaderRow(title = stringResource(R.string.kb_extra_gesture))
            HcSliderBlock(
                title = "${stringResource(R.string.gesture_slide_step)} · ${slideStep.toInt()}",
                value = slideStep,
                range = 1f..5f,
                steps = 3,
                startLabel = "",
                endLabel = "",
                onValueChange = {
                    slideStep = it
                    KeyboardManager.Keyboard.Gesture.setSlideStepChars(context, it.toInt())
                },
            )
            HcSliderBlock(
                title = "${stringResource(R.string.gesture_long_press_timeout)} · ${longPress.toInt()} ms",
                value = longPress,
                range = 100f..1000f,
                steps = 17,
                startLabel = "",
                endLabel = "",
                onValueChange = {
                    longPress = it
                    KeyboardManager.Keyboard.Gesture.setLongPressTimeoutMs(context, it.toInt())
                },
            )
            HcSliderBlock(
                title = "${stringResource(R.string.gesture_repeat_interval)} · ${repeatInterval.toInt()} ms",
                value = repeatInterval,
                range = 50f..500f,
                steps = 17,
                startLabel = "",
                endLabel = "",
                onValueChange = {
                    repeatInterval = it
                    KeyboardManager.Keyboard.Gesture.setRepeatIntervalMs(context, it.toInt())
                },
            )
            HcSliderBlock(
                title = "${stringResource(R.string.gesture_double_tap_timeout)} · ${doubleTap.toInt()} ms",
                value = doubleTap,
                range = 100f..1000f,
                steps = 17,
                startLabel = "",
                endLabel = "",
                onValueChange = {
                    doubleTap = it
                    KeyboardManager.Keyboard.Gesture.setDoubleTapTimeoutMs(context, it.toInt())
                },
            )
            HcSwitchRow(
                title = stringResource(R.string.space_cursor_drag),
                checked = spaceCursor,
                onCheckedChange = {
                    spaceCursor = it
                    MergeWiring.setSpaceCursorDragEnabled(context, it)
                },
            )
            HcSwitchRow(
                title = stringResource(R.string.commit_rollback_enable),
                subtitle = stringResource(R.string.commit_rollback_enable_desc),
                checked = commitRollback,
                onCheckedChange = {
                    commitRollback = it
                    MergeWiring.setCommitRollbackEnabled(context, it)
                },
            )
            HcSliderBlock(
                title = "${stringResource(R.string.commit_rollback_max)} · ${rollbackMax.toInt()}",
                value = rollbackMax,
                range = 50f..1000f,
                steps = 18,
                startLabel = "",
                endLabel = "",
                onValueChange = {
                    rollbackMax = it
                    MergeWiring.setCommitRollbackMaxCodePoints(context, it.toInt())
                },
            )
            PrismHairline()
            HcOptionRow(
                title = stringResource(R.string.shuangpin_hints_title),
                value = stringResource(R.string.input_behavior_settings),
                valueColor = prismeAccent(),
                onClick = { subPage = "shuangpin" },
            )
        }
        Spacer(Modifier.height(20.dp))
    }
}

@Composable
private fun prismeAccent() = androidx.compose.material3.MaterialTheme.colorScheme.primary

/** 行内下拉选项：标题＋右侧当前值（强调色可指定，用于「设置」入口）。 */
@Composable
private fun HcOptionRow(
    title: String,
    value: String,
    onClick: () -> Unit,
    valueColor: androidx.compose.ui.graphics.Color = prismColors.secondaryLabel,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .rowAnchor(title)
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = prismType.callout,
            color = prismColors.label,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = value,
            style = prismType.subheadline,
            color = valueColor,
        )
    }
}

/** 键缝动效子页：总开关／样式／速度・范围・线宽・亮度・拖尾・层数／七种触发开关。 */
@Composable
private fun KeyGapLightScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var config by remember { mutableStateOf(KeyEffectPrefs.load(context).gap) }
    fun save(next: com.jobeen.hime.skin.effects.KeyGapLightConfig) {
        config = next
        KeyEffectPrefs.saveGap(context, next)
    }
    val styleLabels = listOf(
        stringResource(R.string.key_gap_style_trace),
        stringResource(R.string.key_gap_style_frame),
        stringResource(R.string.key_gap_style_diamond),
    )

    SettingsPageScaffold(
        title = stringResource(R.string.key_gap_light),
        onBack = onBack,
    ) {
        HcCard {
            HcSwitchRow(
                title = stringResource(R.string.key_gap_light),
                checked = config.enabled,
                onCheckedChange = { save(config.copy(enabled = it)) },
            )
            HcOptionRow(
                title = stringResource(R.string.key_gap_style),
                value = styleLabels.getOrElse(config.style.ordinal) { styleLabels[0] },
                onClick = {
                    val next = KeyGapLightStyle.entries[
                        (config.style.ordinal + 1) % KeyGapLightStyle.entries.size
                    ]
                    save(config.copy(style = next))
                },
            )
            HcSliderBlock(
                title = "${stringResource(R.string.key_gap_speed)} · ${"%.2f".format(config.speed)}",
                value = config.speed,
                range = KeyEffectPrefs.SPEED_RANGE.start..KeyEffectPrefs.SPEED_RANGE.endInclusive,
                steps = 14,
                startLabel = "慢",
                endLabel = "快",
                onValueChange = { save(config.copy(speed = it)) },
            )
            HcSliderBlock(
                title = "${stringResource(R.string.key_gap_reach)} · ${"%.1f".format(config.reach)}",
                value = config.reach,
                range = KeyEffectPrefs.REACH_RANGE.start..KeyEffectPrefs.REACH_RANGE.endInclusive,
                steps = 14,
                startLabel = "",
                endLabel = "",
                onValueChange = { save(config.copy(reach = it)) },
            )
            HcSliderBlock(
                title = "${stringResource(R.string.key_gap_width)} · ${"%.1f".format(config.widthDp)}dp",
                value = config.widthDp,
                range = KeyEffectPrefs.WIDTH_RANGE.start..KeyEffectPrefs.WIDTH_RANGE.endInclusive,
                steps = 14,
                startLabel = "",
                endLabel = "",
                onValueChange = { save(config.copy(widthDp = it)) },
            )
            HcSliderBlock(
                title = "${stringResource(R.string.key_gap_brightness)} · ${"%.2f".format(config.brightness)}",
                value = config.brightness,
                range = KeyEffectPrefs.BRIGHTNESS_RANGE.start..KeyEffectPrefs.BRIGHTNESS_RANGE.endInclusive,
                steps = 13,
                startLabel = "",
                endLabel = "",
                onValueChange = { save(config.copy(brightness = it)) },
            )
            HcSliderBlock(
                title = "${stringResource(R.string.key_gap_tail)} · ${"%.2f".format(config.tail)}",
                value = config.tail,
                range = KeyEffectPrefs.TAIL_RANGE.start..KeyEffectPrefs.TAIL_RANGE.endInclusive,
                steps = 9,
                startLabel = "",
                endLabel = "",
                onValueChange = { save(config.copy(tail = it)) },
            )
            HcSliderBlock(
                title = "${stringResource(R.string.key_gap_layers)} · ${config.layers}",
                value = config.layers.toFloat(),
                range = 1f..3f,
                steps = 1,
                startLabel = "",
                endLabel = "",
                onValueChange = { save(config.copy(layers = it.toInt().coerceIn(1, 3))) },
            )
        }
        Spacer(Modifier.height(14.dp))
        HcCard {
            HcHeaderRow(title = stringResource(R.string.kb_extra_gap_events))
            HcSwitchRow(
                title = stringResource(R.string.key_gap_event_typing),
                checked = config.typing,
                onCheckedChange = { KeyEffectPrefs.setGapEvent(context, KeyGapEvent.TYPING, it); config = config.copy(typing = it) },
            )
            HcSwitchRow(
                title = stringResource(R.string.key_gap_event_delete),
                checked = config.delete,
                onCheckedChange = { KeyEffectPrefs.setGapEvent(context, KeyGapEvent.DELETE, it); config = config.copy(delete = it) },
            )
            HcSwitchRow(
                title = stringResource(R.string.key_gap_event_commit),
                checked = config.commit,
                onCheckedChange = { KeyEffectPrefs.setGapEvent(context, KeyGapEvent.COMMIT, it); config = config.copy(commit = it) },
            )
            HcSwitchRow(
                title = stringResource(R.string.key_gap_event_switch),
                checked = config.switch,
                onCheckedChange = { KeyEffectPrefs.setGapEvent(context, KeyGapEvent.SWITCH, it); config = config.copy(switch = it) },
            )
            HcSwitchRow(
                title = stringResource(R.string.key_gap_event_hold),
                checked = config.hold,
                onCheckedChange = { KeyEffectPrefs.setGapEvent(context, KeyGapEvent.HOLD, it); config = config.copy(hold = it) },
            )
            HcSwitchRow(
                title = stringResource(R.string.key_gap_event_space),
                checked = config.space,
                onCheckedChange = { KeyEffectPrefs.setGapEvent(context, KeyGapEvent.SPACE, it); config = config.copy(space = it) },
            )
            HcSwitchRow(
                title = stringResource(R.string.key_gap_event_voice),
                checked = config.voice,
                onCheckedChange = { KeyEffectPrefs.setGapEvent(context, KeyGapEvent.VOICE, it); config = config.copy(voice = it) },
            )
        }
        Spacer(Modifier.height(20.dp))
    }
}
