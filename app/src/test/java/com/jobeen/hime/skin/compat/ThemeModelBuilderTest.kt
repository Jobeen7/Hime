// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.compat

import com.jobeen.hime.skin.model.SkinAction
import com.jobeen.hime.skin.model.WhitelistAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * YAML 主题直读验收：真实主题文件（1492 行，测试资源）+ 最小手写主题。
 * 真实文件的基线值由源文件文本独立算出（`default` 键盘 35 键、
 * 按宽累计分行 [10, 11, 9, 5]），不是手写解析器自证；2026-11-30 已用
 * 独立 YAML 解析器（PyYAML）对同一文件交叉核对：名、8 色、样式 12/22/20/10、
 * 138 别名、35 键、行 [10, 11, 9, 5]、AAHa 链终点为角色名，全部一致。
 * （计划原定的 kaml 基线未跑——kaml 非本仓依赖；PyYAML 是等效的独立基线。）
 */
class ThemeModelBuilderTest {

    private fun realThemeText(): String =
        javaClass.classLoader!!.getResourceAsStream("user_theme_ref.yaml")!!
            .bufferedReader(Charsets.UTF_8).readText()

    @Test fun realThemeParses() {
        val text = realThemeText()
        val parsed = ThemeModelBuilder.parseTheme(text, "real")
        assertNotNull(parsed)
        parsed!!
        assertEquals("夜澜听雨风_咩版", parsed.name)
        assertTrue("colors=${parsed.colors.keys}", parsed.colors.isNotEmpty())
        assertEquals("#000000", parsed.colors["1"])
        assertEquals(12.0, parsed.style.keycap.cornerRadius)
        assertEquals(22.0, parsed.style.typography.keySize)
        assertEquals(20.0, parsed.style.typography.candidateSize)
        assertEquals(4, parsed.layout.rows.size)
        // default 键盘：35 键，行 [10, 11, 9, 5]。
        val model = CompatLayoutMapper.toLayoutModel(parsed.layout)
        assertEquals(35, model.keyCount)
        assertEquals(listOf(10, 11, 9, 5), model.rows.map { it.size })
        assertEquals("q", model.rows[0][0].label)
        // 退格键：功能动作保留，不是 Text。
        val backspace = model.rows[2].first { it.label == "退格" }
        assertEquals(
            SkinAction.Command(WhitelistAction.DELETE),
            backspace.tap,
        )
        // 空格键：宽 40。
        val space = model.rows[3].first { it.label == "空格" }
        assertEquals(40.0, space.widthWeight, 0.001)
        // 回车键：宽 15，动作 ENTER。
        val ret = model.rows[3].first { it.label == "回车" }
        assertEquals(SkinAction.Command(WhitelistAction.ENTER), ret.tap)
        // 未解析到十六进制的别名不进颜色表（终点是角色名/图片引用时跳过并记 issue）。
        assertNull(parsed.colors["AAHa"])
    }

    @Test fun realThemeBuildsSnapshot() {
        val dir = File(System.getProperty("java.io.tmpdir"), "hime-yaml-${System.nanoTime()}").apply { mkdirs() }
        try {
            val snap = ThemeModelBuilder.build(realThemeText(), "yamlskin", File(dir, "assets"), "hash-y")
            assertNotNull(snap)
            snap!!
            assertEquals("夜澜听雨风_咩版", snap.name)
            assertEquals(35, snap.layout.keyCount)
            assertTrue(snap.style.colors.isNotEmpty())
            assertEquals(1, snap.generation)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun minimalThemeParses() {
        val yaml = """
            name: Mini
            colors:
              1: 0xff112233
            style:
              round_corner: 8
              key_text_size: 20
            preset_keyboards:
              default:
                name: "26键默认布局"
                width: 10
                keys: [{click: q}, {click: w, width: 20}, {click: BackSpace, width: 15}]
        """.trimIndent()
        val parsed = ThemeModelBuilder.parseTheme(yaml, "mini")
        assertNotNull(parsed)
        parsed!!
        assertEquals("Mini", parsed.name)
        assertEquals("#112233", parsed.colors["1"])
        assertEquals(8.0, parsed.style.keycap.cornerRadius)
        val model = CompatLayoutMapper.toLayoutModel(parsed.layout)
        assertEquals(3, model.keyCount)
        assertEquals(1, model.rows.size)
        assertEquals(20.0, model.rows[0][1].widthWeight, 0.001)
        assertEquals(
            SkinAction.Command(WhitelistAction.DELETE),
            model.rows[0][2].tap,
        )
    }

    @Test fun themeWithoutKeyboardsReturnsNull() {
        assertNull(ThemeModelBuilder.parseTheme("name: x\nstyle:\n  round_corner: 1\n", "t"))
        assertNull(ThemeModelBuilder.parseTheme("", "t"))
    }

    @Test fun yamlSizeLimitEnforced() {
        val big = "name: x\n" + "a: " + "x".repeat(2 * 1024 * 1024)
        assertNull(ThemeModelBuilder.parseTheme(big, "big"))
    }

    @Test fun themeModelBuilderDirectEntry() {
        val yaml = """
            name: Mini
            preset_keyboards:
              default:
                width: 10
                keys: [{click: q}, {click: w}]
        """.trimIndent()
        val layout = ThemeModelBuilder.parseTheme(yaml, "mini")?.layout
        assertNotNull(layout)
        assertEquals(2, CompatLayoutMapper.toLayoutModel(layout!!).keyCount)
        assertNull(ThemeModelBuilder.parseTheme("  ", "t")?.layout)
        assertNull(ThemeModelBuilder.parseTheme("name: x\n", "t")?.layout)
    }

    // E1：FMT-m5 —— 非法颜色值不再静默丢弃，记一条去重 issue。
    // 红（旧代码）：非法值跳过且 issues 里无任何记录。
    @Test fun invalidColorValuesAreReportedNotSilentlyDropped() {
        val yaml = """
            name: Mini
            colors:
              1: 0xff112233
              2: zzz
              3: "#gggggg"
            preset_color_schemes:
              default:
                4: also-bad
            preset_keyboards:
              default:
                width: 10
                keys: [{click: q}]
        """.trimIndent()
        val parsed = ThemeModelBuilder.parseTheme(yaml, "mini")
        assertNotNull(parsed)
        parsed!!
        assertEquals("#112233", parsed.colors["1"])
        assertNull(parsed.colors["2"])
        assertNull(parsed.colors["3"])
        assertNull(parsed.colors["4"])
        val bad = parsed.issues.filter { it.code == "invalid_color_value" }
        assertEquals(1, bad.size)
        assertEquals(listOf(3), bad[0].args)
    }

    // E1：FMT-m6 —— parseTheme 返回 null 时已积累的 issues 不再丢弃。
    // 红（旧代码）：issuesOut 不存在，调用方只能看到 null。
    @Test fun parseThemeNullStillFlushesAccumulatedIssues() {
        val yaml = """
            name: Mini
            colors:
              1: 0xff112233
            fallback_colors:
              AAHa: missingRole
        """.trimIndent()
        val flushed = mutableListOf<com.jobeen.hime.skin.model.SkinIssue>()
        val parsed = ThemeModelBuilder.parseTheme(yaml, "mini", flushed)
        assertNull(parsed)
        assertTrue(
            "expected unresolved_color_alias in $flushed",
            flushed.any { it.code == "unresolved_color_alias" },
        )
    }

    // E1：FMT-m35 —— round_corner 是被消费项，不再列进 SKIPPED_TOP_KEYS；
    // key_colors 仍只记汇总 issue 后丢弃（格式差距，不另造字段）。
    @Test fun roundCornerIsConsumedNotSkipped_keyColorsStillReported() {
        val yaml = """
            name: Mini
            round_corner: 5
            key_colors:
              q: 0xff000000
            colors:
              1: 0xff112233
            preset_keyboards:
              default:
                width: 10
                keys: [{click: q}]
        """.trimIndent()
        val parsed = ThemeModelBuilder.parseTheme(yaml, "mini")
        assertNotNull(parsed)
        parsed!!
        assertEquals(5.0, parsed.style.keycap.cornerRadius)
        val skipped = parsed.issues.filter { it.code == "unsupported_sections_skipped" }
        assertEquals(1, skipped.size)
        assertTrue(skipped[0].args.any { (it as? String)?.contains("key_colors") == true })
        assertTrue(skipped[0].args.none { (it as? String)?.contains("round_corner") == true })
    }

    @Test fun compatMapperStableIdNoCollision() {
        val layout = CompatLayout(
            layoutId = "L",
            name = "L",
            rows = listOf(
                listOf(CompatKey(label = "q", text = "q")),
                listOf(CompatKey(label = "q", text = "q")),
            ),
            style = CompatStyleSnapshot(),
        )
        val model = CompatLayoutMapper.toLayoutModel(layout)
        val ids = model.rows.flatten().map { it.stableId }
        assertEquals(2, ids.toSet().size)
        assertTrue(ids[0].startsWith("r0c0-"))
        assertTrue(ids[1].startsWith("r1c0-"))
    }
}
