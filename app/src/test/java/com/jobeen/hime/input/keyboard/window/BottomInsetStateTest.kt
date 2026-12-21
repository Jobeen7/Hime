// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.input.keyboard.window

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 主题切换底部错位回归：系统分发值是唯一权威。主题刷新不得清掉
 * 已分发值；自算值只作未分发时的临时值且不回写缓存（自算与分发
 * 不一致时不得把小值坐实）；分发值合法为 0（手势导航）时不回落自算。
 */
class BottomInsetStateTest {

    @Test fun dispatchedValueSurvivesThemeRefresh() {
        val state = BottomInsetState()
        assertTrue(state.onDispatched(155))
        // 主题刷新不再清缓存：决议仍是分发值，自算不参与。
        assertEquals(155, state.resolve(ignoreInsets = false) { 90 })
        assertEquals(155, state.resolve(ignoreInsets = false) { 90 })
    }

    @Test fun computedValueIsNotCached() {
        val state = BottomInsetState()
        var computed = 90
        assertEquals(90, state.resolve(ignoreInsets = false) { computed })
        computed = 120
        // 自算不回写：下一次仍现算，而不是粘住旧自算值。
        assertEquals(120, state.resolve(ignoreInsets = false) { computed })
        // 分发到达后只认分发值。
        assertTrue(state.onDispatched(155))
        assertEquals(155, state.resolve(ignoreInsets = false) { computed })
    }

    @Test fun dispatchedZeroIsLegitimateNotFallback() {
        val state = BottomInsetState()
        assertTrue(state.onDispatched(0))
        assertEquals(0, state.resolve(ignoreInsets = false) { 90 })
        assertFalse(state.onDispatched(0))
    }

    @Test fun ignoreInsetsAlwaysZero() {
        val state = BottomInsetState()
        state.onDispatched(155)
        assertEquals(0, state.resolve(ignoreInsets = true) { 90 })
    }

    @Test fun dispatchedChangeReportsForRelayout() {
        val state = BottomInsetState()
        assertTrue(state.onDispatched(155))
        assertFalse(state.onDispatched(155))
        assertTrue(state.onDispatched(90))
        assertEquals(90, state.resolve(ignoreInsets = false) { 155 })
    }
}
