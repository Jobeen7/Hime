// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** E08 IDS 索引缓存：懒加载 / 文件戳重载 / 失效 / 无数据（不联网不读盘外路径）。 */
class IdsIndexTest {

    private val sample = (
        "林\t⿰木木\n杏\t⿱木口\n森\t⿱木林\n好\t⿰女子\n明\t⿰日月\n"
    )

    @Test fun noDataReturnsNull() {
        val tmp = Files.createTempDirectory("ids-index-test").toFile()
        try {
            IdsIndex.invalidate()
            assertNull(IdsIndex.getOrLoad(tmp))
        } finally {
            tmp.deleteRecursively()
        }
    }

    @Test fun loadsAndLooksUp() {
        val tmp = Files.createTempDirectory("ids-index-test").toFile()
        try {
            IdsIndex.invalidate()
            val dir = IdsDataManager.dataDir(tmp)
            IdsDataManager.liveFile(dir).writeText(sample, Charsets.UTF_8)
            val loaded = IdsIndex.getOrLoad(tmp)
            assertTrue(loaded != null)
            assertEquals(listOf("林"), IdsLookup.lookup("I木木", loaded!!.index))
            assertEquals(listOf("杏"), IdsLookup.lookup("I木口", loaded.index))
            assertEquals("⿰木木", loaded.formulas["林"])
            // 第二次取同一缓存实例（文件戳未变，不重载）。
            assertTrue(IdsIndex.getOrLoad(tmp) === loaded)
        } finally {
            IdsIndex.invalidate()
            tmp.deleteRecursively()
        }
    }

    @Test fun fileChangeReloads() {
        val tmp = Files.createTempDirectory("ids-index-test").toFile()
        try {
            IdsIndex.invalidate()
            val dir = IdsDataManager.dataDir(tmp)
            val live = IdsDataManager.liveFile(dir)
            live.writeText(sample, Charsets.UTF_8)
            val first = IdsIndex.getOrLoad(tmp)
            assertTrue(first != null)
            Thread.sleep(5)
            live.writeText(sample + "从\t⿰人人\n", Charsets.UTF_8)
            val second = IdsIndex.getOrLoad(tmp)
            assertTrue(second != null && second !== first)
            assertEquals(listOf("从"), IdsLookup.lookup("I人人", second!!.index))
            // 失效后重载。
            IdsIndex.invalidate()
            val third = IdsIndex.getOrLoad(tmp)
            assertTrue(third != null && third !== second)
        } finally {
            IdsIndex.invalidate()
            tmp.deleteRecursively()
        }
    }

    @Test fun corruptFileReturnsNull() {
        val tmp = Files.createTempDirectory("ids-index-test").toFile()
        try {
            IdsIndex.invalidate()
            val dir = IdsDataManager.dataDir(tmp)
            IdsDataManager.liveFile(dir).writeText("not ids at all\n", Charsets.UTF_8)
            assertNull(IdsIndex.getOrLoad(tmp))
        } finally {
            IdsIndex.invalidate()
            tmp.deleteRecursively()
        }
    }
}
