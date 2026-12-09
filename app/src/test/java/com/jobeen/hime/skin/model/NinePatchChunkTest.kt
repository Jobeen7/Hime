package com.jobeen.hime.skin.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 点九 chunk 解析（§3.1-23）：Android npTc 格式（AOSP Res_png_9patch
 * 布局：wasDeserialized、numXDivs、numYDivs、numColors、xDivs[]、
 * yDivs[]、colors[]、padding 左／右／上／下；int32 小端）。
 * 纯层核对；RED 先行，GREEN 在 SkinImageDescriptor.kt 落。
 */
class NinePatchChunkTest {

    /** 小端 int32 写入（与 aapt 写 chunk 同字节序）。 */
    private fun putIntLE(out: MutableList<Byte>, value: Int) {
        out += (value and 0xFF).toByte()
        out += ((value ushr 8) and 0xFF).toByte()
        out += ((value ushr 16) and 0xFF).toByte()
        out += ((value ushr 24) and 0xFF).toByte()
    }

    /**
     * 造一个合法 chunk：100x100 图，横向拉伸段 [10, 90]、纵向 [20, 80]，
     * 内容区内边距左 12／右 14／上 22／下 24。
     */
    private fun validChunkBytes(withPadding: Boolean = true): ByteArray {
        val out = mutableListOf<Byte>()
        out += 1 // wasDeserialized
        out += 2 // numXDivs
        out += 2 // numYDivs
        out += 9 // numColors = (2+1)*(2+1)
        putIntLE(out, 10)
        putIntLE(out, 90)
        putIntLE(out, 20)
        putIntLE(out, 80)
        repeat(9) { putIntLE(out, 0) }
        if (withPadding) {
            putIntLE(out, 12)
            putIntLE(out, 14)
            putIntLE(out, 22)
            putIntLE(out, 24)
        }
        return out.toByteArray()
    }

    /** 最小 PNG：签名 + IHDR + npTc + IEND（CRC 不校验，填 0）。 */
    private fun pngWithChunk(payload: ByteArray?): ByteArray {
        val out = mutableListOf<Byte>()
        out += byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
        ).toList()
        fun chunk(type: String, data: ByteArray) {
            val len = data.size
            out += (len ushr 24).toByte()
            out += ((len ushr 16) and 0xFF).toByte()
            out += ((len ushr 8) and 0xFF).toByte()
            out += (len and 0xFF).toByte()
            out += type.toByteArray(Charsets.US_ASCII).toList()
            out += data.toList()
            repeat(4) { out += 0 }
        }
        chunk("IHDR", ByteArray(13) { 0 })
        if (payload != null) chunk("npTc", payload)
        chunk("IEND", ByteArray(0))
        return out.toByteArray()
    }

    @Test
    fun parse_validChunkReadsDivsColorsAndPadding() {
        val chunk = parseNinePatchChunk(validChunkBytes())
        assertEquals(listOf(10, 90), chunk?.xDivs)
        assertEquals(listOf(20, 80), chunk?.yDivs)
        assertEquals(9, chunk?.colors?.size)
        assertEquals(SpriteInsets(left = 12, top = 22, right = 14, bottom = 24), chunk?.padding)
    }

    @Test
    fun parse_chunkWithoutTrailingPaddingDefaultsToZero() {
        val chunk = parseNinePatchChunk(validChunkBytes(withPadding = false))
        assertEquals(listOf(10, 90), chunk?.xDivs)
        assertEquals(SpriteInsets.ZERO, chunk?.padding)
    }

    @Test
    fun parse_notDeserializedIsNull() {
        val bytes = validChunkBytes()
        bytes[0] = 0
        assertNull(parseNinePatchChunk(bytes))
    }

    @Test
    fun parse_truncatedIsNull() {
        // 只留头 4 字节 + 半个 xDiv。
        assertNull(parseNinePatchChunk(validChunkBytes().copyOf(6)))
        assertNull(parseNinePatchChunk(ByteArray(0)))
        assertNull(parseNinePatchChunk(ByteArray(3) { 1 }))
    }

    @Test
    fun parse_oddDivCountIsNull() {
        val out = mutableListOf<Byte>()
        out += 1
        out += 3 // numXDivs 奇数：不成对
        out += 0
        out += 0
        assertNull(parseNinePatchChunk(out.toByteArray()))
    }

    @Test
    fun parse_unsortedOrDuplicateOrNegativeDivsAreNull() {
        fun chunkWith(xDivs: List<Int>): ByteArray {
            val out = mutableListOf<Byte>()
            out += 1
            out += xDivs.size.toByte()
            out += 0
            out += 0
            xDivs.forEach { putIntLE(out, it) }
            return out.toByteArray()
        }
        assertNull(parseNinePatchChunk(chunkWith(listOf(90, 10))))
        assertNull(parseNinePatchChunk(chunkWith(listOf(10, 10))))
        assertNull(parseNinePatchChunk(chunkWith(listOf(-1, 10))))
    }

    @Test
    fun parse_negativePaddingIsNull() {
        val bytes = validChunkBytes()
        // padding left 在最后 16 字节之首，改成 -1（0xFF * 4）。
        val at = bytes.size - 16
        for (i in 0 until 4) bytes[at + i] = 0xFF.toByte()
        assertNull(parseNinePatchChunk(bytes))
    }

    @Test
    fun caps_comeFromFirstAndLastDivs() {
        val chunk = parseNinePatchChunk(validChunkBytes())!!
        // 左 = 首个 xDiv，右 = 宽 - 末个 xDiv；上／下同理。
        assertEquals(SpriteInsets(left = 10, top = 20, right = 10, bottom = 20), chunk.toCapInsets(100, 100))
    }

    @Test
    fun caps_noDivsIsZeroAndOutOfRangeDivIsNull() {
        val out = mutableListOf<Byte>()
        out += 1
        out += 0
        out += 0
        out += 0
        val noDivs = parseNinePatchChunk(out.toByteArray())!!
        assertEquals(SpriteInsets.ZERO, noDivs.toCapInsets(100, 100))

        val chunk = parseNinePatchChunk(validChunkBytes())!!
        assertNull(chunk.toCapInsets(50, 100)) // xDiv 90 超出宽 50
        assertNull(chunk.toCapInsets(100, 50)) // yDiv 80 超出高 50
        assertNull(chunk.toCapInsets(0, 100))
    }

    @Test
    fun contentRect_comesFromPadding() {
        val chunk = parseNinePatchChunk(validChunkBytes())!!
        // 左 12／上 22／右 14／下 24 → (12, 22, 74, 54)。
        assertEquals(SpriteRect(12, 22, 74, 54), chunk.contentRect(100, 100))
        val noPadding = parseNinePatchChunk(validChunkBytes(withPadding = false))!!
        assertEquals(SpriteRect(0, 0, 100, 100), noPadding.contentRect(100, 100))
    }

    @Test
    fun contentRect_paddingCoveringWholeImageIsNull() {
        val chunk = parseNinePatchChunk(validChunkBytes())!!
        assertNull(chunk.contentRect(20, 100)) // 左右内边距 12+14 >= 20
        assertNull(chunk.contentRect(100, 40)) // 上下内边距 22+24 >= 40
    }

    @Test
    fun findChunk_locatesNpTcInPng() {
        val payload = validChunkBytes()
        val found = findNinePatchChunk(pngWithChunk(payload))
        assertEquals(payload.toList(), found?.toList())
    }

    @Test
    fun findChunk_nonPngOrNoChunkIsNull() {
        assertNull(findNinePatchChunk(ByteArray(0)))
        assertNull(findNinePatchChunk("not a png".toByteArray(Charsets.US_ASCII)))
        assertNull(findNinePatchChunk(pngWithChunk(null)))
        // 截断在 npTc 数据中间（谎报长度超出剩余字节）→ null，不越界读。
        // PNG 布局：签名 8 + IHDR 25 + npTc 头 8，数据 72 字节；
        // 截到第 71 字节正落在 npTc 数据内。
        val png = pngWithChunk(validChunkBytes())
        assertNull(findNinePatchChunk(png.copyOf(71)))
    }

    @Test
    fun limits_side2048And16MiBAreTheCeiling() {
        assertTrue(isWithinNinePatchLimits(100L, 2048, 2048))
        assertTrue(isWithinNinePatchLimits(16L * 1024 * 1024, 100, 100))
        assertFalse(isWithinNinePatchLimits(100L, 2049, 100))
        assertFalse(isWithinNinePatchLimits(100L, 100, 2049))
        assertFalse(isWithinNinePatchLimits(16L * 1024 * 1024 + 1, 100, 100))
        assertFalse(isWithinNinePatchLimits(100L, 0, 100))
        assertFalse(isWithinNinePatchLimits(100L, 100, -1))
        assertEquals(2048, NINE_PATCH_MAX_SIDE_PX)
        assertEquals(16 * 1024 * 1024, NINE_PATCH_MAX_BYTES)
    }

    @Test
    fun parsePng_appliesLimitsAndValidatesDivsAgainstDimensions() {
        val png = pngWithChunk(validChunkBytes())
        assertEquals(
            parseNinePatchChunk(validChunkBytes()),
            parseNinePatchPng(png, 100, 100),
        )
        // 图只有 50 宽，xDiv 90 越界 → null。
        assertNull(parseNinePatchPng(png, 50, 100))
        // 超限边长 → null，不解析。
        assertNull(parseNinePatchPng(png, 2049, 100))
    }

    @Test
    fun contentRectPx_mapsSourcePaddingIntoViewPixels() {
        val chunk = parseNinePatchChunk(validChunkBytes())!!
        // 源 100x100、内容区 (12,22,74,54)；键面 200x50 → x2、y0.5。
        val rect = chunk.contentRectPx(100, 100, 200f, 50f)
        assertEquals(ContentModeRect(24f, 11f, 172f, 38f), rect)
        val noPadding = parseNinePatchChunk(validChunkBytes(withPadding = false))!!
        assertEquals(ContentModeRect(0f, 0f, 200f, 50f), noPadding.contentRectPx(100, 100, 200f, 50f))
        assertNull(chunk.contentRectPx(20, 100, 200f, 50f))
        assertNull(chunk.contentRectPx(100, 100, 0f, 50f))
    }
}
