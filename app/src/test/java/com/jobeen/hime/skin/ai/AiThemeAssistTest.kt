// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.ai

import com.jobeen.hime.data.merge.AiRealClient
import com.jobeen.hime.skin.model.SkinStyle
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * §3.2-2 AI 主题助手协议层单测（TDD RED 先行）：
 * JSON 抽取、白名单解析、快照、system prompt、非流式请求体。
 * 全部纯逻辑，可 JVM 单测；不联网、不碰真机。
 */
class AiThemeAssistTest {

    private fun patchJson(text: String): JsonObject =
        AiThemeAssist.extractJson(text).let {
            assertTrue(it is AiThemeAssist.ExtractResult.Ok)
            (it as AiThemeAssist.ExtractResult.Ok).value
        }

    @Test
    fun extractJson_acceptsFencedBlockWithProse() {
        val reply = "好的，这是你要的主题：\n```json\n{\"summary\":\"深海蓝\",\"colors\":{\"panel\":\"#FF001133\"}}\n```\n已按浅色槽生成。"
        val obj = patchJson(reply)
        assertEquals("深海蓝", (obj["summary"] as JsonPrimitive).content)
        val colors = obj["colors"] as JsonObject
        assertEquals("#FF001133", (colors["panel"] as JsonPrimitive).content)
    }

    @Test
    fun extractJson_stripsThinkBlockAndIgnoresBracesInStrings() {
        val reply = "<think>{\"summary\":\"wrong\"}</think>\n{\"summary\":\"a}b\",\"colors\":{\"key\":\"#FF112233\"}}"
        val obj = patchJson(reply)
        assertEquals("a}b", (obj["summary"] as JsonPrimitive).content)
    }

    @Test
    fun extractJson_noJsonFails() {
        val result = AiThemeAssist.extractJson("抱歉，我做不到。")
        assertTrue(result is AiThemeAssist.ExtractResult.Fail)
        assertEquals("no_json", (result as AiThemeAssist.ExtractResult.Fail).reason)
    }

    @Test
    fun extractJson_truncatedJsonFailsIncomplete() {
        val result = AiThemeAssist.extractJson("{\"summary\":\"深海蓝\",\"colors\":{\"panel\":\"#FF0011")
        assertTrue(result is AiThemeAssist.ExtractResult.Fail)
        assertEquals(
            "incomplete_json",
            (result as AiThemeAssist.ExtractResult.Fail).reason,
        )
    }

    @Test
    fun parseThemePatch_keepsKnownFieldsWarnsUnknown() {
        val obj = buildJsonObject {
            put("summary", "深海蓝")
            put("colors", buildJsonObject { put("panel", "#FF001133") })
            put("unknownField", "x")
            put("keySizeSp", 24.0)
        }
        val parsed = AiThemeAssist.parseThemePatch(obj)
        val colors = parsed.patch["colors"] as JsonObject
        assertEquals("#FF001133", (colors["panel"] as JsonPrimitive).content)
        assertEquals(24.0, (parsed.patch["keySizeSp"] as JsonPrimitive).double, 0.001)
        assertEquals("深海蓝", parsed.summary)
        assertTrue(parsed.warnings.any { it.contains("unknownField") })
        assertTrue(parsed.changes.isNotEmpty())
    }

    @Test
    fun parseThemePatch_nonNumericAndOutOfRangeIgnoredNotClamped() {
        val obj = buildJsonObject {
            put("keySizeSp", "24")
            put("cornerRadiusDp", 99.0)
            put("keyBorderWidthDp", 1.0)
        }
        val parsed = AiThemeAssist.parseThemePatch(obj)
        assertNull(parsed.patch["keySizeSp"])
        assertNull(parsed.patch["cornerRadiusDp"])
        // 越界不收敛：99 不会变成 16，直接忽略。
        assertEquals(1.0, (parsed.patch["keyBorderWidthDp"] as JsonPrimitive).double, 0.001)
        assertEquals(2, parsed.warnings.size)
    }

    @Test
    fun parseThemePatch_illegalColorIgnoredOthersApplied() {
        val obj = buildJsonObject {
            put("colors", buildJsonObject {
                put("panel", "not-a-color")
                put("key", "#FF112233")
            })
            put("darkColors", buildJsonObject { put("panel", "#FF000000") })
        }
        val parsed = AiThemeAssist.parseThemePatch(obj)
        val colors = parsed.patch["colors"] as JsonObject
        assertNull(colors["panel"])
        assertEquals("#FF112233", (colors["key"] as JsonPrimitive).content)
        // 两槽隔离：浅色改动不进深色表，深色改动不进浅色表。
        val dark = parsed.patch["darkColors"] as JsonObject
        assertEquals("#FF000000", (dark["panel"] as JsonPrimitive).content)
        assertTrue(parsed.warnings.any { it.contains("panel") })
    }

    @Test
    fun parseThemePatch_unknownRoleWarnedAndIgnored() {
        val obj = buildJsonObject {
            put("colors", buildJsonObject { put("notARole", "#FF112233") })
        }
        val parsed = AiThemeAssist.parseThemePatch(obj)
        assertTrue(parsed.patch.isEmpty())
        assertTrue(parsed.warnings.any { it.contains("notARole") })
    }

    @Test
    fun parseThemePatch_keyPatchesUseRowColAddressing() {
        val obj = buildJsonObject {
            put("keyPatches", buildJsonObject {
                put("qwerty", buildJsonObject {
                    put("0:2", buildJsonObject { put("face", "#FF112233") })
                    put("bad", buildJsonObject { put("face", "#FF112233") })
                    put("1:0", buildJsonObject { put("notAField", "#FF112233") })
                })
            })
        }
        val parsed = AiThemeAssist.parseThemePatch(obj)
        val keyPatches = parsed.patch["keyPatches"] as JsonObject
        val qwerty = keyPatches["qwerty"] as JsonObject
        assertNotNull(qwerty["0:2"])
        assertNull(qwerty["bad"])
        assertNull(qwerty["1:0"])
        assertTrue(parsed.warnings.any { it.contains("bad") })
    }

    @Test
    fun parseThemePatch_normalizesHexToUppercase() {
        val obj = buildJsonObject {
            put("colors", buildJsonObject { put("panel", "#ff001133") })
        }
        val parsed = AiThemeAssist.parseThemePatch(obj)
        val colors = parsed.patch["colors"] as JsonObject
        assertEquals("#FF001133", (colors["panel"] as JsonPrimitive).content)
    }

    @Test
    fun parseThemePatch_emptyPatchHasNoChanges() {
        val parsed = AiThemeAssist.parseThemePatch(buildJsonObject { put("summary", "没改") })
        assertTrue(parsed.patch.isEmpty())
        assertTrue(parsed.changes.isEmpty())
    }

    @Test
    fun systemPrompt_listsHimeEditableFieldsOnly() {
        val prompt = AiThemeAssist.SYSTEM_PROMPT
        // Hime 可改字段：12 个编辑器角色 + SkinStyle 数值字段。
        for (role in SkinStyle.COLOR_ROLES) {
            assertTrue("system prompt 缺角色 $role", prompt.contains(role))
        }
        assertTrue(prompt.contains("keySizeSp"))
        assertTrue(prompt.contains("cornerRadiusDp"))
        assertTrue(prompt.contains("keyPatches"))
        // 来源字段名不出现：不能照搬来源 snake_case 字段表。
        assertFalse(prompt.contains("key_text_size"))
        assertFalse(prompt.contains("round_corner"))
        assertFalse(prompt.contains("keyboard_height"))
        assertFalse(prompt.contains("keyAppearance"))
    }

    @Test
    fun snapshotJson_containsAppearanceOnlyAndCapsKeysAt80() {
        val style = SkinStyle(
            colors = mapOf("panel" to "#FF001133", "key" to "#FF112233"),
            darkColors = mapOf("panel" to "#FF000000"),
            typography = SkinStyle.Typography(keySize = 22.0),
            keycap = SkinStyle.Keycap(cornerRadius = 5.0, borderWidth = 1.0),
        )
        val keys = (0 until 100).map {
            AiThemeAssist.SnapshotKey("qwerty", 0, it, "a", "commit:a")
        }
        val json = AiThemeAssist.buildSnapshotJson("amoled", "light", style, keys)
        val obj = kotlinx.serialization.json.Json.parseToJsonElement(json) as JsonObject
        assertEquals("amoled", (obj["themeId"] as JsonPrimitive).content)
        assertEquals("light", (obj["schemeId"] as JsonPrimitive).content)
        val keysOut = obj["keys"] as kotlinx.serialization.json.JsonArray
        assertEquals(80, keysOut.size)
        // 隐私边界：不含输入内容、候选词、剪贴板、词典。
        assertFalse(json.contains("candidate"))
        assertFalse(json.contains("clipboard"))
        assertFalse(json.contains("inputText"))
        assertFalse(json.contains("dictionary"))
    }

    @Test
    fun userMessage_containsSnapshotAndRequest() {
        val msg = AiThemeAssist.userMessage("{\"themeId\":\"amoled\"}", "改成深海蓝，圆角大一点")
        assertTrue(msg.contains("{\"themeId\":\"amoled\"}"))
        assertTrue(msg.contains("改成深海蓝"))
    }

    @Test
    fun extractReplyContent_nonStreamingJsonMessage() {
        val raw = "{\"choices\":[{\"message\":{\"content\":\"{\\\"summary\\\":\\\"x\\\"}\"}}]}"
        assertEquals("{\"summary\":\"x\"}", AiThemeAssist.extractReplyContent(raw))
    }

    @Test
    fun extractReplyContent_sseDeltasJoined() {
        val raw = "data: {\"choices\":[{\"delta\":{\"content\":\"{\\\"a\\\"\"}}]}\n" +
            "data: {\"choices\":[{\"delta\":{\"content\":\":1}\"}}]}\n" +
            "data: [DONE]\n"
        assertEquals("{\"a\":1}", AiThemeAssist.extractReplyContent(raw))
    }

    @Test
    fun extractReplyContent_plainTextPassThrough() {
        assertEquals("hello", AiThemeAssist.extractReplyContent("hello"))
        assertEquals("", AiThemeAssist.extractReplyContent("  "))
    }

    @Test
    fun nonStreamingBody_hasFixedParamsAndNoStreamOptions() {
        val body = AiRealClient.buildNonStreamingChatBody(
            prompt = "hi",
            maxTokens = 1800,
            model = "test-model",
            systemPrompt = "sys",
        )
        assertTrue(body.contains("\"stream\":false"))
        assertTrue(body.contains("\"temperature\":0.2"))
        assertTrue(body.contains("\"max_tokens\":1800"))
        assertTrue(body.contains("\"model\":\"test-model\""))
        assertFalse(body.contains("stream_options"))
    }

    @Test
    fun chatUrl_doesNotDuplicateSuffix() {
        assertEquals(
            "https://api.example.com/v1/chat/completions",
            AiRealClient.chatUrl("https://api.example.com/v1"),
        )
        assertEquals(
            "https://api.example.com/v1/chat/completions",
            AiRealClient.chatUrl("https://api.example.com/v1/chat/completions"),
        )
    }

    // E1：F-20 —— AI 补丁的非法 backgroundImage 资产 id 警告+忽略。
    // 红（旧代码）：`../../etc/passwd` 原样进补丁。
    @Test fun parseThemePatch_illegalBackgroundImageIgnored() {
        val obj = Json.parseToJsonElement(
            """{"summary":"x","backgroundImage":"../../etc/passwd"}""",
        ) as JsonObject
        val parsed = AiThemeAssist.parseThemePatch(obj)
        assertTrue(parsed.warnings.any { it.contains("backgroundImage") })
        assertTrue(!parsed.patch.containsKey("backgroundImage"))
        val ok = Json.parseToJsonElement(
            """{"summary":"x","backgroundImage":"testskin/assets/bg.png"}""",
        ) as JsonObject
        val parsedOk = AiThemeAssist.parseThemePatch(ok)
        assertEquals(
            "testskin/assets/bg.png",
            (parsedOk.patch["backgroundImage"] as JsonPrimitive).content,
        )
    }
}
