// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.input.t9

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** 九宫格快捷符号：每槽一个可绘制字符，任何编辑路径都不许重复。 */
class T9QuickSymbolStoreTest {
    @Test
    fun theDefaultListIsValid() {
        assertTrue(T9QuickSymbolStore.isValid(T9QuickSymbolStore.DEFAULT_SYMBOLS))
        assertEquals(6, T9QuickSymbolSnapshot().characters.size)
    }

    @Test
    fun aSlotIsOneDrawableBmpCharacter() {
        assertFalse("whitespace", T9QuickSymbolStore.isValid("， 。"))
        assertFalse("control character", T9QuickSymbolStore.isValid("，\u0000"))
        assertFalse(
            "an astral scalar cannot be addressed as one Char slot",
            T9QuickSymbolStore.isValid("\uD83D\uDE00，"),
        )
        assertFalse("a lone surrogate renders as tofu", T9QuickSymbolStore.isValid("\uD83D，"))
        assertFalse("empty", T9QuickSymbolStore.isValid(""))
        assertFalse(
            "over the slot cap",
            T9QuickSymbolStore.isValid("，。？！、…，。？！、…，"),
        )
    }

    @Test
    fun wholeListEditsRejectDuplicates() {
        assertThrows(T9QuickSymbolException::class.java) {
            T9QuickSymbolStore.replaceSymbolsResult(T9QuickSymbolSnapshot(), "，。，")
        }
        val (updated, changed) = T9QuickSymbolStore.replaceSymbolsResult(T9QuickSymbolSnapshot(), "，。？！")
        assertTrue(changed)
        assertEquals("，。？！", updated.symbols)
        val (same, again) = T9QuickSymbolStore.replaceSymbolsResult(updated, "，。？！")
        assertFalse("re-selecting the saved list writes nothing", again)
        assertEquals(updated, same)
    }

    @Test
    fun aSlotEditCannotCreateADuplicate() {
        val current = T9QuickSymbolSnapshot(symbols = "，。？！")
        // "？" 已在第 2 槽；把它挪到第 0 槽会造出整列编辑拒绝的列。
        assertThrows(T9QuickSymbolException::class.java) {
            T9QuickSymbolStore.replaceSlotResult(current, 0, "？")
        }
        val (updated, changed) = T9QuickSymbolStore.replaceSlotResult(current, 0, "、")
        assertTrue(changed)
        assertEquals("、。？！", updated.symbols)
        val (same, again) = T9QuickSymbolStore.replaceSlotResult(updated, 0, "、")
        assertFalse("re-selecting the saved slot writes nothing", again)
        assertEquals(updated, same)
    }

    @Test
    fun slotEditsValidateTheirIndexAndSymbol() {
        val current = T9QuickSymbolSnapshot()
        assertThrows(T9QuickSymbolException::class.java) {
            T9QuickSymbolStore.replaceSlotResult(current, 99, "、")
        }
        assertThrows(T9QuickSymbolException::class.java) {
            T9QuickSymbolStore.replaceSlotResult(current, 0, "、。")
        }
        assertThrows(T9QuickSymbolException::class.java) {
            T9QuickSymbolStore.replaceSlotResult(current, 0, "\uD83D\uDE00")
        }
        // 对隐含默认列的首次槽编辑会把它持久化。
        val (updated, changed) = T9QuickSymbolStore.replaceSlotResult(null, 0, "，")
        assertTrue(changed)
        assertEquals(T9QuickSymbolStore.DEFAULT_SYMBOLS, updated.symbols)
    }

    @Test
    fun storedValuesFallBackToDefault() {
        assertEquals(T9QuickSymbolStore.DEFAULT_SYMBOLS, T9QuickSymbolPrefs.parseStored(null).symbols)
        assertEquals("，。", T9QuickSymbolPrefs.parseStored("，。").symbols)
        assertEquals(T9QuickSymbolStore.DEFAULT_SYMBOLS, T9QuickSymbolPrefs.parseStored("，。，").symbols)
        assertEquals(T9QuickSymbolStore.DEFAULT_SYMBOLS, T9QuickSymbolPrefs.parseStored("").symbols)
        assertEquals("，。？！", T9QuickSymbolPrefs.parseStored("，。？！").symbols)
    }
}
