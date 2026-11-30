// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.model

import com.jobeen.hime.skin.layout.LayoutModel
import java.io.File
import kotlinx.serialization.Serializable

/**
 * 统一皮肤快照（F10）：三种来源格式直读后的唯一中间形态，只读值对象。
 *
 * - 解析期（导入/激活）一次性建成并缓存；键盘热路径只 `peek()`，不解析、
 *   不扫目录、不解码大图；
 * - 来源文件永远是真相：[sourceHash] 变化即缓存失效重建；
 * - 布局半边复用现有 [LayoutModel]；外观半边见 [SkinStyle]；
 * - 只喂唯一的键盘渲染大脑（`LayoutModel` → KeyDef → 通用布局键盘），
 *   不另建渲染引擎。
 */
data class SkinSnapshot(
    /** 导入后分配的稳定 id（`skins/<id>/` 目录名），同时是布局 id：`custom:<id>` 即路由名。 */
    val skinId: String,
    val name: String,
    val source: SkinSource,
    /** 源文件 sha256（十六进制小写）：缓存失效依据。 */
    val sourceHash: String,
    /** 快照代次：每次重建 +1；深浅切换亦 +1（颜色随之切换时诊断行可观测）。 */
    val generation: Int,
    val layout: LayoutModel,
    val style: SkinStyle,
    /** 解包/提取后的资产目录（`skins/<id>/assets`）。 */
    val assetDir: File,
)

/** 皮肤来源格式。 */
enum class SkinSource {
    /** 皮肤包（ZIP 容器 + INI 几何 + 切图）。 */
    BDS,
    /** YAML 主题文件（嵌套主题模型：颜色/配色方案/预置键盘）。 */
    YAML_THEME,
    /** 外观/布局 JSON（布局文档 + 外观文档，内容嗅探识别）。 */
    APPEARANCE_JSON,
    /** Hime 自有布局 JSON（`rows[].keys[]`）。 */
    LAYOUT_JSON,
}

/**
 * 直读器 issue 构造：复用既有 [SkinIssue]，code 串作机器可读码（测试/界面按
 * code 判定），kind 按既有枚举语义映射；整包拒收类用 [SkinIssue.Kind.REJECTED]。
 */
internal fun skinReadIssue(code: String, detail: String, path: String = ""): SkinIssue {
    val kind = when (code) {
        "invalid_archive", "no_chinese_page", "no_usable_variant", "too_few_keys",
        "yaml_parse_failed", "json_decode_failed", "unknown_format", "empty_file",
        "staging_failed", "import_failed" -> SkinIssue.Kind.REJECTED
        "action_unsupported", "unknown_action", "unknown_page_target",
        "action_missing_value", "ascii_value_ignored", "merged_codes_skipped",
        "candidate_bar_missing", "image_background_unresolved",
        "style_stored_pending_layout" -> SkinIssue.Kind.RETAINED_INACTIVE
        "bad_image_name" -> SkinIssue.Kind.RESOURCE_FALLBACK
        "bad_panel_size" -> SkinIssue.Kind.FIELD_FALLBACK
        else -> SkinIssue.Kind.INFO
    }
    return SkinIssue(path = path, kind = kind, detail = detail, code = code)
}

/** 外观半边：颜色、深浅变体、字体、圆角、间距、候选栏、资产、具名键面样式。 */
@Serializable
data class SkinStyle(
    /** 角色名 -> `#RRGGBB`（浅色槽）。外观 JSON 的角色名见 [COLOR_ROLES]。 */
    val colors: Map<String, String> = emptyMap(),
    /** 深色槽；空 = 无深色变体（深色时回落浅色槽）。 */
    val darkColors: Map<String, String> = emptyMap(),
    /** 背景图资产逻辑 id（经图片存储解析）；null = 无背景图。 */
    val backgroundImage: String? = null,
    /** 深色背景图资产逻辑 id；null = 跟随浅色背景。 */
    val darkBackgroundImage: String? = null,
    /** 背景纯色 `#RRGGBB`；null = 无指定（走主题默认背景）。 */
    val backgroundColor: String? = null,
    val typography: Typography = Typography(),
    val keycap: Keycap = Keycap(),
    val spacing: Spacing = Spacing(),
    /** 具名键面样式（键样式名 -> 面色等角色取值）；空 = 本皮肤无单键样式。 */
    val keyStyles: Map<String, KeyFaceStyle> = emptyMap(),
) {
    @Serializable
    data class Typography(
        val keySize: Double? = null,
        val secondarySize: Double? = null,
        val candidateSize: Double? = null,
        val family: String? = null,
    )

    @Serializable
    data class Keycap(
        val cornerRadius: Double? = null,
        val borderWidth: Double? = null,
        val shadow: String? = null,
        /** 阴影尺寸（dp；E11 编辑器用，null = 未指定/关闭）。 */
        val shadowDp: Double? = null,
        /** 阴影纵向偏移（dp；E11 编辑器用，null = 未指定/0）。 */
        val shadowDyDp: Double? = null,
    )

    @Serializable
    data class Spacing(
        val visualInsetX: Double? = null,
        val visualInsetY: Double? = null,
    )

    /** 单键样式的一组角色取值（角色名 -> 颜色/数值字符串，按原值保留）。 */
    @Serializable
    data class KeyFaceStyle(val values: Map<String, String> = emptyMap())

    companion object {
        /**
         * 外观 JSON 的颜色角色全集（与外观文档的角色表一致）：
         * panel/key/control/accent/text/secondaryText/accentText/pressed/selected/border。
         */
        val COLOR_ROLES: List<String> = listOf(
            "panel", "key", "control", "accent", "text",
            "secondaryText", "accentText", "pressed", "selected", "border",
        )
    }
}

/**
 * 皮肤颜色值解析：接受 `#RRGGBB`、`#AARRGGBB`、`0xAARRGGBB`、`0xRRGGBB`；
 * 返回 ARGB Int；非法返回 null（调用方回落，不抛）。
 */
fun parseSkinHexColor(raw: String?): Int? {
    val v = raw?.trim() ?: return null
    if (v.isEmpty()) return null
    val hex = when {
        v.startsWith("#") -> v.substring(1)
        v.startsWith("0x", ignoreCase = true) -> v.substring(2)
        else -> return null
    }
    if (hex.length != 6 && hex.length != 8) return null
    if (!hex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
    val argb = if (hex.length == 6) "FF$hex" else hex
    return runCatching { argb.toLong(16).toInt() }.getOrNull()
}

/** ARGB Int → `#RRGGBB`（alpha 为 FF 时）或 `#AARRGGBB`。 */
fun formatSkinHexColor(argb: Int): String =
    if ((argb ushr 24) == 0xFF) "#%06X".format(argb and 0xFFFFFF)
    else "#%08X".format(argb)
