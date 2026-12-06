// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.clipboard.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** F13 同步过滤规则：体积／后缀／长度＋分组排除＋敏感内容（推送侧）。 */
class ClipSyncFilterTest {

    private fun item(
        id: String = "a",
        text: String = "hello",
        kind: ClipKind = ClipKind.TEXT,
        uri: String = "",
        groupId: Long = 0L,
        sizeBytes: Long = 0L,
    ) = ClipSyncItem(id, kind, text, uri, "", 0, false, groupId, sizeBytes)

    private val rules = ClipSyncFilterRules()

    @Test
    fun plainText_passes() {
        assertNull(ClipSyncFilter.rejectReason(item(), rules))
    }

    @Test
    fun blankId_rejected() {
        assertEquals("blank_id", ClipSyncFilter.rejectReason(item(id = ""), rules))
    }

    @Test
    fun blockedExtension_rejected() {
        val apk = item(kind = ClipKind.FILE, uri = "/sdcard/x.apk")
        assertEquals("blocked_extension:apk", ClipSyncFilter.rejectReason(apk, rules))
        val png = item(kind = ClipKind.IMAGE, uri = "/sdcard/x.png")
        assertNull(ClipSyncFilter.rejectReason(png, rules))
    }

    @Test
    fun overSize_rejected() {
        val big = item(text = "x".repeat(9 * 1024 * 1024))
        assertTrue(ClipSyncFilter.rejectReason(big, rules)!!.startsWith("over_size:"))
    }

    @Test
    fun fileSize_usesDeclaredSizeBytes_notText() {
        // P3-1：文件/图片的 text 只是显示名，体积须按声明字节数算。
        // 显示名只有几字节、声明 9 MiB 时必须拒。
        val big = item(kind = ClipKind.FILE, text = "x.png", uri = "/sdcard/x.png", sizeBytes = 9L * 1024 * 1024)
        assertTrue(ClipSyncFilter.rejectReason(big, rules)!!.startsWith("over_size:"))
        val small = item(kind = ClipKind.IMAGE, text = "y.png", uri = "/sdcard/y.png", sizeBytes = 1024)
        assertNull(ClipSyncFilter.rejectReason(small, rules))
    }

    @Test
    fun fileSize_unknownSize_doesNotMeasureText() {
        // 未声明体积时不拿显示名文本字节冒充体积：短名文件不误拒。
        val unknown = item(kind = ClipKind.FILE, text = "short.png", uri = "/sdcard/short.png", sizeBytes = 0)
        assertNull(ClipSyncFilter.rejectReason(unknown, rules))
    }

    @Test
    fun tooLongText_rejected() {
        val long = item(text = "x".repeat(100_001))
        assertEquals("too_long:100001", ClipSyncFilter.rejectReason(long, rules))
    }

    @Test
    fun excludedGroup_rejected() {
        val grouped = rules.copy(excludedGroupIds = setOf(7L))
        assertEquals("excluded_group:7", ClipSyncFilter.rejectReason(item(groupId = 7L), grouped))
        assertNull(ClipSyncFilter.rejectReason(item(groupId = 8L), grouped))
        assertNull(ClipSyncFilter.rejectReason(item(groupId = 0L), grouped))
    }

    @Test
    fun sensitive_labeledCredential_rejectedOnPushOnly() {
        val zh = item(text = "我的密码：hunter2，别告诉别人")
        val en = item(text = "api-key: sk-live-123456")
        assertEquals("sensitive", ClipSyncFilter.rejectReason(zh, rules, checkSensitive = true))
        assertEquals("sensitive", ClipSyncFilter.rejectReason(en, rules, checkSensitive = true))
        // 拉取侧不以敏感规则拦截（自己的数据回家）。
        assertNull(ClipSyncFilter.rejectReason(zh, rules, checkSensitive = false))
        assertNull(ClipSyncFilter.rejectReason(zh, rules))
    }

    @Test
    fun sensitive_bankCard_rejected() {
        val card = item(text = "卡号 6222 0212 3456 7890 请查收")
        assertEquals("sensitive", ClipSyncFilter.rejectReason(card, rules, checkSensitive = true))
        // 验证码 4–6 位与订单号不在此列。
        assertNull(ClipSyncFilter.rejectReason(item(text = "验证码 123456"), rules, checkSensitive = true))
        assertNull(ClipSyncFilter.rejectReason(item(text = "订单号 20261202123456"), rules, checkSensitive = true))
    }

    @Test
    fun sensitive_pemHeader_rejected() {
        val pem = item(text = "-----BEGIN PRIVATE KEY-----\nMIIEvgIBADANBgkqhkiG9w0BAQEFAASC")
        assertEquals("sensitive", ClipSyncFilter.rejectReason(pem, rules, checkSensitive = true))
    }

    @Test
    fun sensitive_discussionWithoutValue_passes() {
        // 只提“密码”二字、无标注＋值，不拦截（不猜正文语义）。
        assertNull(ClipSyncFilter.rejectReason(item(text = "密码忘了怎么办"), rules, checkSensitive = true))
        assertFalse(ClipSyncFilter.isSensitiveText("请把密码发我"))
        assertTrue(ClipSyncFilter.isSensitiveText("密码：123456"))
    }

    @Test
    fun applyRules_countsRejected() {
        val out = ClipSyncFilter.applyRules(
            listOf(item(id = "ok"), item(id = "bad", groupId = 3L)),
            rules.copy(excludedGroupIds = setOf(3L)),
        )
        assertEquals(listOf("ok"), out.accepted.map { it.id })
        assertEquals(listOf("bad"), out.rejected.map { it.id })
    }
}
