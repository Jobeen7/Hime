package com.jobeen.hime

import com.jobeen.hime.engine.rime.behavior.InputString
import com.jobeen.hime.engine.rime.behavior.SelectPinYin
import com.jobeen.hime.engine.rime.core.IRimeJob
import com.jobeen.hime.engine.rime.core.RimeApi
import com.jobeen.hime.engine.rime.host.BehaviorHost
import com.jobeen.hime.skin.layout.CompactLayoutGenerator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 紧凑键盘（14/18 键）左侧拼音列：与 T9 侧栏同构，只换展开函数。
 *
 * T14/T18 键按首字母进组字（compactAlphabetKey）：按“qw”组进 "q"、
 * 按“op”组进 "o"，队列里是首字母串 "qo"；possibleCompactPinYin
 * 按当前分组（group.code＝组首字母大写）展开——"wo" 的码正是
 * "QO"（w∈qw 组、o∈op 组）。native t9PinyinList 是 9 键分组，
 * 不参与此路（引擎侧 compactGrouping 非空时 t9ListRaw 为 null）。
 */
class BehaviorHostCompactPinYinTest {

    private class FakeJob : IRimeJob {
        override fun sendJob(block: suspend RimeApi.() -> Unit) { /* 只登记队列，不投递引擎 */ }
        override suspend fun <T> awaitJob(defaultValue: T, block: suspend RimeApi.() -> T): T =
            defaultValue
    }

    @Test
    fun t14CompactPinYinExpandsWo() {
        val grouping = CompactLayoutGenerator.groupingFor(14)
        assertNotNull(grouping)
        val host = BehaviorHost(FakeJob())
        host.flowed(InputString("q"))
        host.flowed(InputString("o"))
        val options = host.possibleCompactPinYin(grouping!!, host.build(), 0)
        val wo = options.firstOrNull { it.pinYin == "wo" }
        assertNotNull("compact T14 should contain 'wo' for keys qw+op", wo)
        assertEquals("qo", wo!!.raw)
        assertEquals(0, wo.position)
    }

    @Test
    fun t17CompactPinYinExpandsWo() {
        // 17 键同样有 qw 组与 op 组：qw+op 的首字母串 "qo" 展开出 wo。
        val grouping = CompactLayoutGenerator.groupingFor(17)
        assertNotNull(grouping)
        val host = BehaviorHost(FakeJob())
        host.flowed(InputString("q"))
        host.flowed(InputString("o"))
        val options = host.possibleCompactPinYin(grouping!!, host.build(), 0)
        val wo = options.firstOrNull { it.pinYin == "wo" }
        assertNotNull("compact T17 should contain 'wo' for keys qw+op", wo)
        assertEquals("qo", wo!!.raw)
        assertEquals(0, wo.position)
    }

    @Test
    fun t18CompactPinYinExpandsWo() {
        val grouping = CompactLayoutGenerator.groupingFor(18)
        assertNotNull(grouping)
        val host = BehaviorHost(FakeJob())
        host.flowed(InputString("q"))
        host.flowed(InputString("o"))
        val options = host.possibleCompactPinYin(grouping!!, host.build(), 0)
        val wo = options.firstOrNull { it.pinYin == "wo" }
        assertNotNull("compact T18 should contain 'wo' for keys qw+o", wo)
        assertEquals("qo", wo!!.raw)
        assertEquals(0, wo.position)
    }

    @Test
    fun t17CompactPinYinExpandsYu() {
        // 17 键分歧点：y 与 u 同属 yu 组，点按两次 yu 组进 "yy"，
        // 展开须含 "yu"；14 键同样两按进的是 "tu"（y∈ty、u∈ui）。
        val grouping = CompactLayoutGenerator.groupingFor(17)
        assertNotNull(grouping)
        val host = BehaviorHost(FakeJob())
        host.flowed(InputString("y"))
        host.flowed(InputString("y"))
        val options = host.possibleCompactPinYin(grouping!!, host.build(), 0)
        val yu = options.firstOrNull { it.pinYin == "yu" }
        assertNotNull("compact T17 should contain 'yu' for keys yu+yu", yu)
        assertEquals("yy", yu!!.raw)
    }

    @Test
    fun t17CompactPinYinExpandsKu() {
        // 17 键分歧点：k 与 l 同属 kl 组，点按 kl 组再点 yu 组进 "ky"，
        // 展开须含 "ku"；14 键同样两按进的是 "ju"（k∈jk、u∈ui）。
        val grouping = CompactLayoutGenerator.groupingFor(17)
        assertNotNull(grouping)
        val host = BehaviorHost(FakeJob())
        host.flowed(InputString("k"))
        host.flowed(InputString("y"))
        val options = host.possibleCompactPinYin(grouping!!, host.build(), 0)
        val ku = options.firstOrNull { it.pinYin == "ku" }
        assertNotNull("compact T17 should contain 'ku' for keys kl+yu", ku)
        assertEquals("ky", ku!!.raw)
    }

    @Test
    fun t17CompactPinYinExpandsWo() {
        val grouping = CompactLayoutGenerator.groupingFor(17)
        assertNotNull(grouping)
        val host = BehaviorHost(FakeJob())
        host.flowed(InputString("q"))
        host.flowed(InputString("o"))
        val options = host.possibleCompactPinYin(grouping!!, host.build(), 0)
        val wo = options.firstOrNull { it.pinYin == "wo" }
        assertNotNull("compact T17 should contain 'wo' for keys qw+op", wo)
        assertEquals("qo", wo!!.raw)
        assertEquals(0, wo.position)
    }

    @Test
    fun compactPinYinSelectRewritesRawLetters() {
        val grouping = CompactLayoutGenerator.groupingFor(14)
        assertNotNull(grouping)
        val host = BehaviorHost(FakeJob())
        host.flowed(InputString("q"))
        host.flowed(InputString("o"))
        val options = host.possibleCompactPinYin(grouping!!, host.build(), 0)
        val wo = options.firstOrNull { it.pinYin == "wo" }
        assertNotNull(wo)
        host.flowed(SelectPinYin(wo!!))
        assertEquals("wo'", host.build())
    }

    @Test
    fun compactPinYinEmptyWhenNoInput() {
        val grouping = CompactLayoutGenerator.groupingFor(14)
        assertNotNull(grouping)
        val host = BehaviorHost(FakeJob())
        assertTrue(host.possibleCompactPinYin(grouping!!, host.build(), 0).isEmpty())
    }
}
