/* SPDX-License-Identifier: LGPL-2.1-or-later */

package com.jobeen.hime.data.ai.assistant.rime

import com.jobeen.hime.data.RimeAssistantFiles
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Rime 助手知识库测试（来源：配置助手移植 S3）。
 *
 * Hime 适配：来源首项读真机包内资产（Robolectric＋S4 的 25 个
 * 资源文件）；Hime 单测无 Robolectric、且 S4 资产不在 S3 分支内，
 * 故首项改用假资产表跑同一重组断言（分页重组＋索引路由）。
 * 假 rime-knowledge/ 资产只是可选知识库的机制替身，不是被排除的
 * rime-knowledge 子树本身——总控决定（S4 许可核查）：该子树
 * （knowledge/、rime-prompts.json、schema-test/、skills/，25 文件）
 * 不入仓，缺失时知识读降级为 unavailable（见末项测试），
 * 不拦文件读与提案；保留的 4 个顶层文件（system.md、SKILL.md、
 * index.md、references/configuration.md）由 systemPrompt 直读。
 */
class RimeAssistantKnowledgeTest {
    private fun request(path: String = "rime-knowledge/example.md", offset: JsonElement = JsonPrimitive(0), limit: JsonElement = JsonPrimitive(16384)) =
        buildJsonObject { put("type", "read_knowledge"); put("path", path); put("offset", offset); put("limit", limit) }

    private fun manifest(path: String, bytes: ByteArray) = buildJsonObject {
        put("version", 1); put("files", buildJsonObject { put(path, RimeAssistantFiles.digest(bytes)) })
    }.toString().toByteArray()

    private fun manifestFor(files: Map<String, ByteArray>) = buildJsonObject {
        put("version", 1)
        put("files", buildJsonObject {
            files.forEach { (path, bytes) -> put(path, RimeAssistantFiles.digest(bytes)) }
        })
    }.toString().toByteArray()

    @Test fun bundledReferencesReassembleExactlyThroughPagedReads() {
        val files = mapOf(
            "rime-knowledge/knowledge/rime-gears/references/full-reference.md" to
                ("# Gears\n" + "gear detail\n".repeat(50)).toByteArray(),
            "rime-knowledge/knowledge/rime-lua/assets/librime.lua" to
                "-- lua reference\nfunction LevelDb(db_name) end\n".toByteArray(),
            "rime-knowledge/skills/schema-tester-config/SKILL.md" to "# Tester\n".toByteArray(),
        )
        val index = files.keys.joinToString("\n")
        val assets = files + ("index.md" to index.toByteArray())
        val knowledge = RimeAssistantKnowledge { path ->
            if (path == "source-manifest.json") manifestFor(files) else assets.getValue(path)
        }
        val manifestFiles = Json.parseToJsonElement(manifestFor(files).toString(Charsets.UTF_8))
            .jsonObject.getValue("files").jsonObject
        assertEquals(files.size, manifestFiles.size)
        files.forEach { (path, original) ->
            assertTrue("Missing index route: $path", path in index)
            val expected = original.toString(Charsets.UTF_8)
            val assembled = StringBuilder()
            var offset = 0
            var pages = 0
            var page: JsonObject
            do {
                page = knowledge.read(request(path, JsonPrimitive(offset)))
                val text = page.getValue("content").jsonPrimitive.content
                val next = page.getValue("nextOffset").jsonPrimitive.int
                assertEquals(path, page.getValue("path").jsonPrimitive.content)
                assertEquals(RimeAssistantFiles.digest(original), page.getValue("sha256").jsonPrimitive.content)
                assertEquals(original.size, page.getValue("bytes").jsonPrimitive.int)
                assertEquals(expected.length, page.getValue("totalCharacters").jsonPrimitive.int)
                assertEquals(offset, page.getValue("offset").jsonPrimitive.int)
                assertEquals(offset + text.length, next)
                assertTrue(text.length <= RimeAssistantKnowledge.MAX_PAGE_CHARACTERS)
                assertTrue(text.isEmpty() || !text.first().isLowSurrogate())
                assertTrue(text.isEmpty() || !text.last().isHighSurrogate())
                assertTrue("Page must make progress", next > offset || next == expected.length)
                assertEquals(next == expected.length, page.getValue("complete").jsonPrimitive.boolean)
                assembled.append(text)
                offset = next
                pages++
            } while (!page.getValue("complete").jsonPrimitive.boolean)
            assertTrue("Reference exceeds four rounds of four pages: $path", pages <= 16)
            assertArrayEquals("Body changed or skipped: $path", original, assembled.toString().toByteArray(Charsets.UTF_8))
        }
    }

    @Test fun pagesKeepBomCrLfAndNonBmpCharactersWithContinuousOffsets() {
        val text = "\uFEFFA\r\n𠮷尾\r\n"
        val bytes = text.toByteArray()
        val knowledge = RimeAssistantKnowledge { path -> if (path == "source-manifest.json") manifest("rime-knowledge/example.md", bytes) else bytes }
        val first = knowledge.read(request(limit = JsonPrimitive(5)))
        assertEquals("\uFEFFA\r\n", first.getValue("content").jsonPrimitive.content)
        assertEquals(4, first.getValue("nextOffset").jsonPrimitive.int)
        assertFalse(first.getValue("complete").jsonPrimitive.boolean)
        assertTrue(runCatching { knowledge.read(request(offset = JsonPrimitive(5))) }.isFailure)
        assertTrue(runCatching { knowledge.read(request(offset = JsonPrimitive(4), limit = JsonPrimitive(1))) }.isFailure)
        val second = knowledge.read(request(offset = JsonPrimitive(4), limit = JsonPrimitive(2)))
        assertEquals("𠮷", second.getValue("content").jsonPrimitive.content)
        val last = knowledge.read(request(offset = second.getValue("nextOffset")))
        assertEquals("尾\r\n", last.getValue("content").jsonPrimitive.content)
        assertTrue(last.getValue("complete").jsonPrimitive.boolean)
        val eof = knowledge.read(request(offset = JsonPrimitive(text.length)))
        assertEquals("", eof.getValue("content").jsonPrimitive.content)
        assertTrue(eof.getValue("complete").jsonPrimitive.boolean)
    }

    @Test fun allowlistRejectsProfilePathsEscapesUnknownFieldsAndNonIntegerRanges() {
        val bytes = "example\n".toByteArray()
        val opened = mutableListOf<String>()
        val knowledge = RimeAssistantKnowledge { path ->
            opened += path
            when (path) {
                "source-manifest.json" -> manifest("rime-knowledge/example.md", bytes)
                "rime-knowledge/example.md" -> bytes
                else -> error("Unlisted path must never be opened: $path")
            }
        }
        listOf("../example.md", "other/example.md", "/rime-knowledge/example.md", "rime-knowledge/../example.md", "rime-knowledge//example.md", "rime-knowledge/unknown.md", "test.yaml", "system.md", "source-manifest.json", "rime-knowledge\\example.md")
            .forEach { path -> assertTrue(path, runCatching { knowledge.read(request(path)) }.isFailure) }
        assertEquals(listOf("source-manifest.json"), opened)
        listOf(JsonPrimitive("1"), JsonPrimitive(1.5), JsonPrimitive(true), JsonNull, JsonPrimitive(-1), JsonPrimitive(2147483648L))
            .forEach { number -> assertTrue(runCatching { knowledge.read(request(offset = number)) }.isFailure) }
        listOf(JsonPrimitive("1"), JsonPrimitive(1.5), JsonPrimitive(true), JsonNull, JsonPrimitive(0), JsonPrimitive(16385), JsonPrimitive(2147483648L))
            .forEach { number -> assertTrue(runCatching { knowledge.read(request(limit = number)) }.isFailure) }
        assertTrue(runCatching { knowledge.read(request(offset = JsonPrimitive(100))) }.isFailure)
        assertTrue(runCatching { knowledge.read(JsonObject(request() + ("startLine" to JsonPrimitive(1)))) }.isFailure)
        assertTrue(runCatching { knowledge.read(JsonObject(request() + ("type" to JsonPrimitive("read_file")))) }.isFailure)
    }

    @Test fun changedBytesMalformedUtf8AndInvalidManifestCannotProduceAPage() {
        val original = "original\n".toByteArray()
        val changed = RimeAssistantKnowledge { path -> if (path == "source-manifest.json") manifest("rime-knowledge/example.md", original) else "changed\n".toByteArray() }
        assertTrue(runCatching { changed.read(request()) }.isFailure)
        val invalidUtf8 = byteArrayOf(0xc3.toByte(), 0x28)
        val malformed = RimeAssistantKnowledge { path -> if (path == "source-manifest.json") manifest("rime-knowledge/example.md", invalidUtf8) else invalidUtf8 }
        assertTrue(runCatching { malformed.read(request()) }.isFailure)
        listOf(
            "{\"version\":\"1\",\"files\":{}}",
            "{\"version\":2,\"files\":{}}",
            manifest("rime-knowledge/../example.md", original).toString(Charsets.UTF_8),
            "{\"version\":1,\"files\":{\"rime-knowledge/example.md\":\"invalid\"}}",
        ).forEach { source ->
            val knowledge = RimeAssistantKnowledge { source.toByteArray() }
            assertTrue(runCatching { knowledge.read(request()) }.isFailure)
        }
    }

    @Test fun missingManifestDegradesToUnavailableInsteadOfFailing() {
        // rime-knowledge 子树不入仓：清单缺失＝知识库不存在，读降级
        // 为 unavailable 页，不抛错；清单在场时仍严校验（见上项）。
        //  malformed 请求在降级态仍拒绝：字段／类型／整数／范围口径不变。
        val knowledge = RimeAssistantKnowledge { path ->
            if (path == "source-manifest.json") error("No knowledge manifest bundled") else error("No such asset: $path")
        }
        assertFalse(knowledge.isAvailable)
        val page = knowledge.read(request())
        assertEquals("rime-knowledge/example.md", page.getValue("path").jsonPrimitive.content)
        assertTrue(page.getValue("unavailable").jsonPrimitive.boolean)
        assertTrue(runCatching { knowledge.read(JsonObject(request() + ("startLine" to JsonPrimitive(1)))) }.isFailure)
        assertTrue(runCatching { knowledge.read(request(offset = JsonPrimitive("1"))) }.isFailure)
        assertTrue(runCatching { knowledge.read(request(limit = JsonPrimitive(0))) }.isFailure)
        // 已知清单仍报可用：降级只发生在清单缺失时。
        val listed = RimeAssistantKnowledge { path ->
            if (path == "source-manifest.json") manifest("rime-knowledge/example.md", "example\n".toByteArray()) else "example\n".toByteArray()
        }
        assertTrue(listed.isAvailable)
    }
}
