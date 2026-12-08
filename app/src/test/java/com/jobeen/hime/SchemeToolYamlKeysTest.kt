// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime

import com.jobeen.hime.data.scheme.SchemeYamlKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 行级 YAML 键读取：嵌套标量/列表、引号、注释、流式列表、BOM。 */
class SchemeToolYamlKeysTest {

    @Test
    fun readNestedScalar_translatorDictionary() {
        val text = """
            schema:
              schema_id: test
            translator:
              dictionary: my_dict
              enable_user_dict: true
        """.trimIndent()
        assertEquals("my_dict", SchemeYamlKeys.readNestedScalar(text, "translator", "dictionary"))
        assertEquals("true", SchemeYamlKeys.readNestedScalar(text, "translator", "enable_user_dict"))
        assertNull(SchemeYamlKeys.readNestedScalar(text, "translator", "missing"))
        assertNull(SchemeYamlKeys.readNestedScalar(text, "nosuch", "dictionary"))
    }

    @Test
    fun readNestedScalar_stripsQuotesAndComments() {
        val text = "translator:\n  dictionary: \"quoted_dict\" # comment\n"
        assertEquals("quoted_dict", SchemeYamlKeys.readNestedScalar(text, "translator", "dictionary"))
        val single = "translator:\n  dictionary: 'single_dict'\n"
        assertEquals("single_dict", SchemeYamlKeys.readNestedScalar(text = single, "translator", "dictionary"))
    }

    @Test
    fun readNestedList_blockAndFlow() {
        val block = "translator:\n  import_tables:\n    - base\n    - extra\n"
        assertEquals(listOf("base", "extra"), SchemeYamlKeys.readNestedList(block, "translator", "import_tables"))
        val flow = "translator:\n  import_tables: [base, extra]\n"
        assertEquals(listOf("base", "extra"), SchemeYamlKeys.readNestedList(flow, "translator", "import_tables"))
        assertTrue(SchemeYamlKeys.readNestedList("translator:\n  dictionary: x\n", "translator", "import_tables").isEmpty())
    }

    @Test
    fun readTopScalar_schemaIdPrefersNested() {
        val nested = "schema:\n  schema_id: nested_id\n  name: Test\n"
        assertEquals("nested_id", SchemeYamlKeys.readSchemaId(nested))
        val top = "schema_id: top_id\nschema:\n  name: Test\n"
        assertEquals("top_id", SchemeYamlKeys.readSchemaId(top))
        assertNull(SchemeYamlKeys.readSchemaId("schema:\n  name: Test\n"))
    }

    @Test
    fun readTopScalar_literalNullIsMissing() {
        // 原生解析器会把 null 读成字面量 "null" 字符串：按读不到处理。
        val text = "schema:\n  schema_id: null\n"
        assertNull(SchemeYamlKeys.readSchemaId(text))
    }

    @Test
    fun readBom_strippedBeforeParsing() {
        val text = "\uFEFFtranslator:\n  dictionary: bom_dict\n"
        assertEquals("bom_dict", SchemeYamlKeys.readNestedScalar(text, "translator", "dictionary"))
    }
}
