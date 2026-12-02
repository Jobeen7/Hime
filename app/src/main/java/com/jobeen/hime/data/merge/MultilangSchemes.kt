// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

/** F04 多语种 Rime 方案与释义（纯函数）：按需安装清单、事务化安装（校验失败回滚）、键位提示映射。真实下载/写盘由调用方承载；方案查表另供输入路由键序预览取布局提示（见 [schemeForEngine]），不做引擎切换。 */
object MultilangSchemes {
    data class Scheme(val id: String, val display: String, val schemaId: String, val packageFile: String, val hint: String)
    val CATALOG = listOf(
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
        Scheme("vi", "越南语", "vi", "vi.zip", "european"),
        // F04a 粤语拼音：唯一留存的 F04 引擎（其余 6 引擎已剔除）。
        // 方案本体为 Hime 自带 Rime 方案包（assets/schemes/jyutping.zip），
        // 经事务化安装后落盘，scheme_id 即 "jyutping"。
        Scheme("jyutping", "粤语拼音", "jyutping", "jyutping.zip", "european")
    )
    fun find(id: String): Scheme? = CATALOG.find { it.id == id } ?: CATALOG.find { it.schemaId == id }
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
}
