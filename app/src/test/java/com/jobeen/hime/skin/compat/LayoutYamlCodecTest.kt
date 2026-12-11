// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.compat

import com.jobeen.hime.R
import com.jobeen.hime.skin.layout.LayoutKeyModel
import com.jobeen.hime.skin.layout.LayoutModel
import com.jobeen.hime.skin.model.SkinAction
import com.jobeen.hime.skin.model.WhitelistAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class LayoutYamlCodecTest {

    private fun key(
        stableId: String,
        label: String,
        width: Double,
        tap: SkinAction? = SkinAction.Text(label),
    ) = LayoutKeyModel(
        stableId = stableId,
        label = label,
        widthWeight = width,
        rowSpan = 1,
        alignSpanEnd = false,
        tap = tap,
        swipeUp = null,
        swipeDown = null,
        longPress = null,
    )

    private fun sampleModel() = LayoutModel(
        layoutId = "layout-yaml",
        name = "YAML 测试",
        rows = listOf(
            listOf(
                key("k1", "q", 0.1),
                key("k2", "w", 0.1, tap = SkinAction.Command(WhitelistAction.DELETE)),
                key("k3", "你好", 0.2, tap = SkinAction.Text("你好")),
            ),
            listOf(
                key("k4", "空格", 0.6, tap = SkinAction.Command(WhitelistAction.SPACE)),
            ),
        ),
    )

    @Test fun roundTrip_rowAndKeyCountsMatch() {
        val model = sampleModel()
        val yaml = LayoutYamlCodec.encode(mapOf(model.layoutId to model))
        assertTrue(yaml.contains("preset_keyboards"))
        assertTrue(yaml.contains("layout-yaml"))
        val decoded = LayoutYamlCodec.decode(yaml)
        assertEquals(1, decoded.layouts.size)
        val back = decoded.layouts.getValue("layout-yaml")
        assertEquals(model.name, back.name)
        assertEquals(2, back.rows.size)
        assertEquals(3, back.rows[0].size)
        assertEquals(1, back.rows[1].size)
        // 行／键数一致是验收口径；标签、宽度、动作逐项一致。
        assertEquals(listOf("q", "w", "你好"), back.rows[0].map { it.label })
        assertEquals(listOf("k1", "k2", "k3"), back.rows[0].map { it.stableId })
        assertEquals(0.1, back.rows[0][0].widthWeight, 0.01)
        assertEquals(0.2, back.rows[0][2].widthWeight, 0.01)
        assertEquals(SkinAction.Text("q"), back.rows[0][0].tap)
        assertEquals(SkinAction.Command(WhitelistAction.DELETE), back.rows[0][1].tap)
        assertEquals(SkinAction.Text("你好"), back.rows[0][2].tap)
        assertEquals(SkinAction.Command(WhitelistAction.SPACE), back.rows[1][0].tap)
    }

    @Test fun roundTrip_heightTiers() {
        val model = LayoutModel(
            layoutId = "layout-tiers",
            name = "分档",
            rows = listOf(listOf(key("k1", "q", 1.0))),
            heightPercent = 100.0,
            heightPercentLandscape = 80.0,
            heightPercentTablet = 140.0,
            heightPercentTabletLandscape = 120.0,
        )
        val yaml = LayoutYamlCodec.encode(mapOf(model.layoutId to model))
        val back = LayoutYamlCodec.decode(yaml).layouts.getValue("layout-tiers")
        assertEquals(100.0, back.heightPercent!!, 1e-9)
        assertEquals(80.0, back.heightPercentLandscape!!, 1e-9)
        assertEquals(140.0, back.heightPercentTablet!!, 1e-9)
        assertEquals(120.0, back.heightPercentTabletLandscape!!, 1e-9)
    }

    @Test fun decode_heightTierOutOfRange_ignored() {
        val yaml = """
            name: "越界"
            config_version: "1.0"
            preset_keyboards:
              layout-range:
                name: "越界"
                width: 10
                height: 60
                columns: -1
                hime:
                  height_percent: 100
                  height_percent_landscape: 250
                  height_percent_tablet: 10
                keys:
                  - label: "a"
                    width: 100
                    height: 60
                    click: "a"
        """.trimIndent()
        val decoded = LayoutYamlCodec.decode(yaml)
        val back = decoded.layouts.getValue("layout-range")
        assertEquals(100.0, back.heightPercent!!, 1e-9)
        assertNull(back.heightPercentLandscape)
        assertNull(back.heightPercentTablet)
        assertNull(back.heightPercentTabletLandscape)
        // E1：FMT-m7 —— 越界档位不再静默忽略，记 issue（与 JSON 侧同口径）。
        // 红（旧代码）：issues 为空，250 / 10 两档无声消失。
        val tierIssues = decoded.issues.filter {
            it.template == R.string.layout_issue_height_percent_landscape ||
                it.template == R.string.layout_issue_height_percent_tablet
        }
        assertEquals(2, tierIssues.size)
    }

    @Test fun roundTrip_twoLayouts() {
        val a = sampleModel()
        val b = LayoutModel(
            layoutId = "layout-b",
            name = "乙",
            rows = listOf(listOf(key("x1", "a", 1.0))),
        )
        val yaml = LayoutYamlCodec.encode(mapOf(a.layoutId to a, b.layoutId to b))
        val decoded = LayoutYamlCodec.decode(yaml)
        assertEquals(2, decoded.layouts.size)
        assertEquals(1, decoded.layouts.getValue("layout-b").rows[0].size)
    }

    @Test fun encode_refusesInvalidModel() {
        val bad = LayoutModel(
            layoutId = "layout-bad",
            name = "坏",
            rows = listOf(
                listOf(key("k1", "q", 0.7), key("k2", "w", 0.6)),
            ),
        )
        try {
            LayoutYamlCodec.encode(mapOf(bad.layoutId to bad))
            fail("行宽和 > 1.0 应拒绝导出")
        } catch (e: LayoutYamlCodec.YamlException) {
            assertEquals(R.string.layout_issue_export_blocked, e.template)
            assertEquals(listOf("坏", 1), e.args)
        }
    }

    @Test fun decode_foreignTheme_withoutHimeBlock() {
        // 外来标准主题：无 hime 节点，按 token／预置键解析，单行。
        val foreign = """
            name: "外来"
            config_version: "1.0"
            preset_keys:
              my_back:
                send: "BackSpace"
            preset_keyboards:
              layout-foreign:
                name: "外来布局"
                width: 10
                height: 60
                columns: -1
                keys:
                  - label: "a"
                    width: 10
                    height: 60
                    click: "a"
                  - label: "⌫"
                    width: 10
                    height: 60
                    click: "my_back"
        """.trimIndent()
        val decoded = LayoutYamlCodec.decode(foreign)
        val back = decoded.layouts.getValue("layout-foreign")
        assertEquals(1, back.rows.size)
        assertEquals(2, back.rows[0].size)
        assertEquals(SkinAction.Text("a"), back.rows[0][0].tap)
        assertEquals(SkinAction.Command(WhitelistAction.DELETE), back.rows[0][1].tap)
        assertTrue(
            decoded.issues.any {
                it.template == R.string.layout_issue_yaml_no_rows &&
                    it.args == listOf("layout-foreign")
            },
        )
    }

    @Test fun decode_unknownToken_fallsBackToLabelTextWithIssue() {
        val yaml = """
            name: "未知 token"
            config_version: "1.0"
            preset_keyboards:
              layout-unk:
                name: "未知"
                width: 10
                height: 60
                columns: -1
                keys:
                  - label: "X"
                    width: 100
                    height: 60
                    click: "SomeUnknownToken"
        """.trimIndent()
        val decoded = LayoutYamlCodec.decode(yaml)
        val back = decoded.layouts.getValue("layout-unk")
        assertEquals(SkinAction.Text("X"), back.rows[0][0].tap)
        assertTrue(decoded.issues.isNotEmpty())
    }

    @Test fun decode_rejectsMalformed() {
        // 缺 preset_keyboards。
        try {
            LayoutYamlCodec.decode("name: \"空\"\nconfig_version: \"1.0\"\n")
            fail("应拒绝")
        } catch (e: LayoutYamlCodec.YamlException) {
            assertEquals(R.string.layout_issue_yaml_missing_keyboards, e.template)
        }
        // Tab 缩进。
        try {
            LayoutYamlCodec.decode("preset_keyboards:\n\tlayout-a:\n\t\tname: \"x\"\n")
            fail("应拒绝 Tab 缩进")
        } catch (e: LayoutYamlCodec.YamlException) {
            assertEquals(R.string.layout_issue_yaml_tab_indent, e.template)
            assertEquals(listOf(2), e.args)
        }
        // E1 FMT-m33：1 空格缩进拒收（缩进须为 2 的倍数，见文件头口径说明）。
        try {
            LayoutYamlCodec.decode("preset_keyboards:\n layout-a:\n  name: \"x\"\n")
            fail("应拒绝 1 空格缩进")
        } catch (e: LayoutYamlCodec.YamlException) {
            assertEquals(R.string.layout_issue_yaml_odd_indent, e.template)
            assertEquals(listOf(2), e.args)
        }
        // 未闭合引号。
        try {
            LayoutYamlCodec.decode("preset_keyboards:\n  layout-a:\n    name: \"未闭合\n")
            fail("应拒绝未闭合引号")
        } catch (e: LayoutYamlCodec.YamlException) {
            assertEquals(R.string.layout_issue_yaml_unclosed_double, e.template)
        }
        // 空文件。
        try {
            LayoutYamlCodec.decode("   \n# 只有注释\n")
            fail("应拒绝空文件")
        } catch (e: LayoutYamlCodec.YamlException) {
            assertEquals(R.string.layout_issue_yaml_empty_file, e.template)
        }
    }

    @Test fun decode_labelWithSpecialChars_roundTrip() {
        // 标签含 #、:、引号：导出用 JSON 引号，解析须原样还原。
        val model = LayoutModel(
            layoutId = "layout-special",
            name = "特殊",
            rows = listOf(
                listOf(
                    key("s1", "a#b", 0.5),
                    key("s2", "x:y", 0.5, tap = SkinAction.Text("x:y")),
                ),
            ),
        )
        val yaml = LayoutYamlCodec.encode(mapOf(model.layoutId to model))
        val back = LayoutYamlCodec.decode(yaml).layouts.getValue("layout-special")
        assertEquals(listOf("a#b", "x:y"), back.rows[0].map { it.label })
        assertEquals(SkinAction.Text("x:y"), back.rows[0][1].tap)
    }

    @Test fun decode_switchLayoutPreset_resolves() {
        val yaml = """
            name: "切布局"
            config_version: "1.0"
            preset_keys:
              go_custom:
                send: "Eisu_toggle"
                select: "custom:layout-9"
            preset_keyboards:
              layout-sw:
                name: "切"
                width: 10
                height: 60
                columns: -1
                keys:
                  - label: "切"
                    width: 100
                    height: 60
                    click: "go_custom"
        """.trimIndent()
        val back = LayoutYamlCodec.decode(yaml).layouts.getValue("layout-sw")
        assertEquals(
            SkinAction.Command(WhitelistAction.SWITCH_LAYOUT, "custom:layout-9"),
            back.rows[0][0].tap,
        )
    }

    // E1：FMT-m6（LayoutYamlCodec 侧）—— 全键盘非法时抛出的 YamlException
    // 不再丢弃已积累的 issues；异常自带 per-keyboard 诊断。
    // 红（旧代码）：YamlException 只有 template/args，issues 丢失。
    @Test fun decode_allKeyboardsInvalid_exceptionCarriesIssues() {
        val yaml = """
            preset_keyboards:
              bad1:
                keys: not-a-map
              bad2: 42
        """.trimIndent()
        try {
            LayoutYamlCodec.decode(yaml)
            throw AssertionError("expected YamlException")
        } catch (e: LayoutYamlCodec.YamlException) {
            assertTrue("expected accumulated issues, got ${e.issues}", e.issues.isNotEmpty())
        }
    }

    // E1：FMT-m9 —— 无主题层对应字段的动作导出为 {"command": "none"} 占位，
    // 文件头注写明这是 Hime 内部占位、精确动作只在 hime 节点；导回读作无操作。
    // 红（旧代码）：头注无此说明，外部加载器读到未知命令 none 行为未定义。
    @Test fun encode_unmappableAction_emitsDocumentedNonePlaceholder() {
        val model = LayoutModel(
            layoutId = "layout-none",
            name = "占位",
            rows = listOf(
                listOf(
                    key(
                        "k1", "q", 1.0,
                        tap = SkinAction.Combine(
                            listOf(SkinAction.Text("a"), SkinAction.Text("b")),
                        ),
                    ),
                ),
            ),
        )
        val yaml = LayoutYamlCodec.encode(mapOf(model.layoutId to model))
        assertTrue(yaml.contains("Hime 内部占位"))
        assertTrue(yaml.contains("command: \"none\""))
        val back = LayoutYamlCodec.decode(yaml).layouts.getValue("layout-none")
        assertEquals(
            SkinAction.Combine(listOf(SkinAction.Text("a"), SkinAction.Text("b"))),
            back.rows[0][0].tap,
        )
    }

    // E1：FMT-m10 —— YAML 导出宽度写全精度，不再截断到 2 位小数。
    // 红（旧代码）：0.333333 导出为 33.33，一次性精度损失。
    @Test fun encode_widthKeepsFullPrecision() {
        val model = LayoutModel(
            layoutId = "layout-prec",
            name = "精度",
            rows = listOf(
                listOf(
                    key("k1", "a", 1.0 / 3.0),
                    key("k2", "b", 1.0 / 3.0),
                    key("k3", "c", 1.0 / 3.0),
                ),
            ),
        )
        val yaml = LayoutYamlCodec.encode(mapOf(model.layoutId to model))
        assertTrue("expected full precision width in export", yaml.contains("33.33333333333333"))
        assertTrue(!yaml.contains("33.33,") && !yaml.contains("33.33\n"))
        val back = LayoutYamlCodec.decode(yaml).layouts.getValue("layout-prec")
        assertEquals(1.0 / 3.0, back.rows[0][0].widthWeight, 1e-9)
    }

    @Test fun missingStableId_derivedFromRowCol_deterministically() {
        // M-F7 守门（报告 FMT-M8，YAML 侧）：缺 stableId 的键按行列
        // 确定性派生（r{行}c{列}，0 起，与 JSON／CrossDevice 同口径）；
        // 两次解码同一文件得到同一组 id。现状是随机 UUID，每次不同，
        // 且不记 issue。
        val yaml = """
            name: "测"
            config_version: "1.0"
            preset_keyboards:
              layout-x:
                name: "测"
                width: 10
                height: 60
                columns: -1
                keys:
                  - label: "q"
                    width: 50
                    height: 60
                    hime:
                      row: 1
                  - label: "w"
                    width: 50
                    height: 60
                    hime:
                      row: 1
                  - label: "a"
                    width: 50
                    height: 60
                    hime:
                      row: 2
        """.trimIndent()
        val first = LayoutYamlCodec.decode(yaml).layouts.getValue("layout-x")
        val second = LayoutYamlCodec.decode(yaml).layouts.getValue("layout-x")
        val firstIds = first.rows.flatten().map { it.stableId }
        assertEquals(listOf("r0c0", "r0c1", "r1c0"), firstIds)
        assertEquals(firstIds, second.rows.flatten().map { it.stableId })
    }
}
