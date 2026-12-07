package com.jobeen.hime

import com.jobeen.hime.engine.rime.behavior.Backspace
import com.jobeen.hime.engine.rime.behavior.InputString
import com.jobeen.hime.engine.rime.behavior.Segmentation
import com.jobeen.hime.engine.rime.behavior.SelectPinYin
import com.jobeen.hime.engine.rime.core.IRimeJob
import com.jobeen.hime.engine.rime.core.RimeApi
import com.jobeen.hime.engine.rime.host.BehaviorHost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

/**
 * BehaviorHost P2-1：队列条目数 ≠ 字符数。多码点序列键（如皮肤
 * 自定义序列一次输入 "4826"）一行为多字符，旧代码在三处把
 * inputStringQueue.size（条目数）当字符数用，侧栏配对错位：
 * recontrolSegment 全选判不相等、nextSequencePosition 把已确认
 * 长度钳到段中、sequenceAndPosition 的修正循环按条目取 raw。
 * 修复后三处一律按字符数（String.length 口径，与 substring /
 * raw.length 同单位）计数，build() 消费的 position 即字符偏移。
 *
 * FakeJob 只登记队列、不投递引擎（与 BehaviorHostSelectPinYinTest
 * 同一 harness）。
 */
class BehaviorHostMultiCodePointTest {

    private class FakeJob : IRimeJob {
        override fun sendJob(block: suspend RimeApi.() -> Unit) { /* 只登记队列，不投递引擎 */ }
        override suspend fun <T> awaitJob(defaultValue: T, block: suspend RimeApi.() -> T): T =
            defaultValue
    }

    /** 两段多码点输入，点选首段拼音 "guan"（raw "4826"、position 0）。 */
    private fun BehaviorHost.selectGuanFor4826() {
        flowed(InputString("48"))
        flowed(InputString("26"))
        val options = possiblePinYin("T9PinYin", build(), 0)
        val pick = options.firstOrNull { it.pinYin == "guan" }
        assertNotNull("possible should contain 'guan' for 4826", pick)
        assertEquals("4826", pick!!.raw)
        assertEquals(0, pick.position)
        flowed(SelectPinYin(pick))
        assertEquals("guan'", build())
    }

    @Test
    fun secondSegmentPairsByCharOffsetAfterSelection() {
        val host = BehaviorHost(FakeJob())
        host.selectGuanFor4826()
        host.flowed(InputString("7"))
        assertEquals("guan'7", host.build())
        // 生产口径：currentInput = Rime 原始输入 "guan'7"，
        // confirmedLen = 已选段 "guan'" 占 5 字符。
        val options = host.possiblePinYin("T9PinYin", "guan'7", 5)
        val p = options.firstOrNull { it.pinYin == "p" }
        assertNotNull("side panel should offer 'p' for trailing 7", p)
        assertEquals("7", p!!.raw)
        assertEquals(4, p.position)
    }

    @Test
    fun userTypedSeparatorIsNotAnInsertedSeparator() {
        val host = BehaviorHost(FakeJob())
        host.flowed(InputString("48"))
        host.flowed(InputString("'"))
        host.flowed(InputString("26"))
        // 用户自打的分词符是队列自有字符，不抵扣已确认长度：
        // 下一段在字符偏移 3（"48'" 之后），不是条目下标 2。
        val options = host.possiblePinYin("T9PinYin", "48'26", 3)
        val an = options.firstOrNull { it.pinYin == "an" }
        assertNotNull("side panel should offer 'an' for 26", an)
        assertEquals("26", an!!.raw)
        assertEquals(3, an.position)
    }

    @Test
    fun secondSelectionBuildsAtCharOffset() {
        val host = BehaviorHost(FakeJob())
        host.selectGuanFor4826()
        host.flowed(InputString("7"))
        val options = host.possiblePinYin("T9PinYin", "guan'7", 5)
        val p = options.firstOrNull { it.pinYin == "p" }
        assertNotNull("side panel should offer 'p' for trailing 7", p)
        host.flowed(SelectPinYin(p!!))
        assertEquals("guan'p'", host.build())
    }

    @Test
    fun segmentRefusedWhenAllInputSelected() {
        val host = BehaviorHost(FakeJob())
        host.selectGuanFor4826()
        host.flowed(Segmentation())
        // 已选拼音 "guan"（4 字符）已覆盖全部 4 字符输入：再插分词符无意义，
        // 拒绝后 build 不变；旧代码按条目数（2）比对判不相等而多插一个 '。
        assertEquals("guan'", host.build())
    }

    @Test
    fun backspaceThenSegmentationAfterMultiCodePointInputDoesNotThrow() {
        val host = BehaviorHost(FakeJob())
        host.flowed(InputString("48"))
        host.flowed(Backspace())
        // 退格摘走整条行为、输入队只删一码点：行为队已空、输入队剩 "4"；
        // 再按分词键不得抛 NoSuchElementException，且分词符正常插入。
        host.flowed(Segmentation())
        assertEquals("4'", host.build())
    }
}
