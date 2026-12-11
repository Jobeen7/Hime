// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.model

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * M-F5 守门（报告 FMT-M6 失败测试草图）：`SkinStyle.colorsFor(dark)`
 * 与字段文档一致——深色槽为空时回落浅色表。现状深色返回空表；
 * 单变体包（ThemePack.toSkinStyle 置 darkColors = emptyMap()）
 * 在深色模式下取到空色表。
 */
class SkinStyleColorsForTest {

    @Test fun darkEmpty_fallsBackToLight() {
        val style = SkinStyle(colors = mapOf("panel" to "#FFFFFF"))
        assertEquals(mapOf("panel" to "#FFFFFF"), style.colorsFor(true))
        assertEquals(mapOf("panel" to "#FFFFFF"), style.colorsFor(false))
    }

    @Test fun darkNonEmpty_wins() {
        val style = SkinStyle(
            colors = mapOf("panel" to "#FFFFFF"),
            darkColors = mapOf("panel" to "#000000"),
        )
        assertEquals(mapOf("panel" to "#000000"), style.colorsFor(true))
        assertEquals(mapOf("panel" to "#FFFFFF"), style.colorsFor(false))
    }
}
