// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

import com.jobeen.hime.engine.data.EngineMessage

/** F04 多语种 Rime 方案与释义（纯函数）：按需安装清单、事务化安装（校验失败回滚）、键位提示映射。真实下载/写盘由调用方承载；方案查表另供输入路由键序预览取布局提示（见 [schemeForEngine]）。
 *
 * 接入状态（F04）：目录 13 项里只有粤语接了引擎（见 [isConnected]）——其余 12 项
 * 只保留展示，不接引擎；调用方对未接项必须诚实提示“未接入”，不得假装可下载/可切换。 */
object MultilangSchemes {
    /** 唯一接了引擎的方案：粤语拼音（F04a 提供方案数据，本文件只登记目录）。 */
    const val JYUTPING_ID = "jyutping"
    data class Scheme(val id: String, val display: String, val schemaId: String, val packageFile: String, val hint: String)
    val CATALOG = listOf(
        Scheme(JYUTPING_ID, "粤语拼音", "jyutping", "jyutping.zip", "jyutping"),
        Scheme("ja-jaroomaji", "日语 ローマ字", "rime-jaroomaji", "ja_jaroomaji.zip", "kana"),
        Scheme("ko-hangul", "韩语", "rime-hangul", "ko_hangul.zip", "european"),
        Scheme("wubi86", "五笔 86", "wubi86", "wubi86.zip", "european"),
        Scheme("wubi98", "五笔 98", "wubi98", "wubi98.zip", "european"),
        Scheme("cangjie", "仓颉", "cangjie", "cangjie.zip", "european"),
        Scheme("zhuyin", "注音", "zhuyin", "zhuyin.zip", "zhuyin"),
        Scheme("stroke", "笔画", "stroke", "stroke.zip", "european"),
        Scheme("western", "西语", "western", "western.zip", "european"),
        Scheme("fr", "法语", "fr", "fr.zip", "european"),
        Scheme("de", "德语", "de", "de.zip", "european"),
        Scheme("ru", "俄语", "ru", "ru.zip", "european"),
        Scheme("vi", "越南语", "vi", "vi.zip", "european")
    )
    fun find(id: String): Scheme? = CATALOG.find { it.id == id } ?: CATALOG.find { it.schemaId == id }
    /** 是否接了引擎：只有粤语（其余目录项只展示、不接引擎）。未知 id 一律不接。 */
    fun isConnected(schemeId: String): Boolean = find(schemeId)?.id == JYUTPING_ID
    /** 已接引擎的方案（当前只有粤语）。 */
    fun connectedSchemes(): List<Scheme> = CATALOG.filter { it.id == JYUTPING_ID }
    fun layoutHint(schemeId: String): String? = find(schemeId)?.hint
    /**
     * 引擎 ID → 方案（输入路由键序预览用）：把 MultilangEngine.route 的
     * 引擎 ID（kana/hangul/latin/zhuyin/jyutping）映射到本目录对应方案；默认引擎
     * pinyin 不需要额外方案、未收录的返回 null。
     * 只做布局提示查表，不触发下载/安装/引擎切换。
     */
    fun schemeForEngine(engineId: String): Scheme? = when (engineId.trim().lowercase()) {
        "kana" -> find("ja-jaroomaji")
        "hangul" -> find("ko-hangul")
        "latin" -> find("western")
        "zhuyin" -> find("zhuyin")
        // F04a：粤语拼音已收录，路由到本目录方案（安装/切方案仍走事务化安装与引擎选择）。
        "jyutping" -> find("jyutping")
        else -> null
    }
    data class InstallPlan(val scheme: Scheme, val staging: String)
    fun installPlan(schemeId: String): InstallPlan? {
        val s = find(schemeId) ?: return null
        return InstallPlan(s, "staging/" + s.packageFile)
    }
    /** 事务化：校验通过才新增；失败返回 null，调用方保持原集合不变（无半成品）。 */
    fun transactionalInstall(existing: Set<String>, schemeId: String, verifyOk: Boolean): Set<String>? {
        val s = find(schemeId) ?: return null
        if (!verifyOk) return null
        if (existing.contains(s.id)) return existing
        return existing + s.id
    }
    fun uninstall(existing: Set<String>, schemeId: String): Set<String> {
        val s = find(schemeId) ?: return existing
        return existing - s.id
    }

    /** 方案选择器行（§3.1-8）：分组头不可选；方案行可为分组子项。 */
    data class SchemaPickerRow(
        val schema: EngineMessage.Schema? = null,
        val isGroupHeader: Boolean = false,
        val groupKey: String = "",
        val isGroupChild: Boolean = false,
    ) {
        companion object {
            /** 双拼分组键。 */
            const val GROUP_SHUANGPIN = "shuangpin"
        }
    }

    /**
     * 是否双拼方案：kind 含 DoublePinyin。双拼判定的唯一口径（F12 收敛）：
     * `EngineMessageConverter.applySchemaKind` 与方案选择器分组都调此处，
     * 不再各写一份。
     */
    fun isDoublePinyinKind(kind: String): Boolean =
        kind.contains("DoublePinyin", ignoreCase = true)

    /**
     * 方案过滤：只留可选项——id 非空、按 id 去重（首个为准），保持原顺序。
     * 启用口径本身在上游（KeyboardStateManager 只传用户启用的方案 id，
     * 与来源仓“仅展示用户启用的 Rime 方案”同义），这里只防脏数据
     * （空 id、重复 id）进选择器。
     */
    fun filterSelectableSchemes(schemes: List<EngineMessage.Schema>): List<EngineMessage.Schema> {
        val seen = HashSet<String>()
        return schemes.filter { it.id.isNotBlank() && seen.add(it.id) }
    }

    /**
     * 方案选择器行：先过滤，再把双拼方案（内置与自定义不分）归到一个
     * “双拼”分组头下。分组头插在首个双拼方案的位置，组内顺序与原顺序
     * 一致，其余方案顺序不变；无双拼方案时不产生分组头。
     */
    fun buildSchemaPickerRows(schemes: List<EngineMessage.Schema>): List<SchemaPickerRow> {
        val selectable = filterSelectableSchemes(schemes)
        val shuangpin = selectable.filter { isDoublePinyinKind(it.kind) }
        if (shuangpin.isEmpty()) {
            return selectable.map { SchemaPickerRow(schema = it) }
        }
        val rows = ArrayList<SchemaPickerRow>(selectable.size + 1)
        var headerAdded = false
        for (scheme in selectable) {
            if (isDoublePinyinKind(scheme.kind)) {
                if (!headerAdded) {
                    rows += SchemaPickerRow(isGroupHeader = true, groupKey = SchemaPickerRow.GROUP_SHUANGPIN)
                    rows += shuangpin.map { SchemaPickerRow(schema = it, isGroupChild = true) }
                    headerAdded = true
                }
                // 后续双拼已随首个双拼一次归组，不再重复加
            } else {
                rows += SchemaPickerRow(schema = scheme)
            }
        }
        return rows
    }
}
