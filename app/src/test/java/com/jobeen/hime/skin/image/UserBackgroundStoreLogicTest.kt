// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.skin.image

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * C3 用户自选背景图：纯逻辑（魔数嗅探、导入校验、内容寻址资产 id）单测。
 * 只测 UserBackgroundStoreLogic，不触 Android 运行时。
 */
class UserBackgroundStoreLogicTest {

    /** 最小合法 PNG：8 字节魔数＋填充（嗅探只读头，尺寸校验只数字节数）。 */
    private fun pngBytes(size: Int = 100): ByteArray {
        val header = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
        )
        return header + ByteArray(maxOf(0, size - header.size))
    }

    private fun jpegBytes(): ByteArray =
        byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()) + ByteArray(50)

    private fun gifBytes(): ByteArray =
        "GIF89a".toByteArray(Charsets.US_ASCII) + ByteArray(50)

    private fun webpBytes(): ByteArray {
        val riff = "RIFF".toByteArray(Charsets.US_ASCII)
        val size = byteArrayOf(0x10, 0x00, 0x00, 0x00)
        val webp = "WEBP".toByteArray(Charsets.US_ASCII)
        return riff + size + webp + ByteArray(20)
    }

    @Test
    fun `detectExtension sniffs png jpeg gif webp`() {
        assertEquals("png", UserBackgroundStoreLogic.detectExtension(pngBytes()))
        assertEquals("jpg", UserBackgroundStoreLogic.detectExtension(jpegBytes()))
        assertEquals("gif", UserBackgroundStoreLogic.detectExtension(gifBytes()))
        assertEquals("webp", UserBackgroundStoreLogic.detectExtension(webpBytes()))
    }

    @Test
    fun `detectExtension rejects unknown truncated and empty bytes`() {
        assertNull(UserBackgroundStoreLogic.detectExtension(ByteArray(0)))
        assertNull(UserBackgroundStoreLogic.detectExtension(byteArrayOf(1, 2, 3, 4)))
        // 截断的 PNG 魔数（不足 8 字节）不认。
        assertNull(UserBackgroundStoreLogic.detectExtension(byteArrayOf(0x89.toByte(), 0x50, 0x4E)))
        // RIFF 但无 WEBP 标记不认。
        val riffOnly = "RIFF".toByteArray(Charsets.US_ASCII) + ByteArray(10)
        assertNull(UserBackgroundStoreLogic.detectExtension(riffOnly))
    }

    @Test
    fun `isValidImage enforces size cap and image type`() {
        assertTrue(UserBackgroundStoreLogic.isValidImage(pngBytes(100)))
        assertTrue(UserBackgroundStoreLogic.isValidImage(pngBytes(1_048_576)))
        assertFalse(UserBackgroundStoreLogic.isValidImage(pngBytes(1_048_577)))
        assertFalse(UserBackgroundStoreLogic.isValidImage(ByteArray(100)))
    }

    @Test
    fun `assetIdFor is content addressed and safe`() {
        val id = UserBackgroundStoreLogic.assetIdFor(pngBytes(100))
        assertTrue(id != null)
        assertTrue(id!!.startsWith("user_background/background_"))
        assertTrue(id.endsWith(".png"))
        assertTrue(SkinImageStoreLogic.isSafeAssetId(id))
        // 同字节同 id；改一字节即不同 id（旧位图不复用）。
        assertEquals(id, UserBackgroundStoreLogic.assetIdFor(pngBytes(100)))
        val other = pngBytes(100).also { it[50] = 0x01 }
        assertNotEquals(id, UserBackgroundStoreLogic.assetIdFor(other))
    }

    @Test
    fun `assetIdFor returns null for non image`() {
        assertNull(UserBackgroundStoreLogic.assetIdFor(ByteArray(100)))
    }
}
