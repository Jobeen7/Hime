// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.input.keyboard.impl

import android.view.View
import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.input.keyboard.key.KeyIds
import com.jobeen.hime.skin.editor.KeyLayoutGeometry
import com.jobeen.hime.skin.runtime.BuiltinFallbackLayout
import org.junit.Assert.*
import org.junit.Test

class NativeQwertyGeometryTest {
    private fun layouts() = listOf(QwertyKeyboard.buildLayout(KeyDef.Appearance.Variant.Normal),
        QwertyKeyboard.buildLayout(KeyDef.Appearance.Variant.Accent), BuiltinFallbackLayout.layout())

    @Test fun allTwentySixNativeLetterKeysHaveTheSameWidth() {
        for (layout in layouts()) {
            val letters = layout.flatten().filter { it.id?.let(KeyIds.Qwerty.ALL::contains) == true &&
                it.id?.matches(Regex("KEY_[A-Z]")) == true }
            assertEquals(26, letters.size)
            letters.forEach { assertEquals("${it.id} was widened", 0.1f, it.appearance.percentWidth, 0.00001f) }
        }
    }

    @Test fun aRowHasTwoInvisibleInsetsWithNoInputOrPopupBehavior() {
        for (layout in layouts()) {
            val row = layout[1]
            assertEquals(11, row.size)
            for (inset in listOf(row.first(), row.last())) {
                assertEquals(View.INVISIBLE, inset.appearance.visibility)
                assertEquals(0.05f, inset.appearance.percentWidth, 0.00001f)
                assertTrue(inset.behaviors.isEmpty())
                assertTrue(inset.popups.isNullOrEmpty())
                assertNull(inset.id)
                assertEquals("", (inset.appearance as KeyDef.Appearance.Text).displayText)
            }
        }
    }

    @Test fun sharedPreviewAndNativeRowMathPreserveHalfKeyInsetsAndHitBounds() {
        for (layout in layouts()) {
            val geometry = KeyLayoutGeometry.layout("Qwerty", layout, 1000f, 400f, 0f, 0f, 1f)
            assertTrue(geometry.issues.isEmpty())
            val row = geometry.rects.filter { it.path.row == 1 }.sortedBy { it.left }
            assertEquals(9, row.size)
            assertEquals(50f, row.first().left, 0.001f)
            assertEquals(950f, row.last().right, 0.001f)
            row.forEachIndexed { index, rect ->
                assertEquals(100f, rect.width, 0.001f)
                assertEquals(50f + 100f * index, rect.left, 0.001f)
                assertTrue(rect.def.behaviors.isNotEmpty())
                assertEquals(View.VISIBLE, rect.def.appearance.visibility)
            }
            // Invisible padding has no preview hit rectangle and cannot select a key.
            assertFalse(row.any { 25f >= it.left && 25f < it.right })
            assertFalse(row.any { 975f >= it.left && 975f < it.right })
            val elements = BaseKeyboard.assembleRowElements(layout[1].map { it.appearance.percentWidth }, emptyList(), emptyList(), 1f)
            assertEquals(1f, elements.sumOf { it.width.toDouble() }.toFloat(), 0.00001f)
            assertEquals(0.05f, elements.first().width, 0.00001f)
        }
    }
}
