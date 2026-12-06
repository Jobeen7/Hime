/* SPDX-License-Identifier: LGPL-2.1-or-later */

package com.jobeen.hime.data.ai.assistant.rime

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.test.platform.app.InstrumentationRegistry
import com.jobeen.hime.data.RimeAssistantFiles
import com.jobeen.hime.data.ai.assistant.AssistantTestHostActivity
import com.jobeen.hime.ui.screen.RimeAssistantScreen
import com.jobeen.hime.ui.screen.currentRimeAssistantTarget
import com.jobeen.hime.ui.screen.saveRimeAssistant
import com.jobeen.hime.ui.screen.undoRimeAssistant
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

/**
 * Rime 助手撤销设备测试（来源：配置助手移植 S3）。
 *
 * Hime 适配：来源走真机 Activity＋View 反射（panel 内按钮、
 * workspace 字段）；Hime 页是 Compose 且无 View 内部件可反射，
 * 故本测试直接驱动真机工作区＋真机维护部署（[saveRimeAssistant]／
 * [undoRimeAssistant]，与 Rime 助手屏同一保存／撤销路径），
 * 再把 [RimeAssistantScreen] 放进 [AssistantTestHostActivity] 做
 * 渲染冒烟。无模型、无联网：工作区直接驱动，不发 send()。
 * 本地只编译（assembleDebugAndroidTest），不在沙箱真机上跑。
 */
class RimeAssistantUndoDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext

    private fun <T> main(block: () -> T): T =
        FutureTask(block).also(instrumentation::runOnMainSync).get(30, TimeUnit.SECONDS)

    private inner class Fixture(val target: RimeAssistantFiles.Target) {
        val name = "rime-assistant-device-${UUID.randomUUID()}.yaml"
        val content = "note: rime-assistant-device-fixture\n"
        val file = File(target.path, name)

        fun absent() = !file.exists()
        fun verifyBytes() {
            check(file.canonicalPath == file.absolutePath) { "Fixture path was redirected: $name" }
            check(file.readText() == content) { "Fixture content changed: $name" }
        }
    }

    private fun screenshot(evidence: File, state: String, activity: Activity) {
        val bitmap = main {
            val view = activity.findViewById<android.view.View>(android.R.id.content)
            check(view.isShown && view.width > 0 && view.height > 0) { "Nothing to capture for $state" }
            Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
        }
        FileOutputStream(File(evidence, "$state.png")).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test(timeout = 600_000)
    fun currentTargetSaveUndoReapplyAndUndoPreserveExistingConfiguration() {
        check(context.packageName.endsWith(".debug")) { "This preserving-data fixture requires the debug application" }
        val evidence = File(
            requireNotNull(context.getExternalFilesDir(null)),
            "test-evidence/rime-assistant-undo/" + UUID.randomUUID(),
        )
        check(evidence.mkdirs())
        var workspace: RimeAssistantWorkspace? = null
        var fixture: Fixture? = null
        var applyAttempted = false
        try {
            val target = currentRimeAssistantTarget(context)
            val ws = RimeAssistantWorkspace(
                context, target,
                currentTarget = { currentRimeAssistantTarget(context) },
                save = { snapshot, changes -> saveRimeAssistant(context, snapshot, changes) },
                undo = { undoRimeAssistant(context, it) },
            )
            workspace = ws
            val snapshot = runBlocking { ws.capture() }
            val demo = Fixture(target)
            fixture = demo
            assertTrue("The UUID fixture must not pre-exist: ${demo.name}", demo.absent())
            val capturedInventory = snapshot.context.getValue("files").jsonArray.associate { element ->
                val document = element.jsonObject
                document.getValue("path").jsonPrimitive.content to document.getValue("expectedSha256").jsonPrimitive.content
            }
            val original = runBlocking { RimeAssistantFiles.capture(target).expected }
            assertEquals("The proposal must capture the complete current YAML inventory", original, capturedInventory)
            assertFalse("The captured inventory must not contain the UUID fixture", demo.name in original)
            val response = buildJsonObject {
                put("message", "Device undo fixture ${demo.name}")
                put("operations", buildJsonArray {
                    add(buildJsonObject {
                        put("type", "write_file"); put("path", demo.name)
                        put("expectedSha256", JsonNull); put("content", demo.content)
                    })
                })
            }
            val proposal = requireNotNull(runBlocking { ws.propose(response, snapshot) })
            val canReapply = requireNotNull(proposal.canReapply)
            assertTrue("Review must not create the UUID fixture", demo.absent())
            assertFalse("Review must not issue an undo receipt", runBlocking { ws.canUndo() })
            assertTrue("The reviewed snapshot must still match the actual target", runBlocking { ws.isCurrent(snapshot) })
            assertTrue("The UUID fixture must still be absent immediately before save", demo.absent())
            applyAttempted = true
            runBlocking { proposal.apply() }
            assertTrue("Save must issue an undo receipt", runBlocking { ws.canUndo() })
            demo.verifyBytes()
            assertEquals("The save must not touch the pre-save inventory", original, runBlocking { RimeAssistantFiles.capture(target).expected } - demo.name)
            assertFalse("A saved proposal cannot be re-applied before undo", runBlocking { canReapply() })

            runBlocking { ws.undoLastSave() }
            assertTrue("Undo must remove the UUID fixture", demo.absent())
            assertFalse("Undo must consume its receipt", runBlocking { ws.canUndo() })
            assertEquals("Undo must restore the exact pre-save inventory", original, runBlocking { RimeAssistantFiles.capture(target).expected })
            assertTrue("Undo must restore the exact base for re-apply", runBlocking { canReapply() })

            runBlocking { proposal.apply() }
            assertTrue("Re-apply must issue a fresh undo receipt", runBlocking { ws.canUndo() })
            demo.verifyBytes()

            runBlocking { ws.undoLastSave() }
            assertTrue("Final undo must remove the UUID fixture", demo.absent())
            assertEquals("Final undo must restore the exact pre-save inventory", original, runBlocking { RimeAssistantFiles.capture(target).expected })
            assertTrue("The reviewed proposal remains bound to its restored base", runBlocking { canReapply() })
        } finally {
            // Guarded cleanup: a left-over receipt undoes through the real path;
            // a stray file is only deleted after its bytes still verify.
            val ws = workspace
            val demo = fixture
            if (ws != null && demo != null && applyAttempted) {
                try {
                    if (runBlocking { ws.canUndo() }) runBlocking { ws.undoLastSave() }
                } catch (error: Throwable) {
                    if (!demo.absent()) throw error
                }
                if (!demo.absent()) {
                    demo.verifyBytes()
                    check(demo.file.delete()) { "Guarded fixture cleanup did not remove ${demo.name}" }
                    throw AssertionError("Native undo did not remove ${demo.name}; guarded fallback cleanup was required")
                }
            }
        }
    }

    @Test(timeout = 120_000)
    fun rimeAssistantScreenRendersInHostActivity() {
        check(context.packageName.endsWith(".debug"))
        val evidence = File(
            requireNotNull(context.getExternalFilesDir(null)),
            "test-evidence/rime-assistant-undo/screen-" + UUID.randomUUID(),
        )
        check(evidence.mkdirs())
        val intent = Intent(context, AssistantTestHostActivity::class.java).addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK or
                Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS,
        )
        val activity = instrumentation.startActivitySync(intent) as Activity
        try {
            main {
                AssistantTestHostActivity.content = { RimeAssistantScreen(onBack = {}) }
                activity.recreate()
            }
            instrumentation.waitForIdleSync()
            val shown = main {
                val view = activity.findViewById<android.view.View>(android.R.id.content)
                view.isShown && view.width > 0 && view.height > 0
            }
            assertTrue("Rime assistant screen must render", shown)
            screenshot(evidence, "screen", activity)
            // The screen shows its loading/error/ready phase; assets land with S4,
            // so this smoke check only asserts render + evidence, not the ready phase.
            assertTrue(File(evidence, "screen.png").exists())
        } finally {
            main { if (!activity.isFinishing && !activity.isDestroyed) activity.finish() }
        }
    }
}
