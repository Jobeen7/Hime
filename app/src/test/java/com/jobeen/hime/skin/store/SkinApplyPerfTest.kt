// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.store

import com.jobeen.hime.skin.editor.EditorTestFixtures
import com.jobeen.hime.skin.editor.ThemeDraft
import com.jobeen.hime.skin.perf.PerfMonitor
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * M-U2 / P-02 守门（报告 F-UI-04 草图）：皮肤应用事务须以
 * `measureStage(SKIN_APPLY)` 接线——调一次 `applyDraft` 后
 * `aggregates()[SKIN_APPLY]?.count == 1`；皮肤激活（`activateSkin`）
 * 是另一条互斥的应用路径，同样接线（两路互斥，不双记）。
 */
class SkinApplyPerfTest {

    @Before
    fun setUp() {
        PerfMonitor.resetForTest()
        PerfMonitor.setDiagnosticEnabled(true)
        SkinSnapshotStore.clearMemoryForTest()
    }

    @After
    fun tearDown() {
        PerfMonitor.resetForTest()
        SkinSnapshotStore.clearMemoryForTest()
    }

    @Test fun applyDraft_recordsSkinApplyOnce() {
        val root = tempRoot()
        try {
            val snapshot = EditorTestFixtures.testSnapshot()
            val draft = ThemeDraft(
                themeId = snapshot.skinId,
                themeName = snapshot.name,
                baseStyle = snapshot.style,
                schemeId = ThemeDraft.LIGHT,
                layoutId = "qwerty",
            )
            assertTrue(SkinSnapshotStore.applyDraft(root, draft))
            assertEquals(1L, PerfMonitor.aggregates()[PerfMonitor.Event.SKIN_APPLY]?.count)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun activateSkin_wiredToSkinApply() {
        val source = mainSource("data/merge/MergeWiring.kt")
        // M-U2：activateSkin 改为单表达式体，measureStage 包在声明行——
        // 旧断言按块体 `": Boolean {"` 切分已取不到函数体，改为按签名切分。
        val body = source.substringAfter(
            "fun activateSkin(context: Context, skinId: String): Boolean =",
        )
        assertTrue(
            "activateSkin 应以 measureStage(SKIN_APPLY) 包裹",
            body.substringBefore("\n    fun ").contains("measureStage(PerfMonitor.Event.SKIN_APPLY"),
        )
    }

    private fun tempRoot(): File =
        File(System.getProperty("java.io.tmpdir"), "hime-apply-${System.nanoTime()}").apply { mkdirs() }

    private fun mainSource(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val candidate = File(dir, "src/main/java/com/jobeen/hime/$relative")
            if (candidate.isFile) return candidate.readText()
            dir = dir.parentFile
        }
        throw IllegalStateException("module main root not found: $relative")
    }
}
