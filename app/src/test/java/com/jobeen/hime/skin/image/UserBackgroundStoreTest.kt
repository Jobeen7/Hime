// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.skin.image

import com.jobeen.hime.testsupport.FakePrefs
import com.jobeen.hime.testsupport.runWithTempDir
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * C3 用户自选背景图：落盘／读取／清除单测（FakePrefs＋临时目录，
 * JUnit-only，无 Robolectric；只测可注入的 dir＋prefs 核心，
 * Context 便捷口是薄代理）。
 */
class UserBackgroundStoreTest {

    /** 真实 1x1 PNG（PIL 生成）＋零填充；M-I8 后校验含界限解码，魔数＋填充不再合法。 */
    private fun pngBytes(size: Int = 100): ByteArray {
        val real = java.util.Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAIAAACQd1PeAAAADElEQVR4nGP4z8AAAAMBAQDJ/pLvAAAAAElFTkSuQmCC",
        )
        return real + ByteArray(maxOf(0, size - real.size))
    }

    @Test
    fun `save writes file and prefs and override reads back`() = runWithTempDir { dir ->
        val prefs = FakePrefs()
        val id = UserBackgroundStore.saveTo(dir, prefs, pngBytes())
        assertTrue(id != null)
        assertTrue(File(dir, "assets/$id").isFile)
        assertEquals(id, prefs.getString(UserBackgroundStore.KEY_OVERRIDE_ASSET, null))
        assertEquals(id, UserBackgroundStore.overrideAssetId(prefs, dir))
    }

    /**
     * M-I11 守门：同字节重选时，磁盘上的截断文件（旧直接写中途被杀的残留）
     * 不可直接信任——须重写为完整文件；写盘走原子写（临时文件＋重命名），
     * 目标文件在任一时刻要么完整要么不存在。
     */
    @Test
    fun `save same bytes rewrites truncated file instead of trusting it`() = runWithTempDir { dir ->
        val prefs = FakePrefs()
        val bytes = pngBytes(100)
        val id = UserBackgroundStore.saveTo(dir, prefs, bytes)!!
        val file = File(dir, "assets/$id")
        assertTrue(file.isFile)
        // 模拟旧直接写中途被杀留下的截断文件。
        file.writeBytes(bytes.copyOf(10))
        assertEquals(bytes.size / 10, file.length().toInt())
        val again = UserBackgroundStore.saveTo(dir, prefs, bytes)
        assertEquals(id, again)
        assertEquals(bytes.size.toLong(), file.length())
        assertTrue(bytes.contentEquals(file.readBytes()))
    }

    @Test
    fun `save uses atomic write not direct outputStream`() {
        val source = mainSourceText()
        assertTrue(source.contains("AtomicFiles.write("))
        assertFalse(source.contains("file.outputStream()"))
    }

    private fun mainSourceText(): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val candidate = File(dir, "src/main/java/com/jobeen/hime/skin/image/UserBackgroundStore.kt")
            if (candidate.isFile) return candidate.readText()
            dir = dir.parentFile
        }
        throw IllegalStateException("module main root not found")
    }

    @Test
    fun `save rejects oversize and non image without touching disk or prefs`() =
        runWithTempDir { dir ->
            val prefs = FakePrefs()
            assertNull(UserBackgroundStore.saveTo(dir, prefs, pngBytes(1_048_577)))
            assertNull(UserBackgroundStore.saveTo(dir, prefs, ByteArray(100)))
            assertFalse(File(dir, "assets").exists())
            assertFalse(prefs.contains(UserBackgroundStore.KEY_OVERRIDE_ASSET))
            assertEquals(0, prefs.editCalls)
        }

    // E1：F-22 —— 保存失败按原因码分流（超限／格式／IO 三档）。
    // 红（旧代码）：saveTo 只返回 null，三档失败同一 Toast。
    @Test
    fun `saveWithReason distinguishes over limit format and success`() =
        runWithTempDir { dir ->
            val prefs = FakePrefs()
            val over = UserBackgroundStore.saveToWithReason(dir, prefs, pngBytes(1_048_577))
            assertEquals(
                UserBackgroundStore.SaveResult.Failed(
                    UserBackgroundStore.SaveFailure.OVER_LIMIT,
                ),
                over,
            )
            val badFormat = UserBackgroundStore.saveToWithReason(dir, prefs, ByteArray(100))
            assertEquals(
                UserBackgroundStore.SaveResult.Failed(
                    UserBackgroundStore.SaveFailure.UNSUPPORTED_FORMAT,
                ),
                badFormat,
            )
            val ok = UserBackgroundStore.saveToWithReason(dir, prefs, pngBytes())
            assertTrue(ok is UserBackgroundStore.SaveResult.Ok)
            // GIF 仍可保存（首帧提示在 UI 层）；此处只钉格式识别。
            // 真实 1x1 GIF（PIL 生成）；M-I8 后校验含界限解码，魔数＋填充不再合法（与 pngBytes 同口径）。
            val gif = java.util.Base64.getDecoder().decode(
                "R0lGODdhAQABAIEAAP8AAAAAAAAAAAAAACwAAAAAAQABAAAIBAABBAQAOw==",
            )
            assertEquals("gif", UserBackgroundStoreLogic.detectExtension(gif))
            assertTrue(
                UserBackgroundStore.saveToWithReason(dir, prefs, gif)
                    is UserBackgroundStore.SaveResult.Ok,
            )
        }

    // E1 m13 余项：悬空覆盖值（文件已丢／非法 id）读作 null 的同时清掉
    // prefs 残留。
    @Test
    fun `overrideAssetId clears dangling prefs value`() = runWithTempDir { dir ->
        val prefs = FakePrefs()
        val id = UserBackgroundStore.saveTo(dir, prefs, pngBytes())!!
        assertEquals(id, UserBackgroundStore.overrideAssetId(prefs, dir))
        // 外部删文件 → 读作 null，且残留值被清。
        assertTrue(File(dir, "assets/$id").delete())
        assertNull(UserBackgroundStore.overrideAssetId(prefs, dir))
        assertFalse(prefs.contains(UserBackgroundStore.KEY_OVERRIDE_ASSET))
        // 非法 id 同样清掉。
        prefs.edit().putString(UserBackgroundStore.KEY_OVERRIDE_ASSET, "../../etc/passwd")
        assertNull(UserBackgroundStore.overrideAssetId(prefs, dir))
        assertFalse(prefs.contains(UserBackgroundStore.KEY_OVERRIDE_ASSET))
    }

    @Test
    fun `save twice replaces file and prefs old file deleted`() = runWithTempDir { dir ->
        val prefs = FakePrefs()
        val first = UserBackgroundStore.saveTo(dir, prefs, pngBytes(100))!!
        val secondBytes = pngBytes(200).also { it[50] = 0x01 }
        val second = UserBackgroundStore.saveTo(dir, prefs, secondBytes)!!
        assertNotEquals(first, second)
        assertFalse(File(dir, "assets/$first").exists())
        assertTrue(File(dir, "assets/$second").isFile)
        assertEquals(second, UserBackgroundStore.overrideAssetId(prefs, dir))
    }

    @Test
    fun `save same bytes twice is idempotent`() = runWithTempDir { dir ->
        val prefs = FakePrefs()
        val first = UserBackgroundStore.saveTo(dir, prefs, pngBytes(100))!!
        val second = UserBackgroundStore.saveTo(dir, prefs, pngBytes(100))!!
        assertEquals(first, second)
        assertTrue(File(dir, "assets/$first").isFile)
    }

    @Test
    fun `clear deletes file and prefs`() = runWithTempDir { dir ->
        val prefs = FakePrefs()
        val id = UserBackgroundStore.saveTo(dir, prefs, pngBytes())!!
        UserBackgroundStore.clearIn(dir, prefs)
        assertFalse(File(dir, "assets/$id").exists())
        assertNull(prefs.getString(UserBackgroundStore.KEY_OVERRIDE_ASSET, null))
        assertNull(UserBackgroundStore.overrideAssetId(prefs, dir))
    }

    @Test
    fun `overrideAssetId returns null when file is gone or id unsafe`() =
        runWithTempDir { dir ->
            val prefs = FakePrefs()
            // prefs 有值但文件丢失（根切换／误删）：自愈回 null，不留悬空覆盖。
            val id = UserBackgroundStore.saveTo(dir, prefs, pngBytes())!!
            assertTrue(File(dir, "assets/$id").delete())
            assertNull(UserBackgroundStore.overrideAssetId(prefs, dir))
            // 不安全 id（穿越）不认。
            prefs.edit().putString(UserBackgroundStore.KEY_OVERRIDE_ASSET, "../x.png").apply()
            assertNull(UserBackgroundStore.overrideAssetId(prefs, dir))
        }
}
