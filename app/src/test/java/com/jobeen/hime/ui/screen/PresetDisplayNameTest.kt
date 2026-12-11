// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.ui.screen

import com.jobeen.hime.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * m-15：未知预设显示名护栏——presetDisplayName 的旧 else 分支
 * 把未知 id 回落到墨云名，导出名与列表标题都会误导；现未知 id
 * 返回 null（调用方显示 id 本身）。纯函数 JVM 可单测。
 */
class PresetDisplayNameTest {

    @Test
    fun `known ids resolve to their own strings`() {
        assertEquals(R.string.appearance_preset_moyun, presetNameRes("preset-moyun"))
        assertEquals(R.string.appearance_preset_sumo, presetNameRes("preset-sumo"))
        assertEquals(R.string.appearance_preset_zhuqing, presetNameRes("preset-zhuqing"))
        assertEquals(R.string.appearance_preset_nuanzhi, presetNameRes("preset-nuanzhi"))
        assertEquals(R.string.appearance_preset_xingkong, presetNameRes("preset-xingkong"))
        assertEquals(R.string.appearance_preset_muzi, presetNameRes("preset-muzi"))
    }

    @Test
    fun `unknown id returns null instead of falling back to moyun`() {
        assertNull(presetNameRes("preset-unknown"))
        assertNull(presetNameRes(""))
    }
}
