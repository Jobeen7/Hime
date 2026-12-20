// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.jobeen.hime.R
import com.jobeen.hime.data.manager.CandidateManager
import com.jobeen.hime.data.manager.KeyboardManager
import com.jobeen.hime.input.KeyboardPagePrefs
import com.jobeen.hime.ui.theme.prism.prismColors
import com.jobeen.hime.ui.theme.prism.prismType

/**
 * 键盘设置页（按外部皮肤「键盘设置」长页 1:1 重画）：
 * 候选文字卡（重置＋预览＋预编辑字符/候选索引/候选 Comment/候选字滑块＋候选文字间距步进器）／
 * 内嵌输入模式（双栏预览）／候选字显示模式（水平/纵向双栏预览）／
 * 候选字分页模式（候选栏预览）／脱字符（‸）（双栏预览）／
 * 划动调整预编辑光标位置（候选栏预览）／
 * 按键气泡・Shift 状态锁定・键盘高度设置・滑动参数设置・键盘日志（独立单行卡）。
 */
@Composable
fun KeyboardSettingsScreen(onBack: () -> Unit, initialCategory: String? = null) {
    val context = LocalContext.current
    var showIndex by remember { mutableStateOf(CandidateManager.isShowIndex(context)) }
    var showComment by remember { mutableStateOf(CandidateManager.isShowComment(context)) }
    var inlineInputMode by remember { mutableStateOf(CandidateManager.isInlineInputModeEnabled(context)) }
    var spacing by remember {
        mutableFloatStateOf(
            CandidateManager.getCandidateSpacingDp(context)
                ?: CandidateManager.CANDIDATE_SPACING_BAR_DEFAULT_DP,
        )
    }
    var candidateScale by remember { mutableFloatStateOf(CandidateManager.getCandidateScale(context)) }
    var swipePaging by remember { mutableStateOf(CandidateManager.isSwipePagingEnabled(context)) }
    var preeditPercent by remember { mutableIntStateOf(KeyboardPagePrefs.preeditFontPercent(context)) }
    var indexPercent by remember { mutableIntStateOf(KeyboardPagePrefs.indexFontPercent(context)) }
    var commentPercent by remember { mutableIntStateOf(KeyboardPagePrefs.commentFontPercent(context)) }
    var displayVertical by remember { mutableStateOf(KeyboardPagePrefs.isDisplayVertical(context)) }
    var caretEnabled by remember { mutableStateOf(KeyboardPagePrefs.isCaretEnabled(context)) }
    var swipePreeditCursor by remember {
        mutableStateOf(KeyboardPagePrefs.isSwipePreeditCursorEnabled(context))
    }
    var keyBubble by remember { mutableStateOf(KeyboardPagePrefs.isKeyBubbleEnabled(context)) }
    var shiftLock by remember { mutableStateOf(KeyboardPagePrefs.isShiftLockEnabled(context)) }
    var keyboardLog by remember { mutableStateOf(KeyboardPagePrefs.isKeyboardLogEnabled(context)) }
    var keyboardHeight by remember {
        mutableIntStateOf(KeyboardManager.Keyboard.getHeightPercent(context))
    }
    var swipePage by rememberSaveable { mutableStateOf(false) }
    var showHeightDialog by remember { mutableStateOf(false) }

    if (swipePage) {
        BackHandler { swipePage = false }
        SwipeParamsScreen(onBack = { swipePage = false })
        return
    }

    val preeditPreview = stringResource(R.string.kb_page_preview_preedit)
    val noCaretPreview = stringResource(R.string.kb_page_preview_no_caret)
    val candidateText = stringResource(R.string.kb_page_preview_candidate)
    val onLabel = stringResource(R.string.kb_page_on)
    val offLabel = stringResource(R.string.kb_page_off)
    val horizontalLabel = stringResource(R.string.kb_page_display_horizontal)
    val verticalLabel = stringResource(R.string.kb_page_display_vertical)

    SettingsPageScaffold(
        title = stringResource(R.string.keyboard_settings),
        onBack = onBack,
    ) {
        // ---- 卡 1：候选文字 ----
        HcCard {
            HcHeaderRow(
                title = stringResource(R.string.kb_page_candidate_text),
                trailing = {
                    HcPillAction(
                        text = stringResource(R.string.about_reset_action),
                        icon = Icons.Filled.Refresh,
                        onClick = {
                            // 重置补全 7 项：三字号比例、索引/Comment
                            // 显隐、候选缩放、间距（删键回默认，不
                            // 写显式值压皮肤/横条默认）。
                            preeditPercent = KeyboardPagePrefs.FONT_PERCENT_DEFAULT
                            KeyboardPagePrefs.setPreeditFontPercent(context, preeditPercent)
                            indexPercent = KeyboardPagePrefs.FONT_PERCENT_DEFAULT
                            KeyboardPagePrefs.setIndexFontPercent(context, indexPercent)
                            commentPercent = KeyboardPagePrefs.FONT_PERCENT_DEFAULT
                            KeyboardPagePrefs.setCommentFontPercent(context, commentPercent)
                            showIndex = true
                            CandidateManager.setShowIndex(context, true)
                            showComment = false
                            CandidateManager.setShowComment(context, false)
                            candidateScale = CandidateManager.CANDIDATE_SCALE_DEFAULT
                            CandidateManager.setCandidateScale(context, candidateScale)
                            spacing = CandidateManager.CANDIDATE_SPACING_BAR_DEFAULT_DP
                            CandidateManager.clearCandidateSpacingDp(context)
                        },
                    )
                },
            )
            Spacer(Modifier.height(8.dp))
            HcPreviewBox {
                // 预览按当前状态渲染：预编辑比例、索引/Comment
                // 显隐与比例、候选缩放、间距。
                Text(
                    text = "hime shu ru fa‸",
                    style = prismType.footnote.copy(
                        fontSize = prismType.footnote.fontSize * (preeditPercent / 100f),
                    ),
                    color = prismColors.secondaryLabel,
                )
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (showIndex) {
                        Text(
                            text = "1",
                            style = prismType.footnote.copy(
                                fontSize = prismType.footnote.fontSize *
                                    (indexPercent / 100f) * candidateScale,
                            ),
                            color = prismColors.secondaryLabel,
                        )
                        Spacer(Modifier.width(spacing.dp))
                    }
                    HcCandidateChip(text = candidateText, fontScale = candidateScale)
                    if (showComment) {
                        Spacer(Modifier.width(spacing.dp))
                        Text(
                            text = "comment",
                            style = prismType.footnote.copy(
                                fontSize = prismType.footnote.fontSize *
                                    (commentPercent / 100f) * candidateScale,
                            ),
                            color = prismColors.secondaryLabel,
                        )
                    }
                }
            }
            HcSliderBlock(
                title = stringResource(R.string.kb_page_preedit_char),
                value = preeditPercent.toFloat(),
                range = 30f..100f,
                steps = 6,
                onValueChange = {
                    preeditPercent = it.toInt()
                    KeyboardPagePrefs.setPreeditFontPercent(context, it.toInt())
                },
            )
            HcSwitchRow(
                title = stringResource(R.string.kb_page_candidate_index),
                checked = showIndex,
                onCheckedChange = {
                    showIndex = it
                    CandidateManager.setShowIndex(context, it)
                },
            )
            HcSliderBlock(
                title = null,
                value = indexPercent.toFloat(),
                range = 30f..100f,
                steps = 6,
                onValueChange = {
                    indexPercent = it.toInt()
                    KeyboardPagePrefs.setIndexFontPercent(context, it.toInt())
                },
            )
            HcSwitchRow(
                title = stringResource(R.string.kb_page_candidate_comment),
                checked = showComment,
                onCheckedChange = {
                    showComment = it
                    CandidateManager.setShowComment(context, it)
                },
            )
            HcSliderBlock(
                title = null,
                value = commentPercent.toFloat(),
                range = 30f..100f,
                steps = 6,
                onValueChange = {
                    commentPercent = it.toInt()
                    KeyboardPagePrefs.setCommentFontPercent(context, it.toInt())
                },
            )
            HcSliderBlock(
                title = stringResource(R.string.kb_page_candidate_word),
                value = candidateScale * 100f,
                range = CandidateManager.CANDIDATE_SCALE_MIN * 100f..
                    CandidateManager.CANDIDATE_SCALE_MAX * 100f,
                steps = 6,
                onValueChange = {
                    candidateScale = it / 100f
                    CandidateManager.setCandidateScale(context, it / 100f)
                },
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
                    .height(48.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.kb_page_candidate_spacing),
                    style = prismType.callout,
                    color = prismColors.label,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "%.1f".format(spacing),
                    style = prismType.subheadline,
                    color = prismColors.secondaryLabel,
                )
                Spacer(Modifier.width(12.dp))
                HcStepper(
                    value = spacing,
                    min = CandidateManager.CANDIDATE_SPACING_MIN_DP,
                    max = CandidateManager.CANDIDATE_SPACING_MAX_DP,
                    step = 1f,
                    onChange = {
                        spacing = it
                        CandidateManager.setCandidateSpacingDp(context, it)
                    },
                )
            }
        }
        Spacer(Modifier.height(14.dp))

        // ---- 卡 2：内嵌输入模式 ----
        HcCard {
            HcHeaderRow(
                title = stringResource(R.string.candidate_inline_input_mode),
                trailing = {
                    com.jobeen.hime.ui.theme.prism.PrismSwitch(
                        checked = inlineInputMode,
                        onCheckedChange = {
                            inlineInputMode = it
                            CandidateManager.setInlineInputModeEnabled(context, it)
                        },
                    )
                },
            )
            HcTwoPanels(
                leftLabel = onLabel,
                rightLabel = offLabel,
                selectedLeft = inlineInputMode,
                onSelectLeft = {
                    inlineInputMode = true
                    CandidateManager.setInlineInputModeEnabled(context, true)
                },
                onSelectRight = {
                    inlineInputMode = false
                    CandidateManager.setInlineInputModeEnabled(context, false)
                },
                left = {
                    HcPreviewBox {
                        Text(
                            text = preeditPreview,
                            style = prismType.footnote,
                            color = Color.White.copy(alpha = 0.85f),
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    HcCandidateChip(text = candidateText)
                },
                right = {
                    HcPreviewBox {
                        Text(
                            text = preeditPreview,
                            style = prismType.footnote,
                            color = prismColors.secondaryLabel,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    HcCandidateChip(text = candidateText)
                },
            )
        }
        Spacer(Modifier.height(14.dp))

        // ---- 卡 3：候选字显示模式 ----
        HcCard {
            HcHeaderRow(
                title = stringResource(R.string.kb_page_display_mode),
                trailing = {
                    HcDropdownText(
                        text = if (displayVertical) verticalLabel else horizontalLabel,
                        onClick = {
                            displayVertical = !displayVertical
                            KeyboardPagePrefs.setDisplayVertical(context, displayVertical)
                        },
                    )
                },
            )
            HcTwoPanels(
                leftLabel = horizontalLabel,
                rightLabel = verticalLabel,
                selectedLeft = !displayVertical,
                onSelectLeft = {
                    displayVertical = false
                    KeyboardPagePrefs.setDisplayVertical(context, false)
                },
                onSelectRight = {
                    displayVertical = true
                    KeyboardPagePrefs.setDisplayVertical(context, true)
                },
                left = {
                    // 水平=候选横条（真实行为）。
                    HcPreviewBox {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(text = "1", style = prismType.footnote, color = prismColors.secondaryLabel)
                            Spacer(Modifier.width(6.dp))
                            Text(text = candidateText, style = prismType.callout, color = Color.White)
                            Spacer(Modifier.width(12.dp))
                            Text(text = "2", style = prismType.footnote, color = prismColors.secondaryLabel)
                            Spacer(Modifier.width(6.dp))
                            Text(text = candidateText, style = prismType.callout, color = Color.White)
                        }
                    }
                },
                right = {
                    // 纵向=展开网格（真实行为），非单候选上下排。
                    HcPreviewBox {
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(text = "1", style = prismType.footnote, color = prismColors.secondaryLabel)
                                Spacer(Modifier.width(6.dp))
                                Text(text = candidateText, style = prismType.callout, color = Color.White)
                                Spacer(Modifier.width(12.dp))
                                Text(text = "2", style = prismType.footnote, color = prismColors.secondaryLabel)
                                Spacer(Modifier.width(6.dp))
                                Text(text = candidateText, style = prismType.callout, color = Color.White)
                            }
                            Spacer(Modifier.height(6.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(text = "3", style = prismType.footnote, color = prismColors.secondaryLabel)
                                Spacer(Modifier.width(6.dp))
                                Text(text = candidateText, style = prismType.callout, color = Color.White)
                                Spacer(Modifier.width(12.dp))
                                Text(text = "4", style = prismType.footnote, color = prismColors.secondaryLabel)
                                Spacer(Modifier.width(6.dp))
                                Text(text = candidateText, style = prismType.callout, color = Color.White)
                            }
                        }
                    }
                },
            )
        }
        Spacer(Modifier.height(14.dp))

        // ---- 卡 4：候选字分页模式 ----
        HcCard {
            HcHeaderRow(
                title = stringResource(R.string.kb_page_paging_mode),
                trailing = {
                    HcDropdownText(
                        text = stringResource(
                            if (swipePaging) R.string.kb_page_paging_swipe
                            else R.string.kb_page_paging_native,
                        ),
                        onClick = {
                            swipePaging = !swipePaging
                            CandidateManager.setSwipePagingEnabled(context, swipePaging)
                        },
                    )
                },
            )
            Spacer(Modifier.height(8.dp))
            HcCandidateBarPreview(
                preedit = "hao‸",
                showCursor = false,
                candidates = stringResource(R.string.kb_page_preview_paging_candidates),
            )
        }
        Spacer(Modifier.height(14.dp))

        // ---- 卡 5：脱字符（‸） ----
        HcCard {
            HcHeaderRow(
                title = stringResource(R.string.kb_page_caret),
                trailing = {
                    com.jobeen.hime.ui.theme.prism.PrismSwitch(
                        checked = caretEnabled,
                        onCheckedChange = {
                            caretEnabled = it
                            KeyboardPagePrefs.setCaretEnabled(context, it)
                        },
                    )
                },
            )
            HcTwoPanels(
                leftLabel = onLabel,
                rightLabel = offLabel,
                selectedLeft = caretEnabled,
                onSelectLeft = {
                    caretEnabled = true
                    KeyboardPagePrefs.setCaretEnabled(context, true)
                },
                onSelectRight = {
                    caretEnabled = false
                    KeyboardPagePrefs.setCaretEnabled(context, false)
                },
                left = {
                    HcPreviewBox {
                        Text(
                            text = preeditPreview,
                            style = prismType.footnote,
                            color = Color.White.copy(alpha = 0.85f),
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    HcCandidateChip(text = candidateText)
                },
                right = {
                    HcPreviewBox {
                        Text(
                            text = noCaretPreview,
                            style = prismType.footnote,
                            color = Color.White.copy(alpha = 0.85f),
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    HcCandidateChip(text = candidateText)
                },
            )
        }
        Spacer(Modifier.height(14.dp))

        // ---- 卡 6：划动调整预编辑光标位置 ----
        HcCard {
            HcHeaderRow(
                title = stringResource(R.string.kb_page_swipe_preedit_cursor),
                trailing = {
                    com.jobeen.hime.ui.theme.prism.PrismSwitch(
                        checked = swipePreeditCursor,
                        onCheckedChange = {
                            swipePreeditCursor = it
                            KeyboardPagePrefs.setSwipePreeditCursorEnabled(context, it)
                        },
                    )
                },
            )
            Spacer(Modifier.height(8.dp))
            HcCandidateBarPreview(
                preedit = noCaretPreview,
                showCursor = true,
                candidates = stringResource(R.string.kb_page_preview_cursor_candidates),
                showAdd = true,
            )
        }
        Spacer(Modifier.height(14.dp))

        // ---- 独立单行卡 ----
        HcSingleRowCard(
            title = stringResource(R.string.kb_page_key_bubble),
            icon = Icons.Outlined.ChatBubbleOutline,
            checked = keyBubble,
            onCheckedChange = {
                keyBubble = it
                KeyboardPagePrefs.setKeyBubbleEnabled(context, it)
            },
        )
        Spacer(Modifier.height(10.dp))
        HcSingleRowCard(
            title = stringResource(R.string.kb_page_shift_lock),
            icon = Icons.Outlined.ArrowUpward,
            checked = shiftLock,
            onCheckedChange = {
                shiftLock = it
                KeyboardPagePrefs.setShiftLockEnabled(context, it)
            },
        )
        Spacer(Modifier.height(10.dp))
        HcSingleRowCard(
            title = stringResource(R.string.kb_page_height_setting),
            trailing = {
                HcPillAction(
                    text = stringResource(R.string.input_behavior_settings),
                    onClick = { showHeightDialog = true },
                )
            },
        )
        Spacer(Modifier.height(10.dp))
        HcSingleRowCard(
            title = stringResource(R.string.kb_page_swipe_setting),
            trailing = {
                HcPillAction(
                    text = stringResource(R.string.input_behavior_settings),
                    onClick = { swipePage = true },
                )
            },
        )
        Spacer(Modifier.height(10.dp))
        HcSingleRowCard(
            title = stringResource(R.string.kb_page_keyboard_log),
            icon = Icons.Outlined.Description,
            checked = keyboardLog,
            onCheckedChange = {
                keyboardLog = it
                KeyboardPagePrefs.setKeyboardLogEnabled(context, it)
            },
        )
        Spacer(Modifier.height(20.dp))
    }

    if (showHeightDialog) {
        KeyboardHeightDialog(
            initial = keyboardHeight,
            onDismiss = { showHeightDialog = false },
            onConfirm = { value ->
                keyboardHeight = value
                KeyboardManager.Keyboard.setHeightPercent(context, value)
                showHeightDialog = false
            },
        )
    }
}

/** 外部皮肤「键盘高度」弹窗：标题＋右侧数值框，底部三枚药丸按钮（重置／取消／确定）。 */
@Composable
private fun KeyboardHeightDialog(
    initial: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit,
) {
    var draft by remember { mutableStateOf(initial.toString()) }
    val parsed = draft.toIntOrNull()
    val accent = MaterialTheme.colorScheme.primary
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF1B2233).copy(alpha = 0.96f), RoundedCornerShape(24.dp))
                .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(24.dp))
                .padding(horizontal = 18.dp, vertical = 16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.kb_page_height_dialog_title),
                    style = prismType.body,
                    fontWeight = FontWeight.Medium,
                    color = prismColors.label,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier = Modifier
                        .width(84.dp)
                        .height(38.dp)
                        .background(accent.copy(alpha = 0.12f), RoundedCornerShape(10.dp))
                        .border(1.dp, accent.copy(alpha = 0.7f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp),
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    BasicTextField(
                        value = draft,
                        onValueChange = { text ->
                            draft = text.filter { it.isDigit() }.take(3)
                        },
                        singleLine = true,
                        textStyle = TextStyle(
                            color = prismColors.label,
                            fontSize = prismType.body.fontSize,
                            textAlign = TextAlign.End,
                        ),
                        cursorBrush = SolidColor(accent),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                HcDialogPill(
                    text = stringResource(R.string.about_reset_action),
                    container = Color(0xFF5A2A3A).copy(alpha = 0.85f),
                    content = Color(0xFFFF9DB0),
                    modifier = Modifier.weight(1f),
                    onClick = {
                        draft = "24"
                        onConfirm(24)
                    },
                )
                HcDialogPill(
                    text = stringResource(R.string.cancel),
                    container = Color.White.copy(alpha = 0.10f),
                    content = prismColors.label,
                    modifier = Modifier.weight(1f),
                    onClick = onDismiss,
                )
                HcDialogPill(
                    text = stringResource(R.string.kb_page_confirm),
                    container = accent,
                    content = Color.White,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        val v = (parsed ?: initial).coerceIn(20, 50)
                        onConfirm(v)
                    },
                )
            }
        }
    }
}

@Composable
private fun HcDialogPill(
    text: String,
    container: Color,
    content: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .height(38.dp)
            .background(container, RoundedCornerShape(50))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = prismType.subheadline,
            fontWeight = FontWeight.SemiBold,
            color = content,
            maxLines = 1,
        )
    }
}

/** 外部皮肤「滑动参数设置」页：按键滑动手势设置卡（重置＋滑动最小距离/滑动最小速度＋说明）。 */
@Composable
private fun SwipeParamsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var swipeThreshold by remember {
        mutableFloatStateOf(KeyboardManager.Keyboard.SwipeThreshold.getDp(context))
    }
    var swipeVelocity by remember {
        mutableFloatStateOf(KeyboardManager.Keyboard.Gesture.getMinSwipeVelocityPxPerSec(context).toFloat())
    }

    SettingsPageScaffold(
        title = stringResource(R.string.kb_page_swipe_setting),
        onBack = onBack,
    ) {
        HcCard {
            HcHeaderRow(
                title = stringResource(R.string.kb_page_swipe_card_title),
                trailing = {
                    HcPillAction(
                        text = stringResource(R.string.about_reset_action),
                        icon = Icons.Filled.Refresh,
                        onClick = {
                            swipeThreshold = KeyboardManager.Keyboard.SwipeThreshold.DEFAULT_DP
                            swipeVelocity = 0f
                            KeyboardManager.Keyboard.SwipeThreshold.setDp(
                                context,
                                KeyboardManager.Keyboard.SwipeThreshold.DEFAULT_DP,
                            )
                            KeyboardManager.Keyboard.Gesture.setMinSwipeVelocityPxPerSec(context, 0)
                        },
                    )
                },
            )
            SwipeParamSlider(
                title = stringResource(R.string.kb_page_swipe_min_distance),
                valueLabel = swipeThreshold.toInt().toString(),
                value = swipeThreshold,
                range = 16f..80f,
                onValueChange = {
                    swipeThreshold = it
                    KeyboardManager.Keyboard.SwipeThreshold.setDp(context, it)
                },
            )
            SwipeParamSlider(
                title = stringResource(R.string.kb_page_swipe_min_velocity),
                valueLabel = swipeVelocity.toInt().toString(),
                value = swipeVelocity,
                range = 0f..5000f,
                onValueChange = {
                    swipeVelocity = it
                    KeyboardManager.Keyboard.Gesture.setMinSwipeVelocityPxPerSec(context, it.toInt())
                },
            )
            Text(
                text = stringResource(R.string.kb_page_swipe_distance_note),
                style = prismType.footnote,
                color = prismColors.secondaryLabel,
                modifier = Modifier.padding(top = 8.dp),
            )
            Text(
                text = stringResource(R.string.kb_page_swipe_velocity_note),
                style = prismType.footnote,
                color = prismColors.secondaryLabel,
                modifier = Modifier.padding(top = 12.dp),
            )
            Text(
                text = stringResource(R.string.kb_page_swipe_both_note),
                style = prismType.footnote,
                color = prismColors.secondaryLabel,
                modifier = Modifier.padding(top = 12.dp),
            )
        }
        Spacer(Modifier.height(20.dp))
    }
}

/** 滑动参数页滑块块：标题＋右侧数值＋通栏滑块（无两端「字」）。 */
@Composable
private fun SwipeParamSlider(
    title: String,
    valueLabel: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp)
            .rowAnchor(title),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                style = prismType.callout,
                color = prismColors.label,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = valueLabel,
                style = prismType.subheadline,
                color = prismColors.secondaryLabel,
            )
        }
        Spacer(Modifier.height(4.dp))
        HcSlider(
            value = value,
            range = range,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
