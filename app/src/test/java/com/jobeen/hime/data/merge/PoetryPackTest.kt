// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * E03 诗词提示词包读取（`.bwx` 格式，见 [PoetryPack]）。
 *
 * 夹具 `src/test/resources/poetry/test-poetry-pack.bwx` 由
 * `tools/poetry_pack.py` 从两条目（静夜思／水调歌头）编译：标题键 2、
 * 分句键 4、全文键 2，另 2 个去重键，共 10 键。
 */
class PoetryPackTest {

    private fun fixtureFile(): File {
        val url = javaClass.classLoader!!.getResource("poetry/test-poetry-pack.bwx")
            ?: throw AssertionError("找不到夹具 poetry/test-poetry-pack.bwx")
        return File(url.toURI())
    }

    @Test fun open_titleAndKeyCount() {
        PoetryPack.open(fixtureFile())!!.use { pack ->
            assertEquals("test-poetry-pack", pack.name)
            assertEquals("测试词包", pack.title)
            assertEquals(10, pack.keyCount)
        }
    }

    @Test fun lookup_titleKey_returnsFullPoem() {
        PoetryPack.open(fixtureFile())!!.use { pack ->
            val hits = pack.lookup("静夜思")
            assertEquals(1, hits.size)
            assertEquals(PoetryPack.TYPE_TITLE, hits[0].type)
            assertTrue(hits[0].text.startsWith("静夜思｜李白"))
            assertTrue(hits[0].text.contains("床前明月光"))
            assertTrue(hits[0].text.contains("低头思故乡"))
        }
    }

    @Test fun lookup_lineKey_returnsFullPoem() {
        PoetryPack.open(fixtureFile())!!.use { pack ->
            val hits = pack.lookup("床前明月光")
            assertEquals(1, hits.size)
            assertEquals(PoetryPack.TYPE_LINE, hits[0].type)
            assertTrue(hits[0].text.contains("举头望明月"))
            val other = pack.lookup("明月几时有")
            assertEquals(1, other.size)
            assertEquals(PoetryPack.TYPE_LINE, other[0].type)
            assertTrue(other[0].text.startsWith("水调歌头｜苏轼"))
        }
    }

    @Test fun lookup_fullTextKey_returnsTitle() {
        PoetryPack.open(fixtureFile())!!.use { pack ->
            val full = "静夜思｜李白床前明月光，疑是地上霜。举头望明月，低头思故乡。"
            val hits = pack.lookup(full)
            assertEquals(1, hits.size)
            assertEquals(PoetryPack.TYPE_FULL, hits[0].type)
            assertEquals("静夜思", hits[0].text)
        }
    }

    @Test fun lookup_missingOrEmpty_returnsEmpty() {
        PoetryPack.open(fixtureFile())!!.use { pack ->
            assertTrue(pack.lookup("不存在的诗").isEmpty())
            assertTrue(pack.lookup("").isEmpty())
        }
    }

    @Test fun open_badMagic_returnsNull() {
        val bad = File.createTempFile("poetry-bad", ".bwx")
        try {
            bad.writeBytes(ByteArray(64) { 'X'.code.toByte() })
            assertNull(PoetryPack.open(bad))
        } finally {
            bad.delete()
        }
    }

    @Test fun open_tooShort_returnsNull() {
        val bad = File.createTempFile("poetry-short", ".bwx")
        try {
            bad.writeBytes("BWX1".toByteArray(Charsets.US_ASCII))
            assertNull(PoetryPack.open(bad))
        } finally {
            bad.delete()
        }
    }

    @Test fun fnv1a32_matchesCompiler() {
        // 编译器 fnv1a32("静夜思") = 826662566（0x3145DEA6），
        // 与 tools/poetry_pack.py 同口径；哈希一变整包查表即错位。
        assertEquals(826662566, PoetryPack.fnv1a32("静夜思"))
        assertTrue(PoetryPack.fnv1a32("静夜思") != PoetryPack.fnv1a32("水调歌头"))
    }
}
