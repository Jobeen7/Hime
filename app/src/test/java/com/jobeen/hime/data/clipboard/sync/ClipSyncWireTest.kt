// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.clipboard.sync

import com.jobeen.hime.base.speech.cloud.JdkBase64Codec
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** F13 同步线缆格式：地址规范化、STOMP 帧、加解密、JSON 模型（纯函数）。 */
class ClipSyncWireTest {

    @Test
    fun normalizeServerAddress() {
        assertEquals("https://example.com", ClipSyncWire.normalizeServerAddress("example.com"))
        assertEquals("https://example.com:8443/x", ClipSyncWire.normalizeServerAddress("https://example.com:8443/x/"))
        assertEquals("https://example.com", ClipSyncWire.normalizeServerAddress("wss://example.com"))
        // 明文默认拒绝：ws:// 须显式放行才折成 http://。
        assertThrows(java.io.IOException::class.java) {
            ClipSyncWire.normalizeServerAddress("ws://example.com")
        }
        assertEquals(
            "http://example.com",
            ClipSyncWire.normalizeServerAddress("ws://example.com", allowPlaintext = true),
        )
    }

    @Test
    fun plaintextAddresses_rejectedByDefault_allowedWithOptIn() {
        // 判定：显式 http:// / ws://（大小写不敏感）是明文；https / wss / 裸 host 不是。
        assertTrue(ClipSyncWire.isPlaintextServerAddress("http://example.com"))
        assertTrue(ClipSyncWire.isPlaintextServerAddress("HTTP://example.com"))
        assertTrue(ClipSyncWire.isPlaintextServerAddress("ws://example.com"))
        assertTrue(ClipSyncWire.isPlaintextServerAddress("WS://example.com"))
        assertFalse(ClipSyncWire.isPlaintextServerAddress("https://example.com"))
        assertFalse(ClipSyncWire.isPlaintextServerAddress("wss://example.com"))
        assertFalse(ClipSyncWire.isPlaintextServerAddress("example.com"))
        // 默认拒绝：三后端地址入口都不放行明文。
        assertThrows(java.io.IOException::class.java) {
            ClipSyncWire.normalizeServerAddress("http://example.com")
        }
        assertThrows(java.io.IOException::class.java) {
            ClipSyncWire.syncClipboardJsonUrl("http://example.com")
        }
        assertThrows(java.io.IOException::class.java) {
            ClipSyncWire.oneClipUrl("ws://example.com", "/api/current")
        }
        assertThrows(java.io.IOException::class.java) {
            ClipSyncWire.clipCascadeWsUrl("http://example.com")
        }
        // 显式放行后三后端地址入口恢复原口径；加密地址不受开关影响。
        assertEquals(
            "http://example.com/SyncClipboard.json",
            ClipSyncWire.syncClipboardJsonUrl("http://example.com", allowPlaintext = true),
        )
        assertEquals(
            "http://example.com/api/current",
            ClipSyncWire.oneClipUrl("ws://example.com", "/api/current", allowPlaintext = true),
        )
        assertEquals(
            "ws://example.com/clipsocket",
            ClipSyncWire.clipCascadeWsUrl("http://example.com", allowPlaintext = true),
        )
        assertEquals(
            "https://example.com/SyncClipboard.json",
            ClipSyncWire.syncClipboardJsonUrl("https://example.com"),
        )
        assertEquals(
            "wss://example.com/clipsocket",
            ClipSyncWire.clipCascadeWsUrl("wss://example.com"),
        )
    }

    @Test
    fun syncClipboardUrls() {
        assertEquals(
            "https://example.com/SyncClipboard.json",
            ClipSyncWire.syncClipboardJsonUrl("example.com"),
        )
        assertEquals(
            "https://example.com/sub/SyncClipboard.json",
            ClipSyncWire.syncClipboardJsonUrl("https://example.com/sub/SyncClipboard.json"),
        )
        assertEquals("https://example.com/sub/", ClipSyncWire.syncClipboardBaseUrl("example.com/sub"))
        assertEquals("https://example.com/api/current", ClipSyncWire.oneClipUrl("example.com", "/api/current"))
        assertEquals("wss://example.com/clipsocket", ClipSyncWire.clipCascadeWsUrl("example.com"))
        assertEquals(
            "ws://example.com/clipsocket",
            ClipSyncWire.clipCascadeWsUrl("http://example.com", allowPlaintext = true),
        )
    }

    @Test
    fun stompRoundTrip() {
        val frame = ClipSyncWire.encodeStompFrame(
            "SEND",
            mapOf("destination" to "/app/cliptext", "content-length" to "5"),
            "hello",
        )
        val parsed = ClipSyncWire.parseStompFrame(frame)
        assertEquals("SEND", parsed!!.command)
        assertEquals("/app/cliptext", parsed.headers["destination"])
        assertEquals("hello", parsed.body)
    }

    @Test
    fun stompRejectsBadFrames() {
        assertNull(ClipSyncWire.parseStompFrame("garbage without blank line"))
        assertNull(ClipSyncWire.parseStompFrame("SEND\nbadheader\n\nbody\u0000"))
        val mismatch = ClipSyncWire.encodeStompFrame(
            "MESSAGE", mapOf("content-length" to "99"), "short",
        )
        assertNull(ClipSyncWire.parseStompFrame(mismatch))
    }

    @Test
    fun cryptoRoundTrip() {
        val key = ClipSyncWire.ClipCascadeCrypto.deriveKey("pw123", "salt-1", 100_000)
        val encrypted = ClipSyncWire.ClipCascadeCrypto.encrypt(
            key, """{"payload":"hi","type":"text"}""", JdkBase64Codec,
        )
        val plain = ClipSyncWire.ClipCascadeCrypto.decrypt(key, encrypted, JdkBase64Codec)
        assertEquals("""{"payload":"hi","type":"text"}""", plain)
        // 换密钥解不开。
        val other = ClipSyncWire.ClipCascadeCrypto.deriveKey("other", "salt-1", 100_000)
        runCatching { ClipSyncWire.ClipCascadeCrypto.decrypt(other, encrypted, JdkBase64Codec) }
            .onSuccess { throw AssertionError("decrypt with wrong key must fail") }
    }

    @Test
    fun deriveKey_deterministicAndSized() {
        val a = ClipSyncWire.ClipCascadeCrypto.deriveKey("pw", "s", 100_000)
        val b = ClipSyncWire.ClipCascadeCrypto.deriveKey("pw", "s", 100_000)
        assertEquals(a, b)
        assertEquals(32, (a as SecretKeySpec).encoded.size)
    }

    @Test
    fun deriveKey_roundsBelowMin_clampedToMin() {
        // P2-18：轮数下限收进函数内部（MIN_HASH_ROUNDS），不再只靠调用侧 clamp。
        val low = ClipSyncWire.ClipCascadeCrypto.deriveKey("pw", "s", 1) as SecretKeySpec
        val min = ClipSyncWire.ClipCascadeCrypto.deriveKey(
            "pw", "s", ClipSyncWire.ClipCascadeCrypto.MIN_HASH_ROUNDS,
        ) as SecretKeySpec
        assertTrue(min.encoded.contentEquals(low.encoded))
    }

    @Test
    fun fnv1aHex_stable() {
        val h1 = ClipSyncWire.fnv1aHex("hello".toByteArray(Charsets.UTF_8))
        assertEquals(h1, ClipSyncWire.fnv1aHex("hello".toByteArray(Charsets.UTF_8)))
        assertNotEquals(h1, ClipSyncWire.fnv1aHex("world".toByteArray(Charsets.UTF_8)))
        assertTrue(h1.matches(Regex("[0-9a-f]{8}")))
    }

    @Test
    fun sha256Hex16_isSha256Prefix() {
        // P3-2：本地 id/去重键改 SHA-256 前 16 字符（与修订令牌 buildRevision 同口径）。
        val h = ClipSyncWire.sha256Hex16("hello".toByteArray(Charsets.UTF_8))
        assertEquals(16, h.length)
        assertTrue(h.matches(Regex("[0-9a-f]{16}")))
        assertEquals(
            com.jobeen.hime.base.util.DigestUtil.sha256Hex("hello".toByteArray(Charsets.UTF_8)).take(16),
            h,
        )
        assertNotEquals(h, ClipSyncWire.sha256Hex16("world".toByteArray(Charsets.UTF_8)))
    }

    @Test
    fun parseStompFrame_oversizedByCharLength_returnsNull() {
        // P3-3：字符数已超上限时直接拒，不再先整转字节数组再查。
        assertNull(ClipSyncWire.parseStompFrame("x".repeat(9000), maxBodyBytes = 10))
        // 声明体长超上限同样拒（无 content-length 时体长只受总长约束，故此处带声明头）。
        assertNull(ClipSyncWire.parseStompFrame("MESSAGE\ncontent-length:5\n\nhello\u0000", maxBodyBytes = 2))
    }

    @Test
    fun mergeHistoryRecords_skipsDeletedDedupsAndTakesMaxModified() {
        val records = listOf(
            ClipSyncWire.SyncClipboardHistoryRecord(
                hash = "a1", text = "one", lastModified = "2026-12-03T10:00:00",
            ),
            ClipSyncWire.SyncClipboardHistoryRecord(
                hash = "a1", text = "one-dup", lastModified = "2026-12-03T11:00:00",
            ),
            ClipSyncWire.SyncClipboardHistoryRecord(
                hash = "b2", text = "gone", isDeleted = true,
                lastModified = "2026-12-03T12:00:00",
            ),
            ClipSyncWire.SyncClipboardHistoryRecord(
                hash = "", text = "same", lastModified = "2026-12-03T09:00:00",
            ),
            ClipSyncWire.SyncClipboardHistoryRecord(
                hash = "", text = "same", lastModified = "2026-12-03T09:30:00",
            ),
        )
        val merged = ClipSyncWire.mergeHistoryRecords(records)
        assertEquals(listOf("a1", "same"), merged.records.map { it.hash.ifEmpty { it.text } })
        assertEquals("2026-12-03T11:00:00", merged.maxLastModified)
    }

    @Test
    fun mergeHistoryRecords_emptyStaysEmpty() {
        val merged = ClipSyncWire.mergeHistoryRecords(emptyList())
        assertTrue(merged.records.isEmpty())
        assertNull(merged.maxLastModified)
    }

    @Test
    fun compareModified_mixedFormatsCompareByTimestamp() {
        // ISO 09:00 与 epoch 秒 10:00：字符串比会判 epoch 串更小（'1' < '2'），
        // 时间戳比才是 ISO 更小。1796292000 ＝ 2026-12-03T10:00:00Z。
        val isoNine = "2026-12-03T09:00:00Z"
        val epochTenSeconds = "1796292000"
        assertTrue(ClipSyncWire.compareModified(isoNine, epochTenSeconds) < 0)
        assertTrue(ClipSyncWire.compareModified(epochTenSeconds, isoNine) > 0)
        assertEquals(0, ClipSyncWire.compareModified(isoNine, isoNine))
        // 两边都解析不出时回落字符串比。
        assertTrue(ClipSyncWire.compareModified("b", "a") > 0)
    }

    @Test
    fun mergeHistoryRecords_mixedFormatsTakeLatestByTimestamp() {
        val records = listOf(
            ClipSyncWire.SyncClipboardHistoryRecord(
                hash = "a1", text = "old", lastModified = "2026-12-03T09:00:00Z",
            ),
            ClipSyncWire.SyncClipboardHistoryRecord(
                hash = "b2", text = "new", lastModified = "1796295600000",
            ),
        )
        val merged = ClipSyncWire.mergeHistoryRecords(records)
        // 1796295600000 ＝ 2026-12-03T11:00:00Z，比 ISO 09:00 晚；字符串比会误判反向。
        assertEquals("1796295600000", merged.maxLastModified)
    }

    @Test
    fun syncClipboardItemJson_roundTrip() {
        val item = ClipSyncWire.SyncClipboardItem(
            id = "1", type = "Text", text = "hi", hash = "abc",
            hasData = false, dataName = "", size = 2,
        )
        val json = ClipSyncWire.json.encodeToString(item)
        val back = ClipSyncWire.json.decodeFromString<ClipSyncWire.SyncClipboardItem>(json)
        assertEquals(item, back)
        // 服务端大小写字段名宽容解析。
        val alt = ClipSyncWire.json.decodeFromString<ClipSyncWire.SyncClipboardItem>(
            """{"id":"2","Type":"Image","Text":"pic","Hash":"h","HasData":true,"DataName":"a.png","Size":9}""",
        )
        assertEquals("Image", alt.type)
        assertTrue(alt.hasData)
    }
}
