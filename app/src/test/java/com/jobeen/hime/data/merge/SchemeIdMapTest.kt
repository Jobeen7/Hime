package com.jobeen.hime.data.merge

import org.junit.Assert.assertEquals
import org.junit.Test

class SchemeIdMapTest {

    @Test
    fun builtinIds_include14And15And17Keys() {
        // 登记：内置方案集在 lite/t9/english/mixedcode 之后追加三项，
        // 顺序与 tools/wanxiang-builtin/default.yaml 的 schema_list 一致。
        // 15 键由 companion schema 批并入（#313）；14/17 键由 #312 登记。
        assertEquals(
            listOf(
                "wanxiang_lite",
                "wanxiang_t9",
                "wanxiang_english",
                "wanxiang_mixedcode",
                "wanxiang_14key",
                "wanxiang_15key",
                "wanxiang_17key",
            ),
            SchemeIdMap.BUILTIN_IDS,
        )
    }

    @Test
    fun direct14And17Ids_passthrough() {
        assertEquals("wanxiang_14key", SchemeIdMap.mappedId("wanxiang_14key"))
        assertEquals("wanxiang_17key", SchemeIdMap.mappedId("wanxiang_17key"))
        assertEquals("wanxiang_14key", SchemeIdMap.mappedId("wanxiang_14key"))
        assertEquals("wanxiang_17key", SchemeIdMap.mappedId("wanxiang_17key"))
        assertEquals(
            "wanxiang_14key",
            SchemeIdMap.startupTarget("wanxiang_14key", SchemeIdMap.BUILTIN_IDS, "wanxiang_lite"),
        )
        assertEquals(
            "wanxiang_17key",
            SchemeIdMap.previewTarget("wanxiang_17key", SchemeIdMap.BUILTIN_IDS, "wanxiang_lite"),
        )
        // 大小写/空白归一后仍直通。
        assertEquals("wanxiang_14key", SchemeIdMap.mappedId(" WanXiang_14Key "))
    }

    @Test
    fun direct15Id_passthrough() {
        assertEquals("wanxiang_15key", SchemeIdMap.mappedId("wanxiang_15key"))
        assertEquals("wanxiang_15key", SchemeIdMap.mappedId("wanxiang_15key"))
        assertEquals(
            "wanxiang_15key",
            SchemeIdMap.startupTarget("wanxiang_15key", SchemeIdMap.BUILTIN_IDS, "wanxiang_lite"),
        )
        assertEquals(
            "wanxiang_15key",
            SchemeIdMap.previewTarget("wanxiang_15key", SchemeIdMap.BUILTIN_IDS, "wanxiang_lite"),
        )
    }

    @Test
    fun preset_wanxiang_mapsToBuiltinDefault() {
        assertEquals("wanxiang_lite", SchemeIdMap.mappedId("wanxiang"))
    }

    @Test
    fun directBuiltinId_passthrough() {
        assertEquals("wanxiang_t9", SchemeIdMap.mappedId("wanxiang_t9"))
        assertEquals("wanxiang_english", SchemeIdMap.mappedId("wanxiang_english"))
    }

    @Test
    fun caseAndWhitespace_normalized() {
        assertEquals("wanxiang_lite", SchemeIdMap.mappedId("  WANXIANG  "))
        assertEquals("wanxiang_t9", SchemeIdMap.mappedId(" WanXiang_T9 "))
    }

    @Test
    fun emptyOrNull_strictNoHit_keepsFallback() {
        assertEquals(null, SchemeIdMap.mappedId(null))
        assertEquals(null, SchemeIdMap.mappedId(""))
        assertEquals(null, SchemeIdMap.mappedId("   "))
        assertEquals(
            SchemeIdMap.DEFAULT_ID,
            SchemeIdMap.startupTarget(null, SchemeIdMap.BUILTIN_IDS, SchemeIdMap.DEFAULT_ID),
        )
    }

    @Test
    fun unknown_strictNoHit_keepsFallback() {
        assertEquals(null, SchemeIdMap.mappedId("wusong"))
        assertEquals(null, SchemeIdMap.mappedId("nonexistent"))
        assertEquals(
            "wanxiang_lite",
            SchemeIdMap.startupTarget("wusong", SchemeIdMap.BUILTIN_IDS, "wanxiang_lite"),
        )
    }

    @Test
    fun installedNonBuiltin_passthrough() {
        // H4：已装的非内置 schema 按原 schema_id 直通，不回 wanxiang_lite
        val installed = listOf("wanxiang_lite", "rime-ice", "custom_x")
        assertEquals("rime-ice", SchemeIdMap.mappedId("rime-ice", installed))
        assertEquals("rime-ice", SchemeIdMap.mappedId(" RIME-ICE ", installed))
        assertEquals("rime-ice", SchemeIdMap.startupTarget("rime-ice", installed, "wanxiang_lite"))
        assertEquals("custom_x", SchemeIdMap.mappedId("custom_x", installed))
    }

    @Test
    fun presetWithoutMapping_doesNotPretend() {
        // 万象外预设无内置对应：期望外置 id 未装时严格映射返回 null，启动不切换
        val installed = listOf("wanxiang_lite", "wanxiang_t9")
        assertEquals(null, SchemeIdMap.mappedId("wusong", installed))
        assertEquals("wanxiang_lite", SchemeIdMap.startupTarget("wusong", installed, "wanxiang_lite"))
    }

    @Test
    fun externalPreset_installedHits_notInstalledDoesNotPretend() {
        // 万象外 7 预设：期望外置 id 真实已装时命中，未装不假命中
        val withIce = listOf("wanxiang_lite", "rime-ice")
        assertEquals("rime-ice", SchemeIdMap.mappedId("wusong", withIce))
        assertEquals("rime-ice", SchemeIdMap.startupTarget("wusong", withIce, "wanxiang_lite"))
        assertEquals("rime-ice", SchemeIdMap.mappedId("wusong", withIce))
        val without = listOf("wanxiang_lite", "wanxiang_t9")
        assertEquals(null, SchemeIdMap.mappedId("xiaohe", without))
        // bihu 期望 stroke
        assertEquals("stroke", SchemeIdMap.mappedId("bihu", listOf("stroke")))
        // F04a：粤语拼音预设期望外置 id "jyutping"，已装命中、未装不假命中
        assertEquals("jyutping", SchemeIdMap.mappedId("jyutping", listOf("wanxiang_lite", "jyutping")))
        assertEquals("jyutping", SchemeIdMap.startupTarget("jyutping", listOf("wanxiang_lite", "jyutping"), "wanxiang_lite"))
        assertEquals(null, SchemeIdMap.mappedId("jyutping", without))
        assertEquals("wanxiang_lite", SchemeIdMap.startupTarget("jyutping", without, "wanxiang_lite"))
    }

    @Test
    fun startupTarget_explicitHit_applies() {
        val installed = listOf("wanxiang_lite", "wanxiang_t9")
        // 预设 wanxiang -> wanxiang_lite 已装，应用
        assertEquals("wanxiang_lite", SchemeIdMap.startupTarget("wanxiang", installed, "wanxiang_t9"))
        // 直接 schema_id 已装，应用
        assertEquals("wanxiang_t9", SchemeIdMap.startupTarget("wanxiang_t9", installed, "wanxiang_lite"))
    }

    @Test
    fun startupTarget_notInstalled_fallsBackWithoutBlindSwitch() {
        val installed = listOf("wanxiang_t9", "wanxiang_mixedcode")
        // wanxiang 映射的 wanxiang_lite 不在已装 -> 回退既有首项，不切默认
        assertEquals("wanxiang_t9", SchemeIdMap.startupTarget("wanxiang", installed, "wanxiang_t9"))
        // 未知偏好 -> 回退既有首项
        assertEquals("wanxiang_t9", SchemeIdMap.startupTarget("wusong", installed, "wanxiang_t9"))
        assertEquals("wanxiang_t9", SchemeIdMap.startupTarget("nonexistent", installed, "wanxiang_t9"))
    }

    @Test
    fun startupTarget_unset_doesNotInterfere() {
        val installed = listOf("wanxiang_lite", "wanxiang_t9")
        assertEquals("wanxiang_t9", SchemeIdMap.startupTarget(null, installed, "wanxiang_t9"))
        assertEquals("wanxiang_t9", SchemeIdMap.startupTarget("", installed, "wanxiang_t9"))
        assertEquals("wanxiang_t9", SchemeIdMap.startupTarget("   ", installed, "wanxiang_t9"))
        // 无 fallback 时未设置返回 null，调用方保持无方案
        assertEquals(null, SchemeIdMap.startupTarget(null, installed, null))
    }

    @Test
    fun startupTarget_emptyFallbackChain() {
        // 落空回退链：严格映射不命中时回 null，startupTarget 回退 fallback
        assertEquals(null, SchemeIdMap.mappedId(null))
        assertEquals(null, SchemeIdMap.mappedId("unknown"))
        assertEquals(null, SchemeIdMap.mappedId("unknown", listOf("wanxiang_t9")))
        assertEquals("wanxiang_t9", SchemeIdMap.startupTarget("unknown", listOf("wanxiang_t9"), "wanxiang_t9"))
        // 空已装列表 + 无 fallback -> null，不造假 ID
        assertEquals(null, SchemeIdMap.startupTarget("wanxiang", emptyList(), null))
    }

    @Test
    fun previewTarget_matchesStartupTarget() {
        // A1：预览与启动同严格顺序，同一池与 fallback 下结果一致
        val installed = listOf("wanxiang_t9", "wanxiang_mixedcode")
        assertEquals(
            SchemeIdMap.startupTarget("wanxiang_t9", installed, "wanxiang_mixedcode"),
            SchemeIdMap.previewTarget("wanxiang_t9", installed, "wanxiang_mixedcode"),
        )
        // 未命中：预览不冒充 resolve 的保可用回退，均保持 fallback
        assertEquals(
            "wanxiang_t9",
            SchemeIdMap.previewTarget("wusong", installed, "wanxiang_t9"),
        )
        assertEquals(
            SchemeIdMap.startupTarget("wusong", installed, "wanxiang_t9"),
            SchemeIdMap.previewTarget("wusong", installed, "wanxiang_t9"),
        )
        // 未设置保持 fallback，不干扰
        assertEquals(
            "wanxiang_t9",
            SchemeIdMap.previewTarget(null, installed, "wanxiang_t9"),
        )
    }

    @Test
    fun previewDiskPool_nonBuiltinHit_andMissKeepsFallback() {
        // A1：预览走真实磁盘已装池（含非内置 ID），与启动同一池、同 fallback 结果一致
        val diskPool = listOf("rime-ice", "wanxiang_t9")
        assertEquals(
            SchemeIdMap.startupTarget("rime-ice", diskPool, "wanxiang_t9"),
            SchemeIdMap.previewTarget("rime-ice", diskPool, "wanxiang_t9"),
        )
        assertEquals("rime-ice", SchemeIdMap.previewTarget("rime-ice", diskPool, "wanxiang_t9"))
        // 磁盘池未含内置默认时，落空不借内置列表造命中，保持 fallback（不盲切）
        assertEquals("wanxiang_t9", SchemeIdMap.previewTarget("wanxiang", diskPool, "wanxiang_t9"))
        assertEquals(
            SchemeIdMap.startupTarget("wanxiang", diskPool, "wanxiang_t9"),
            SchemeIdMap.previewTarget("wanxiang", diskPool, "wanxiang_t9"),
        )
    }

    @Test
    fun previewDiskPool_emptyKeepsFallback_noBlindSwitch() {
        // 磁盘池为空时预览与启动均保持 fallback，不引入内置默认冒充命中
        assertEquals("fallback", SchemeIdMap.previewTarget("rime-ice", emptyList(), "fallback"))
        assertEquals(
            SchemeIdMap.startupTarget("rime-ice", emptyList(), "fallback"),
            SchemeIdMap.previewTarget("rime-ice", emptyList(), "fallback"),
        )
    }

    @Test
    fun availableSubset_respectsInstalled() {
        val installed = listOf("wanxiang_mixedcode", "wanxiang_t9")
        assertEquals("wanxiang_t9", SchemeIdMap.mappedId("wanxiang_t9", installed))
        // wanxiang 映射到的默认不在已装集合时，严格映射不命中，启动回退用调用方 fallback
        assertEquals(null, SchemeIdMap.mappedId("wanxiang", installed))
        assertEquals(
            "wanxiang_mixedcode",
            SchemeIdMap.startupTarget("wanxiang", installed, "wanxiang_mixedcode"),
        )
        assertEquals(
            "wanxiang_mixedcode",
            SchemeIdMap.startupTarget("unknown", installed, "wanxiang_mixedcode"),
        )
    }
}
