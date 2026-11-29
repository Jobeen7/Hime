// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

/**
 * 方案偏好到真实 schema_id 的纯映射。
 *
 * 背景：偏好默认 "wanxiang"（见 MergePrefs.KEY_SCHEME）是方案预设的目录
 * ID（SchemePresets），不是引擎的 schema_id；内置资源（tools/wanxiang-builtin）
 * 的 schema_list 首项与 schema_id 分别为 wanxiang_lite / wanxiang_t9 /
 * wanxiang_english / wanxiang_mixedcode。本函数只做纯逻辑映射，
 * 不读引擎、不改偏好、不接输入启动，落空时回退到安全默认。
 */
object SchemeIdMap {

    /** 内置 schema_id 列表，与 default.yaml 的 schema_list 一致。 */
    val BUILTIN_IDS: List<String> = listOf(
        "wanxiang_lite",
        "wanxiang_t9",
        "wanxiang_english",
        "wanxiang_mixedcode",
    )

    /** 安全默认：schema_list 首项。 */
    const val DEFAULT_ID: String = "wanxiang_lite"

    /** 预设目录 ID（SchemePresets）到内置 schema_id 的对应。 */
    private val PRESET_TO_BUILTIN: Map<String, String> = mapOf(
        "wanxiang" to DEFAULT_ID,
    )

    /**
     * 将偏好 key 解析为可用 schema_id。
     * @param prefKey 偏好值，如 SchemePresets 的 id，或已是 schema_id；可空、含大小写/空白。
     * @param available 已安装的 schema_id 列表；为空时按内置列表回退。
     * @return 命中返回可用 ID；落空返回安全默认（仅当 available 非空时优先用其中首项保可用）。
     */
    fun resolve(prefKey: String?, available: List<String> = BUILTIN_IDS): String {
        val pool = (available.ifEmpty { BUILTIN_IDS }).map { it.trim() }.filter { it.isNotEmpty() }
        val poolLower = pool.map { it.lowercase() }
        val key = prefKey?.trim()?.lowercase().orEmpty()
        if (key.isEmpty()) return pool.firstOrNull { it.equals(DEFAULT_ID, ignoreCase = true) } ?: pool.firstOrNull() ?: DEFAULT_ID
        // 1) 已经是 schema_id
        poolLower.indexOf(key).let { if (it >= 0) return pool[it] }
        // 2) 预设目录 ID
        val mapped = PRESET_TO_BUILTIN[key]
        if (mapped != null) {
            poolLower.indexOf(mapped.lowercase()).let { if (it >= 0) return pool[it] }
        }
        // 3) 落空：安全默认（可用优先）
        return pool.firstOrNull { it.equals(DEFAULT_ID, ignoreCase = true) } ?: pool.firstOrNull() ?: DEFAULT_ID
    }
}
