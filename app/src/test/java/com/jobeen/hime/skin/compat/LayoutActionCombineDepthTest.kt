// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.compat

import com.jobeen.hime.skin.model.SkinAction
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * M-F9 守门（报告 FMT-M10 失败测试草图，推导级）：`LayoutActionJson`
 * 的 combine 编解码递归须有深度上限 32（与 LayoutYamlCodec.MAX_DEPTH
 * 同口径）。现状无界：1 MB 文件可容纳约 3 万层嵌套 combine，足以
 * 撑爆线程栈（StackOverflowError 不应作常规控制流）。
 */
class LayoutActionCombineDepthTest {

    @Test fun decode_deepCombine_returnsNullInsteadOfStackOverflow() {
        // 5000 层 JSON 字符串连 kotlinx 自身的 JsonTreeReader 都会栈溢出
        //（解析阶段即炸，与被测的 decode 无关），故程序化构造 JsonElement
        // 树：只验 decode 的深度上限，不验解析器的栈。
        val deep = nestedCombineElement(5000)
        assertNull(LayoutActionJson.decode(deep))
    }

    @Test fun decode_combineAtLimit_ok() {
        val decoded = LayoutActionJson.decode(Json.parseToJsonElement(nestedCombineJson(31)))
        assertNotNull(decoded)
        assertEquals(31, combineDepth(decoded!!))
    }

    @Test fun decode_combineOverLimit_returnsNull() {
        val over = Json.parseToJsonElement(nestedCombineJson(33))
        assertNull(LayoutActionJson.decode(over))
    }

    @Test fun encode_deepCombine_returnsNull() {
        var action: SkinAction = SkinAction.Text("q")
        repeat(5000) { action = SkinAction.Combine(listOf(action)) }
        assertNull(LayoutActionJson.encode(action))
    }

    @Test fun encode_combineAtLimit_ok() {
        var action: SkinAction = SkinAction.Text("q")
        repeat(31) { action = SkinAction.Combine(listOf(action)) }
        assertNotNull(LayoutActionJson.encode(action))
    }

    private fun nestedCombineJson(depth: Int): String {
        var s = """{"kind":"text","value":"q"}"""
        repeat(depth) { s = """{"kind":"combine","actions":[$s]}""" }
        return s
    }

    /** 与 nestedCombineJson 同构的程序化构造（不经过字符串解析）。 */
    private fun nestedCombineElement(depth: Int): JsonObject {
        var el: JsonObject = JsonObject(
            mapOf("kind" to JsonPrimitive("text"), "value" to JsonPrimitive("q")),
        )
        repeat(depth) {
            el = JsonObject(
                mapOf(
                    "kind" to JsonPrimitive("combine"),
                    "actions" to JsonArray(listOf(el)),
                ),
            )
        }
        return el
    }

    private fun combineDepth(action: SkinAction): Int {
        var depth = 0
        var cur = action
        while (cur is SkinAction.Combine) {
            depth++
            cur = cur.actions.single()
        }
        assertEquals(SkinAction.Text("q"), cur)
        return depth
    }
}
