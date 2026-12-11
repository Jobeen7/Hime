// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.image

import com.jobeen.hime.testsupport.FakePrefs
import com.jobeen.hime.testsupport.runWithTempDir
import java.util.Base64
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * M-I8 守门：自选背景图保存时须试解码——魔数合法但像素损坏的图片
 * 不得“保存成功”。修法：落盘前做一次纯 JVM 的界限解码（读图片头
 * 结构与尺寸，不分配像素），失败即拒收（`saveTo` 返回 null，
 * prefs 不动）。头合法、体截断的文件与 BitmapFactory bounds 解码
 * 同口径，不在此层拦截（渲染层解码失败回落纯色，见最终报告已知差距）。
 */
class UserBackgroundDecodableTest {

    /** 真实 1x1 图片（PIL 生成，供界限解码断言用）。 */
    private fun realBytes(format: String): ByteArray = Base64.getDecoder().decode(
        when (format) {
            "png" -> "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAIAAACQd1PeAAAADElEQVR4nGP4z8AAAAMBAQDJ/pLvAAAAAElFTkSuQmCC"
            "jpg" -> "/9j/4AAQSkZJRgABAQAAAQABAAD/2wBDAAgGBgcGBQgHBwcJCQgKDBQNDAsLDBkSEw8UHRofHh0aHBwgJC4nICIsIxwcKDcpLDAxNDQ0Hyc5PTgyPC4zNDL/2wBDAQkJCQwLDBgNDRgyIRwhMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjL/wAARCAABAAEDASIAAhEBAxEB/8QAHwAAAQUBAQEBAQEAAAAAAAAAAAECAwQFBgcICQoL/8QAtRAAAgEDAwIEAwUFBAQAAAF9AQIDAAQRBRIhMUEGE1FhByJxFDKBkaEII0KxwRVS0fAkM2JyggkKFhcYGRolJicoKSo0NTY3ODk6Q0RFRkdISUpTVFVWV1hZWmNkZWZnaGlqc3R1dnd4eXqDhIWGh4iJipKTlJWWl5iZmqKjpKWmp6ipqrKztLW2t7i5usLDxMXGx8jJytLT1NXW19jZ2uHi4+Tl5ufo6erx8vP09fb3+Pn6/8QAHwEAAwEBAQEBAQEBAQAAAAAAAAECAwQFBgcICQoL/8QAtREAAgECBAQDBAcFBAQAAQJ3AAECAxEEBSExBhJBUQdhcRMiMoEIFEKRobHBCSMzUvAVYnLRChYkNOEl8RcYGRomJygpKjU2Nzg5OkNERUZHSElKU1RVVldYWVpjZGVmZ2hpanN0dXZ3eHl6goOEhYaHiImKkpOUlZaXmJmaoqOkpaanqKmqsrO0tba3uLm6wsPExcbHyMnK0tPU1dbX2Nna4uPk5ebn6Onq8vP09fb3+Pn6/9oADAMBAAIRAxEAPwDi6KKK+ZP3E//Z"
            "gif" -> "R0lGODdhAQABAIEAAP8AAAAAAAAAAAAAACwAAAAAAQABAAAIBAABBAQAOw=="
            "webp" -> "UklGRjwAAABXRUJQVlA4IDAAAADQAQCdASoBAAEAAUAmJaACdLoB+AADsAD+8ut//NgVzXPv9//S4P0uD9Lg/9KQAAA="
            else -> error("unknown format $format")
        },
    )

    /** 报告 F-08 的失败草图：魔数正确、体随机字节的 100 字节文件。 */
    private fun magicPlusRandom(): ByteArray {
        val magic = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
        )
        val body = Random(42).nextBytes(92)
        return magic + body
    }

    @Test fun realImages_decodeBounds() {
        for (format in listOf("png", "jpg", "gif", "webp")) {
            val bytes = realBytes(format)
            assertEquals("1x1 $format 应解出尺寸", 1 to 1, UserBackgroundStoreLogic.decodeBounds(bytes))
            assertTrue("$format 应通过导入校验", UserBackgroundStoreLogic.isValidImage(bytes))
        }
    }

    @Test fun magicPlusRandom_rejected() {
        val bytes = magicPlusRandom()
        assertNull("魔数正确、体随机字节应解码失败", UserBackgroundStoreLogic.decodeBounds(bytes))
        assertFalse("魔数正确、体随机字节不得通过导入校验", UserBackgroundStoreLogic.isValidImage(bytes))
    }

    @Test fun saveTo_rejectsUndecodableBytes() = runWithTempDir { dir ->
        val prefs = FakePrefs()
        assertNull(UserBackgroundStore.saveTo(dir, prefs, magicPlusRandom()))
        assertFalse(prefs.contains(UserBackgroundStore.KEY_OVERRIDE_ASSET))
    }
}
