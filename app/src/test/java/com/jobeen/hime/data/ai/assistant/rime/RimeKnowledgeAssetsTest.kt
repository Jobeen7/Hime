// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.ai.assistant.rime

import java.io.File
import java.security.MessageDigest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Hime 自家重写的 Rime 知识库资产单测（W-ai-rk）：
 * 25 文件清单完整、JSON/YAML 合法、rime-prompts.json 结构、
 * SKILL.md frontmatter、命名零命中、skill-manifest.json 哈希一致。
 * 只用主机 JVM 读源码树资产，不触 Android 运行时。
 */
class RimeKnowledgeAssetsTest {

    companion object {
        /** 25 个重写文件，相对 rime-knowledge/ 的路径。 */
        val EXPECTED_FILES = listOf(
            "knowledge/SOURCES.md",
            "knowledge/rime-gears/SKILL.md",
            "knowledge/rime-gears/references/full-reference.md",
            "knowledge/rime-lua/SKILL.md",
            "knowledge/rime-lua/assets/librime.lua",
            "knowledge/rime-lua/references/full-reference.md",
            "knowledge/rime-schema/SKILL.md",
            "knowledge/rime-schema/references/full-reference.md",
            "knowledge/rime-spelling-algebra/SKILL.md",
            "knowledge/rime-spelling-algebra/references/full-reference.md",
            "knowledge/rime-workflow/SKILL.md",
            "knowledge/rime-workflow/references/operations.md",
            "rime-prompts.json",
            "schema-test/fixtures/default.yaml",
            "schema-test/fixtures/rimeapi_qjs_test.dict.yaml",
            "schema-test/fixtures/rimeapi_qjs_test.schema.yaml",
            "schema-test/v1/schema-test.schema.json",
            "skills/rime-schema-edit/SKILL.md",
            "skills/rime-schema-edit/examples/invalid-path.json",
            "skills/rime-schema-edit/examples/patch.json",
            "skills/rime-schema-test/SKILL.md",
            "skills/rime-schema-test/examples/report-cases.json",
            "skills/schema-tester-config/SKILL.md",
            "skills/schema-tester-config/examples/invalid.json",
            "skills/schema-tester-config/examples/valid.json",
        )

        /** 第三方输入法名与上游标识：重写文件里零命中。成品 resource.zip 的
         * 命名扫描（tools/scan-resource-names.py）复用同一张表——分发名
         * 也在这里登记，不另立第二张表。 */
        val BANNED_NAMES = listOf(
            "fcitx", "sandy", "zhongzhou", "boomker", "cyime",
            "bambooime", "typefree", "foxy", "rimeinn", "weasel",
            "squirrel", "ibus", "agent-skills", "rime-plum", "rime-weasel",
            "trime", "hamster", "lyraime", "xime", "cobra",
            "小狼毫", "同文输入法", "元书输入法", "元书", "仓输入法", "灵韵输入法", "曦码输入法", "超越输入法",
            "虎鹅", "tigirl",
        )
    }

    /** 源码树资产根（Gradle 工作目录两种可能，与布局包测试同口径）。 */
    private fun knowledgeRoot(): File {
        val candidates = listOf(
            File("app/src/main/assets/assistants/rime/rime-knowledge"),
            File("src/main/assets/assistants/rime/rime-knowledge"),
        )
        return candidates.firstOrNull { File(it, "knowledge/SOURCES.md").isFile }
            ?: throw AssertionError("rime-knowledge assets dir missing (tried $candidates)")
    }

    private fun read(relative: String): String =
        File(knowledgeRoot(), relative).readText(Charsets.UTF_8)

    private fun sha256Lf(bytes: ByteArray): String {
        val normalized = String(bytes, Charsets.UTF_8).replace("\r\n", "\n")
            .toByteArray(Charsets.UTF_8)
        return MessageDigest.getInstance("SHA-256").digest(normalized)
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    @Test
    fun `twenty-five files present and nothing extra`() {
        val root = knowledgeRoot()
        val actual = root.walkTopDown().filter { it.isFile }
            .map { it.relativeTo(root).invariantSeparatorsPath }
            .filterNot { it == "skill-manifest.json" }
            .sorted()
            .toList()
        assertEquals(EXPECTED_FILES.sorted(), actual)
    }

    @Test
    fun `all json files parse`() {
        val jsonFiles = EXPECTED_FILES.filter { it.endsWith(".json") }
        assertEquals(7, jsonFiles.size)
        for (relative in jsonFiles) {
            Json.parseToJsonElement(read(relative))
        }
    }

    @Test
    fun `yaml fixtures are self-consistent`() {
        val defaultYaml = read("schema-test/fixtures/default.yaml")
        assertTrue(defaultYaml.contains("schema_list:"))
        assertTrue(defaultYaml.contains("rimeapi_qjs_test"))
        assertTrue(defaultYaml.contains("page_size: 2"))
        val schemaYaml = read("schema-test/fixtures/rimeapi_qjs_test.schema.yaml")
        assertTrue(schemaYaml.contains("schema_id: rimeapi_qjs_test"))
        assertTrue(schemaYaml.contains("table_translator"))
        // dict.yaml：YAML 头（到 ... 为止）+ Tab 分隔正文，每条三字段、权重为数字。
        val dictLines = read("schema-test/fixtures/rimeapi_qjs_test.dict.yaml").lines()
        val separator = dictLines.indexOf("...")
        assertTrue(separator > 0)
        val header = dictLines.subList(0, separator).joinToString("\n")
        assertTrue(header.contains("name: rimeapi_qjs_test"))
        assertTrue(header.contains("columns: [text, code, weight]"))
        val entries = dictLines.subList(separator + 1, dictLines.size)
            .filter { it.isNotBlank() }
        assertEquals(9, entries.size)
        for (entry in entries) {
            val fields = entry.split('\t')
            assertEquals(3, fields.size)
            assertTrue(fields[2].all { it.isDigit() })
        }
    }

    @Test
    fun `rime prompts structure`() {
        val prompts = Json.parseToJsonElement(read("rime-prompts.json")).jsonObject
        assertEquals(1, prompts["formatVersion"]!!.jsonPrimitive.content.toInt())
        val stages = prompts["stages"]!!.jsonObject
        for (stage in listOf("load", "initial", "repair", "context")) {
            assertTrue("missing stage $stage", stages.containsKey(stage))
        }
        val intents = prompts["intents"]!!.jsonObject
        for (intent in listOf("answer", "search", "read", "context", "patch")) {
            assertTrue("missing intent $intent", intents.containsKey(intent))
        }
        val templates = prompts["templates"]!!.jsonObject
        assertTrue(templates.containsKey("decideIntent"))
        assertTrue(templates.containsKey("constraints"))
        assertTrue(templates.containsKey("patchShape"))
        assertTrue(templates.containsKey("retryReminder"))
        for ((key, value) in templates) {
            assertTrue("empty template $key", value.jsonPrimitive.content.isNotBlank())
        }
        val limits = prompts["limits"]!!.jsonObject
        assertEquals(4, limits["maxRepairRounds"]!!.jsonPrimitive.content.toInt())
        assertEquals(6, limits["maxContextRounds"]!!.jsonPrimitive.content.toInt())
        assertEquals(120, limits["maxSearchQueryChars"]!!.jsonPrimitive.content.toInt())
    }

    @Test
    fun `skill files carry frontmatter`() {
        val skillFiles = EXPECTED_FILES.filter { it.endsWith("SKILL.md") }
        assertEquals(8, skillFiles.size)
        for (relative in skillFiles) {
            val text = read(relative)
            assertTrue("$relative must start with frontmatter", text.startsWith("---\n"))
            val second = text.indexOf("\n---\n", 4)
            assertTrue("$relative frontmatter must close", second > 0)
            assertTrue("$relative frontmatter must name the skill", text.contains("name: "))
        }
    }

    @Test
    fun `no third-party ime names in rewritten files`() {
        for (relative in EXPECTED_FILES) {
            val lower = read(relative).lowercase()
            for (banned in BANNED_NAMES) {
                assertTrue("$relative contains banned name $banned", !lower.contains(banned))
            }
        }
    }

    @Test
    fun `skill manifest lists exactly the twenty-five files with matching hashes`() {
        val manifest = Json.parseToJsonElement(read("skill-manifest.json")).jsonObject
        assertEquals(1, manifest["version"]!!.jsonPrimitive.content.toInt())
        assertEquals("hime-rime-knowledge", manifest["skill"]!!.jsonPrimitive.content)
        val files = manifest["files"]!!.jsonObject
        assertEquals(EXPECTED_FILES.sorted(), files.keys.sorted())
        for ((path, expected) in files) {
            val hash = expected.jsonPrimitive.content
            assertTrue("$path hash must be sha256 hex", hash.matches(Regex("[0-9a-f]{64}")))
            val actual = sha256Lf(File(knowledgeRoot(), path).readBytes())
            assertEquals("$path hash mismatch", hash, actual)
        }
    }

    @Test
    fun `schema test valid example conforms to the rewritten schema`() {
        val schema = Json.parseToJsonElement(
            read("schema-test/v1/schema-test.schema.json"),
        ).jsonObject
        assertEquals(
            "urn:hime:rime-schema-test:1",
            schema["\$id"]!!.jsonPrimitive.content,
        )
        val valid = Json.parseToJsonElement(
            read("skills/schema-tester-config/examples/valid.json"),
        ).jsonObject
        assertEquals(1, valid["formatVersion"]!!.jsonPrimitive.content.toInt())
        val cases = valid["cases"] as? kotlinx.serialization.json.JsonArray
        assertTrue(cases != null && cases.isNotEmpty())
        val firstCase = (cases as kotlinx.serialization.json.JsonArray)[0].jsonObject
        val steps = firstCase["steps"] as kotlinx.serialization.json.JsonArray
        assertTrue(steps.isNotEmpty())
        // invalid 示例用 javascript 断言，不在 Schema 的 assertion oneOf 里。
        val invalid = Json.parseToJsonElement(
            read("skills/schema-tester-config/examples/invalid.json"),
        ).jsonObject
        val invalidAssertion = ((invalid["cases"] as kotlinx.serialization.json.JsonArray)[0]
            .jsonObject["steps"] as kotlinx.serialization.json.JsonArray)[0]
            .jsonObject["assertions"] as kotlinx.serialization.json.JsonArray
        assertEquals(
            "javascript",
            (invalidAssertion[0] as JsonObject)["type"]!!.jsonPrimitive.content,
        )
    }
}
