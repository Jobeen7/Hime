/* SPDX-License-Identifier: LGPL-2.1-or-later */

package com.jobeen.hime.data.ai.assistant.rime

import com.jobeen.hime.data.RimeAssistantFiles
import com.jobeen.hime.data.RimeAssistantInstall
import com.jobeen.hime.data.ai.assistant.AssistantSnapshot
import com.jobeen.hime.data.ai.assistant.AssistantSyntaxHighlighter
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Rime 助手工作区测试（来源：配置助手移植 S3）。
 *
 * Hime 适配：来源用 Robolectric（Context＋引擎安装器）；Hime 单测
 * 无 Robolectric，工作区经 [RimeAssistantStrings]／openAsset 接缝
 * 注入假文案与假资产，保存／撤销走 [RimeAssistantInstall]（纯文件
 * ＋假部署回调）。假资产只含测试要读的路径；真包资产由 S4 落地，
 * 其完整性由 verifyAssistantAssets 校验。
 */
class RimeAssistantWorkspaceTest {
    @get:Rule val temp = TemporaryFolder()

    private object TestStrings : RimeAssistantStrings {
        override fun stale() = "stale"
        override fun undone() = "undone"
        override fun proposal(count: Int) = "proposal $count"
        override fun saved(count: Int) = "saved $count"
        override fun lineEndings(before: String, after: String) = "$before -> $after"
    }

    /** Fake bundled assets: prompt docs plus the knowledge files the tests read. */
    private val fakeAssets: Map<String, ByteArray> by lazy {
        val knowledgeFiles = mapOf(
            "rime-knowledge/knowledge/rime-gears/references/full-reference.md" to
                ("gear detail line\n".repeat(1500)).toByteArray(),
            "rime-knowledge/knowledge/rime-lua/assets/librime.lua" to
                "-- lua reference\n".toByteArray(),
            "rime-knowledge/knowledge/rime-spelling-algebra/references/full-reference.md" to
                "# Spelling algebra\n".toByteArray(),
            "rime-knowledge/skills/schema-tester-config/SKILL.md" to "# Tester\n".toByteArray(),
            "rime-knowledge/schema-test/fixtures/default.yaml" to "schema: test\n".toByteArray(),
        )
        val index = buildString {
            append("# Rime knowledge index\nread_knowledge\n")
            knowledgeFiles.keys.forEach { append(it).append('\n') }
        }
        mapOf(
            "system.md" to "# Rime assistant system\nread_knowledge\n".toByteArray(),
            "SKILL.md" to "# Rime skill\n".toByteArray(),
            "index.md" to index.toByteArray(),
            "references/configuration.md" to "# Configuration\n".toByteArray(),
        ) + knowledgeFiles
    }

    private val fakeManifest: ByteArray by lazy {
        buildJsonObject {
            put("version", 1)
            put("files", buildJsonObject {
                fakeAssets.keys.filter { it.startsWith("rime-knowledge/") }.forEach { path ->
                    put(path, RimeAssistantFiles.digest(fakeAssets.getValue(path)))
                }
            })
        }.toString().toByteArray()
    }

    private val openAsset: (String) -> ByteArray = { path ->
        if (path == "source-manifest.json") fakeManifest else fakeAssets.getValue(path)
    }

    private fun workspace(
        target: RimeAssistantFiles.Target,
        assets: (String) -> ByteArray = openAsset,
        currentTarget: suspend () -> RimeAssistantFiles.Target = { target },
        save: suspend (RimeAssistantFiles.Snapshot, Map<String, String>) -> RimeAssistantFiles.UndoRecord? =
            { _, _ -> fail("No apply"); null },
        undo: suspend (RimeAssistantFiles.UndoRecord) -> Unit = { error("Rime undo is unavailable") },
    ) = RimeAssistantWorkspace(TestStrings, assets, target, currentTarget, save, undo)

    private fun read(path: String, first: JsonElement = JsonPrimitive(1), last: JsonElement = JsonPrimitive(200)) =
        buildJsonArray {
            add(buildJsonObject {
                put("type", "read_file"); put("path", path); put("startLine", first); put("endLine", last)
            })
        }

    private fun knowledge(path: String = "rime-knowledge/knowledge/rime-gears/references/full-reference.md", offset: Int = 0, limit: Int = 16384) =
        buildJsonObject { put("type", "read_knowledge"); put("path", path); put("offset", offset); put("limit", limit) }

    private fun write(path: String, hash: JsonElement, content: String) = buildJsonObject {
        put("type", "write_file"); put("path", path); put("expectedSha256", hash); put("content", content)
    }

    private fun response(vararg writes: JsonObject) = buildJsonObject {
        put("message", "提案"); put("operations", JsonArray(writes.toList()))
    }

    private fun hash(snapshot: AssistantSnapshot, path: String) = snapshot.context.getValue("files").jsonArray
        .map { it.jsonObject }.single { it.getValue("path").jsonPrimitive.content == path }.getValue("expectedSha256")

    private suspend fun save(source: RimeAssistantFiles.Snapshot, changes: Map<String, String>): RimeAssistantFiles.UndoRecord {
        val staging = temp.newFolder()
        val id = RimeAssistantFiles.stage(staging, source, changes)
        val receipt = RimeAssistantFiles.expectSave(id)
        try {
            val job = File(staging, id.toString())
            val plan = RimeAssistantFiles.readPlan(job)
            val user = File(source.target.path)
            val payload = RimeAssistantFiles.validatedPayload(job, user, plan)
            RimeAssistantInstall.install(user, payload, deploy = { true },
                validateAfterRecovery = { RimeAssistantFiles.validatedPayload(job, user, plan) },
                onInstalled = RimeAssistantFiles.saveCompletion(id, source, plan))
            return receipt.undoRecord()
        } finally {
            RimeAssistantFiles.forgetSave(id)
        }
    }

    private suspend fun undo(record: RimeAssistantFiles.UndoRecord, deploy: suspend () -> Boolean = { true }) {
        val user = File(record.target.path)
        val payload = RimeAssistantFiles.stageUndo(File(temp.newFolder(), "payload"), record, user)
        RimeAssistantInstall.install(user, payload, deploy = deploy,
            validateAfterRecovery = { RimeAssistantFiles.validateUndo(payload, record, user) },
            undoRecord = record, onInstalled = record::completed)
    }

    @Test fun existingFileRequiresFullReadAndOnlyExplicitApplyInvokesTheSaver() = runBlocking {
        val user = temp.newFolder()
        File(user, "test.custom.yaml").writeText("# keep\r\npatch: {menu/page_size: 6}\r\n")
        val target = RimeAssistantFiles.Target("rime", user.canonicalPath)
        var applied: Map<String, String>? = null
        val ws = workspace(target, save = { _, files -> applied = files; null })
        val snapshot = ws.capture()
        val proposal = response(write("test.custom.yaml", hash(snapshot, "test.custom.yaml"), "# keep\r\npatch: {menu/page_size: 8}\r\n"))
        assertTrue(runCatching { ws.propose(proposal, snapshot) }.isFailure)
        ws.read(read("test.custom.yaml", JsonPrimitive(1), JsonPrimitive(1)), snapshot)
        assertTrue(runCatching { ws.propose(proposal, snapshot) }.isFailure)
        val failedBatch = JsonArray(read("test.custom.yaml").toList() + read("../outside.yaml").toList())
        assertTrue(runCatching { ws.read(failedBatch, snapshot) }.isFailure)
        assertTrue(runCatching { ws.propose(proposal, snapshot) }.isFailure)
        ws.read(read("test.custom.yaml"), snapshot)
        val preview = ws.propose(proposal, snapshot)!!
        assertNull(applied)
        assertTrue(preview.diff.contains("-patch: {menu/page_size: 6}"))
        assertTrue(preview.diff.contains("+patch: {menu/page_size: 8}"))
        preview.apply()
        assertEquals(setOf("test.custom.yaml"), applied!!.keys)
        assertFalse(ws.isCurrent(snapshot))
        // This test saver only records the confirmed payload; preview never touches live files.
        assertEquals("# keep\r\npatch: {menu/page_size: 6}\r\n", File(user, "test.custom.yaml").readText())
    }

    @Test fun productionMultiFileDiffKeepsEveryFileHeaderSeparateFromYamlChanges() = runBlocking {
        val user = temp.newFolder()
        File(user, "a.yaml").writeText("enabled: false\n")
        File(user, "b.yaml").writeText("limit: 5\n")
        val target = RimeAssistantFiles.Target("rime", user.canonicalPath)
        val ws = workspace(target)
        val snapshot = ws.capture()
        ws.read(JsonArray(read("a.yaml").toList() + read("b.yaml").toList()), snapshot)
        val proposal = ws.propose(response(
            write("a.yaml", hash(snapshot, "a.yaml"), "enabled: true\n"),
            write("b.yaml", hash(snapshot, "b.yaml"), "limit: 9\n"),
        ), snapshot)!!
        val hunks = proposal.diff.lines().filter { it.startsWith("@@") }
        assertEquals(2, hunks.size)
        assertTrue(hunks.all { it.startsWith("@@ -") && " +" in it })
        val plan = AssistantSyntaxHighlighter.scan(proposal.diff, "yaml", diff = true)
        assertFalse(plan.budgetExceeded)
        assertEquals(listOf("--- a.yaml", "+++ a.yaml", "--- b.yaml", "+++ b.yaml"),
            plan.tokens.filter { it.kind == AssistantSyntaxHighlighter.Kind.FILE_HEADER }
                .map { proposal.diff.substring(it.start, it.end) })
        val changedLines = plan.tokens.filter { it.kind == AssistantSyntaxHighlighter.Kind.ADDED_LINE || it.kind == AssistantSyntaxHighlighter.Kind.REMOVED_LINE }
            .map { proposal.diff.substring(it.start, it.end) }
        assertTrue(changedLines.any { it.startsWith("-enabled: false") })
        assertTrue(changedLines.any { it.startsWith("+limit: 9") })
        assertFalse(changedLines.any { it.startsWith("--- ") || it.startsWith("+++ ") })
    }

    @Test fun emptyNewYamlStillShowsAnExplicitCreationHeader() = runBlocking {
        val user = temp.newFolder()
        val target = RimeAssistantFiles.Target("rime", user.canonicalPath)
        val ws = workspace(target)
        val snapshot = ws.capture()
        val proposal = ws.propose(response(write("empty.yaml", JsonNull, "")), snapshot)!!
        assertEquals("--- /dev/null\n+++ empty.yaml\n@@ -0,0 +0,0 @@\n", proposal.diff)
        assertFalse(File(user, "empty.yaml").exists())
    }

    @Test fun readsPreserveBomAndCrLfAndPreviewShowsNewlineOnlyChanges() = runBlocking {
        val user = temp.newFolder()
        val original = "\uFEFFone: 1\r\ntwo: 2\r\n"
        File(user, "test.yaml").writeText(original)
        val target = RimeAssistantFiles.Target("rime", user.canonicalPath)
        val ws = workspace(target)
        val snapshot = ws.capture()
        val partial = ws.read(read("test.yaml", JsonPrimitive(1), JsonPrimitive(1)), snapshot).getValue("files").jsonArray.single().jsonObject
        assertEquals("\uFEFFone: 1\r\n", partial.getValue("content").jsonPrimitive.content)
        assertEquals("CRLF", partial.getValue("lineEnding").jsonPrimitive.content)
        val complete = ws.read(read("test.yaml"), snapshot).getValue("files").jsonArray.single().jsonObject
        assertEquals(original, complete.getValue("content").jsonPrimitive.content)
        val preview = ws.propose(response(write("test.yaml", hash(snapshot, "test.yaml"), original.replace("\r\n", "\n"))), snapshot)!!
        assertTrue(preview.diff.contains("CRLF -> LF"))
    }

    @Test fun profileDirectoryContentAndExplicitInvalidationAllRejectPendingProposals() = runBlocking {
        val user = temp.newFolder()
        val file = File(user, "test.yaml").apply { writeText("value: old\n") }
        val original = RimeAssistantFiles.Target("rime", user.canonicalPath)
        var current = original
        var saves = 0
        val ws = workspace(original, currentTarget = { current }, save = { _, _ -> saves++; null })
        val snapshot = ws.capture()
        val response = response(write("new.yaml", JsonNull, "value: new\n"))
        val preview = ws.propose(response, snapshot)!!
        current = original.copy(profile = "other")
        assertFalse(ws.isCurrent(snapshot))
        assertTrue(runCatching { preview.apply() }.isFailure)
        current = original.copy(path = temp.newFolder().canonicalPath)
        assertFalse(ws.isCurrent(snapshot))
        current = original
        file.writeText("value: changed\n")
        assertFalse(ws.isCurrent(snapshot))
        assertTrue(runCatching { preview.apply() }.isFailure)
        file.writeText("value: old\n")
        ws.invalidate()
        assertFalse(ws.isCurrent(snapshot))
        assertTrue(runCatching { preview.apply() }.isFailure)
        assertEquals(0, saves)
        assertFalse(File(user, "new.yaml").exists())
    }

    @Test fun readLineNumbersMustBeActualIntegersAndPathsCannotEscape() = runBlocking {
        val user = temp.newFolder()
        File(user, "test.yaml").writeText("one: 1\ntwo: 2\n")
        val target = RimeAssistantFiles.Target("rime", user.canonicalPath)
        val ws = workspace(target)
        val snapshot = ws.capture()
        listOf(JsonPrimitive("1"), JsonPrimitive(1.5), JsonPrimitive(true), JsonNull, JsonPrimitive(0), JsonPrimitive(-1), JsonPrimitive(2147483648L))
            .forEach { number -> assertTrue(runCatching { ws.read(read("test.yaml", number), snapshot) }.isFailure) }
        assertTrue(runCatching { ws.read(read("../test.yaml"), snapshot) }.isFailure)
        assertTrue(runCatching { ws.read(read("test.yaml", JsonPrimitive(1), JsonPrimitive(1001)), snapshot) }.isFailure)
        val read = ws.read(read("test.yaml"), snapshot).getValue("files").jsonArray.single().jsonObject
        assertFalse(read.getValue("truncated").jsonPrimitive.boolean)
        assertEquals("one: 1\ntwo: 2\n", read.getValue("content").jsonPrimitive.content)
    }

    @Test fun successfulSaveUndoAndExplicitReapplyUseTheImmutableOriginalBase() = runBlocking {
        val user = temp.newFolder()
        val original = "\uFEFFvalue: old\r\n".toByteArray(Charsets.UTF_8)
        File(user, "test.yaml").writeBytes(original)
        val target = RimeAssistantFiles.Target("rime", user.canonicalPath)
        val ws = workspace(target,
            save = { source, changes -> save(source, changes) }, undo = { undo(it) })
        val snapshot = ws.capture()
        ws.read(read("test.yaml"), snapshot)
        val proposal = ws.propose(response(
            write("test.yaml", hash(snapshot, "test.yaml"), "value: saved\n"),
            write("created.yaml", JsonNull, "value: created\n"),
        ), snapshot)!!
        proposal.apply()
        assertTrue(ws.canUndo())
        assertFalse(ws.isCurrent(snapshot))
        assertFalse(proposal.canReapply!!())
        ws.undoLastSave()
        assertArrayEquals(original, File(user, "test.yaml").readBytes())
        assertFalse(File(user, "created.yaml").exists())
        assertFalse(ws.canUndo())
        assertTrue(runCatching { ws.undoLastSave() }.isFailure)
        assertTrue(proposal.canReapply!!())
        proposal.apply()
        assertEquals("value: saved\n", File(user, "test.yaml").readText())
        assertTrue(File(user, "created.yaml").exists())
        assertTrue(ws.canUndo())
        assertFalse(proposal.canReapply!!())
    }

    @Test fun undoFailureKeepsTheSavedStateAndReceiptUntilASuccessfulRetry() = runBlocking {
        val user = temp.newFolder()
        File(user, "test.yaml").writeText("value: old\n")
        val target = RimeAssistantFiles.Target("rime", user.canonicalPath)
        var failDeploy = true
        val ws = workspace(target,
            save = { source, changes -> save(source, changes) }, undo = { record ->
                var starts = 0
                undo(record) { if (failDeploy && ++starts == 1) error("undo deploy failed") else true }
            })
        val snapshot = ws.capture()
        val proposal = ws.propose(response(write("created.yaml", JsonNull, "value: created\n")), snapshot)!!
        proposal.apply()
        assertTrue(runCatching { ws.undoLastSave() }.isFailure)
        assertTrue(ws.canUndo())
        assertEquals("value: created\n", File(user, "created.yaml").readText())
        assertFalse(proposal.canReapply!!())
        failDeploy = false
        ws.undoLastSave()
        assertTrue(proposal.canReapply!!())
    }

    @Test fun reapplyRejectsChangedInventoryDirectoryConflictsAndAnOlderConversation() = runBlocking {
        val user = temp.newFolder()
        File(user, "test.yaml").writeText("value: old\n")
        val target = RimeAssistantFiles.Target("rime", user.canonicalPath)
        val ws = workspace(target,
            save = { source, changes -> save(source, changes) }, undo = { undo(it) })
        val snapshot = ws.capture()
        val proposal = ws.propose(response(write("created.yaml", JsonNull, "value: created\n")), snapshot)!!
        proposal.apply()
        ws.undoLastSave()
        val conflict = File(user, "created.yaml").apply { mkdir() }
        assertFalse(proposal.canReapply!!())
        assertTrue(runCatching { proposal.apply() }.isFailure)
        assertTrue(conflict.delete())
        val external = File(user, "external.yaml").apply { writeText("value: external\n") }
        assertFalse(proposal.canReapply!!())
        assertTrue(external.delete())
        assertTrue(proposal.canReapply!!())
        ws.capture()
        assertFalse(proposal.canReapply!!())
        assertTrue(runCatching { proposal.apply() }.isFailure)
    }

    @Test fun undoRejectsExternalChangesAndTargetSwitchInvalidatesThePageRecord() = runBlocking {
        val user = temp.newFolder()
        File(user, "test.yaml").writeText("value: old\n")
        val target = RimeAssistantFiles.Target("rime", user.canonicalPath)
        var current = target
        val ws = workspace(target, currentTarget = { current },
            save = { source, changes -> save(source, changes) }, undo = { undo(it) })
        val snapshot = ws.capture()
        val proposal = ws.propose(response(write("created.yaml", JsonNull, "value: created\n")), snapshot)!!
        proposal.apply()
        File(user, "test.yaml").writeText("value: external\n")
        assertTrue(runCatching { ws.undoLastSave() }.isFailure)
        assertEquals("value: external\n", File(user, "test.yaml").readText())
        assertTrue(File(user, "created.yaml").exists())
        current = target.copy(profile = "other")
        assertTrue(runCatching { ws.undoLastSave() }.isFailure)
        assertFalse(ws.canUndo())
        current = target
        assertFalse(proposal.canReapply!!())
        ws.invalidate()
        assertFalse(ws.canUndo())
    }

    @Test fun knowledgeNeverGrantsUserFileCoverageAndFailedMixedBatchesGrantNothing() = runBlocking {
        val user = temp.newFolder()
        File(user, "default.yaml").writeText("menu: {page_size: 5}\n")
        val target = RimeAssistantFiles.Target("rime", user.canonicalPath)
        var saves = 0
        val ws = workspace(target, save = { _, _ -> saves++; null })
        val snapshot = ws.capture()
        val change = response(write("default.yaml", hash(snapshot, "default.yaml"), "menu: {page_size: 8}\n"))
        val reference = knowledge("rime-knowledge/schema-test/fixtures/default.yaml")
        ws.read(buildJsonArray { add(reference) }, snapshot)
        assertTrue(runCatching { ws.propose(change, snapshot) }.isFailure)
        assertTrue(runCatching { ws.read(JsonArray(read("default.yaml").toList() + knowledge("rime-knowledge/unknown.md")), snapshot) }.isFailure)
        assertTrue(runCatching { ws.propose(change, snapshot) }.isFailure)
        val result = ws.read(JsonArray(read("default.yaml").toList() + reference), snapshot)
        assertEquals("default.yaml", result.getValue("files").jsonArray.single().jsonObject.getValue("path").jsonPrimitive.content)
        assertEquals("rime-knowledge/schema-test/fixtures/default.yaml", result.getValue("knowledge").jsonArray.single().jsonObject.getValue("path").jsonPrimitive.content)
        assertNotNull(ws.propose(change, snapshot))
        assertEquals(0, saves)
        assertEquals("menu: {page_size: 5}\n", File(user, "default.yaml").readText())
    }

    @Test fun mixedReadsShareTheCharacterBudgetAndPreserveTheEightFileFourKnowledgeLimits() = runBlocking {
        val user = temp.newFolder()
        File(user, "test.yaml").writeText("text: " + "中".repeat(1000) + "\n")
        val target = RimeAssistantFiles.Target("rime", user.canonicalPath)
        val ws = workspace(target)
        val snapshot = ws.capture()
        val limits = snapshot.context.getValue("limits").jsonObject
        assertEquals(8, limits.getValue("readRequests").jsonPrimitive.int)
        assertEquals(4, limits.getValue("knowledgeRequests").jsonPrimitive.int)
        assertEquals(65536, limits.getValue("readCharacters").jsonPrimitive.int)
        assertEquals(1000, limits.getValue("readLines").jsonPrimitive.int)
        val pages = List<JsonElement>(4) { knowledge() }
        val allKnowledge = ws.read(JsonArray(pages), snapshot)
        assertEquals(4, allKnowledge.getValue("knowledge").jsonArray.size)
        assertTrue(runCatching { ws.read(JsonArray(pages + read("test.yaml").toList()), snapshot) }.isFailure)
        assertTrue(runCatching { ws.read(JsonArray(List(5) { knowledge(limit = 1) }), snapshot) }.isFailure)
        val fileRead = read("test.yaml").single()
        assertEquals(8, ws.read(JsonArray(List(8) { fileRead }), snapshot).getValue("files").jsonArray.size)
        assertTrue(runCatching { ws.read(JsonArray(List(9) { fileRead }), snapshot) }.isFailure)
        val mixed = ws.read(JsonArray(pages.take(3) + fileRead), snapshot)
        val budget = limits.getValue("readResultBytes").jsonPrimitive.int
        assertTrue(mixed.toString().toByteArray(Charsets.UTF_8).size <= budget)
        assertTrue(ws.isCurrent(snapshot))
    }

    @Test fun escapedMultibyteYamlKeepsItsExactContentAndFitsTheSerializedByteBudget() = runBlocking {
        val user = temp.newFolder()
        val original = "value: \"" + "\\\"中𠮷".repeat(8000) + "\"\r\n"
        File(user, "test.yaml").writeText(original)
        val target = RimeAssistantFiles.Target("rime", user.canonicalPath)
        val ws = workspace(target)
        val snapshot = ws.capture()
        val result = ws.read(read("test.yaml"), snapshot)
        assertEquals(original, result.getValue("files").jsonArray.single().jsonObject.getValue("content").jsonPrimitive.content)
        assertTrue(result.toString().toByteArray(Charsets.UTF_8).size <= snapshot.context.getValue("limits").jsonObject.getValue("readResultBytes").jsonPrimitive.int)
        assertNotNull(ws.propose(response(write("test.yaml", hash(snapshot, "test.yaml"), original + "# preserve formatting\n")), snapshot))
    }

    @Test fun absentKnowledgeBaseSkipsKnowledgeAndStillReadsFiles() = runBlocking {
        // S4 许可核查：rime-knowledge 子树不入仓。清单缺失时知识读
        // 降级为 unavailable 页，同批的文件读照常登记、提案照常走，
        // 保留的 4 个顶层提示文件仍直读。
        val user = temp.newFolder()
        File(user, "test.yaml").writeText("value: old\n")
        val target = RimeAssistantFiles.Target("rime", user.canonicalPath)
        val promptAssets = mapOf(
            "system.md" to "# Rime assistant system\nread_knowledge\n".toByteArray(),
            "SKILL.md" to "# Rime skill\n".toByteArray(),
            "index.md" to "# Rime knowledge index\nread_knowledge\n".toByteArray(),
            "references/configuration.md" to "# Configuration\n".toByteArray(),
        )
        val noKnowledge: (String) -> ByteArray = { path ->
            if (path == "source-manifest.json") error("No knowledge manifest bundled")
            else promptAssets.getValue(path)
        }
        val ws = workspace(target, assets = noKnowledge)
        val snapshot = ws.capture()
        val result = ws.read(JsonArray(read("test.yaml").toList() + knowledge()), snapshot)
        val reference = result.getValue("knowledge").jsonArray.single().jsonObject
        assertTrue(reference.getValue("unavailable").jsonPrimitive.boolean)
        assertEquals("test.yaml", result.getValue("files").jsonArray.single().jsonObject.getValue("path").jsonPrimitive.content)
        assertNotNull(ws.propose(response(write("test.yaml", hash(snapshot, "test.yaml"), "value: new\n")), snapshot))
        assertTrue(ws.systemPrompt().contains("read_knowledge"))
    }

    @Test fun systemKeepsTheFullReferenceIndexResidentWithoutEmbeddingReferenceBodies() = runBlocking {
        val user = temp.newFolder()
        val target = RimeAssistantFiles.Target("rime", user.canonicalPath)
        val ws = workspace(target)
        val system = ws.systemPrompt()
        assertTrue(system.contains("rime-knowledge/knowledge/rime-lua/assets/librime.lua"))
        assertTrue(system.contains("rime-knowledge/knowledge/rime-spelling-algebra/references/full-reference.md"))
        assertTrue(system.contains("rime-knowledge/skills/schema-tester-config/SKILL.md"))
        assertTrue(system.contains("read_knowledge"))
        assertFalse(system.contains("function LevelDb(db_name) end"))
    }

    @Test fun exactHashesNewFileAbsenceOperationKeysAndBatchUniquenessAreEnforced() = runBlocking {
        val user = temp.newFolder()
        File(user, "test.yaml").writeText("value: old\n")
        val target = RimeAssistantFiles.Target("rime", user.canonicalPath)
        val ws = workspace(target)
        val snapshot = ws.capture()
        ws.read(read("test.yaml"), snapshot)
        listOf(
            response(write("test.yaml", JsonNull, "value: new\n")),
            response(write("test.yaml", JsonPrimitive("0".repeat(64)), "value: new\n")),
            response(write("new.yaml", hash(snapshot, "test.yaml"), "value: new\n")),
            response(write("new.yaml", JsonNull, "value: one\n"), write("new.yaml", JsonNull, "value: two\n")),
            response(JsonObject(write("new.yaml", JsonNull, "value: new\n") + ("execute" to JsonPrimitive("anything")))),
            response(JsonObject(write("new.yaml", JsonNull, "value: new\n") + ("type" to JsonPrimitive("delete_file")))),
        ).forEach { response -> assertTrue(runCatching { ws.propose(response, snapshot) }.isFailure) }
        val pending = ws.propose(response(write("new.yaml", JsonNull, "value: new\n")), snapshot)
        assertNotNull(pending)
        File(user, "new.yaml").writeText("value: externally-created\n")
        assertTrue(runCatching { pending!!.apply() }.isFailure)
        assertEquals("value: externally-created\n", File(user, "new.yaml").readText())
    }
}
