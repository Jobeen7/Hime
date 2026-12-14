// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.data.keyboard.theme

import android.content.Context
import android.os.Build
import androidx.core.content.edit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/**
 * Monet 映射编辑器的数据层（皮肤第二三批 E 组）。
 *
 * 机制对照来源仓 E／D 最新版：每个主题颜色角色可映射到一个
 * 系统动态颜色资源（`system_*`），浅／深各存一份映射；
 * 资源按名经 `resources.getIdentifier(name, "color", "android")`
 * 解析，解析不到（旧系统／厂商 ROM 缺资源）时该角色回落
 * 默认映射，不整表失败、不出灰主题。
 *
 * Hime 落点：角色集是 [KeyboardColors.ColorScheme] 的可映射槽位；
 * 默认映射即 [MonetPalette] 现行写死取色，用户只存与默认不同
 * 的覆盖项；[MonetPalette.build] 在默认方案上套覆盖后返回，
 * 键盘渲染链不变。映射存 `skin_library` 偏好文件（随皮肤
 * 选择备份／重置），每次改动 bump [KEY_REVISION] 通知已建
 * 键盘刷新配色（KeyboardWindowView.onConfigChanged 同分支）。
 */
enum class MonetRole(val jsonName: String) {
    BACKGROUND("background"),
    KEY_BACKGROUND("keyBackground"),
    KEY_PRESSED("keyPressed"),
    SPECIAL_KEY_BACKGROUND("specialKeyBackground"),
    SPECIAL_KEY_PRESSED("specialKeyPressed"),
    ACCENT_KEY_BACKGROUND("accentKeyBackground"),
    ACCENT_KEY_PRESSED("accentKeyPressed"),
    KEY_TEXT("keyText"),
    SPECIAL_KEY_TEXT("specialKeyText"),
    ACCENT_KEY_TEXT("accentKeyText"),
    ALT_TEXT("altText"),
    PANEL_BACKGROUND("panelBackground"),
    TOOLBAR_TEXT("toolbarText"),
    TOOLBAR_ACTIVED("toolbarActived"),
    CANDIDATE_TEXT("candidateText"),
    CANDIDATE_INDEX("candidateIndex"),
    ;

    companion object {
        fun byJsonName(name: String): MonetRole? = entries.firstOrNull { it.jsonName == name }
    }
}

/** 可选系统动态颜色资源（按 SDK 分档，与来源仓资源表同口径）。 */
object MonetSystemColors {

    private val TONAL_FAMILIES = listOf(
        "system_accent1", "system_accent2", "system_accent3",
        "system_neutral1", "system_neutral2",
    )
    private val TONAL_STEPS = listOf(0, 10, 50, 100, 200, 300, 400, 500, 600, 700, 800, 900, 1000)

    /** SDK 34+ 语义色（带 light／dark 后缀，深浅不随当前系统模式串色）。 */
    private val SEMANTIC_34 = listOf(
        "system_primary_light", "system_on_primary_light",
        "system_primary_container_light", "system_on_primary_container_light",
        "system_secondary_light", "system_on_secondary_light",
        "system_secondary_container_light", "system_on_secondary_container_light",
        "system_tertiary_light", "system_on_tertiary_light",
        "system_tertiary_container_light", "system_on_tertiary_container_light",
        "system_surface_light", "system_on_surface_light",
        "system_surface_variant_light", "system_on_surface_variant_light",
        "system_surface_container_light", "system_surface_container_high_light",
        "system_surface_container_highest_light", "system_surface_bright_light",
        "system_primary_dark", "system_on_primary_dark",
        "system_primary_container_dark", "system_on_primary_container_dark",
        "system_secondary_dark", "system_on_secondary_dark",
        "system_secondary_container_dark", "system_on_secondary_container_dark",
        "system_tertiary_dark", "system_on_tertiary_dark",
        "system_tertiary_container_dark", "system_on_tertiary_container_dark",
        "system_surface_dark", "system_on_surface_dark",
        "system_surface_variant_dark", "system_on_surface_variant_dark",
        "system_surface_container_dark", "system_surface_container_high_dark",
        "system_surface_container_highest_dark", "system_surface_bright_dark",
    )

    /**
     * 当前 SDK 可选资源名；低于 Android 12（SDK 31）无系统动态色，
     * 返回空表（编辑器入口据此禁用，不编造资源）。
     */
    fun resourceNames(sdkVersion: Int): List<String> {
        if (sdkVersion < Build.VERSION_CODES.S) return emptyList()
        val tonal = TONAL_FAMILIES.flatMap { family ->
            TONAL_STEPS.map { step -> "${family}_$step" }
        }
        return if (sdkVersion >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            SEMANTIC_34 + tonal
        } else {
            tonal
        }
    }

    /** 资源名是否合法（小写字母／数字／下划线）；非法名不落盘、不解析。 */
    fun isValidResourceName(name: String): Boolean =
        name.isNotEmpty() && name.all { it in 'a'..'z' || it in '0'..'9' || it == '_' }

    /** 按名解析系统色；资源不存在返回 null（调用方回落默认槽位）。 */
    fun resolve(context: Context, resourceName: String): Int? {
        if (!isValidResourceName(resourceName)) return null
        val id = context.resources.getIdentifier(resourceName, "color", "android")
        if (id == 0) return null
        return runCatching { context.getColor(id) }.getOrNull()
    }
}

/** 映射编解码（纯函数）：JSON 对象 角色 jsonName → 资源名。 */
object MonetMapping {

    fun encode(mapping: Map<MonetRole, String>): String =
        buildJsonObject {
            for ((role, resource) in mapping) put(role.jsonName, resource)
        }.toString()

    /** 未知角色／非法资源名逐项丢弃；整表损坏返回空表（走默认映射）。 */
    fun decode(raw: String?): Map<MonetRole, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        val obj = runCatching { Json.parseToJsonElement(raw) as? JsonObject }
            .getOrNull() ?: return emptyMap()
        val out = LinkedHashMap<MonetRole, String>()
        for ((key, value) in obj) {
            val role = MonetRole.byJsonName(key) ?: continue
            val resource = (value as? JsonPrimitive)?.contentOrNull ?: continue
            if (!MonetSystemColors.isValidResourceName(resource)) continue
            out[role] = resource
        }
        return out
    }

    /**
     * 把映射覆盖套到默认方案上：逐角色解析系统色，解析不到的
     * 角色保留默认槽位值。纯映射逻辑，颜色解析由 [resolve] 注入
     * （单测可喂假解析器，运行时喂 [MonetSystemColors.resolve]）。
     */
    fun applyTo(
        base: KeyboardColors.ColorScheme,
        mapping: Map<MonetRole, String>,
        resolve: (String) -> Int?,
    ): KeyboardColors.ColorScheme {
        if (mapping.isEmpty()) return base
        fun color(role: MonetRole, fallback: Int): Int =
            mapping[role]?.let(resolve) ?: fallback
        return base.copy(
            background = color(MonetRole.BACKGROUND, base.background),
            keyBackground = color(MonetRole.KEY_BACKGROUND, base.keyBackground),
            keyPressed = color(MonetRole.KEY_PRESSED, base.keyPressed),
            specialKeyBackground = color(
                MonetRole.SPECIAL_KEY_BACKGROUND, base.specialKeyBackground,
            ),
            specialKeyPressed = color(MonetRole.SPECIAL_KEY_PRESSED, base.specialKeyPressed),
            accentKeyBackground = color(
                MonetRole.ACCENT_KEY_BACKGROUND, base.accentKeyBackground,
            ),
            accentKeyPressed = color(MonetRole.ACCENT_KEY_PRESSED, base.accentKeyPressed),
            keyText = color(MonetRole.KEY_TEXT, base.keyText),
            specialKeyText = color(MonetRole.SPECIAL_KEY_TEXT, base.specialKeyText),
            accentKeyText = color(MonetRole.ACCENT_KEY_TEXT, base.accentKeyText),
            altText = color(MonetRole.ALT_TEXT, base.altText),
            panel = base.panel.copy(
                background = color(MonetRole.PANEL_BACKGROUND, base.panel.background),
                candidateBackground = color(
                    MonetRole.PANEL_BACKGROUND, base.panel.candidateBackground,
                ),
                toolbarText = color(MonetRole.TOOLBAR_TEXT, base.panel.toolbarText),
                toolbarIcon = color(MonetRole.TOOLBAR_TEXT, base.panel.toolbarIcon),
                toolbarActived = color(MonetRole.TOOLBAR_ACTIVED, base.panel.toolbarActived),
                selectedCandidateText = color(
                    MonetRole.TOOLBAR_ACTIVED, base.panel.selectedCandidateText,
                ),
                candidateText = color(MonetRole.CANDIDATE_TEXT, base.panel.candidateText),
                candidateIndex = color(MonetRole.CANDIDATE_INDEX, base.panel.candidateIndex),
            ),
        )
    }
}

/** 映射持久化：浅／深各一份覆盖表 + 修订号（通知已建键盘刷新）。 */
object MonetMappingPrefs {
    private const val PREFS_NAME = "skin_library"
    private const val KEY_LIGHT = "monet_mapping_light"
    private const val KEY_DARK = "monet_mapping_dark"

    /** 公开常量：KeyboardWindowView.onConfigChanged 引用它走配色刷新。 */
    const val KEY_REVISION = "monet_mapping_revision"

    fun getMapping(context: Context, dark: Boolean): Map<MonetRole, String> {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(if (dark) KEY_DARK else KEY_LIGHT, null)
        return MonetMapping.decode(raw)
    }

    /** 存一份映射（空表 = 清除覆盖回默认）；每次写入 bump 修订号。 */
    fun setMapping(context: Context, dark: Boolean, mapping: Map<MonetRole, String>) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit {
            if (mapping.isEmpty()) {
                remove(if (dark) KEY_DARK else KEY_LIGHT)
            } else {
                putString(if (dark) KEY_DARK else KEY_LIGHT, MonetMapping.encode(mapping))
            }
            putInt(KEY_REVISION, prefs.getInt(KEY_REVISION, 0) + 1)
        }
    }
}
