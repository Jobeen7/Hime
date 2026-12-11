// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.compat

import com.jobeen.hime.R
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 兼容读器旧口径：YAML 走真实 preset_keyboards 形（旧顶层 keys: 子集已随
 * 旧解析删除而失效，现由 ThemeModelBuilder 直读）；BDS 验收已移入 BdsSkinParserTest；
 * 自有布局 JSON 口径不变。
 */
class SkinCompatReadersTest {

    @Test fun themeYamlParses() {
        val yaml = """
            name: TestTheme
            preset_keyboards:
              default:
                width: 10
                keys: [{click: q}, {click: w, width: 20}]
        """.trimIndent()
        val layout = ThemeModelBuilder.parseTheme(yaml, "t1")?.layout
        assertNotNull(layout)
        assertEquals("TestTheme", layout!!.name)
        assertEquals(1, layout.rows.size)
        assertEquals("q", layout.rows[0][0].label)
        val model = CompatLayoutMapper.toLayoutModel(layout)
        assertEquals(2, model.keyCount)
        assertEquals("t1", model.layoutId)
        assertEquals(20.0, model.rows[0][1].widthWeight, 0.001)
    }

    @Test fun themeYamlBlankReturnsNull() {
        assertNull(ThemeModelBuilder.parseTheme("  ", "t2")?.layout)
        assertNull(ThemeModelBuilder.parseTheme("name: x\n", "t2")?.layout)
    }

    @Test fun customJsonParses() {
        val json = """{"name":"SY","background":"b.png","rows":[{"keys":[{"label":"A","text":"a","width":2},{"label":"B","text":"b"}]}]}"""
        val tree = Json.parseToJsonElement(json) as JsonObject
        val layout = CustomLayoutReader.parse(tree, "sy1")
        assertNotNull(layout)
        assertEquals("SY", layout!!.name)
        assertEquals(2, layout.rows[0].size)
        assertEquals(2.0, layout.rows[0][0].widthWeight, 0.001)
        val model = CompatLayoutMapper.toLayoutModel(layout)
        assertEquals(2, model.keyCount)
    }

    @Test fun customMissingRowsReturnsNull() {
        val tree = Json.parseToJsonElement("""{"name":"X"}""") as JsonObject
        assertNull(CustomLayoutReader.parse(tree, "sy2"))
    }

    // E1：FMT-m36 —— 坏宽度与缺 label 的键记 issue（旧代码静默回落/跳过）。
    // 红（旧代码）：issuesOut 为空（parse 无 issues 通道）。
    @Test fun customJson_badWidthAndMissingLabelReported() {
        val json = """{"name":"SY","rows":[{"keys":[
            {"label":"A","text":"a","width":"xx"},
            {"width":2},
            {"label":"B","text":"b","width":2}
        ]}]}"""
        val tree = Json.parseToJsonElement(json) as JsonObject
        val issues = mutableListOf<LayoutModelJson.LayoutDecodeIssue>()
        val layout = CustomLayoutReader.parse(tree, "sy3", issues)
        assertNotNull(layout)
        assertEquals(2, layout!!.rows[0].size)
        assertEquals(1.0, layout.rows[0][0].widthWeight, 0.001)
        assertEquals(2.0, layout.rows[0][1].widthWeight, 0.001)
        assertEquals(1, issues.filter { it.template == R.string.layout_issue_key_width_invalid }.size)
        assertEquals(1, issues.filter { it.template == R.string.layout_issue_key_label_missing }.size)
    }
}
