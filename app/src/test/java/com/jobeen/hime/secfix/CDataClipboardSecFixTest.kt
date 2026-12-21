// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.secfix

import com.jobeen.hime.data.RimeAssistantFiles
import com.jobeen.hime.data.RimeAssistantInstall
import com.jobeen.hime.data.clipboard.ClearUrlsFilter
import com.jobeen.hime.data.clipboard.sync.ClipExtractEngine
import com.jobeen.hime.data.clipboard.sync.ClipSyncCoordinator
import com.jobeen.hime.data.clipboard.sync.ClipSyncFilterRules
import com.jobeen.hime.data.clipboard.sync.ClipSyncWire
import com.jobeen.hime.data.database.Converters
import com.jobeen.hime.data.database.PhraseVariable
import com.jobeen.hime.data.database.PhraseVariables
import com.jobeen.hime.data.manager.AppReset
import com.jobeen.hime.data.manager.DirectoryMoveJournal
import com.jobeen.hime.data.manager.RimeSyncPrefs
import com.jobeen.hime.data.manager.SchemeDirs
import com.jobeen.hime.data.manager.SchemeDownload
import com.jobeen.hime.data.manager.SchemePackageImport
import com.jobeen.hime.data.manager.injectT9Fields
import com.jobeen.hime.data.manager.parseSchemaFile
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** C 组安全修复行为测试：每条对应审计 finding 的可观察行为。 */
class CDataClipboardSecFixTest {

    @get:Rule val temp = TemporaryFolder()

    private fun zipWith(names: List<String>): File {
        val file = temp.newFile("pkg-${System.nanoTime()}.zip")
        ZipOutputStream(file.outputStream()).use { zip ->
            for (name in names) {
                zip.putNextEntry(ZipEntry(name))
                zip.write("x".toByteArray())
                zip.closeEntry()
            }
        }
        return file
    }

    @Test
    fun luaDetection_normalizesPathsAndCoversAnyLuaFile() {
        val bypasses = listOf(
            listOf("lua\\evil.lua", "a.schema.yaml"),
            listOf("./lua/evil.lua", "a.schema.yaml"),
            listOf("x/../lua/evil.lua", "a.schema.yaml"),
            listOf("wrapper//lua/evil.lua", "wrapper/a.schema.yaml"),
            listOf("rime.lua", "a.schema.yaml"),
            listOf("tools/evil.lua", "a.schema.yaml"),
        )
        for (names in bypasses) {
            assertTrue(names.toString(), SchemePackageImport.zipHasLuaScripts(zipWith(names)))
        }
        assertFalse(
            SchemePackageImport.zipHasLuaScripts(zipWith(listOf("a.schema.yaml", "a.dict.yaml"))),
        )
        assertEquals(
            SchemePackageImport.EntryKind.SHARED,
            SchemePackageImport.classifyEntry("rime.lua"),
        )
    }

    @Test
    fun installJournal_plantedOutsidePathsAreRejected() {
        val root = temp.newFolder("root")
        val outside = temp.newFolder("outside")
        File(outside, "keep.txt").writeText("keep")
        File(root, "pkg").mkdirs()
        File(root, ".install-op1.journal").writeText(
            "operationId=op1\n" +
                "target=${File(root, "pkg").absolutePath}\n" +
                "candidate=${outside.absolutePath}\n" +
                "backup=${File(root, ".backup-op1").absolutePath}\n" +
                "stage=CANDIDATE_CREATED\n",
        )
        val recovered = SchemePackageImport.recoverIncompleteTransactions(root)
        assertTrue(recovered.isEmpty())
        assertEquals("keep", File(outside, "keep.txt").readText())
        assertTrue(File(root, ".install-op1.journal").exists())
    }

    @Test
    fun dirMoveJournal_craftedOperationIdCannotDeleteOutside() {
        val parent = temp.newFolder("parent")
        val root = File(parent, "root").apply { mkdirs() }
        val victim = File(parent, "victim.journal").apply { writeText("victim") }
        File(root, ".dir-move-planted.journal").writeText(
            "operationId=/../victim\nkind=RENAME\nfrom=a\nto=b\nstage=INTENT\n",
        )
        assertTrue(DirectoryMoveJournal.pending(root).isEmpty())
        assertTrue(
            DirectoryMoveJournal.recover(root, { "a" }, {}).isEmpty(),
        )
        assertEquals("victim", victim.readText())
        assertFalse(DirectoryMoveJournal.markMoved(root, "/../victim"))
        assertFalse(DirectoryMoveJournal.commit(root, "/../victim"))
        assertEquals("victim", victim.readText())
    }

    @Test
    fun syncFolderName_rejectsTraversalAndUrlMetacharacters() {
        for (bad in listOf("..", ".", "%2e%2e", "a?b", "a#b", "a/b", "a\\b", "a b", ".hidden")) {
            assertFalse(bad, RimeSyncPrefs.isValidSyncFolderName(bad))
        }
        assertTrue(RimeSyncPrefs.isValidSyncFolderName("550e8400-e29b-41d4-a716-446655440000"))
        assertTrue(RimeSyncPrefs.isValidSyncFolderName("my_folder-1.2"))
    }

    @Test
    fun reservedDirNames_cannotBeSchemeDirsOrImportTargets() {
        assertFalse(SchemeDirs.isValidDirName("skin_library"))
        assertFalse(SchemeDirs.isValidDirName("build"))
        assertEquals("skin_library-pkg", SchemeDirs.importDirName("skin_library"))
        // 净化改名与字面名不再撞同一目录
        assertNotEquals(
            SchemeDirs.importDirName("my scheme"),
            SchemeDirs.importDirName("my_scheme"),
        )
        assertEquals("my_scheme", SchemeDirs.importDirName("my_scheme"))
    }

    @Test
    fun registryEncoding_forgedFieldsRoundTrip() {
        val registry = SchemePackageImport.SchemePackageRegistry(
            listOf(
                SchemePackageImport.SchemePackageRecord(
                    packageName = "pkg\tname",
                    version = "1.0\tforged,version",
                    schemeIds = listOf("a,b", "c\td"),
                    files = listOf("lua/x,y.lua"),
                    dir = "dir\t1",
                ),
            ),
        )
        val decoded = SchemePackageImport.decodeRegistry(
            SchemePackageImport.encodeRegistry(registry),
        )
        assertEquals(registry.records, decoded.records)
    }

    @Test
    fun downloadUrl_embeddedCredentialsRejectedAndHeaderKeysDoNotCollide() {
        assertTrue(
            SchemeDownload.validateDownloadUrl("https://user:pass@example.com/pkg.zip")
                is SchemeDownload.UrlValidation.Invalid,
        )
        assertTrue(
            SchemeDownload.validateDownloadUrl("https://example.com/pkg.zip")
                is SchemeDownload.UrlValidation.Valid,
        )
        assertNotEquals(
            SchemeDownload.headerPrefsKey("a\tb"),
            SchemeDownload.headerPrefsKey("a_b"),
        )
        assertNotEquals(
            SchemeDownload.headerPrefsKey("a\tb"),
            SchemeDownload.headerPrefsKey("a%09b"),
        )
        val entries = listOf(SchemeDownload.DownloadEntry("a\tb", "https://example.com/x.zip"))
        assertEquals(entries, SchemeDownload.decodeDownloadEntries(
            SchemeDownload.encodeDownloadEntries(entries),
        ))
    }

    @Test
    fun clipCascadeInbound_filterDedupAndCap() {
        val gate = ClipSyncCoordinator.ClipCascadeInboundGate(
            ClipSyncFilterRules(maxTextChars = 5),
            maxItems = 2,
        )
        assertTrue(gate.accept("hello") != null)
        assertNull(gate.accept("hello"))
        assertNull(gate.accept("too-long-text"))
        assertTrue(gate.accept("world") != null)
        assertNull(gate.accept("third"))
    }

    @Test
    fun historyPages_totalRecordCap() = runBlocking {
        fun record(i: Int) = ClipSyncWire.SyncClipboardHistoryRecord(
            hash = "h$i", text = "t$i", type = "Text",
        )
        val pages = ClipSyncCoordinator.fetchHistoryPages(maxPages = 20, maxRecords = 5) { page ->
            (1..4).map { record(page * 10 + it) }
        }
        assertEquals(5, pages!!.sumOf { it.size })
    }

    @Test
    fun plaintextAddress_embeddedTabRejected() {
        try {
            ClipSyncWire.normalizeServerAddress("ht\ttp://example.com", allowPlaintext = false)
            fail("expected rejection")
        } catch (expected: Exception) {
            // rejected
        }
        try {
            ClipSyncWire.normalizeServerAddress("http://example.com", allowPlaintext = false)
            fail("expected rejection")
        } catch (expected: Exception) {
            // rejected
        }
        assertEquals(
            "https://example.com",
            ClipSyncWire.normalizeServerAddress("example.com", allowPlaintext = false),
        )
    }

    @Test
    fun convertersAndPhraseVariables_areBounded() {
        val many = (1..2000).joinToString(",")
        assertEquals(512, Converters().toIntList(many).size)
        assertTrue(PhraseVariables.decode("x".repeat(70_000)).isEmpty())
        val vars = (1..300).map { PhraseVariable("k$it", "v") }
        assertEquals(128, PhraseVariables.decode(PhraseVariables.encode(vars)).size)
    }

    @Test
    fun appReset_coversPrefsAndFilesDirs() {
        for (name in listOf(
            "assistant_history", "assistant_connection", "ai_prefs",
            "merge_prefs", "icon_theme", "smart_learning",
            "contacts_suggest_settings", "emoji_recent",
        )) {
            assertTrue(name, name in AppReset.RESET_PREFS_NAMES)
        }
        assertTrue("restore_journal" in AppReset.RESET_FILES_DIRS)
        assertTrue("hime-layouts" in AppReset.RESET_FILES_DIRS)
        assertTrue("learning" in AppReset.RESET_FILES_DIRS)
    }

    @Test(timeout = 10_000)
    fun addressExtract_boundedSegmentsStillMatch() {
        val matches = ClipExtractEngine.extractBuiltin("地址：北京市朝阳区建国路88号")
        assertTrue(matches.any { it.kind == ClipExtractEngine.KIND_ADDRESS })
        // 后缀密集无有效结尾的长文本不得组合回溯卡死
        ClipExtractEngine.extractBuiltin("市".repeat(5000) + "区".repeat(5000))
    }

    @Test
    fun clearUrls_importCaps() {
        val providers = (1..1100).joinToString(",") { i ->
            "\"p$i\":{\"urlPattern\":\"^https://example$i\\\\.com/\",\"rules\":[\"utm_source\"]}"
        }
        val parsed = ClearUrlsFilter.parseProviders("{\"providers\":{$providers}}")
        assertEquals(1024, parsed.size)
        val longPattern = "a".repeat(3000)
        val parsedLong = ClearUrlsFilter.parseProviders(
            "{\"providers\":{\"p\":{\"urlPattern\":\"$longPattern\",\"rules\":[]}}}",
        )
        assertTrue(parsedLong.isEmpty())
    }

    @Test
    fun schemaFile_oversizedRejectedAndInjectStemTraversalSkipped() {
        val dir = temp.newFolder("schemes")
        val big = File(dir, "big.schema.yaml")
        big.writeText("schema:\n  schema_id: big\n" + "#".repeat(5 * 1024 * 1024))
        assertNull(parseSchemaFile(big))
        val outside = File(dir.parentFile, "evil.schema.yaml").apply {
            writeText("schema:\n  schema_id: wanxiang_t9\n")
        }
        val result = injectT9Fields(dir, listOf("../evil"))
        assertEquals(listOf("../evil"), result.skipped)
        assertFalse(outside.readText().contains("layout"))
    }

    @Test
    fun yamlAnchor_multiLineExpansionAndBlockScalarQuotes() {
        val user = temp.newFolder("user")
        val snapshot = RimeAssistantFiles.capture(
            RimeAssistantFiles.Target("rime", user.canonicalPath),
        )
        val explosion = buildString {
            append("a0: &a0 [seed]\n")
            for (i in 1..13) {
                append("a$i: &a$i\n  - *a${i - 1}\n  - *a${i - 1}\n")
            }
        }
        assertTrue(
            runCatching {
                RimeAssistantFiles.validateChanges(snapshot, mapOf("new.yaml" to explosion))
            }.isFailure,
        )
        // 块标量里的引号不得吞掉其后的自引用锚点
        val hiddenCycle = "note: |\n  don't\ncycle: &cycle [*cycle]\n"
        assertTrue(
            runCatching {
                RimeAssistantFiles.validateChanges(snapshot, mapOf("new.yaml" to hiddenCycle))
            }.isFailure,
        )
        // 块标量字面文本里的 * 与 & 不是别名/锚点，正常放行
        RimeAssistantFiles.validateChanges(
            snapshot,
            mapOf("new.yaml" to "note: |\n  don't *x &y\nother: 1\n"),
        )
    }

    @Test
    fun assistantInstall_symlinkedTransactionDirRejected() {
        val user = temp.newFolder("profile")
        val outside = temp.newFolder("tx-outside")
        File(outside, "owner").writeText(RimeAssistantInstall.OWNER)
        File(outside, "keep.txt").writeText("keep")
        com.jobeen.hime.testsupport.createSymlinkOrAssumeOnWindows(
            File(user, ".hime-assistant-update").toPath(),
            outside.toPath(),
        )
        assertTrue(runCatching { RimeAssistantInstall.recover(user) }.isFailure)
        assertEquals("keep", File(outside, "keep.txt").readText())
    }
}
