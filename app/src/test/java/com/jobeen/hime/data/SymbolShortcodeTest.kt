// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * §3.1-16 符号短码：`/tm` 等短码与希腊字母英文名码换符号。
 * 本轮只写测试与纯函数实现，未执行（内存不足，Gradle 禁跑，见报告）。
 */
class SymbolShortcodeTest {

    @Test fun tmResolvesToTrademark() {
        val hit = SymbolShortcode.resolveInput("/tm")
        assertEquals("tm", hit?.code)
        assertEquals("™", hit?.symbol)
    }

    @Test fun greekLowercaseNamesResolve() {
        assertEquals("α", SymbolShortcode.resolveInput("/alpha")?.symbol)
        assertEquals("π", SymbolShortcode.resolveInput("/pi")?.symbol)
        assertEquals("ω", SymbolShortcode.resolveInput("/omega")?.symbol)
    }

    @Test fun greekCapitalizedNamesResolveToUppercase() {
        assertEquals("Α", SymbolShortcode.resolveInput("/Alpha")?.symbol)
        assertEquals("Ω", SymbolShortcode.resolveInput("/Omega")?.symbol)
        assertEquals("Π", SymbolShortcode.resolveInput("/Pi")?.symbol)
    }

    @Test fun commonShortcodesResolve() {
        assertEquals("©", SymbolShortcode.resolveInput("/copyright")?.symbol)
        assertEquals("®", SymbolShortcode.resolveInput("/registered")?.symbol)
        assertEquals("°", SymbolShortcode.resolveInput("/degree")?.symbol)
        assertEquals("±", SymbolShortcode.resolveInput("/plusminus")?.symbol)
        assertEquals("×", SymbolShortcode.resolveInput("/times")?.symbol)
        assertEquals("÷", SymbolShortcode.resolveInput("/divide")?.symbol)
        assertEquals("√", SymbolShortcode.resolveInput("/sqrt")?.symbol)
        assertEquals("∞", SymbolShortcode.resolveInput("/infinity")?.symbol)
        assertEquals("§", SymbolShortcode.resolveInput("/section")?.symbol)
        assertEquals("¶", SymbolShortcode.resolveInput("/para")?.symbol)
        assertEquals("†", SymbolShortcode.resolveInput("/dagger")?.symbol)
        assertEquals("•", SymbolShortcode.resolveInput("/bullet")?.symbol)
        assertEquals("✓", SymbolShortcode.resolveInput("/check")?.symbol)
        assertEquals("★", SymbolShortcode.resolveInput("/star")?.symbol)
        assertEquals("←", SymbolShortcode.resolveInput("/left")?.symbol)
        assertEquals("→", SymbolShortcode.resolveInput("/right")?.symbol)
        assertEquals("↑", SymbolShortcode.resolveInput("/up")?.symbol)
        assertEquals("↓", SymbolShortcode.resolveInput("/down")?.symbol)
    }

    @Test fun unknownShortcodeDoesNotTrigger() {
        assertNull(SymbolShortcode.resolveInput("/tmx"))
        assertNull(SymbolShortcode.resolveInput("/xyz"))
        assertNull(SymbolShortcode.resolveInput("/qq"))
    }

    @Test fun bareCodeWithoutSlashDoesNotTrigger() {
        // 无 `/` 前缀是普通拼音输入，绝不拦截。
        assertNull(SymbolShortcode.resolveInput("tm"))
        assertNull(SymbolShortcode.resolveInput("alpha"))
    }

    @Test fun emptyAndBareSlashDoNotTrigger() {
        assertNull(SymbolShortcode.resolveInput(""))
        assertNull(SymbolShortcode.resolveInput("/"))
        assertNull(SymbolShortcode.resolveInput("/ "))
    }

    @Test fun codeWithTrailingJunkDoesNotTrigger() {
        assertNull(SymbolShortcode.resolveInput("/tm extra"))
        assertNull(SymbolShortcode.resolveInput("/tm1"))
        assertNull(SymbolShortcode.resolveInput("/tm-"))
    }

    @Test fun uppercaseFallsBackToLowercaseCode() {
        assertEquals("™", SymbolShortcode.resolveInput("/TM")?.symbol)
        assertEquals("α", SymbolShortcode.resolveInput("/ALPHA")?.symbol)
    }

    @Test fun surroundingWhitespaceIsTolerated() {
        assertEquals("™", SymbolShortcode.resolveInput("  /tm  ")?.symbol)
    }

    @Test fun resolveCodeDirectly() {
        assertEquals("™", SymbolShortcode.resolve("tm"))
        assertEquals("Α", SymbolShortcode.resolve("Alpha"))
        assertNull(SymbolShortcode.resolve("unknown"))
        assertNull(SymbolShortcode.resolve(""))
    }

    @Test fun everyMappedSymbolExistsInSymbolTable() {
        // 短码表只复用 Symbol.Symbol 已收录的符号，不引入表外符号。
        val inventory = Symbol.Symbol.flatMap { (_, symbols) -> symbols.asList() }.toSet()
        val missing = SymbolShortcode.SHORTCODES.values.filter { it !in inventory }
        assertTrue("短码目标符号不在 Symbol.Symbol 内：$missing", missing.isEmpty())
    }
}
