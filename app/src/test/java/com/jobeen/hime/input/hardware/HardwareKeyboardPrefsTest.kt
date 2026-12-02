// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.input.hardware

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HardwareKeyboardPrefsTest {

    @Test fun defaultsWhenEmpty() {
        val o = HardwareKeyboardPrefs.parse(emptyMap())
        assertTrue(o.ctrlSpace)
        assertTrue(o.shiftTap)
        assertTrue(o.followCursor)
        assertTrue(o.avoidEditor)
        assertTrue(o.dockAtEdge)
        assertTrue(o.pageMinusEquals)
        assertTrue(o.pageBrackets)
        assertTrue(o.pageCommaPeriod)
        assertFalse(o.bottomBar)
        assertFalse(o.associationInWindow)
        assertFalse(o.gamePassthrough)
        assertTrue(o.toolShortcuts)
        assertFalse(o.lockPosition)
        assertEquals(null, o.fixedEdge)
        assertTrue(o.passthroughApps.isEmpty())
    }

    @Test fun parseStoredValues() {
        val o = HardwareKeyboardPrefs.parse(
            mapOf(
                HardwareKeyboardPrefs.KEY_CTRL_SPACE to false,
                HardwareKeyboardPrefs.KEY_BOTTOM_BAR to true,
                HardwareKeyboardPrefs.KEY_GAME_PASSTHROUGH to true,
                HardwareKeyboardPrefs.KEY_FIXED_EDGE to "bottom",
                HardwareKeyboardPrefs.KEY_PASSTHROUGH_APPS to
                    setOf("com.game", "com.remote.desktop"),
            ),
        )
        assertFalse(o.ctrlSpace)
        assertTrue(o.bottomBar)
        assertTrue(o.gamePassthrough)
        assertEquals(HardwareToolbarEdge.BOTTOM, o.fixedEdge)
        assertEquals(setOf("com.game", "com.remote.desktop"), o.passthroughApps)
    }

    @Test fun wrongTypedValuesFallBackPerKey() {
        // 异型值只影响该项，不整份丢弃。
        val o = HardwareKeyboardPrefs.parse(
            mapOf(
                HardwareKeyboardPrefs.KEY_CTRL_SPACE to "true",
                HardwareKeyboardPrefs.KEY_BOTTOM_BAR to true,
                HardwareKeyboardPrefs.KEY_FIXED_EDGE to "sideways",
                HardwareKeyboardPrefs.KEY_PASSTHROUGH_APPS to setOf("com.game", ""),
            ),
        )
        assertTrue(o.ctrlSpace)
        assertTrue(o.bottomBar)
        assertEquals(null, o.fixedEdge)
        assertEquals(setOf("com.game"), o.passthroughApps)
    }

    @Test fun fixedEdgeRoundTrip() {
        for (edge in HardwareToolbarEdge.entries) {
            assertEquals(
                edge,
                HardwareToolbarEdge.fromKey(edge.key),
            )
        }
        assertEquals(null, HardwareToolbarEdge.fromKey(null))
        assertEquals(null, HardwareToolbarEdge.fromKey("free"))
    }

    @Test fun booleanKeySetCoversOptions() {
        // set() 的键集合与选项布尔字段一一对应：漏键会在保存时抛，
        // 不静默存错键。
        assertEquals(13, HardwareKeyboardPrefs.BOOLEAN_KEYS.size)
        assertTrue(
            HardwareKeyboardPrefs.BOOLEAN_KEYS.contains(
                HardwareKeyboardPrefs.KEY_TOOL_SHORTCUTS,
            ),
        )
    }
}
