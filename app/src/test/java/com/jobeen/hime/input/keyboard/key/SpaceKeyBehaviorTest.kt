// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input.keyboard.key

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 出厂空格键行为（C20，E10）：点按打空格、长按语音发 AI、横滑移光标；
 * 数字键盘小空格：点按打空格、横滑移光标。
 */
class SpaceKeyBehaviorTest {

    @Test
    fun spaceKeySlidesToMoveCursor() {
        val behaviors = spaceKey().behaviors
        assertTrue(
            behaviors.filterIsInstance<KeyDef.Behavior.Press>()
                .any { it.action is KeyboardAction.SpaceAction },
        )
        assertTrue(
            behaviors.filterIsInstance<KeyDef.Behavior.LongPress>()
                .any { it.action is KeyboardAction.VoiceToAiAction },
        )
        assertTrue(behaviors.any { it is KeyDef.Behavior.SwipeMoveCursor })
    }

    @Test
    fun miniSpaceKeySlidesToMoveCursor() {
        val behaviors = miniSpaceKey().behaviors
        assertTrue(
            behaviors.filterIsInstance<KeyDef.Behavior.Press>()
                .any { it.action is KeyboardAction.SpaceAction },
        )
        assertTrue(behaviors.any { it is KeyDef.Behavior.SwipeMoveCursor })
    }
}
