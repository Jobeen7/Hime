// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

/**
 * 方案偏好到真实 schema_id 的纯映射。
 *
 * 背景：偏好默认 "wanxiang"（见 MergePrefs.KEY_SCHEME）是方案预设的目录
 * ID（SchemePresets），不是引擎的 schema_id；内置资源（tools/wanxiang-builtin）
 * 的 schema_list 首项与 schema_id 分别为 wanxiang_lite / wanxiang_t9 /
 * wanxiang_english / wanxiang_mixedcode / wanxiang_14key / wanxiang_15key /
 * wanxiang_17key。本函数只做纯逻辑映射，
 * 不读引擎、不改偏好、不接输入启动，落空时回退到安全默认。
 *
 * 统一口径（a2，H4/S5；a14 双口径统一）：判定顺序只有一条——
 * 1) 已装直通：key 本身若命中已装列表中的 schema_id（大小写/空白
 *    归一后），直接返回该 schema_id（含非内置的第三方已装 ID），
 *    不回 wanxiang_lite；
 * 2) 预设映射：key 为预设目录 ID 且在 SchemePresets.builtinMapping()
 *    中有显式对应（当前仅 wanxiang → wanxiang_lite），且对应 ID
 *    在已装列表内时返回；
 * 2b) 万象外预设映射：key 在 SchemePresets.externalMapping() 中有
 *     期望外置 schema_id，且该 id 真实装入已装列表时返回；未装落空；
 * 3) 其余为落空：严格映射回 null，启动/预览均回既有 fallback（不盲切）。
 * 设置页展示与输入启动判定共用 previewTarget/startupTarget 这同一
 * 严格顺序；resolve 保留为历史保可用回退（仍回安全默认），仅供旧
 * 调用与测试兼容，设置页不再用它做启动观测。
 */
object SchemeIdMap {

    /** 内置 schema_id 列表，与 default.yaml 的 schema_list 一致。 */
    val BUILTIN_IDS: List<String> = listOf(
        "wanxiang_lite",
        "wanxiang_t9",
        "wanxiang_english",
        "wanxiang_mixedcode",
        "wanxiang_14key",
        "wanxiang_15key",
        "wanxiang_17key",
    )

    /** 安全默认：schema_list 首项。 */
    const val DEFAULT_ID: String = "wanxiang_lite"

    /** 预设目录 ID 到内置 schema_id 的对应（单源自 SchemePresets）。 */
    private val PRESET_TO_BUILTIN: Map<String, String> =
        SchemePresets.builtinMapping()

    /** 预设目录 ID 到外置期望 schema_id 的对应（单源自 SchemePresets）。 */
    private val PRESET_TO_EXTERNAL: Map<String, String> =
        SchemePresets.externalMapping()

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
        // 1) 已经是已装 schema_id（含非内置第三方已装 ID）：直通
        poolLower.indexOf(key).let { if (it >= 0) return pool[it] }
        // 2) 预设目录 ID（内置映射优先）
        val mapped = PRESET_TO_BUILTIN[key]
        if (mapped != null) {
            poolLower.indexOf(mapped.lowercase()).let { if (it >= 0) return pool[it] }
        }
        // 2b) 万象外预设：期望外置 id 已装时直达（磁盘真实装入才命中）
        val external = PRESET_TO_EXTERNAL[key]
        if (external != null) {
            poolLower.indexOf(external.lowercase()).let { if (it >= 0) return pool[it] }
        }
        // 3) 落空：安全默认（可用优先）
        return pool.firstOrNull { it.equals(DEFAULT_ID, ignoreCase = true) } ?: pool.firstOrNull() ?: DEFAULT_ID
    }

    /**
     * 严格映射（不回退）：仅当偏好已是已装 schema_id、或为预设目录 ID 且其
     * 对应内置 ID 在已装列表内时返回该 ID，否则返回 null。供输入启动判定
     * 使用——启动时不得用落空回退盲目切换用户当前方案。
     */
    fun mappedId(prefKey: String?, available: List<String> = BUILTIN_IDS): String? {
        // 严格口径：已装列表为空即无可命中项，不借内置列表造假命中。
        val pool = available.map { it.trim() }.filter { it.isNotEmpty() }
        if (pool.isEmpty()) return null
        val poolLower = pool.map { it.lowercase() }
        val key = prefKey?.trim()?.lowercase().orEmpty()
        if (key.isEmpty()) return null
        poolLower.indexOf(key).let { if (it >= 0) return pool[it] }
        val mapped = PRESET_TO_BUILTIN[key]
        if (mapped != null) {
            poolLower.indexOf(mapped.lowercase()).let { if (it >= 0) return pool[it] }
        }
        // 万象外预设：期望外置 schema_id 仅在真实已装池内才命中，未装不回退假命中
        val external = PRESET_TO_EXTERNAL[key] ?: return null
        poolLower.indexOf(external.lowercase()).let { if (it >= 0) return pool[it] }
        return null
    }

    /**
     * 输入启动目标方案判定（纯函数）：
     * - 偏好未设置（null/空）：返回 [fallbackId]，即沿用既有默认路径，不干扰；
     * - 偏好已设置且严格映射命中已装列表：返回命中 ID，启动时应用；
     * - 偏好已设置但未命中已装列表：返回 [fallbackId]（既有默认/当前方案），
     *   不盲目切到默认 ID，避免把用户切到未安装方案。
     * [fallbackId] 通常为已装列表首项（既有 refreshSchemas 默认）。
     */
    fun startupTarget(
        prefKey: String?,
        available: List<String>,
        fallbackId: String?,
    ): String? {
        if (prefKey.isNullOrBlank()) return fallbackId
        return mappedId(prefKey, available) ?: fallbackId
    }

    /**
     * 设置页预览目标（与 [startupTarget] 同一严格顺序，a14 统一口径）：
     * 预览与启动只允许走本函数传入的已装池与 fallback，禁止再用
     * [resolve] 的保可用回退冒充启动结果。生产调用方（设置页经
     * MergeWiring.previewScheme、启动经 KeyboardStateManager）
     * 须传入真实磁盘已装池（enabled 顺序 ∩ 磁盘）与真实 fallback
     * （已装首项）；[BUILTIN_IDS]/[DEFAULT_ID] 仅保留给无磁盘的
     * 纯 JVM 单测与历史保可用回退，生产设置页禁止以内置池做预览参考。
     */
    fun previewTarget(
        prefKey: String?,
        available: List<String> = BUILTIN_IDS,
        fallbackId: String? = DEFAULT_ID,
    ): String? = startupTarget(prefKey, available, fallbackId)
}
