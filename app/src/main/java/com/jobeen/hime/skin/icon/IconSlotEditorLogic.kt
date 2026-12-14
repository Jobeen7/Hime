// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.skin.icon

import com.jobeen.hime.base.speech.cloud.Base64Codec

/**
 * 图标槽位编辑器纯逻辑：分类 tab 表、只看已自定义过滤、分类禁用、
 * 槽位选图值转换、显示名与预览摘要。无 Android 依赖，JVM 可单测；
 * Compose 界面在 ui/screen/IconSlotEditorSection.kt。
 *
 * 形态对照来源仓图标主题编辑器：4 分类（功能按键／工具栏／状态区／
 * 字母键）＋每分类禁用开关＋只看已改过滤＋点槽位选 PNG/SVG 或填
 * 文字（工具栏／系统槽位）。槽位表以 Hime 随包主题实测为准：
 * 工具栏 29 槽、系统 8 槽、键槽位 28 个，另补随包在位的标点键、
 * 数字键盘、文本编辑与字母键槽位（此前只能手写 JSON 才改得到）。
 * 旧编辑器写入的工具栏池钮显式槽位（toolbar.emoji 等）保留在
 * 工具栏分类内，不因换编辑器失去可见性。
 */
object IconSlotEditorLogic {

    /** 编辑器一节：标题键（界面层映射文案）＋槽位表。 */
    data class Section(val titleKey: String, val slots: List<String>)

    /** 编辑器一分类：禁用分类名＋节表。 */
    data class Category(val key: String, val sections: List<Section>)

    const val SECTION_KEYBOARD_KEYS = "keyboard_keys"
    const val SECTION_NUMPAD_KEYS = "numpad_keys"
    const val SECTION_TEXT_EDITOR = "text_editor"
    const val SECTION_TOOLBAR_BUTTONS = "toolbar_buttons"
    const val SECTION_TOOLBAR_POOL = "toolbar_pool"
    const val SECTION_SYSTEM_BUTTONS = "system_buttons"
    const val SECTION_LETTER_KEYS = "letter_keys"

    /** 随包主题在位的标点键槽位（功能按键分类）。 */
    private val PUNCTUATION_SLOTS: List<String> = listOf(
        "keys.comma",
        "keys.period",
        "keys.semicolon",
        "keys.semicolon_alt",
        "keys.slash",
        "keys.left_bracket",
        "keys.right_bracket",
    )

    /** 旧编辑器池钮显式槽位中不在 29 槽表内的部分。 */
    private val POOL_SLOTS: List<String> =
        HimeIconTheme.HIME_TOOLBAR_ICON_IDS
            .map { "toolbar.$it" }
            .filter { it !in HimeIconTheme.TOOLBAR_SLOTS }

    /** 4 分类，顺序与来源仓编辑器一致：功能按键／工具栏／状态区／字母键。 */
    val CATEGORIES: List<Category> = listOf(
        Category(
            HimeIconTheme.CATEGORY_FUNCTION_KEYS,
            listOf(
                Section(
                    SECTION_KEYBOARD_KEYS,
                    HimeIconTheme.KEY_SLOTS + PUNCTUATION_SLOTS,
                ),
                Section(SECTION_NUMPAD_KEYS, HimeIconTheme.NUMPAD_KEY_SLOTS),
                Section(SECTION_TEXT_EDITOR, HimeIconTheme.TEXT_EDITOR_SLOTS),
            ),
        ),
        Category(
            HimeIconTheme.CATEGORY_TOOLBAR,
            listOf(
                Section(SECTION_TOOLBAR_BUTTONS, HimeIconTheme.TOOLBAR_SLOTS),
                Section(SECTION_TOOLBAR_POOL, POOL_SLOTS),
            ),
        ),
        Category(
            HimeIconTheme.CATEGORY_SYSTEM,
            listOf(Section(SECTION_SYSTEM_BUTTONS, HimeIconTheme.SYSTEM_SLOTS)),
        ),
        Category(
            HimeIconTheme.CATEGORY_LETTERS,
            listOf(Section(SECTION_LETTER_KEYS, HimeIconTheme.LETTER_SLOTS)),
        ),
    )

    fun category(key: String): Category = CATEGORIES.first { it.key == key }

    /** 分类内槽位总数（摘要「已自定义 x / y」的 y）。 */
    fun slotCount(categoryKey: String): Int =
        category(categoryKey).sections.sumOf { it.slots.size }

    /** 分类内已自定义（非空值）槽位数（摘要的 x）。 */
    fun customCount(categoryKey: String, icons: Map<String, String>): Int =
        category(categoryKey).sections.flatMap { it.slots }
            .count { !icons[it].isNullOrEmpty() }

    /**
     * 可见节表：只看已自定义时滤掉空槽位与空节（来源仓
     * refreshCategoryItems 同口径）；分类归属再核一遍，表外槽位
     * 不混入。
     */
    fun visibleSections(
        categoryKey: String,
        icons: Map<String, String>,
        onlyCustomized: Boolean,
    ): List<Section> = category(categoryKey).sections.mapNotNull { section ->
        val filtered = section.slots.filter { slot ->
            HimeIconTheme.categoryForSlot(slot) == categoryKey &&
                (!onlyCustomized || !icons[slot].isNullOrEmpty())
        }
        if (filtered.isEmpty()) null else section.copy(slots = filtered)
    }

    /**
     * 分类禁用开关：关＝把分类名写进 disabledCategories，槽位配置
     * 保留在 icons 内不删除，重开即恢复（生效侧
     * [HimeIconTheme.resolveEnabledIcon] 同口径）。
     */
    fun setCategoryEnabled(
        theme: HimeIconTheme,
        categoryKey: String,
        enabled: Boolean,
    ): HimeIconTheme = theme.copy(
        disabledCategories = if (enabled) {
            theme.disabledCategories - categoryKey
        } else {
            theme.disabledCategories + categoryKey
        },
    )

    /** 写槽位值：空白＝清除该槽位（回落默认图标）。 */
    fun withSlotValue(theme: HimeIconTheme, slot: String, value: String): HimeIconTheme {
        val icons = theme.icons.toMutableMap()
        if (value.isBlank()) icons.remove(slot) else icons[slot] = value.trim()
        return theme.copy(icons = icons)
    }

    /** 工具栏／系统槽位可填文字或表情，键槽位只接受图形（来源仓同口径）。 */
    fun supportsTextInput(slot: String): Boolean =
        slot.startsWith("toolbar.") || slot.startsWith("system.")

    /**
     * 选中的 PNG 字节 → 内联 data URI 值。魔数／像素预算与渲染侧
     * [KeyIconValueParser] 同口径；编码后超单值上限即拒（保存校验
     * 必拒的值不在草稿里留）。不带 tint 标记：用户自选图保留原色。
     */
    fun pngValue(bytes: ByteArray, codec: Base64Codec): String? {
        if (!KeyIconValueParser.isPngBytes(bytes)) return null
        if (!KeyIconValueParser.pngWithinBudget(bytes)) return null
        val value = "data:image/png;base64," + codec.encodeToString(bytes)
        return value.takeIf { it.length <= HimeIconTheme.MAX_VALUE_CHARS }
    }

    /**
     * 选中的 SVG／Vector 文本 → 内联值。分类判定与渲染侧
     * [KeyIconValueParser.parse] 同口径，非图形文本与超上限一律拒。
     */
    fun svgValue(text: String, codec: Base64Codec): String? {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || trimmed.length > HimeIconTheme.MAX_VALUE_CHARS) return null
        val kind = KeyIconValueParser.parse(trimmed, codec)?.kind
        return trimmed.takeIf {
            kind == IconValueKind.INLINE_SVG || kind == IconValueKind.ANDROID_VECTOR
        }
    }

    /** 值是否为图形（内联 PNG／SVG／Vector），文字输入框不回填图形值。 */
    fun isGraphicContent(value: String?): Boolean {
        if (value.isNullOrEmpty()) return false
        val trimmed = value.trimStart()
        return trimmed.startsWith("data:image/png;") ||
            trimmed.startsWith("svg:", ignoreCase = true) ||
            trimmed.startsWith("<")
    }

    /** 槽位显示名：字母键直接显示大写字母，其余去前缀、标题化。 */
    fun slotDisplayName(slot: String): String {
        if (slot.startsWith("keys.letter.")) {
            return slot.removePrefix("keys.letter.").uppercase()
        }
        return slot
            .removePrefix("keys.").removePrefix("toolbar.")
            .removePrefix("system.").removePrefix("text_editor.")
            .replace(".", " / ")
            .replace("_", " ")
            .split(" ")
            .joinToString(" ") { it.replaceFirstChar { c -> c.uppercase() } }
    }

    /** 行尾预览摘要：无值「--」，图形值报类型，文字值截断显示。 */
    fun previewSummary(value: String?): String {
        if (value.isNullOrEmpty()) return "--"
        val trimmed = value.trimStart()
        return when {
            trimmed.startsWith("data:image/png;") -> "PNG"
            trimmed.startsWith("svg:", ignoreCase = true) ||
                trimmed.contains("<svg", ignoreCase = true) -> "SVG"
            trimmed.startsWith("<") -> "XML"
            else -> {
                val singleLine = value.replace(Regex("\\s+"), " ")
                if (singleLine.length > 16) singleLine.take(16) + "…" else singleLine
            }
        }
    }
}
