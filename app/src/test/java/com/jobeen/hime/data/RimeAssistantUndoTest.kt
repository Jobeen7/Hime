/* SPDX-License-Identifier: LGPL-2.1-or-later */

package com.jobeen.hime.data

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files
import java.util.UUID

/**
 * Rime 助手撤销测试（来源：配置助手移植 S3）。
 *
 * Hime 适配：来源用 DirectRimeConfig＋DirectRimeMaintenanceFiles＋
 * RimeProfileUpdateInstaller（Robolectric）；Hime 版用
 * [RimeAssistantInstall]（纯文件＋假部署回调）跑同一断言。
 * 撤销收据只活在页内内存（UndoRecord），与来源一致，不进
 * VoiceUndoLedger——那是语音上屏段的字符串账本，装不下文件快照
 * （见总控去重表）。
 */
class RimeAssistantUndoTest {
    @get:Rule val temp = TemporaryFolder()

    private inner class Fixture {
        val user: File = temp.newFolder()
        fun target() = RimeAssistantFiles.Target("rime", user.canonicalPath)
        fun put(name: String, text: String) = File(user, name).apply { parentFile!!.mkdirs(); writeText(text) }

        suspend fun save(changes: Map<String, String>): RimeAssistantFiles.UndoRecord {
            val snapshot = RimeAssistantFiles.capture(target())
            val root = temp.newFolder()
            val id = RimeAssistantFiles.stage(root, snapshot, changes)
            val receipt = RimeAssistantFiles.expectSave(id)
            try {
                val job = File(root, id.toString())
                val plan = RimeAssistantFiles.readPlan(job)
                RimeAssistantInstall.install(user,
                    RimeAssistantFiles.validatedPayload(job, user, plan),
                    deploy = { true },
                    validateAfterRecovery = { RimeAssistantFiles.validatedPayload(job, user, plan) },
                    onInstalled = RimeAssistantFiles.saveCompletion(id, snapshot, plan))
                return receipt.undoRecord()
            } finally {
                RimeAssistantFiles.forgetSave(id)
            }
        }

        suspend fun undo(
            record: RimeAssistantFiles.UndoRecord,
            deploy: suspend () -> Boolean = { true },
        ) {
            val id = RimeAssistantFiles.handoffUndo(record)
            try {
                val payload = RimeAssistantFiles.stageUndo(File(temp.newFolder(), "payload"), record, user)
                RimeAssistantInstall.install(user, payload,
                    deploy = deploy,
                    undoRecord = record,
                    validateAfterRecovery = { RimeAssistantFiles.validateUndo(payload, record, user) },
                    onInstalled = record::completed)
            } finally {
                RimeAssistantFiles.forgetUndo(id)
            }
        }
    }

    private fun rejects(action: () -> Unit) = assertTrue("Expected rejection", runCatching(action).isFailure)

    @Test fun replacementAndCreationUndoRestoresExactBytesAndLeavesProtectedFilesUntouched() = runBlocking {
        val fixture = Fixture()
        val original = "\uFEFF# 注释\r\npatch: {menu/page_size: 6}\r\n".toByteArray(Charsets.UTF_8)
        File(fixture.user, "test.custom.yaml").writeBytes(original)
        val protectedFiles = listOf("user.yaml", "installation.yaml", "shared_data_version.yaml", "words.dict.yaml", "build/keep.yaml")
            .associateWith { fixture.put(it, "private: keep\r\n").readBytes() }
        val record = fixture.save(mapOf("test.custom.yaml" to "patch: {menu/page_size: 8}\n", "created.yaml" to "value: added\n"))
        assertEquals(setOf("created.yaml"), record.created)
        assertEquals(setOf("test.custom.yaml", "created.yaml"), record.expectedAfter.keys)
        val calls = mutableListOf<String>()
        fixture.undo(record, deploy = {
            calls += "deploy"
            assertArrayEquals(original, File(fixture.user, "test.custom.yaml").readBytes())
            assertFalse(File(fixture.user, "created.yaml").exists())
            true
        })
        assertEquals(listOf("deploy"), calls)
        protectedFiles.forEach { (name, bytes) -> assertArrayEquals(bytes, File(fixture.user, name).readBytes()) }
        rejects { runBlocking { fixture.undo(record) } }
    }

    @Test fun creationOnlyUndoUsesTheSameJournalAndCannotBeReplayed() = runBlocking {
        val fixture = Fixture()
        val record = fixture.save(mapOf("created.yaml" to "value: added\n"))
        val id = RimeAssistantFiles.handoffUndo(record)
        try {
            val payload = RimeAssistantFiles.stageUndo(File(temp.newFolder(), "payload"), record, fixture.user)
            assertTrue(payload.listFiles()!!.isEmpty())
            RimeAssistantInstall.install(fixture.user, payload,
                deploy = { true },
                undoRecord = record,
                validateAfterRecovery = { RimeAssistantFiles.validateUndo(payload, record, fixture.user) },
                onInstalled = record::completed)
        } finally {
            RimeAssistantFiles.forgetUndo(id)
        }
        assertFalse(File(fixture.user, "created.yaml").exists())
        rejects { runBlocking { fixture.undo(record) } }
        rejects { RimeAssistantFiles.takeUndo(UUID.randomUUID()) }
    }

    @Test fun failedSaveNeverProducesAnUndoReceiptOrDeleteCapability() = runBlocking {
        val fixture = Fixture()
        fixture.put("old.yaml", "value: old\n")
        val snapshot = RimeAssistantFiles.capture(fixture.target())
        val root = temp.newFolder()
        val id = RimeAssistantFiles.stage(root, snapshot, mapOf("old.yaml" to "value: new\n", "created.yaml" to "value: added\n"))
        val receipt = RimeAssistantFiles.expectSave(id)
        try {
            val job = File(root, id.toString())
            val plan = RimeAssistantFiles.readPlan(job)
            var deploys = 0
            rejects {
                runBlocking {
                    RimeAssistantInstall.install(fixture.user,
                        RimeAssistantFiles.validatedPayload(job, fixture.user, plan),
                        deploy = { if (++deploys == 1) false else true },
                        validateAfterRecovery = { RimeAssistantFiles.validatedPayload(job, fixture.user, plan) },
                        onInstalled = RimeAssistantFiles.saveCompletion(id, snapshot, plan))
                }
            }
            assertEquals(2, deploys)
        } finally {
            RimeAssistantFiles.forgetSave(id)
        }
        rejects { receipt.undoRecord() }
        assertEquals("value: old\n", File(fixture.user, "old.yaml").readText())
        assertFalse(File(fixture.user, "created.yaml").exists())
    }

    @Test fun anyConfigurationOrInventoryDriftRejectsUndoBeforeStoppingOrRemovingAnything() = runBlocking {
        for (change in listOf("created", "untouched", "added", "removed", "oversized", "directory")) {
            val fixture = Fixture()
            fixture.put("old.yaml", "value: old\n")
            fixture.put("untouched.yaml", "value: keep\n")
            val record = fixture.save(mapOf("old.yaml" to "value: saved\n", "created.yaml" to "value: created\n"))
            when (change) {
                "created" -> fixture.put("created.yaml", "value: external\n")
                "untouched" -> fixture.put("untouched.yaml", "value: external\n")
                "added" -> fixture.put("external.yaml", "value: external\n")
                "removed" -> assertTrue(File(fixture.user, "untouched.yaml").delete())
                "oversized" -> fixture.put("untouched.yaml", "a".repeat(RimeAssistantFiles.MAX_FILE_BYTES + 1))
                "directory" -> {
                    assertTrue(File(fixture.user, "created.yaml").delete())
                    assertTrue(File(fixture.user, "created.yaml").mkdir())
                }
            }
            rejects { runBlocking { fixture.undo(record) } }
            assertEquals("value: saved\n", File(fixture.user, "old.yaml").readText())
            if (change != "directory") assertTrue(File(fixture.user, "created.yaml").isFile)
        }
    }

    @Test fun switchedProfileAndRedirectedCanonicalDirectoryRejectSavedReceipts() = runBlocking {
        val fixture = Fixture()
        val originalUser = fixture.user
        fixture.put("old.yaml", "value: old\n")
        val record = fixture.save(mapOf("old.yaml" to "value: saved\n", "created.yaml" to "value: created\n"))
        // Switched profile (another directory with the same saved bytes):
        // the receipt is bound to the original canonical path.
        val otherUser = temp.newFolder()
        File(otherUser, "old.yaml").writeText("value: saved\n")
        File(otherUser, "created.yaml").writeText("value: created\n")
        rejects {
            val id = RimeAssistantFiles.handoffUndo(record)
            try {
                RimeAssistantFiles.stageUndo(File(temp.newFolder(), "payload"), record, otherUser)
            } finally {
                RimeAssistantFiles.forgetUndo(id)
            }
        }
        assertEquals("value: saved\n", File(originalUser, "old.yaml").readText())
        // Redirected canonical directory: the saved path is now a symlink.
        val moved = File(originalUser.parentFile, "moved-rime")
        assertTrue(originalUser.renameTo(moved))
        com.jobeen.hime.testsupport.createSymlinkOrAssumeOnWindows(originalUser.toPath(), moved.toPath())
        rejects { runBlocking { fixture.undo(record) } }
        assertTrue(File(moved, "created.yaml").exists())
    }

    @Test fun previousJournalRecoveryIsFollowedByAnotherFullUndoVerification() = runBlocking {
        val fixture = Fixture()
        fixture.put("old.yaml", "value: old\n")
        val record = fixture.save(mapOf("old.yaml" to "value: saved\n", "created.yaml" to "value: created\n"))
        val transaction = File(fixture.user, ".hime-assistant-update").apply { mkdir() }
        File(transaction, "owner").writeText(RimeAssistantInstall.OWNER)
        File(transaction, "old/old.yaml").apply { parentFile!!.mkdirs(); writeText("value: earlier-recovered\n") }
        File(transaction, "journal.json").writeText(Json.encodeToString(RimeAssistantInstall.Journal(
            listOf(RimeAssistantInstall.Entry("old.yaml", true)),
        )))
        val id = RimeAssistantFiles.handoffUndo(record)
        try {
            val payload = RimeAssistantFiles.stageUndo(File(temp.newFolder(), "payload"), record, fixture.user)
            assertEquals("value: saved\n", File(fixture.user, "old.yaml").readText())
            val calls = mutableListOf<String>()
            val failure = runCatching {
                RimeAssistantInstall.install(fixture.user, payload,
                    deploy = { calls += "deploy"; true },
                    undoRecord = record,
                    validateAfterRecovery = { RimeAssistantFiles.validateUndo(payload, record, fixture.user) },
                    onInstalled = record::completed)
            }.exceptionOrNull()
            assertTrue("Expected stale conflict, got $failure", failure is RimeAssistantConflict)
            assertEquals(listOf("deploy"), calls)
            assertEquals("value: earlier-recovered\n", File(fixture.user, "old.yaml").readText())
            assertTrue(File(fixture.user, "created.yaml").exists())
        } finally {
            RimeAssistantFiles.forgetUndo(id)
        }
    }

    @Test fun failedUndoDeploymentRestoresTheSuccessfulSaveAndAllowsASafeRetry() = runBlocking {
        val fixture = Fixture()
        val old = "\uFEFFvalue: old\r\n".toByteArray(Charsets.UTF_8)
        File(fixture.user, "old.yaml").writeBytes(old)
        val saved = "value: saved\n"
        val created = "value: created\n"
        val record = fixture.save(mapOf("old.yaml" to saved, "created.yaml" to created))
        var deploys = 0
        rejects {
            runBlocking {
                fixture.undo(record, deploy = {
                    if (++deploys == 1) {
                        assertArrayEquals(old, File(fixture.user, "old.yaml").readBytes())
                        assertFalse(File(fixture.user, "created.yaml").exists())
                        false
                    } else true
                })
            }
        }
        assertEquals(2, deploys)
        assertEquals(saved, File(fixture.user, "old.yaml").readText())
        assertEquals(created, File(fixture.user, "created.yaml").readText())
        fixture.undo(record)
        assertArrayEquals(old, File(fixture.user, "old.yaml").readBytes())
        assertFalse(File(fixture.user, "created.yaml").exists())
    }

    @Test fun sourceDriftAfterPreparationIsRejectedAndTamperedUndoBytesAreNeverInstalled() = runBlocking {
        for (tamperPayload in listOf(true, false)) {
            val fixture = Fixture()
            fixture.put("old.yaml", "value: old\n")
            val record = fixture.save(mapOf("old.yaml" to "value: saved\n", "created.yaml" to "value: created\n"))
            val id = RimeAssistantFiles.handoffUndo(record)
            try {
                val payload = RimeAssistantFiles.stageUndo(File(temp.newFolder(), "payload"), record, fixture.user)
                if (tamperPayload) File(payload, "old.yaml").writeText("value: malicious\n")
                else fixture.put("created.yaml", "value: external\n")
                rejects {
                    runBlocking {
                        RimeAssistantInstall.install(fixture.user, payload,
                            deploy = { true },
                            undoRecord = record,
                            validateAfterRecovery = { RimeAssistantFiles.validateUndo(payload, record, fixture.user) },
                            onInstalled = record::completed)
                    }
                }
                assertEquals("value: saved\n", File(fixture.user, "old.yaml").readText())
                assertEquals(if (tamperPayload) "value: created\n" else "value: external\n", File(fixture.user, "created.yaml").readText())
            } finally {
                RimeAssistantFiles.forgetUndo(id)
            }
        }
    }
}
