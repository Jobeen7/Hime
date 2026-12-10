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
