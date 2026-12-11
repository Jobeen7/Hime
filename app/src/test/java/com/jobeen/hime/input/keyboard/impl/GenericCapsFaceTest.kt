// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.input.keyboard.impl

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 自定义布局字母键面跟随大写态的纯决策：键面正是序列字母才
 * 换大小写，回 None 恢复作者原键面，自创键面不动。
 */
class GenericCapsFaceTest {

    @Test fun letterFace_followsCapsAndRestoresOriginal() {
        assertEquals("Q", GenericLayoutKeyboard.capsFaceText("q", "q", true))
        assertEquals("q", GenericLayoutKeyboard.capsFaceText("q", "q", false))
        // 作者原键面是大写：大写态仍大写，回 None 恢复原样不强制小写。
        assertEquals("Q", GenericLayoutKeyboard.capsFaceText("Q", "q", true))
        assertEquals("Q", GenericLayoutKeyboard.capsFaceText("Q", "q", false))
    }

    @Test fun customFace_untouched() {
        assertNull(GenericLayoutKeyboard.capsFaceText("★", "q", true))
        assertNull(GenericLayoutKeyboard.capsFaceText("qq", "q", true))
        assertNull(GenericLayoutKeyboard.capsFaceText("1", "1", true))
        assertNull(GenericLayoutKeyboard.capsFaceText("q", "qu", true))
    }
}
