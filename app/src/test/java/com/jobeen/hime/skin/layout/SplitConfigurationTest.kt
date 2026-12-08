// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.layout

import com.jobeen.hime.skin.model.SkinAction
import com.jobeen.hime.skin.model.WhitelistAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SplitConfigurationTest {

    private fun key(label: String, weight: Double = 1.0, space: Boolean = false) =
        LayoutKeyModel(
            stableId = label,
            label = label,
            widthWeight = weight,
            rowSpan = 1,
            alignSpanEnd = false,
            tap = if (space) SkinAction.Command(WhitelistAction.SPACE)
            else SkinAction.Text(label),
            swipeUp = null,
            swipeDown = null,
            longPress = null,
        )

    private val qwertyTop = "QWERTYUIOP".map { key(it.toString()) }
    private val spaceRow = listOf(key("sym"), key(" ", space = true), key("ret"))

    @Test fun breakIndexDefaultsToMidpoint() {
        val cfg = SplitConfiguration()
        assertEquals(5, cfg.breakIndex(0, 10))
        assertEquals(5, cfg.breakIndex(0, 9))
        assertEquals(1, cfg.breakIndex(0, 2))
        assertEquals(1, cfg.breakIndex(0, 1))
    }

    @Test fun breakIndexRespectsExplicitRowBreaks() {
        val cfg = SplitConfiguration(rowBreaks = listOf(3, 7))
        assertEquals(3, cfg.breakIndex(0, 10))
        assertEquals(7, cfg.breakIndex(1, 10))
        assertEquals(5, cfg.breakIndex(2, 10))
    }

    @Test fun breakIndexClampsIntoRow() {
        val cfg = SplitConfiguration(rowBreaks = listOf(0, 99))
        assertEquals(1, cfg.breakIndex(0, 10))
        assertEquals(9, cfg.breakIndex(1, 10))
    }

    @Test fun isActiveAutomaticOnlyAboveSixHundredDp() {
        val cfg = SplitConfiguration()
        assertFalse(cfg.isActive(600.0))
        assertTrue(cfg.isActive(600.1))
        assertTrue(cfg.isActive(960.0))
        assertFalse(cfg.isActive(360.0))
        assertEquals(Activation.ALWAYS, SplitConfiguration().resolvedForWidth(960.0)?.activation)
        assertNull(SplitConfiguration().resolvedForWidth(360.0))
        assertTrue(SplitConfiguration(activation = SplitConfiguration.Activation.ALWAYS).isActive(100.0))
        assertFalse(SplitConfiguration(activation = SplitConfiguration.Activation.OFF).isActive(2000.0))
    }

    @Test fun breakIndexWithWidthReturnsNullWhenInactive() {
        val cfg = SplitConfiguration()
        assertNull(cfg.breakIndex(0, 10, 360.0))
        assertEquals(5, cfg.breakIndex(0, 10, 960.0))
    }

    @Test fun gapAutomaticOpensBeyondThumbReach() {
        val cfg = SplitConfiguration()
        // 960dp 宽面、10 键：超出 560dp 的部分 400dp 让给缺口（房余量够）
        assertEquals(400.0, cfg.gap(960.0, 10), 0.001)
        // 600dp 及以下不分
        assertEquals(0.0, cfg.gap(600.0, 10), 0.001)
        // 窄行键多、房余量不足时缺口被压到 0
        assertEquals(0.0, cfg.gap(700.0, 20), 0.001)
        // 单键行不分
        assertEquals(0.0, cfg.gap(960.0, 1), 0.001)
    }

    @Test fun gapManualUsesGapFraction() {
        val cfg = SplitConfiguration(automaticGap = false, gapFraction = 0.32)
        assertEquals(307.2, cfg.gap(960.0, 10), 0.001)
    }

    @Test fun gapFractionForClampsToCrossCheckedCeiling() {
        val cfg = SplitConfiguration(automaticGap = false, gapFraction = 0.85)
        // 960dp × 0.85 = 816dp，但房余量 960 − 10×28 − 9×4 = 644dp，先压到 644，再按 0.6 上限压到 576dp → 0.6
        assertEquals(0.6, cfg.gapFractionFor(960.0, 10), 0.001)
        assertEquals(0.0, cfg.gapFractionFor(360.0, 10), 0.001)
    }

    @Test fun gapSpacerReturnsBreakColumnAndFraction() {
        val cfg = SplitConfiguration()
        val spacer = cfg.gapSpacer(0, 10, 960.0)
        assertNotNull(spacer)
        assertEquals(5, spacer!!.first)
        assertEquals((400.0 / 960.0).toFloat(), spacer.second, 0.001f)
        assertNull(cfg.gapSpacer(0, 10, 360.0))
        assertNull(cfg.gapSpacer(0, 1, 960.0))
    }

    @Test fun cutSplitsSpaceKeyInHalf() {
        val cfg = SplitConfiguration()
        val row = cfg.cut(2, spaceRow)
        assertEquals(2, row.left.size)
        assertEquals(2, row.right.size)
        assertEquals(0.5, row.left.last().widthWeight, 0.001)
        assertEquals(0.5, row.right.first().widthWeight, 0.001)
        assertTrue(row.left.last().isSpaceKey())
        assertTrue(row.right.first().isSpaceKey())
    }

    @Test fun cutHalvesShareActionIdentity() {
        val cfg = SplitConfiguration()
        val row = cfg.cut(2, spaceRow)
        // 两半共用同一动作标识（同一 tap、同一 stableId），不新增注册身份。
        assertEquals(row.left.last().tap, row.right.first().tap)
        assertEquals(row.left.last().stableId, row.right.first().stableId)
        assertTrue(row.left.last().tap is SkinAction.Command)
    }

    @Test fun spaceHalfWidthFloor() {
        val cfg = SplitConfiguration()
        // 常规底行：空格权重 4/总权重 10，960dp 面每半 192dp，达标。
        assertEquals(192.0, cfg.spaceHalfWidthDp(4.0, 10.0, 960.0), 0.001)
        assertTrue(cfg.spaceHalvesMeetFloor(4.0, 10.0, 960.0))
        // 窄空格：权重 0.5/10，960dp 面每半 24dp，不达标。
        assertEquals(24.0, cfg.spaceHalfWidthDp(0.5, 10.0, 960.0), 0.001)
        assertFalse(cfg.spaceHalvesMeetFloor(0.5, 10.0, 960.0))
        assertEquals(0.0, cfg.spaceHalfWidthDp(0.0, 10.0, 960.0), 0.001)
        assertEquals(0.0, cfg.spaceHalfWidthDp(4.0, 0.0, 960.0), 0.001)
    }

    @Test fun gapReserves88dpForSpaceRow() {
        val cfg = SplitConfiguration()
        // 960dp、20 键：自动缺口需求 400dp；无空格房余量 244dp，
        // 有空格按 88dp 留底后房余量 188dp（空格优先于中缝，缺口让路）。
        assertEquals(244.0, cfg.gap(960.0, 20), 0.001)
        assertEquals(188.0, cfg.gap(960.0, 20, hasSpaceKey = true), 0.001)
        // 宽面够大时两路同值（缺口不挤占键宽）。
        assertEquals(400.0, cfg.gap(960.0, 10), 0.001)
        assertEquals(400.0, cfg.gap(960.0, 10, hasSpaceKey = true), 0.001)
        val spacer = cfg.gapSpacer(0, 20, 960.0, hasSpaceKey = true)
        assertNotNull(spacer)
        assertEquals((188.0 / 960.0).toFloat(), spacer!!.second, 0.001f)
    }

    @Test fun cutWithoutSpaceUsesBreakIndex() {
        val cfg = SplitConfiguration()
        val row = cfg.cut(0, qwertyTop)
        assertEquals(listOf("Q", "W", "E", "R", "T"), row.left.map { it.label })
        assertEquals(listOf("Y", "U", "I", "O", "P"), row.right.map { it.label })
    }

    @Test fun splitRowsKeepsEveryKeyExactlyOnceExceptSpaceHalves() {
        val cfg = SplitConfiguration()
        val rows = cfg.splitRows(listOf(qwertyTop, spaceRow))
        assertEquals(2, rows.size)
        assertTrue(rows[0].hasKeyInEachHalf)
        assertTrue(rows[1].hasKeyInEachHalf)
        // 顶行 10 键切后仍是 10 键、无重复无丢失
        assertEquals(10, rows[0].keys.size)
        assertEquals(qwertyTop.map { it.label }, rows[0].keys.map { it.label })
        // 空格行：空格剖半后两半共 4 个模型键（sym + 半空格 + 半空格 + ret）
        assertEquals(4, rows[1].keys.size)
    }

    @Test fun validateRejectsBadGapAndBreaks() {
        SplitConfiguration().validate(listOf(10, 10))
        SplitConfiguration(rowBreaks = listOf(3)).validate(listOf(10, 10))
        try {
            SplitConfiguration(gapFraction = 0.9).validate(listOf(10))
            throw AssertionError("expected gapFraction out of range")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("gapFraction"))
        }
        try {
            SplitConfiguration(rowBreaks = listOf(10)).validate(listOf(10))
            throw AssertionError("expected break out of range")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("break"))
        }
        try {
            SplitConfiguration(rowBreaks = listOf(1, 2)).validate(listOf(10))
            throw AssertionError("expected rowBreaks size out of range")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("rowBreaks"))
        }
    }

    @Test fun fromActivationRoundTrips() {
        assertEquals(
            SplitConfiguration.Activation.ALWAYS,
            SplitConfiguration.fromActivation("always"),
        )
        assertEquals(
            SplitConfiguration.Activation.OFF,
            SplitConfiguration.fromActivation("off"),
        )
        assertEquals(
            SplitConfiguration.Activation.AUTOMATIC,
            SplitConfiguration.fromActivation("bogus"),
        )
        assertEquals(
            "automatic",
            SplitConfiguration.activationName(SplitConfiguration.Activation.AUTOMATIC),
        )
    }

    @Test fun mergeGapSortsByColumnAndKeepsOrder() {
        val (cols, widths) = SplitConfiguration.mergeGap(
            listOf(2, 7), listOf(0.1f, 0.2f), 5 to 0.3f,
        )
        assertEquals(listOf(2, 5, 7), cols)
        assertEquals(listOf(0.1f, 0.3f, 0.2f), widths)
        val (cols2, widths2) = SplitConfiguration.mergeGap(
            listOf(2, 7), listOf(0.1f, 0.2f), null,
        )
        assertEquals(listOf(2, 7), cols2)
        assertEquals(listOf(0.1f, 0.2f), widths2)
    }

    // §3.1-19 合拢拖动阈值：小于阈值不合拢，达到阈值合拢。
    @Test fun mergeDragBelowThresholdDoesNotMerge() {
        val cfg = SplitConfiguration()
        assertFalse(cfg.shouldMergeOnDrag(0.0, 960.0))
        assertFalse(cfg.shouldMergeOnDrag(23.9, 960.0))
    }

    @Test fun mergeDragAtAndAboveThresholdMerges() {
        val cfg = SplitConfiguration()
        assertTrue(cfg.shouldMergeOnDrag(24.0, 960.0))
        assertTrue(cfg.shouldMergeOnDrag(100.0, 960.0))
    }

    @Test fun mergeDragNeedsActiveSplit() {
        val cfg = SplitConfiguration()
        // 窄面未分体：拖再远也不合拢。
        assertFalse(cfg.shouldMergeOnDrag(100.0, 360.0))
        // OFF：任何宽度都不合拢。
        val off = SplitConfiguration(activation = SplitConfiguration.Activation.OFF)
        assertFalse(off.shouldMergeOnDrag(100.0, 960.0))
    }

    @Test fun mergeDragRejectsInvalidDistance() {
        val cfg = SplitConfiguration()
        assertFalse(cfg.shouldMergeOnDrag(-5.0, 960.0))
        assertFalse(cfg.shouldMergeOnDrag(Double.NaN, 960.0))
    }

    @Test fun mergeDragHonoursCustomThreshold() {
        val cfg = SplitConfiguration()
        assertFalse(cfg.shouldMergeOnDrag(30.0, 960.0, thresholdDp = 48.0))
        assertTrue(cfg.shouldMergeOnDrag(48.0, 960.0, thresholdDp = 48.0))
    }

    // §3.1-19 确认卡中缝触摸收回：触点落入中缝（缺口）区间则收回。
    @Test fun seamRangeIsCenteredGap() {
        val cfg = SplitConfiguration()
        // 960dp、10 键：缺口 400dp，中缝 [280, 680]。
        val seam = cfg.seamRange(960.0, 10)
        assertNotNull(seam)
        assertEquals(280.0, seam!!.start, 0.001)
        assertEquals(680.0, seam.endInclusive, 0.001)
        // 不分时无中缝。
        assertNull(cfg.seamRange(360.0, 10))
        assertNull(cfg.seamRange(960.0, 1))
    }

    @Test fun seamTouchInsideRetracts() {
        val cfg = SplitConfiguration()
        assertTrue(cfg.seamTouchRetracts(280.0, 960.0, 10))
        assertTrue(cfg.seamTouchRetracts(480.0, 960.0, 10))
        assertTrue(cfg.seamTouchRetracts(680.0, 960.0, 10))
    }

    @Test fun seamTouchOutsideDoesNotRetract() {
        val cfg = SplitConfiguration()
        assertFalse(cfg.seamTouchRetracts(279.9, 960.0, 10))
        assertFalse(cfg.seamTouchRetracts(680.1, 960.0, 10))
        assertFalse(cfg.seamTouchRetracts(100.0, 960.0, 10))
        assertFalse(cfg.seamTouchRetracts(900.0, 960.0, 10))
        // 不分时任何触点都不收回。
        assertFalse(cfg.seamTouchRetracts(480.0, 360.0, 10))
    }

    @Test fun seamTouchRespectsSpaceRowGap() {
        val cfg = SplitConfiguration()
        // 960dp、20 键、有空格：缺口 188dp，中缝 [386, 574]。
        assertTrue(cfg.seamTouchRetracts(400.0, 960.0, 20, hasSpaceKey = true))
        assertFalse(cfg.seamTouchRetracts(100.0, 960.0, 20, hasSpaceKey = true))
    }

    private typealias Activation = SplitConfiguration.Activation
}
