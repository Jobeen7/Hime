// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.clipboard.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipSyncProtocolTest {
    private fun itm(id: String, text: String, v: Int = 1, kind: ClipKind = ClipKind.TEXT, uri: String = "") = ClipSyncItem(id, kind, text, uri, "dev", v)
    @Test fun deniedSuffix() { assertNull(ClipSyncProtocol.filter(itm("a", "x", kind = ClipKind.FILE, uri = "f.apk"))) }
    @Test fun trunc() { assertEquals(3000, ClipSyncProtocol.filter(itm("a", "x".repeat(3000)))!!.text.length); assertEquals(100_000, ClipSyncProtocol.filter(itm("a", "x".repeat(120_000)))!!.text.length) }
    @Test fun code() { assertEquals("123456", ClipSyncProtocol.extractCode("您的验证码是 123456，请勿泄露")); assertNull(ClipSyncProtocol.extractCode("no code")) }
    @Test fun diff() { val d = ClipSyncProtocol.diff(listOf(itm("a", "old")), listOf(itm("a", "new"), itm("b", "hi"))); assertEquals(1, d.size); assertEquals("b", d.first().id) }
    @Test fun tabs() { assertTrue(ClipSyncProtocol.visibleIn(ClipTab.ALL, itm("a", "x"), true)); assertEquals(ClipTab.OTHER_DEVICE, ClipSyncProtocol.tabOf(itm("a", "x"), false)) }
    @Test fun favoriteTab() {
        val fav = ClipSyncItem("f", ClipKind.TEXT, "x", "", "dev", 1, isFavorite = true)
        val plain = ClipSyncItem("p", ClipKind.TEXT, "x", "", "dev", 1, isFavorite = false)
        assertTrue(ClipSyncProtocol.visibleIn(ClipTab.FAVORITE, fav, true))
        assertTrue(!ClipSyncProtocol.visibleIn(ClipTab.FAVORITE, plain, true))
        // 收藏与类型／来源正交：收藏图片在「图片文件」下也可见。
        val favImg = ClipSyncItem("i", ClipKind.IMAGE, "pic", "/a.png", "dev", 1, isFavorite = true)
        assertTrue(ClipSyncProtocol.visibleIn(ClipTab.IMAGE_FILE, favImg, true))
        assertTrue(ClipSyncProtocol.visibleIn(ClipTab.FAVORITE, favImg, true))
        assertEquals(ClipTab.IMAGE_FILE, ClipSyncProtocol.tabOf(favImg, true))
    }
    @Test fun groupIdPassthrough() {
        val grouped = ClipSyncItem("g", ClipKind.TEXT, "x", "", "dev", 1, groupId = 7L)
        assertEquals(7L, grouped.groupId)
        assertEquals("excluded_group:7", ClipSyncFilter.rejectReason(grouped, ClipSyncFilterRules(excludedGroupIds = setOf(7L))))
    }
}
