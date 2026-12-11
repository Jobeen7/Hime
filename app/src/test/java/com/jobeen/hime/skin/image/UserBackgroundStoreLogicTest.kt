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

    /** 真实 1x1 图片（PIL 生成；M-I8 后校验含界限解码，魔数＋填充不再合法）。 */
    private fun realBytes(format: String): ByteArray = java.util.Base64.getDecoder().decode(
        when (format) {
            "png" -> "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAIAAACQd1PeAAAADElEQVR4nGP4z8AAAAMBAQDJ/pLvAAAAAElFTkSuQmCC"
            "jpg" -> "/9j/4AAQSkZJRgABAQAAAQABAAD/2wBDAAgGBgcGBQgHBwcJCQgKDBQNDAsLDBkSEw8UHRofHh0aHBwgJC4nICIsIxwcKDcpLDAxNDQ0Hyc5PTgyPC4zNDL/2wBDAQkJCQwLDBgNDRgyIRwhMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjL/wAARCAABAAEDASIAAhEBAxEB/8QAHwAAAQUBAQEBAQEAAAAAAAAAAAECAwQFBgcICQoL/8QAtRAAAgEDAwIEAwUFBAQAAAF9AQIDAAQRBRIhMUEGE1FhByJxFDKBkaEII0KxwRVS0fAkM2JyggkKFhcYGRolJicoKSo0NTY3ODk6Q0RFRkdISUpTVFVWV1hZWmNkZWZnaGlqc3R1dnd4eXqDhIWGh4iJipKTlJWWl5iZmqKjpKWmp6ipqrKztLW2t7i5usLDxMXGx8jJytLT1NXW19jZ2uHi4+Tl5ufo6erx8vP09fb3+Pn6/8QAHwEAAwEBAQEBAQEBAQAAAAAAAAECAwQFBgcICQoL/8QAtREAAgECBAQDBAcFBAQAAQJ3AAECAxEEBSExBhJBUQdhcRMiMoEIFEKRobHBCSMzUvAVYnLRChYkNOEl8RcYGRomJygpKjU2Nzg5OkNERUZHSElKU1RVVldYWVpjZGVmZ2hpanN0dXZ3eHl6goOEhYaHiImKkpOUlZaXmJmaoqOkpaanqKmqsrO0tba3uLm6wsPExcbHyMnK0tPU1dbX2Nna4uPk5ebn6Onq8vP09fb3+Pn6/9oADAMBAAIRAxEAPwDi6KKK+ZP3E//Z"
            "gif" -> "R0lGODdhAQABAIEAAP8AAAAAAAAAAAAAACwAAAAAAQABAAAIBAABBAQAOw=="
            "webp" -> "UklGRjwAAABXRUJQVlA4IDAAAADQAQCdASoBAAEAAUAmJaACdLoB+AADsAD+8ut//NgVzXPv9//S4P0uD9Lg/9KQAAA="
            else -> error("unknown format $format")
        },
    )

    private fun pngBytes(size: Int = 100): ByteArray {
        val real = realBytes("png")
        return real + ByteArray(maxOf(0, size - real.size))
    }

    private fun jpegBytes(): ByteArray = realBytes("jpg")

    private fun gifBytes(): ByteArray = realBytes("gif")

    private fun webpBytes(): ByteArray = realBytes("webp")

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
        // 末字节异或取反（保证与原值不同；直接赋 0x01 可能撞上原值）。
        assertEquals(id, UserBackgroundStoreLogic.assetIdFor(pngBytes(100)))
        val other = pngBytes(100).also { it[it.size - 1] = (it.last().toInt() xor 0xFF).toByte() }
        assertNotEquals(id, UserBackgroundStoreLogic.assetIdFor(other))
    }

    @Test
    fun `assetIdFor returns null for non image`() {
        assertNull(UserBackgroundStoreLogic.assetIdFor(ByteArray(100)))
    }
}
