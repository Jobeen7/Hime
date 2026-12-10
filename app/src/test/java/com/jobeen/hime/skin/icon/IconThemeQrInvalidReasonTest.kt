// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.icon

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * M-I4 守门（扫码失败原因码）：`addScan` 的 `Invalid` 须携带
 * `IconThemeDiagException` 的 template/args（是“码不对”“版本不对”
 * 还是“映射非法”，调用方须能区分并如实报错），而不是一律笼统无效。
 * 无任何可携带原因的输入（空／非码文）仍为无原因的 Invalid。
 */
class IconThemeQrInvalidReasonTest {

    private val theme = HimeIconTheme(
        name = "二维码测试",
        launcherIcon = "feng_tile_cyan",
        icons = mapOf("toolbar.undo" to "search"),
    )

    private fun code(theme: HimeIconTheme = this.theme) = IconThemeQrCodec.encode(theme)

    @Test fun invalidThemeContent_carriesDiagReason() = runBlocking {
        // 槽位未知：校验拒绝，Invalid 须带校验错误的 template。
        // M-F4：槽位改前缀校验后 "keys.nope" 已是已知前缀，须用未知前缀 "key.nope" 测。
        val bad = theme.copy(icons = mapOf("key.nope" to "mic"))
        val importer = IconThemeQrImporter(saveTheme = { error("Invalid theme must not write") })
        val result = importer.addScan(code(bad))
        assertTrue("应为 Invalid：$result", result is IconThemeQrImporter.ScanResult.Invalid)
        val invalid = result as IconThemeQrImporter.ScanResult.Invalid
        assertNotNull("Invalid 应携带校验错误的 template", invalid.template)
        assertTrue("Invalid 应携带校验错误的参数", invalid.args.isNotEmpty())
    }

    @Test fun garbageInput_carriesUnparsableReason() = runBlocking {
        // M-I4：无法解析的码文带原因（icon_theme_qr_unparsable），不再是无原因 Invalid；
        // 空输入仍为无原因 Invalid（addScan 在解码前即返回）。
        val importer = IconThemeQrImporter(saveTheme = { error("Invalid scan must not write") })
        val result = importer.addScan("not a QR code")
        assertTrue("无法解析的码文应为 Invalid：$result", result is IconThemeQrImporter.ScanResult.Invalid)
        assertEquals(
            com.jobeen.hime.R.string.icon_theme_qr_unparsable,
            (result as IconThemeQrImporter.ScanResult.Invalid).template,
        )
        val empty = importer.addScan("")
        assertEquals(IconThemeQrImporter.ScanResult.Invalid(), empty)
        assertNull((empty as IconThemeQrImporter.ScanResult.Invalid).template)
        assertEquals(IconThemeQrImporter.ScanResult.Invalid(), importer.addScan(null))
    }
}
