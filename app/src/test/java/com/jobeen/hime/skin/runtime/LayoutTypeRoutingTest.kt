// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.skin.runtime

import com.jobeen.hime.input.keyboard.impl.T14Keyboard
import com.jobeen.hime.input.keyboard.impl.T15Keyboard
import com.jobeen.hime.input.keyboard.impl.T17Keyboard
import com.jobeen.hime.input.keyboard.impl.T18Keyboard
import com.jobeen.hime.input.keyboard.impl.T9Keyboard
import com.jobeen.hime.skin.model.KeyboardTypes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 布局名 → 类型路由（14/17 键登记）：T17 与 T14/T15/T18 同为
 * 紧凑拼音键盘，类型须为 PINYIN，否则方案切换与面板逻辑不认
 * 17 键为拼音键盘。
 */
class LayoutTypeRoutingTest {

    @Test
    fun t17RoutesToPinyinLikeOtherCompactKeyboards() {
        assertEquals(KeyboardTypes.PINYIN, LayoutTypeRouting.typeForLayoutName(T17Keyboard.NAME))
        assertEquals(KeyboardTypes.PINYIN, LayoutTypeRouting.typeForLayoutName(T14Keyboard.NAME))
        assertEquals(KeyboardTypes.PINYIN, LayoutTypeRouting.typeForLayoutName(T15Keyboard.NAME))
        assertEquals(KeyboardTypes.PINYIN, LayoutTypeRouting.typeForLayoutName(T18Keyboard.NAME))
        assertEquals(KeyboardTypes.PINYIN, LayoutTypeRouting.typeForLayoutName(T9Keyboard.NAME))
    }

    @Test
    fun unknownLayoutNameHasNoType() {
        assertNull(LayoutTypeRouting.typeForLayoutName("T17X"))
        assertNull(LayoutTypeRouting.typeForLayoutName("NoSuchKeyboard"))
    }
}
