// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.compat

import com.jobeen.hime.data.merge.LayoutImport
import org.junit.Assert.*
import org.junit.Test

class ExternalSkinYamlTest {
    private fun fields(node: LayoutImport.YamlNode?) = (node as LayoutImport.MapNode).entries.toMap()
    private fun text(node: LayoutImport.YamlNode?) = (node as LayoutImport.Scalar).text

    @Test fun anchorsAndMergeSequenceKeepExplicitOverrideRegardlessOfOrder() {
        val root = fields(ExternalSkinYaml.parseTree("""
            first: &first {normalColor: '#FFFFFF', cornerRadius: 9}
            second: &second {normalColor: '#000000', borderSize: 1}
            key:
              cornerRadius: 4
              <<: [*first, *second]
              highlightColor: '#999999'
        """.trimIndent()))
        val key = fields(root["key"])
        assertEquals("#FFFFFF", text(key["normalColor"]))
        assertEquals("4", text(key["cornerRadius"]))
        assertEquals("1", text(key["borderSize"]))
        assertEquals("#999999", text(key["highlightColor"]))
        assertFalse(key.containsKey("<<"))
    }

    @Test fun quotedMergeKeyRemainsLiteralAndNumericScalarsKeepTheirSpelling() {
        val root = fields(ExternalSkinYaml.parseTree("""
            '<<': literal
            hex: 0xFF00FF00
            label: 001
            empty: ~
            quoted: '~'
            glyph: "\uE001"
            multi: |-
             first # literal hash
             second
        """.trimIndent()))
        assertEquals("literal", text(root["<<"]))
        assertEquals("0xFF00FF00", text(root["hex"]))
        assertEquals("001", text(root["label"]))
        assertEquals("", text(root["empty"]))
        assertEquals("~", text(root["quoted"]))
        assertEquals("\uE001", text(root["glyph"]))
        assertEquals("first # literal hash\nsecond", text(root["multi"]))
    }

    @Test fun multilineFlowAndIndentlessSequenceAreSupported() {
        val root = fields(ExternalSkinYaml.parseTree("""
            size: {width: '1/3',
              height: 40}
            foregroundStyle:
            - first
            - second
        """.trimIndent()))
        assertEquals("1/3", text(fields(root["size"])["width"]))
        assertEquals(listOf("first", "second"), (root["foregroundStyle"] as LayoutImport.ListNode).items.map(::text))
    }

    @Test fun malformedAndUnsupportedDocumentsFailAsAWhole() {
        listOf(
            "key: one\nkey: two", "x: *undefined", "x: &loop [*loop]",
            "key: [unterminated", "x: 1\n---\nx: 2", "x: !custom value",
            "x: !!java.lang.String hello", "x: {<<: wrong}",
            "x: " + "[".repeat(40) + "0" + "]".repeat(40),
        ).forEach { assertNull(it, ExternalSkinYaml.parseTree(it)) }
    }
}
