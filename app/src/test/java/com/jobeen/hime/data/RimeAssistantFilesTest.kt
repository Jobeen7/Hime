/* SPDX-License-Identifier: LGPL-2.1-or-later */

package com.jobeen.hime.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest

/**
 * Rime 助手文件工作区测试（来源：配置助手移植 S3）。
 *
 * Hime 适配：来源用 Robolectric（DirectRimeConfig／
 * DirectRimeMaintenanceFiles／RimeProfileUpdateInstaller）；Hime 单测
 * 无 Robolectric，涉维护链的两项改写进 [RimeAssistantInstallTest]，
 * 其余用纯文件操作跑同一断言。
 */
class RimeAssistantFilesTest {
    @get:Rule val temp = TemporaryFolder()
    private fun target(user: File) = RimeAssistantFiles.Target("rime", user.canonicalPath)
    private fun put(user: File, name: String, content: String) = File(user, name).apply {
        parentFile!!.mkdirs(); writeText(content)
    }
    private fun rejects(operation: () -> Unit) = assertTrue("Expected rejection", runCatching(operation).isFailure)

    @Test fun inventoryReadsOnlyRootConfigurationYaml() {
        val user = temp.newFolder()
        put(user, "test.schema.yaml", "schema: {schema_id: test}\n")
        listOf("user.yaml", "installation.yaml", "shared_data_version.yaml", "a.dict.yaml", "build/a.yaml",
            "sync/a.yaml", "lua/a.lua", ".hidden.yaml", "data.userdb.yaml").forEach { put(user, it, "private data") }
        val snapshot = RimeAssistantFiles.capture(target(user))
        assertEquals(setOf("test.schema.yaml"), snapshot.files.keys)
        listOf("../a.yaml", "a/b.yaml", "a\\b.yaml", "D:a.yaml", "/a.yaml", ".a.yaml", "a.yaml ", "a\u0000.yaml",
            "USER.YAML", "installation.yaml", "shared_data_version.yaml", "a.DICT.YAML").forEach { assertFalse(it, RimeAssistantFiles.allowed(it)) }
    }

    @Test fun hashesUseTheOriginalUtf8BytesIncludingBomAndCrlf() {
        val user = temp.newFolder()
        val raw = "\uFEFF# 注释\r\npatch:\r\n  menu/page_size: 6\r\n".toByteArray(Charsets.UTF_8)
        File(user, "test.custom.yaml").writeBytes(raw)
        val document = RimeAssistantFiles.capture(target(user)).files.getValue("test.custom.yaml")
        val independent = MessageDigest.getInstance("SHA-256").digest(raw).joinToString("") { "%02x".format(it.toInt() and 255) }
        assertEquals(independent, document.sha256)
        assertEquals(raw.size, document.bytes)
        assertEquals(raw.toString(Charsets.UTF_8), document.content)
        assertNotEquals(RimeAssistantFiles.digest(document.content.replace("\r\n", "\n").toByteArray()), document.sha256)
    }

    @Test fun inventoryAndContentDriftRejectTheEntireBatchWithoutLiveWrites() {
        val user = temp.newFolder()
        val first = put(user, "first.yaml", "value: old\n")
        put(user, "second.yaml", "value: untouched\n")
        val snapshot = RimeAssistantFiles.capture(target(user))
        first.writeText("value: new\n")
        rejects { RimeAssistantFiles.stage(temp.newFolder(), snapshot, mapOf("second.yaml" to "value: proposed\n")) }
        assertEquals("value: untouched\n", File(user, "second.yaml").readText())
        first.writeText("value: old\n")
        val added = put(user, "added.yaml", "value: added\n")
        rejects { RimeAssistantFiles.verify(user, snapshot.expected) }
        added.delete()
        File(user, "second.yaml").delete()
        rejects { RimeAssistantFiles.verify(user, snapshot.expected) }
    }

    @Test fun redirectedAndDanglingConfigurationFilesAreNeverReadOrWritten() {
        val user = temp.newFolder()
        val outside = put(temp.newFolder(), "outside.yaml", "private: keep\n")
        com.jobeen.hime.testsupport.createSymlinkOrAssumeOnWindows(File(user, "link.yaml").toPath(), outside.toPath())
        rejects { RimeAssistantFiles.capture(target(user)) }
        assertEquals("private: keep\n", outside.readText())
        val danglingUser = temp.newFolder()
        com.jobeen.hime.testsupport.createSymlinkOrAssumeOnWindows(
            File(danglingUser, "missing.yaml").toPath(),
            File(outside.parentFile, "absent.yaml").toPath(),
        )
        rejects { RimeAssistantFiles.capture(target(danglingUser)) }
    }

    @Test fun malformedUtf8AndOversizedFilesAreRejected() {
        val user = temp.newFolder()
        val file = File(user, "bad.yaml")
        file.writeBytes(byteArrayOf(0xC3.toByte(), 0x28))
        rejects { RimeAssistantFiles.capture(target(user)) }
        file.writeBytes(ByteArray(RimeAssistantFiles.MAX_FILE_BYTES + 1) { 'a'.code.toByte() })
        rejects { RimeAssistantFiles.capture(target(user)) }
    }

    @Test(timeout = 10_000) fun proposalsRejectUnsafeYamlGraphsAndNonMappingDocuments() {
        val user = temp.newFolder()
        val snapshot = RimeAssistantFiles.capture(target(user))
        val aliases = buildString {
            append("a0: &a0 [seed]\n")
            for (i in 1..25) append("a$i: &a$i [*a${i - 1}, *a${i - 1}]\n")
        }
        val deep = "value: " + "[".repeat(43) + "leaf" + "]".repeat(43)
        listOf("[one, two]", "scalar", "one: 1\n---\ntwo: 2\n", "one: 1\none: 2\n",
            "cycle: &cycle [*cycle]\n", "value: !!java/object {}\n", aliases, deep).forEach { yaml ->
            rejects { RimeAssistantFiles.validateChanges(snapshot, mapOf("new.yaml" to yaml)) }
        }
        RimeAssistantFiles.validateChanges(snapshot, mapOf("new.yaml" to "base: &base {enabled: true}\ncopy: {<<: *base}\n"))
    }

    @Test fun stagedPayloadIsDetachedAndTamperOrSourceDriftRejectsIt() {
        val user = temp.newFolder()
        put(user, "test.custom.yaml", "patch: {menu/page_size: 6}\n")
        val snapshot = RimeAssistantFiles.capture(target(user))
        val root = temp.newFolder()
        val id = RimeAssistantFiles.stage(root, snapshot, mapOf("test.custom.yaml" to "patch: {menu/page_size: 8}\n"))
        val job = File(root, id.toString())
        val plan = RimeAssistantFiles.readPlan(job)
        assertEquals("patch: {menu/page_size: 6}\n", File(user, "test.custom.yaml").readText())
        assertEquals("patch: {menu/page_size: 8}\n", File(RimeAssistantFiles.validatedPayload(job, user, plan), "test.custom.yaml").readText())
        put(job, "payload/test.custom.yaml", "patch: {menu/page_size: 9}\n")
        rejects { RimeAssistantFiles.validatedPayload(job, user, plan) }
        put(job, "payload/test.custom.yaml", "patch: {menu/page_size: 8}\n")
        put(user, "other.yaml", "value: external\n")
        rejects { RimeAssistantFiles.validatedPayload(job, user, plan) }
        assertEquals("patch: {menu/page_size: 6}\n", File(user, "test.custom.yaml").readText())
    }

    @Test fun ownerRechecksResultingFileCountAndTotalBytesEvenForForgedPlans() {
        for (exceedFiles in listOf(true, false)) {
            val user = temp.newFolder()
            val count = if (exceedFiles) RimeAssistantFiles.MAX_FILES else RimeAssistantFiles.MAX_TOTAL_BYTES / RimeAssistantFiles.MAX_FILE_BYTES
            val content = if (exceedFiles) "value: existing\n" else "value: " + "a".repeat(RimeAssistantFiles.MAX_FILE_BYTES - 8) + "\n"
            repeat(count) { put(user, "file-$it.yaml", content) }
            val snapshot = RimeAssistantFiles.capture(target(user))
            val job = temp.newFolder()
            val addition = "value: new\n"
            put(job, "payload/new.yaml", addition)
            val plan = RimeAssistantFiles.Plan(snapshot.target, snapshot.expected + ("new.yaml" to null),
                mapOf("new.yaml" to RimeAssistantFiles.digest(addition.toByteArray())))
            rejects { RimeAssistantFiles.validatedPayload(job, user, plan) }
            assertFalse(File(user, "new.yaml").exists())
        }
    }

    @Test fun yamlGateAcceptsOrdinaryRimePatches() {
        val user = temp.newFolder()
        val snapshot = RimeAssistantFiles.capture(target(user))
        // Flow style, comments, BOM, CRLF and quoted escapes are all ordinary Rime text.
        // No throw means the gate accepts them.
        RimeAssistantFiles.validateChanges(snapshot, mapOf(
            "test.custom.yaml" to "\uFEFF# 注释\r\npatch: {menu/page_size: 6}\r\n",
            "other.yaml" to "value: \"" + "\\\"中𠮷".repeat(10) + "\"\n",
        ))
    }
}
