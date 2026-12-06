/* SPDX-License-Identifier: LGPL-2.1-or-later */

package com.jobeen.hime.data

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Rime 助手安装器测试（来源：配置助手移植 S3）。
 *
 * 移植口径：来源的停引擎／重启（stop／restart）由 Hime 的部署回调
 * [deploy] 代替（部署本身负责引擎停启）；来源的
 * RimeProfileUpdateInstaller＋WanxiangUpdateTransaction 助手子集
 * 由 [RimeAssistantInstall] 实现，断言逐项对齐。
 * Hime 单测无 Robolectric，全部用纯文件＋假部署回调。
 */
class RimeAssistantInstallTest {
    @get:Rule val temporary = TemporaryFolder()

    private fun setup(path: String = "default.yaml"): Pair<File, File> {
        val user = temporary.newFolder("user-${System.nanoTime()}")
        val payload = temporary.newFolder("payload-${System.nanoTime()}")
        File(user, path).apply { parentFile!!.mkdirs(); writeText("old") }
        File(payload, path).apply { parentFile!!.mkdirs(); writeText("new") }
        return user to payload
    }

    private fun journal(user: File, oldContent: String, path: String = "default.yaml") {
        val tx = File(user, ".hime-assistant-update").apply { mkdirs() }
        File(tx, "owner").writeText(RimeAssistantInstall.OWNER)
        File(tx, "old/$path").apply { parentFile!!.mkdirs(); writeText(oldContent) }
        File(tx, "journal.json").writeText(Json.encodeToString(
            RimeAssistantInstall.Journal(listOf(RimeAssistantInstall.Entry(path, true))),
        ))
    }

    @Test fun successfulInstallAppliesFilesThenDeploysOnce() = runBlocking {
        val (user, payload) = setup()
        val calls = mutableListOf<String>()
        RimeAssistantInstall.install(user, payload, deploy = {
            assertEquals("new", File(user, "default.yaml").readText())
            calls += "deploy"
            true
        })
        assertEquals(listOf("deploy"), calls)
        assertEquals("new", File(user, "default.yaml").readText())
        assertFalse(File(user, ".hime-assistant-update").exists())
    }

    @Test fun failedDeployRollsBackAndRedeploysOriginalFiles() = runBlocking {
        val (user, payload) = setup()
        val calls = mutableListOf<String>()
        var deploys = 0
        val error = runCatching {
            RimeAssistantInstall.install(user, payload, deploy = {
                deploys++
                calls += "deploy-$deploys:${File(user, "default.yaml").readText()}"
                if (deploys == 1) false else true
            })
        }.exceptionOrNull()
        assertEquals("Rime deploy failed", error?.message)
        assertEquals(listOf("deploy-1:new", "deploy-2:old"), calls)
        assertEquals("old", File(user, "default.yaml").readText())
        assertFalse(File(user, ".hime-assistant-update").exists())
    }

    @Test fun validationFailureBeforeApplyingStillRedeploysRestoredContent() = runBlocking {
        // user.yaml 是保留文件：载荷本身非法，安装拒绝，但恢复后的
        // 内容仍须部署一次（来源：验证失败仍重启已停的引擎）。
        val (user, payload) = setup("user.yaml")
        val calls = mutableListOf<String>()
        val error = runCatching {
            RimeAssistantInstall.install(user, payload, deploy = { calls += "deploy"; true })
        }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
        assertEquals(listOf("deploy"), calls)
        assertEquals("old", File(user, "user.yaml").readText())
    }

    @Test fun recoveryFailureIsSuppressedAndPreservesFiles() = runBlocking {
        val (user, payload) = setup()
        File(user, ".hime-assistant-update/notes.txt").apply { parentFile!!.mkdirs(); writeText("personal") }
        var deployed = false
        val error = runCatching {
            RimeAssistantInstall.install(user, payload, deploy = { deployed = true; true })
        }.exceptionOrNull()!!
        assertEquals(1, error.suppressed.size)
        assertTrue(error.message.orEmpty().contains("original files were preserved"))
        assertTrue(error.suppressed.single().message.orEmpty().contains("original files were preserved"))
        assertFalse(deployed)
        assertEquals("personal", File(user, ".hime-assistant-update/notes.txt").readText())
        assertEquals("old", File(user, "default.yaml").readText())
    }

    @Test fun validationDoesNotRunWhenRecoveryFails() = runBlocking {
        val (user, payload) = setup()
        File(user, ".hime-assistant-update/notes.txt").apply { parentFile!!.mkdirs(); writeText("personal") }
        var validated = false
        var deployed = false
        val error = runCatching {
            RimeAssistantInstall.install(user, payload,
                deploy = { deployed = true; true },
                validateAfterRecovery = { validated = true })
        }.exceptionOrNull()
        assertTrue(error?.message.orEmpty().contains("original files were preserved"))
        assertFalse(validated)
        assertFalse(deployed)
    }

    @Test fun confirmedSourcesAreValidatedAfterRecoveryBeforeTheNewTransaction() = runBlocking {
        val (user, payload) = setup()
        val source = File(user, "default.yaml")
        journal(user, "recovered")
        val calls = mutableListOf<String>()
        RimeAssistantInstall.install(user, payload,
            deploy = {
                calls += "deploy:${source.readText()}"
                true
            },
            validateAfterRecovery = {
                calls += "validate:${source.readText()}"
                assertFalse(File(user, ".hime-assistant-update").exists())
            })
        assertEquals(listOf("validate:recovered", "deploy:new"), calls)
        assertEquals("new", source.readText())
        assertFalse(File(user, ".hime-assistant-update").exists())
    }

    @Test fun targetDriftRejectsInstallBeforeTouchingLiveFiles() = runBlocking {
        val user = temporary.newFolder()
        File(user, "test.custom.yaml").writeText("patch: {menu/page_size: 6}\n")
        val target = RimeAssistantFiles.Target("rime", user.canonicalPath)
        val snapshot = RimeAssistantFiles.capture(target)
        val root = temporary.newFolder()
        val id = RimeAssistantFiles.stage(root, snapshot, mapOf("test.custom.yaml" to "patch: {menu/page_size: 8}\n"))
        val job = File(root, id.toString())
        val original = RimeAssistantFiles.readPlan(job)
        var deploys = 0
        // Path drift: the staged plan points at another directory.
        File(job, "plan.json").writeText(Json.encodeToString(
            original.copy(target = original.target.copy(path = temporary.newFolder().canonicalPath)),
        ))
        val pathError = runCatching {
            RimeAssistantInstall.install(user,
                RimeAssistantFiles.validatedPayload(job, user, RimeAssistantFiles.readPlan(job)),
                deploy = { deploys++; true },
                validateAfterRecovery = { RimeAssistantFiles.validatedPayload(job, user, RimeAssistantFiles.readPlan(job)) })
        }.exceptionOrNull()
        assertTrue(pathError is IllegalArgumentException)
        assertEquals("patch: {menu/page_size: 6}\n", File(user, "test.custom.yaml").readText())
        // Profile drift: the recovery hook is where the profile check runs;
        // a hook failure must reject the install before any live write.
        File(job, "plan.json").writeText(Json.encodeToString(original))
        val hookError = runCatching {
            RimeAssistantInstall.install(user,
                RimeAssistantFiles.validatedPayload(job, user, original),
                deploy = { deploys++; true },
                validateAfterRecovery = { throw RimeAssistantConflict("Rime profile changed") })
        }.exceptionOrNull()
        assertTrue(hookError is RimeAssistantConflict)
        assertEquals("patch: {menu/page_size: 6}\n", File(user, "test.custom.yaml").readText())
        assertEquals(1, deploys)
    }

    @Test fun earlierInstallInvalidatesConfirmedSnapshotBeforeAnyNewWrite() = runBlocking {
        val user = temporary.newFolder()
        val stable = "left: stable\nright: old\n"
        val partial = "left: failed\nright: old\n"
        val proposed = "left: failed\nright: new\n"
        val source = File(user, "a.yaml").apply { writeText(partial) }
        journal(user, stable, "a.yaml")
        val target = RimeAssistantFiles.Target("rime", user.canonicalPath)
        val snapshot = RimeAssistantFiles.capture(target)
        val root = temporary.newFolder()
        val id = RimeAssistantFiles.stage(root, snapshot, mapOf("a.yaml" to proposed))
        val job = File(root, id.toString())
        val plan = RimeAssistantFiles.readPlan(job)
        val calls = mutableListOf<String>()
        val error = runCatching {
            RimeAssistantInstall.install(user,
                RimeAssistantFiles.validatedPayload(job, user, plan),
                deploy = {
                    calls += "deploy:${source.readText()}"
                    true
                },
                validateAfterRecovery = { RimeAssistantFiles.validatedPayload(job, user, plan) },
                onInstalled = RimeAssistantFiles.saveCompletion(id, snapshot, plan))
        }.exceptionOrNull()
        assertTrue("Expected stale snapshot conflict, got $error", error is RimeAssistantConflict)
        assertEquals(listOf("deploy:$stable"), calls)
        assertEquals(stable, source.readText())
        assertFalse(File(user, ".hime-assistant-update").exists())
        assertEquals(proposed, File(root, "$id/payload/a.yaml").readText())
    }

    @Test fun failedConfirmedDeploymentRollsBackEveryOldAndNewFile() = runBlocking {
        val user = temporary.newFolder()
        val old = "patch: {menu/page_size: 6}\n"
        File(user, "test.custom.yaml").writeText(old)
        val target = RimeAssistantFiles.Target("rime", user.canonicalPath)
        val snapshot = RimeAssistantFiles.capture(target)
        val root = temporary.newFolder()
        val id = RimeAssistantFiles.stage(root, snapshot, mapOf(
            "test.custom.yaml" to "patch: {menu/page_size: 8}\n",
            "new.yaml" to "value: new\n",
        ))
        val job = File(root, id.toString())
        val plan = RimeAssistantFiles.readPlan(job)
        val payload = RimeAssistantFiles.validatedPayload(job, user, plan)
        var deploys = 0
        val error = runCatching {
            RimeAssistantInstall.install(user, payload, deploy = {
                deploys++
                if (deploys == 1) {
                    assertEquals("patch: {menu/page_size: 8}\n", File(user, "test.custom.yaml").readText())
                    assertTrue(File(user, "new.yaml").exists())
                    false
                } else {
                    assertEquals(old, File(user, "test.custom.yaml").readText())
                    assertFalse(File(user, "new.yaml").exists())
                    true
                }
            })
        }.exceptionOrNull()
        assertEquals("Rime deploy failed", error?.message)
        assertEquals(2, deploys)
        assertEquals(old, File(user, "test.custom.yaml").readText())
        assertFalse(File(user, "new.yaml").exists())
    }
}
