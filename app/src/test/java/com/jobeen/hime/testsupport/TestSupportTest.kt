// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.testsupport

import java.io.ByteArrayInputStream
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 共享测试支撑的回归测试（第六遍 w6-g2b C14）：
 * 收敛前各份 helper 的行为口径——临时目录建删、FakePrefs
 * 读写/清除语义、FakeContext 回同一份 prefs。
 */
class TestSupportTest {

    @Test
    fun runWithTempDir_createsAndDeletes() {
        var seen: File? = null
        runWithTempDir { root ->
            seen = root
            assertTrue(root.isDirectory)
            File(root, "x.txt").writeText("x")
        }
        assertFalse("block 跑完目录应删掉", seen!!.exists())
    }

    @Test
    fun runWithTempDir_suspend_createsAndDeletes() {
        var seen: File? = null
        runBlocking {
            runWithTempDirSuspend { root ->
                seen = root
                assertTrue(root.isDirectory)
            }
        }
        assertFalse("挂起版 block 跑完目录应删掉", seen!!.exists())
    }

    @Test
    fun runWithTempDir_deletesOnFailure() {
        val seen = arrayOfNulls<File>(1)
        runCatching {
            runWithTempDir { root ->
                seen[0] = root
                throw IllegalStateException("boom")
            }
        }
        assertFalse("block 抛错目录也应删掉", seen[0]!!.exists())
    }

    @Test
    fun tempDir_createsDirectory() {
        val dir = tempDir()
        try {
            assertTrue(dir.isDirectory)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun tempDir_prefixPassedThrough() {
        val dir = tempDir("probe-")
        try {
            assertTrue(dir.name.startsWith("probe-"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun fakePrefs_roundTrip() {
        val prefs = FakePrefs()
        prefs.edit().putString("k", "v").putInt("n", 3).putBoolean("b", true).commit()
        assertEquals("v", prefs.getString("k", null))
        assertEquals(3, prefs.getInt("n", 0))
        assertTrue(prefs.getBoolean("b", false))
        assertEquals(1, prefs.editCalls)
    }

    @Test
    fun fakePrefs_applyWritesToo() {
        val prefs = FakePrefs()
        prefs.edit().putString("k", "v").apply()
        assertEquals("v", prefs.getString("k", null))
    }

    @Test
    fun fakePrefs_clearOnlyTakesEffectOnCommit() {
        // Android 真实语义：clear() 未 commit 前旧值仍在（收敛前个别文件
        // 是调用 clear() 当即清 values 的急切版，无测试依赖它）。
        val prefs = FakePrefs()
        prefs.edit().putString("k", "v").commit()
        val editor = prefs.edit().clear()
        assertEquals("未 commit 前旧值仍在", "v", prefs.getString("k", null))
        editor.commit()
        assertEquals(null, prefs.getString("k", null))
    }

    @Test
    fun fakePrefs_removeDeletesOnCommit() {
        val prefs = FakePrefs()
        prefs.edit().putString("k", "v").commit()
        prefs.edit().remove("k").commit()
        assertFalse(prefs.contains("k"))
    }

    @Test
    fun fakeContext_returnsSamePrefs() {
        val prefs = FakePrefs()
        val ctx = FakeContext(prefs)
        assertTrue(ctx.getSharedPreferences("any-name", 0) === prefs)
        assertTrue(ctx.applicationContext === ctx)
    }

    @Test
    fun countingInputStream_countsBytes() {
        val stream = com.jobeen.hime.base.util.CountingInputStream(
            ByteArrayInputStream(ByteArray(100) { 1 }),
        )
        val buf = ByteArray(10)
        assertEquals(10, stream.read(buf, 0, 10))
        assertEquals(1, stream.read())
        assertEquals(11L, stream.bytesRead)
        stream.close()
    }
}
