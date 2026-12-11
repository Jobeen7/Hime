// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.compat

import com.jobeen.hime.R
import com.jobeen.hime.skin.model.SkinAction
import com.jobeen.hime.skin.model.WhitelistAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 外观/布局 JSON 直读验收：参考实现的测试资源（已拷入本仓测试资源，
 * 文件名中性化）+ 最小手写文档。未知字段丢弃、超预算拒收、非法值拒收。
 */
class AppearanceJsonReaderTest {

    private fun resource(name: String): String =
        javaClass.classLoader!!.getResourceAsStream(name)!!
            .bufferedReader(Charsets.UTF_8).readText()

    @Test fun layoutFixtureDecodes() {
        val decoded = AppearanceJsonReader.decode(resource("layout-qwerty26.json"))
        assertNotNull(decoded)
        decoded!!
        assertEquals("custom-qwerty", decoded.skinId)
        assertEquals("自定义 26 键", decoded.name)
        val layout = decoded.layout!!
        assertEquals(listOf(10, 9, 7, 5), layout.rows.map { it.size })
        assertEquals(31, layout.keyCount)
        val q = layout.rows[0][0]
        assertEquals("q", q.label)
        assertEquals("1", q.secondaryLabel)
        assertEquals(SkinAction.Text("q"), q.tap)
        assertEquals(1, q.longPress?.size)
        assertEquals(SkinAction.Text("1"), q.longPress?.first())
        // 控制行：模式切换（无等价动作 → 空操作 + issue）、地球键、空格、退格、回车。
        val controls = layout.rows[3]
        assertEquals(SkinAction.Command(WhitelistAction.NONE), controls[0].tap)
        assertEquals(SkinAction.Command(WhitelistAction.SWITCH_SYSTEM_IME), controls[1].tap)
        assertEquals(SkinAction.Command(WhitelistAction.SPACE), controls[2].tap)
        assertEquals(SkinAction.Command(WhitelistAction.DELETE), controls[3].tap)
        assertEquals(SkinAction.Command(WhitelistAction.ENTER), controls[4].tap)
        assertEquals(4.0, controls[2].widthWeight, 0.001)
        assertTrue(decoded.issues.any { it.code == "action_unsupported" })
    }

    @Test fun merged18FixtureDecodes() {
        val decoded = AppearanceJsonReader.decode(resource("layout-merged18.json"))
        assertNotNull(decoded)
        assertEquals(listOf(7, 6, 5, 5), decoded!!.layout!!.rows.map { it.size })
    }

    @Test fun appearanceFixtureDecodes() {
        val decoded = AppearanceJsonReader.decode(resource("appearance-paper.json"))
        assertNotNull(decoded)
        decoded!!
        assertEquals("builtin-paper", decoded.skinId)
        assertNull(decoded.layout)
        val style = decoded.style!!
        assertEquals("#FFFCF6", style.colors["key"])
        assertEquals("#2E261D", style.colors["text"])
        assertEquals("#B0622A", style.colors["accent"])
        assertEquals("#524940", style.darkColors["key"])
        assertEquals(6.0, style.keycap.cornerRadius)
        assertEquals(22.0, style.typography.keySize)
        assertEquals(0.75, style.spacing.visualInsetX)
    }

    @Test fun bareSkinFixtureDecodes() {
        val decoded = AppearanceJsonReader.decode(resource("skin-paper.json"))
        assertNotNull(decoded)
        assertEquals("#FFFCF6", decoded!!.style!!.colors["key"])
    }

    @Test fun unknownFieldsDropped() {
        val original = resource("layout-qwerty26.json")
        val injected = original.replaceFirst(
            "\"id\" : \"custom-qwerty\",",
            "\"id\" : \"custom-qwerty\", \"unknownField\": 1, \"nested\": {\"a\": [1]},",
        )
        val a = AppearanceJsonReader.decode(original)
        val b = AppearanceJsonReader.decode(injected)
        assertNotNull(a)
        assertNotNull(b)
        assertEquals(a!!.layout!!.keyCount, b!!.layout!!.keyCount)
        assertEquals(a.layout.rows.map { it.size }, b.layout.rows.map { it.size })
    }

    @Test fun unknownKeysDroppedLoggedAsIssue() {
        val original = resource("layout-qwerty26.json")
        val injected = original.replaceFirst(
            "\"id\" : \"custom-qwerty\",",
            "\"id\" : \"custom-qwerty\", \"unknownField\": 1, \"nested\": {\"a\": [1]},",
        )
        val decoded = AppearanceJsonReader.decode(injected)
        assertNotNull(decoded)
        val issue = decoded!!.issues.firstOrNull { it.code == "unknown_keys_dropped" }
        assertNotNull(issue)
        // G3-P2-3：诊断文案改模板＋参数，detail 为空；丢了哪些键记在 args 里。
        assertEquals(R.string.skin_issue_unknown_keys_dropped, issue!!.template)
        val shown = issue.args.firstOrNull()?.toString() ?: ""
        assertTrue(shown.contains("unknownField"))
        assertTrue(shown.contains("nested"))
    }

    @Test fun imageSubstringOutsideBackgroundDoesNotRaiseLimit() {
        // "image" 只出现在作者名里、background 无 image 节点：仍按 256 KB 上限。
        val doc = """
            {"formatVersion":1,"id":"img-word","name":"Img","author":"image lover","appearance":"system",
             "skin":{"formatVersion":1,"id":"img-word","name":"Img",
               "variants":{"light":{"colors":{"key":"#FFFFFF","text":"#000000"}}}},
             "candidateBar":{"id":"img-word","name":"Img"}}
        """.trimIndent()
        val padded = doc + " ".repeat(300 * 1024)
        assertNull(AppearanceJsonReader.decode(padded))
        // 不超限时照常解码。
        assertNotNull(AppearanceJsonReader.decode(doc))
    }

    @Test fun backgroundImageNodeRaisesLimit() {
        val doc = """
            {"formatVersion":1,"id":"img-bg","name":"ImgBg","appearance":"system",
             "skin":{"formatVersion":1,"id":"img-bg","name":"ImgBg",
               "variants":{"light":{"colors":{"key":"#FFFFFF"},
                 "background":{"type":"image","image":"asset-1"}}}},
             "candidateBar":{"id":"img-bg","name":"ImgBg"}}
        """.trimIndent()
        val decoded = AppearanceJsonReader.decode(doc)
        assertNotNull(decoded)
        assertEquals("asset-1", decoded!!.style!!.backgroundImage)
        // 带图节点：300 KB 可解，超 2 MB 拒收。
        assertNotNull(AppearanceJsonReader.decode(doc + " ".repeat(300 * 1024)))
        assertNull(AppearanceJsonReader.decode(doc + " ".repeat(2 * 1024 * 1024)))
    }

    @Test fun oversizeRejected() {
        val original = resource("layout-qwerty26.json")
        val padded = original + " ".repeat(1024 * 1024)
        assertNull(AppearanceJsonReader.decode(padded))
        val appearance = resource("appearance-paper.json")
        val paddedAppearance = appearance + " ".repeat(256 * 1024)
        assertNull(AppearanceJsonReader.decode(paddedAppearance))
    }

    @Test fun invalidValuesRejected() {
        val zeroWidth = """
            {"id":"x","name":"X","input":{},"rows":[{"keys":[
              {"label":"q","width":0,"action":{"type":"code","value":"q"}}
            ]}]}
        """.trimIndent()
        assertNull(AppearanceJsonReader.decode(zeroWidth))
        val emptyLabel = """
            {"id":"x","name":"X","input":{},"rows":[{"keys":[
              {"label":"","action":{"type":"code","value":"q"}}
            ]}]}
        """.trimIndent()
        assertNull(AppearanceJsonReader.decode(emptyLabel))
        val badColor = """
            {"formatVersion":1,"id":"x","name":"X","appearance":"system",
             "skin":{"formatVersion":1,"id":"x","name":"X",
               "variants":{"light":{"colors":{"key":"not-a-color"}}}},
             "candidateBar":{"id":"x","name":"X"}}
        """.trimIndent()
        assertNull(AppearanceJsonReader.decode(badColor))
    }

    @Test fun malformedJsonRejected() {
        assertNull(AppearanceJsonReader.decode("{not json"))
        assertNull(AppearanceJsonReader.decode(""))
    }

    @Test fun minimalAppearanceDocDecodes() {
        val doc = """
            {"formatVersion":1,"id":"mini","name":"Mini","appearance":"system",
             "skin":{"formatVersion":1,"id":"mini","name":"Mini",
               "variants":{"light":{"colors":{"key":"#FFFFFF","text":"#000000"}}},
               "typography":{"keySize":22},
               "keycap":{"cornerRadius":6},
               "spacing":{}},
             "candidateBar":{"id":"mini","name":"Mini"}}
        """.trimIndent()
        val decoded = AppearanceJsonReader.decode(doc)
        assertNotNull(decoded)
        assertEquals("#FFFFFF", decoded!!.style!!.colors["key"])
        assertNull(decoded.layout)
    }

    @Test fun minimalLayoutDocDecodes() {
        val doc = """
            {"id":"mini-layout","name":"Mini","input":{},
             "rows":[{"keys":[{"label":"A","action":{"type":"literal","value":"a"}}]}]}
        """.trimIndent()
        val decoded = AppearanceJsonReader.decode(doc)
        assertNotNull(decoded)
        assertEquals(1, decoded!!.layout!!.keyCount)
        assertEquals(SkinAction.Text("a"), decoded.layout.rows[0][0].tap)
        assertNull(decoded.style)
    }

    // E1：FMT-m14 —— SKIN 分支不再丢 decodeSkin 的 issues（image 背景未解析应带回）。
    // 红（旧代码）：裸皮肤分支 issues 恒为空，image_background_unresolved 丢失。
    @Test fun bareSkinBranchKeepsDecodeSkinIssues() {
        val doc = """
            {"formatVersion":1,"id":"imgskin","name":"Img",
             "variants":{"light":{"colors":{"key":"#FFFFFF"},
               "background":{"type":"image","image":"bg.jpg"}}}}
        """.trimIndent()
        val decoded = AppearanceJsonReader.decode(doc)
        assertNotNull(decoded)
        assertTrue(decoded!!.issues.any { it.code == "image_background_unresolved" })
        assertEquals("bg.jpg", decoded.style!!.backgroundImage)
    }

    // E1：FMT-m17 —— decodeSkin 不再丢颜色 alpha（8 位色值原样保留）。
    @Test fun decodeSkinKeepsColorAlpha() {
        val doc = """
            {"formatVersion":1,"id":"alphaskin","name":"Alpha",
             "variants":{"light":{"colors":{"key":"#80FF0000","text":"#FF000000"}}}}
        """.trimIndent()
        val decoded = AppearanceJsonReader.decode(doc)
        assertNotNull(decoded)
        assertEquals("#80FF0000", decoded!!.style!!.colors["key"])
        assertEquals("#000000", decoded.style.colors["text"])
    }

    // E1：FMT-m18 —— 未知 background.type 拒收整文件（与“非法值拒绝”同口径）。
    @Test fun decodeSkinUnknownBackgroundTypeRejectsFile() {
        val doc = """
            {"formatVersion":1,"id":"badbg","name":"Bad",
             "variants":{"light":{"colors":{"key":"#FFFFFF"},
               "background":{"type":"video","color":"#FFFFFF"}}}}
        """.trimIndent()
        assertNull(AppearanceJsonReader.decode(doc))
    }

    // E1：FMT-m19 —— 布局 longPressDelay 解码即丢，记一条 issue（不设模型字段）。
    @Test fun layoutLongPressDelayIgnoredWithIssue() {
        val doc = """
            {"id":"mini-layout","name":"Mini","input":{},"longPressDelay":500,
             "rows":[{"keys":[{"label":"A","action":{"type":"literal","value":"a"}}]}]}
        """.trimIndent()
        val decoded = AppearanceJsonReader.decode(doc)
        assertNotNull(decoded)
        assertEquals(1, decoded!!.layout!!.keyCount)
        assertTrue(decoded.issues.any { it.code == "long_press_delay_ignored" })
    }

    // E1：FMT-m20 —— 未知动作种落空操作 + issue，不再拒收整文件。
    // 红（旧代码）：decode 返回 null，整套布局被炸掉。
    @Test fun layoutUnknownActionFallsBackToNoop() {
        val doc = """
            {"id":"mini-layout","name":"Mini","input":{},
             "rows":[{"keys":[
               {"label":"A","action":{"type":"literal","value":"a"}},
               {"label":"?","action":{"type":"futureAction","value":"x"}}
             ]}]}
        """.trimIndent()
        val decoded = AppearanceJsonReader.decode(doc)
        assertNotNull(decoded)
        assertEquals(2, decoded!!.layout!!.keyCount)
        assertEquals(SkinAction.Text("a"), decoded.layout.rows[0][0].tap)
        assertEquals(SkinAction.Command(WhitelistAction.NONE), decoded.layout.rows[0][1].tap)
        assertTrue(decoded.issues.any { it.code == "unknown_action" })
    }

    // E1：FMT-m38 —— 超 2 MB 的文档在解析前即拒收（粗限为三档上限的最大值）。
    @Test fun oversizedDocRejectedBeforeParse() {
        val big = """{"id":"big","name":"Big","input":{},"rows":[{"keys":[
            {"label":"A","action":{"type":"literal","value":"a"}}]}],
            "padding":"""" + "x".repeat(2 * 1024 * 1024) + """"}"""
        assertNull(AppearanceJsonReader.decode(big))
        // 256 KB 以上、无图的裸皮肤档仍按精确上限拒收。
        val skin = """{"formatVersion":1,"id":"bigskin","name":"Big",
            "variants":{"light":{"colors":{"key":"#FFFFFF"}}},
            "padding":"""" + "x".repeat(300 * 1024) + """"}"""
        assertNull(AppearanceJsonReader.decode(skin))
    }
}
