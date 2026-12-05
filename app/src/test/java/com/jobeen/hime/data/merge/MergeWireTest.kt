// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 合并接线真反应回归：悬浮候选栏几何、未接入项状态诚实锁定。
 * 门控默认全关：开关关闭时布局函数返回 null，调用方走原全宽布局。
 */
class MergeWireTest {

    @Test
    fun floatingCandidateLayout_gateOff_returnsNull() {
        val frame = MergeWiring.floatingCandidateLayout(
            gateOn = false, scale = FloatingKeyboard.SCALE_MEDIUM,
            gridH = 180, windowW = 1000, windowH = 2400, anchorY = 100,
        )
        assertNull(frame)
    }

    @Test
    fun floatingCandidateLayout_gateOn_narrowsAndInsets() {
        val frame = MergeWiring.floatingCandidateLayout(
            gateOn = true, scale = FloatingKeyboard.SCALE_MEDIUM,
            gridH = 180, windowW = 1000, windowH = 2400, anchorY = 100,
        ) ?: error("frame must exist when gate is on")
        // 中档缩放 0.72 × 1000 = 720 宽（非全宽 1000），左内缩 MARGIN，高不截断
        assertEquals(720, frame.width)
        assertEquals(180, frame.height)
        assertEquals(FloatingKeyboard.MARGIN, frame.x)
        assertEquals(100, frame.y)
    }

    @Test
    fun floatingCandidateLayout_badSize_returnsNull() {
        assertNull(
            MergeWiring.floatingCandidateLayout(true, 0.72f, 0, 1000, 2400, 100),
        )
        assertNull(
            MergeWiring.floatingCandidateLayout(true, 0.72f, 180, 0, 2400, 100),
        )
    }

    @Test
    fun notWiredItems_keepHonestStatuses() {
        // 本批接线后仍未真接通的项：状态一律不得升级为 READY（防假装已合并）
        MergeFeatureGate.clearAll()
        // #115 起悬浮键盘已真接通（窗内浮动真形态：键盘卡 + 拖动/缩放把手，开关真切换），诚实状态为 READY
        assertEquals(FeatureRegistry.Status.READY, FeatureRegistry.entries.first { it.id == "floating_keyboard" }.status)
        assertEquals(FeatureRegistry.Status.PREVIEW, FeatureRegistry.entries.first { it.id == "ai_assistant" }.status)
        assertEquals(FeatureRegistry.Status.PREVIEW, FeatureRegistry.entries.first { it.id == "external_rime_ipc" }.status)
        assertEquals(FeatureRegistry.Status.PREVIEW, FeatureRegistry.entries.first { it.id == "multilang_engine" }.status)
        // F13 起剪贴板同步已真接通（同步传输三后端＋设置页接线，未配置不联网），
        // 诚实状态为 PREVIEW（仍非 READY：真机两端同步未验）
        assertEquals(FeatureRegistry.Status.PREVIEW, FeatureRegistry.entries.first { it.id == "clipboard_sync" }.status)
        // #113 起经 /script 窄拦截 + 白名单执行可达，诚实状态为 PREVIEW（仍非 READY）
        assertEquals(FeatureRegistry.Status.PREVIEW, FeatureRegistry.entries.first { it.id == "script_extension" }.status)
        // 备份本就为 READY（清单 + 真落盘还原），不断言其退化
        assertEquals(FeatureRegistry.Status.READY, FeatureRegistry.entries.first { it.id == "backup_unified" }.status)
    }

    @Test
    fun gatesDefaultOff() {
        MergeFeatureGate.clearAll()
        assertTrue(MergeFeatureGate.Feature.entries.none { MergeFeatureGate.isEnabled(it) })
    }

    @Test
    fun multilangRoute_neverBlank() {
        assertTrue(MultilangEngine.route("hello").isNotBlank())
    }

    @Test
    fun learnedSentence_threeTimesInSevenDays_suggests() {
        val dayMs = 24L * 60 * 60 * 1000
        val t0 = 1_700_000_000_000L
        var encoded = ""
        repeat(2) { i ->
            encoded = MergeWiring.recordLearnedSentence(encoded, "你好世界", t0 + i * dayMs, false, true)
        }
        assertTrue(MergeWiring.learnedSentenceSuggestions(encoded, t0 + dayMs, true).isEmpty())
        encoded = MergeWiring.recordLearnedSentence(encoded, "你好世界", t0 + 2 * dayMs, false, true)
        assertEquals(listOf("你好世界"), MergeWiring.learnedSentenceSuggestions(encoded, t0 + 2 * dayMs, true))
        // 关开关或密码框：不记也不建议。
        assertEquals(encoded, MergeWiring.recordLearnedSentence(encoded, "另一句", t0, false, false))
        assertEquals(encoded, MergeWiring.recordLearnedSentence(encoded, "另一句", t0, true, true))
        assertTrue(MergeWiring.learnedSentenceSuggestions(encoded, t0 + 2 * dayMs, false).isEmpty())
    }
}
