// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

/**
 * 方案预设目录（纯函数）：8 个方案的静态目录。
 * 方案名（万象/雾凇/小鹤拼音等）属于用户可达的方案名，予以保留；
 * 本目录只承载展示与安装入口，不内置词库数据。
 * 对应关系（2026-11-29，main 43b6793 审计；a2 统一口径）：
 * 8 个预设里只有 "wanxiang" 在 SchemeIdMap 中有显式内置映射
 * （[Preset.builtinSchemaId] = "wanxiang_lite"）；其余 7 个预设
 * （wusong/xiaohe/wubi/bihu/cangjie/zhuyin/jyutping）的
 * builtinSchemaId 为 null、externalSchemaId 指向外置安装包的
 * 期望 schema_id，选中后仅当该 id 真实已装时才落引擎，
 * 未安装则经 SchemeIdMap 回退既有已装首项、绝不假装落到引擎。
 * 已安装的第三方 schema（非内置 ID）在 SchemeIdMap 里按原
 * schema_id 直通，不经本目录；本目录不声称万象外预设已落引擎。
 */
object SchemePresets {

    data class Preset(
        val id: String,
        val name: String,
        val packageName: String,
        val builtinSchemaId: String? = null,
        /**
         * 外置方案的期望 schema_id（安装后由磁盘发现确认）。
         * 与 [builtinSchemaId] 互斥：非空时表示该预设需用户安装外置包，
         * 未安装时不得冒充命中（见 SchemeIdMap.mappedId）。
         */
        val externalSchemaId: String? = null,
    )

    val all: List<Preset> = listOf(
        Preset("wanxiang", "万象拼音", "wanxiang", "wanxiang_lite"),
        // 万象外 7 预设：期望 schema_id 取安装包目录名（与 SchemeIdMapTest 的
        // installedNonBuiltin 已用 "rime-ice" 口径一致）；仅当该 id 真实装入
        // 磁盘池时才命中，未安装仍回退、不假装落引擎。
        Preset("wusong", "雾凇拼音", "rime-ice", externalSchemaId = "rime-ice"),
        Preset("xiaohe", "小鹤拼音", "xiaohe", externalSchemaId = "xiaohe"),
        Preset("wubi", "五笔", "wubi", externalSchemaId = "wubi"),
        Preset("bihu", "笔画", "stroke", externalSchemaId = "stroke"),
        Preset("cangjie", "仓颉", "cangjie", externalSchemaId = "cangjie"),
        Preset("zhuyin", "注音", "zhuyin", externalSchemaId = "zhuyin"),
        Preset("jyutping", "粤语拼音", "jyutping", externalSchemaId = "jyutping")
    )

    fun byId(id: String): Preset? = all.firstOrNull { it.id == id }

    fun byName(name: String): Preset? = all.firstOrNull { it.name == name }

    /** 预设目录 ID 到内置 schema_id 的显式映射（单源，与 SchemeIdMap 共用）。 */
    fun builtinMapping(): Map<String, String> =
        all.mapNotNull { p -> p.builtinSchemaId?.let { p.id to it } }.toMap()

    /**
     * 预设目录 ID 到外置期望 schema_id 的映射（单源）。调用方必须再与
     * 磁盘已装池取交集：仅当期望 id 真实已装时才命中。
     */
    fun externalMapping(): Map<String, String> =
        all.mapNotNull { p -> p.externalSchemaId?.let { p.id to it } }.toMap()
}
