// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.ImageView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.jobeen.hime.R
import com.jobeen.hime.base.speech.cloud.AndroidBase64Codec
import com.jobeen.hime.skin.icon.HimeIconTheme
import com.jobeen.hime.skin.icon.IconSlotEditorLogic
import com.jobeen.hime.skin.icon.KeyIconLoadOptions
import com.jobeen.hime.skin.icon.KeyIconLoader
import com.jobeen.hime.ui.screen.ScreenComponent.GroupCard
import com.jobeen.hime.ui.screen.ScreenComponent.SwitchRow
import com.jobeen.hime.ui.theme.prism.PrismChip
import com.jobeen.hime.ui.theme.prism.PrismSwitch
import com.jobeen.hime.ui.theme.prism.PrismTextButton
import com.jobeen.hime.ui.theme.prism.PrismTextField
import com.jobeen.hime.ui.theme.prism.prismColors
import com.jobeen.hime.ui.theme.prism.prismType
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 图标槽位编辑器（皮肤第一批 B 组）：分类 tab＋分类禁用开关＋
 * 槽位选图（PNG/SVG）＋只看已自定义过滤。形态对照来源仓图标
 * 主题编辑器（CategoryDef tab、categoryEnableSwitch、
 * onlyCustomized 过滤、点槽位弹窗选图/填字/清除）；纯逻辑在
 * [IconSlotEditorLogic]，本文件只做 Compose 呈现与选图 IO。
 *
 * 草稿由父页持有：槽位改动经 [onDraftChange] 回写草稿，保存/
 * 应用仍走父页既有链路（IconThemeStore / IconThemeManager）。
 * 分类禁用开关经 [onCategoryEnabledChange] 交父页：编辑已有主题
 * 时父页立即落盘（来源仓 setCategoryEnabled 同口径），新建时
 * 只改草稿。
 */
@Composable
fun IconSlotEditorSection(
    draft: HimeIconTheme,
    onDraftChange: (HimeIconTheme) -> Unit,
    onCategoryEnabledChange: (categoryKey: String, enabled: Boolean) -> Unit,
    onError: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var categoryIndex by rememberSaveable { mutableIntStateOf(0) }
    var onlyCustomized by rememberSaveable { mutableStateOf(false) }
    var pendingSlot by rememberSaveable { mutableStateOf<String?>(null) }
    var dialogSlot by rememberSaveable { mutableStateOf<String?>(null) }

    val msgInvalidIcon = stringResource(R.string.icon_theme_slot_invalid_icon)
    val categoryLabels = listOf(
        stringResource(R.string.icon_theme_category_function),
        stringResource(R.string.icon_theme_category_toolbar),
        stringResource(R.string.icon_theme_category_system),
        stringResource(R.string.icon_theme_category_letters),
    )
    val category = IconSlotEditorLogic.CATEGORIES[categoryIndex]
    val categoryLabel = categoryLabels[categoryIndex]

    fun handlePicked(uri: Uri?) {
        val slot = pendingSlot ?: return
        pendingSlot = null
        if (uri == null) return
        scope.launch {
            val value = withContext(Dispatchers.IO) {
                runCatching {
                    val mime = context.contentResolver.getType(uri)
                    val isPng = mime == "image/png" ||
                        uri.toString().endsWith(".png", ignoreCase = true)
                    val bytes = readBounded(context, uri) ?: return@runCatching null
                    if (isPng) {
                        IconSlotEditorLogic.pngValue(shrinkPng(bytes), AndroidBase64Codec)
                    } else {
                        IconSlotEditorLogic.svgValue(
                            bytes.toString(Charsets.UTF_8), AndroidBase64Codec,
                        )
                    }
                }.getOrNull()
            }
            if (value == null) {
                onError(msgInvalidIcon)
            } else {
                onDraftChange(IconSlotEditorLogic.withSlotValue(draft, slot, value))
                dialogSlot = null
            }
        }
    }

    val pickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> handlePicked(uri) }

    GroupCard {
        Column(Modifier.padding(vertical = 8.dp)) {
            Text(
                text = stringResource(R.string.icon_theme_slot_editor),
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(10.dp))
            // 分类 tab（来源仓 buildCategoryControls 横滚 tab 行）。
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
            ) {
                IconSlotEditorLogic.CATEGORIES.forEachIndexed { index, _ ->
                    PrismChip(
                        selected = index == categoryIndex,
                        onClick = { categoryIndex = index },
                        label = { Text(categoryLabels[index]) },
                    )
                    Spacer(Modifier.width(6.dp))
                }
            }
            Spacer(Modifier.height(8.dp))
            // 摘要＋只看已改（来源仓 summaryRow）。
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(
                        R.string.icon_theme_category_count,
                        IconSlotEditorLogic.customCount(category.key, draft.icons),
                        IconSlotEditorLogic.slotCount(category.key),
                    ),
                    color = prismColors.secondaryLabel,
                    style = prismType.caption1,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = stringResource(R.string.icon_theme_category_filter_customized),
                    color = prismColors.secondaryLabel,
                    style = prismType.caption1,
                )
                Spacer(Modifier.width(6.dp))
                PrismSwitch(
                    checked = onlyCustomized,
                    onCheckedChange = { onlyCustomized = it },
                )
            }
            // 分类禁用开关（来源仓 enabledCard）。
            SwitchRow(
                title = stringResource(
                    R.string.icon_theme_category_enable_title, categoryLabel,
                ),
                subtitle = stringResource(
                    R.string.icon_theme_category_enabled_description,
                ),
                checked = draft.isCategoryEnabled(category.key),
                onCheckedChange = { enabled ->
                    onCategoryEnabledChange(category.key, enabled)
                },
            )

            val sections = IconSlotEditorLogic.visibleSections(
                category.key, draft.icons, onlyCustomized,
            )
            if (sections.isEmpty()) {
                Text(
                    text = stringResource(R.string.icon_theme_category_empty),
                    color = prismColors.secondaryLabel,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 20.dp),
                )
            }
            sections.forEach { section ->
                Spacer(Modifier.height(10.dp))
                Text(
                    text = stringResource(
                        R.string.icon_theme_slot_section_count,
                        sectionTitle(section.titleKey),
                        section.slots.count { !draft.icons[it].isNullOrEmpty() },
                    ),
                    fontWeight = FontWeight.Bold,
                    style = prismType.subheadline,
                )
                section.slots.forEach { slot ->
                    SlotRow(
                        slot = slot,
                        value = draft.icons[slot],
                        onClick = { dialogSlot = slot },
                    )
                }
            }
        }
    }

    dialogSlot?.let { slot ->
        SlotDialog(
            slot = slot,
            currentValue = draft.icons[slot].orEmpty(),
            onPick = {
                pendingSlot = slot
                pickerLauncher.launch(
                    arrayOf("image/png", "image/svg+xml", "text/xml", "application/xml"),
                )
            },
            onClear = {
                onDraftChange(IconSlotEditorLogic.withSlotValue(draft, slot, ""))
                dialogSlot = null
            },
            onConfirmText = { text ->
                if (text.isNotEmpty()) {
                    onDraftChange(IconSlotEditorLogic.withSlotValue(draft, slot, text))
                }
                dialogSlot = null
            },
            onDismiss = { dialogSlot = null },
        )
    }
}

/** 节标题文案（逻辑层只给键，文案在此映射）。 */
@Composable
private fun sectionTitle(titleKey: String): String = stringResource(
    when (titleKey) {
        IconSlotEditorLogic.SECTION_NUMPAD_KEYS -> R.string.icon_theme_numpad_keys
        IconSlotEditorLogic.SECTION_TEXT_EDITOR -> R.string.icon_theme_text_editor_keys
        IconSlotEditorLogic.SECTION_TOOLBAR_BUTTONS -> R.string.icon_theme_toolbar_buttons
        IconSlotEditorLogic.SECTION_TOOLBAR_POOL -> R.string.icon_theme_toolbar_pool
        IconSlotEditorLogic.SECTION_SYSTEM_BUTTONS -> R.string.icon_theme_system_buttons
        IconSlotEditorLogic.SECTION_LETTER_KEYS -> R.string.icon_theme_letter_keys
        else -> R.string.icon_theme_keyboard_keys
    },
)

/**
 * 槽位行：左槽位名，右当前值预览（图形经与键面同一
 * [KeyIconLoader] 解码，文字/类型走摘要）。点行开选图弹窗。
 */
@Composable
private fun SlotRow(slot: String, value: String?, onClick: () -> Unit) {
    val context = LocalContext.current
    val loader = remember { KeyIconLoader(context.resources) }
    val density = context.resources.displayMetrics.density
    val drawable = remember(value) {
        value?.takeIf { IconSlotEditorLogic.isGraphicContent(it) }?.let {
            loader.load(
                it,
                slot,
                KeyIconLoadOptions(
                    baseWidthPx = (24f * density).toInt().coerceAtLeast(1),
                    baseHeightPx = (24f * density).toInt().coerceAtLeast(1),
                ),
            )
        }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = IconSlotEditorLogic.slotDisplayName(slot),
            style = prismType.footnote,
            modifier = Modifier.weight(1f),
        )
        if (drawable != null) {
            AndroidView(
                factory = { ctx ->
                    ImageView(ctx).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
                },
                update = { it.setImageDrawable(drawable) },
                modifier = Modifier.size(22.dp),
            )
        } else {
            Text(
                text = IconSlotEditorLogic.previewSummary(value),
                style = prismType.footnote,
                color = if (value.isNullOrEmpty()) {
                    prismColors.tertiaryLabel
                } else {
                    prismColors.label
                },
            )
        }
    }
}

/**
 * 点槽位弹窗（来源仓 showIconSelector）：当前值摘要＋（工具栏/
 * 系统槽位）文字输入＋清除/选择图片/取消/确定。
 */
@Composable
private fun SlotDialog(
    slot: String,
    currentValue: String,
    onPick: () -> Unit,
    onClear: () -> Unit,
    onConfirmText: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val supportsText = IconSlotEditorLogic.acceptsTextValue(slot)
    var text by remember(slot) {
        mutableStateOf(
            if (supportsText && !IconSlotEditorLogic.isGraphicContent(currentValue)) {
                currentValue
            } else {
                ""
            },
        )
    }
    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(IconSlotEditorLogic.slotDisplayName(slot)) },
        text = {
            Column {
                Text(
                    text = stringResource(
                        R.string.icon_theme_slot_current,
                        if (currentValue.isEmpty()) {
                            stringResource(R.string.icon_theme_slot_current_default)
                        } else {
                            IconSlotEditorLogic.previewSummary(currentValue)
                        },
                    ),
                    color = prismColors.secondaryLabel,
                    style = prismType.caption1,
                )
                if (supportsText) {
                    Spacer(Modifier.height(10.dp))
                    PrismTextField(
                        value = text,
                        onValueChange = { text = it },
                        label = { Text(stringResource(R.string.icon_theme_slot_text_label)) },
                        placeholder = {
                            Text(stringResource(R.string.icon_theme_slot_text_hint))
                        },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth()) {
                    PrismTextButton(
                        text = stringResource(R.string.icon_theme_slot_clear),
                        onClick = onClear,
                    )
                    Spacer(Modifier.weight(1f))
                    PrismTextButton(
                        text = stringResource(R.string.icon_theme_slot_select),
                        onClick = onPick,
                    )
                }
            }
        },
        confirmButton = {
            PrismTextButton(
                text = stringResource(android.R.string.ok),
                onClick = { onConfirmText(text.trim()) },
            )
        },
        dismissButton = {
            PrismTextButton(
                text = stringResource(android.R.string.cancel),
                onClick = onDismiss,
            )
        },
    )
}

/** 选图有界读（来源仓 MAX_ICON_BYTES 同口径：2 MiB，超限拒收）。 */
private fun readBounded(context: android.content.Context, uri: Uri): ByteArray? {
    val limit = 2 * 1024 * 1024
    return context.contentResolver.openInputStream(uri)?.use { input ->
        val buffer = ByteArray(limit + 1)
        var read = 0
        while (read < buffer.size) {
            val n = input.read(buffer, read, buffer.size - read)
            if (n <= 0) break
            read += n
        }
        if (read > limit) null else buffer.copyOf(read)
    }
}

/**
 * 选中的 PNG 缩到图标尺寸再编码：Hime 图标值内联存储、单值有
 * 上限，原图直存必超限；长边压到 96px 后重编码 PNG，仍超限由
 * [IconSlotEditorLogic.pngValue] 诚实拒绝。解码失败原样返回，
 * 由逻辑层魔数/预算判定拒绝。
 */
private fun shrinkPng(bytes: ByteArray): ByteArray {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return bytes
    if (maxOf(bounds.outWidth, bounds.outHeight) <= 96) return bytes
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 96) sample *= 2
    val bitmap = BitmapFactory.decodeByteArray(
        bytes, 0, bytes.size,
        BitmapFactory.Options().apply { inSampleSize = sample },
    ) ?: return bytes
    val scale = 96f / maxOf(bitmap.width, bitmap.height)
    val scaled = if (scale < 1f) {
        Bitmap.createScaledBitmap(
            bitmap,
            (bitmap.width * scale).toInt().coerceAtLeast(1),
            (bitmap.height * scale).toInt().coerceAtLeast(1),
            true,
        )
    } else {
        bitmap
    }
    val out = ByteArrayOutputStream()
    scaled.compress(Bitmap.CompressFormat.PNG, 100, out)
    return out.toByteArray()
}
