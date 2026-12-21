// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.input.panel.toolbar

import com.jobeen.hime.base.speech.cloud.Base64Codec
import com.jobeen.hime.skin.icon.KeyIconValueParser
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 工具栏主题图标染色判定（四修后判定在解码侧随 Info 返回，
 * 消费侧不再正则重算）：tint=1 单色 PNG 与单灰阶 SVG 染色，
 * 全彩/多灰阶不整图染色（近黑走换墨）。
 */
class ToolbarIconTintTest {

    private object JdkBase64Codec : Base64Codec {
        override fun decode(input: String): ByteArray =
            java.util.Base64.getDecoder().decode(input)
        override fun encodeToString(bytes: ByteArray): String =
            java.util.Base64.getEncoder().encodeToString(bytes)
    }

    private fun tintOf(value: String): Boolean =
        KeyIconValueParser.parse(value, JdkBase64Codec)?.tint ?: false

    @Test fun tintPngNeedsTint() {
        assertTrue(tintOf("data:image/png;tint=1;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8Xw8AAwMCAO+ip1sAAAAASUVORK5CYII="))
        assertTrue(tintOf("data:image/png;tint=true;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8Xw8AAwMCAO+ip1sAAAAASUVORK5CYII="))
        assertFalse(tintOf("data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8Xw8AAwMCAO+ip1sAAAAASUVORK5CYII="))
    }

    @Test fun monochromeSvgNeedsTintColorfulDoesNot() {
        // 无 fill/stroke 的 SVG 是默认黑单色，须染色。
        assertTrue(tintOf("<svg viewBox='0 0 32 32'></svg>"))
        assertTrue(tintOf("<svg><path fill=\"#000000\" d=\"M0 0h24v24H0z\"/></svg>"))
        assertFalse(tintOf("<svg><path fill=\"#ff8800\" d=\"M0 0h24v24H0z\"/></svg>"))
        // 多灰阶不整图染色（来源仓口径）。
        assertFalse(tintOf(
            "<svg><path fill=\"#333333\" stroke=\"#ffffff\" d=\"M0 0h24v24H0z\"/></svg>"))
    }
}
