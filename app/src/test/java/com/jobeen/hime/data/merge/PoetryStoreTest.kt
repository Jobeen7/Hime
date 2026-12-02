// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** E03 诗词提示词包仓库（文件操作部分，不碰 Android Context）。 */
class PoetryStoreTest {

    private val dirs = mutableListOf<File>()

    @After fun tearDown() {
        PoetryStore.invalidate()
        dirs.forEach { it.deleteRecursively() }
        dirs.clear()
    }

    private fun dirWithFixture(): File {
        val dir = Files.createTempDirectory("poetry-store").toFile()
        dirs += dir
        val url = javaClass.classLoader!!.getResource("poetry/test-poetry-pack.bwx")
            ?: throw AssertionError("找不到夹具 poetry/test-poetry-pack.bwx")
        File(url.toURI()).copyTo(File(dir, "test-poetry-pack.bwx"))
        return dir
    }

    @Test fun builtinIds_areTenAscii() {
        assertEquals(10, PoetryStore.BUILTIN_IDS.size)
        assertEquals(10, PoetryStore.BUILTIN_IDS.toSet().size)
        assertTrue(PoetryStore.BUILTIN_IDS.all { it.matches(Regex("[a-z0-9]+")) })
        assertTrue(PoetryStore.BUILTIN_IDS.containsAll(listOf("mingju", "songci1000", "tangshi1000")))
    }

    @Test fun reloadFromDir_loadsFixtureAndQueries() {
        val dir = dirWithFixture()
        PoetryStore.reloadFromDir(dir)
        assertEquals(listOf("test-poetry-pack"), PoetryStore.packIds())
        assertEquals(listOf("测试词包"), PoetryStore.packTitles())
        assertTrue(PoetryStore.isLoaded())
        val hits = PoetryStore.query("静夜思")
        assertEquals(1, hits.size)
        assertEquals("test-poetry-pack", hits[0].packId)
        assertEquals("测试词包", hits[0].packTitle)
        assertEquals(PoetryPack.TYPE_TITLE, hits[0].type)
        assertTrue(hits[0].text.contains("低头思故乡"))
    }

    @Test fun query_disabledPack_returnsEmpty() {
        val dir = dirWithFixture()
        PoetryStore.reloadFromDir(dir)
        assertTrue(PoetryStore.query("静夜思") { false }.isEmpty())
        assertEquals(1, PoetryStore.query("静夜思") { true }.size)
    }

    @Test fun reloadFromDir_badPack_skipped() {
        val dir = dirWithFixture()
        File(dir, "bad.bwx").writeBytes(ByteArray(64) { 'X'.code.toByte() })
        PoetryStore.reloadFromDir(dir)
        assertEquals(listOf("test-poetry-pack"), PoetryStore.packIds())
    }

    @Test fun reloadFromDir_emptyDir_loadsNothing() {
        val dir = Files.createTempDirectory("poetry-empty").toFile()
        dirs += dir
        PoetryStore.reloadFromDir(dir)
        assertTrue(PoetryStore.packIds().isEmpty())
        assertTrue(PoetryStore.query("静夜思").isEmpty())
    }

    @Test fun sanitizeImportName_keepsAsciiBwxOnly() {
        assertEquals("tangshi1000.bwx", PoetryStore.sanitizeImportName("tangshi1000.bwx"))
        assertEquals("my-pack_1.bwx", PoetryStore.sanitizeImportName("my-pack_1.bwx"))
        assertEquals("pack.bwx", PoetryStore.sanitizeImportName("/sdcard/Download/pack.bwx"))
        assertNull(PoetryStore.sanitizeImportName("唐诗.bwx"))
        assertNull(PoetryStore.sanitizeImportName("pack.txt"))
        assertNull(PoetryStore.sanitizeImportName(".bwx"))
        assertNull(PoetryStore.sanitizeImportName(null))
        assertNull(PoetryStore.sanitizeImportName("  "))
    }

    @Test fun validatePack_fixtureOkBadNotOk() {
        val dir = dirWithFixture()
        assertTrue(PoetryStore.validatePack(File(dir, "test-poetry-pack.bwx")))
        val bad = File(dir, "bad.bwx")
        bad.writeBytes(ByteArray(64) { 'X'.code.toByte() })
        assertFalse(PoetryStore.validatePack(bad))
    }
}
