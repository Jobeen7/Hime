// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input.keyboard.key

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 守门测试（D 批 SK-M1）：[KeyDef.copyDefVarsFrom] 是两处同体 copyDefVars 的
 * 唯一实现，四槽（音效资产/静音/样式引用/样式覆盖）必须一次抄全；任一槽
 * 漏抄都会丢键级覆写。
 */
class KeyDefCopyVarsTest {

    @Test
    fun copyDefVarsFrom_copiesAllFourSlots() {
        val source = KeyDef(KeyDef.Appearance.Text("q", 20f), emptySet())
        source.skinSoundAssetId = "snd/click"
        source.skinSoundMuted = true
        source.skinStyleRef = "style-a"
        source.skinStyleOverrides = mapOf("text" to "#112233")
        val target = KeyDef(KeyDef.Appearance.Text("q", 20f), emptySet())
        target.copyDefVarsFrom(source)
        assertEquals("snd/click", target.skinSoundAssetId)
        assertTrue(target.skinSoundMuted)
        assertEquals("style-a", target.skinStyleRef)
        assertEquals(mapOf("text" to "#112233"), target.skinStyleOverrides)
    }

    @Test
    fun copyDefVarsFrom_nullSourceSlots_overwriteTarget() {
        val source = KeyDef(KeyDef.Appearance.Text("q", 20f), emptySet())
        val target = KeyDef(KeyDef.Appearance.Text("q", 20f), emptySet())
        target.skinSoundAssetId = "snd/old"
        target.skinStyleRef = "old"
        target.copyDefVarsFrom(source)
        assertEquals(null, target.skinSoundAssetId)
        assertEquals(null, target.skinStyleRef)
    }
}
