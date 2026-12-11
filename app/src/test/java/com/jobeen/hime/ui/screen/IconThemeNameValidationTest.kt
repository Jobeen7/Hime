// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.ui.screen

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * m-04：图标主题名校验（纯函数，JVM 可单测）——保存曾校验空名与
 * 重名，应用只校验空名；现两路共用 validateIconThemeName。
 */
class IconThemeNameValidationTest {

    @Test
    fun `empty name is rejected`() {
        assertEquals(
            IconThemeNameError.EMPTY,
            validateIconThemeName("", listOf("a", "b"), null),
        )
    }

    @Test
    fun `duplicate name is rejected`() {
        assertEquals(
            IconThemeNameError.DUPLICATE,
            validateIconThemeName("b", listOf("a", "b"), null),
        )
    }

    @Test
    fun `own original name is not a duplicate`() {
        assertNull(validateIconThemeName("b", listOf("a", "b"), "b"))
    }

    @Test
    fun `fresh name passes`() {
        assertNull(validateIconThemeName("c", listOf("a", "b"), null))
        assertNull(validateIconThemeName("c", listOf("a", "b"), "a"))
    }
}
