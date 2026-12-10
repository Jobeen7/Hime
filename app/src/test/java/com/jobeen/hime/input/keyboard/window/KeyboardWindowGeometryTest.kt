// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.input.keyboard.window

import org.junit.Assert.assertEquals
import org.junit.Test

class KeyboardWindowGeometryTest {
    @Test fun singleHandWidthBounds() {
        assertEquals(432, KeyboardWindowGeometry.singleHandWidth(1080, 0.4f))
        assertEquals(1080, KeyboardWindowGeometry.singleHandWidth(1080, 9f))
        assertEquals(432, KeyboardWindowGeometry.singleHandWidth(1080, 0.1f))
    }

    @Test fun singleHandDock() {
        assertEquals(8, KeyboardWindowGeometry.singleHandX(1080, 600, KeyboardWindowGeometry.Dock.LEFT))
        assertEquals(472, KeyboardWindowGeometry.singleHandX(1080, 600, KeyboardWindowGeometry.Dock.RIGHT))
    }
}
