// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * P2-7：IDS 重定向每跳重验 https + 白名单（纯函数，不联网）。
 * 原始 URL 合规时重定向目标仍可跳到白名单外主机甚至 http，
 * 旧实现只验原始 URL，等同放行任意目标。
 */
class IdsSyncRedirectTest {

    private val base = "https://raw.githubusercontent.com/Carlson24/librime-ids-reverse/master/data/ids_lv1.txt"

    @Test
    fun resolveRedirect_relativeStaysOnSameHost() {
        assertEquals(
            "https://raw.githubusercontent.com/Carlson24/librime-ids-reverse/master/data/other.txt",
            IdsSync.resolveRedirect(base, "other.txt"),
        )
        assertEquals(
            "https://raw.githubusercontent.com/other.txt",
            IdsSync.resolveRedirect(base, "/other.txt"),
        )
    }

    @Test
    fun resolveRedirect_absoluteWhitelistedHostAllowed() {
        assertEquals(
            "https://objects.githubusercontent.com/x/y.txt",
            IdsSync.resolveRedirect(base, "https://objects.githubusercontent.com/x/y.txt"),
        )
    }

    @Test
    fun resolveRedirect_offWhitelistRejected() {
        assertNull(
            IdsSync.resolveRedirect(base, "https://evil.example.com/x.txt"),
        )
    }

    @Test
    fun resolveRedirect_httpDowngradeRejected() {
        assertNull(
            IdsSync.resolveRedirect(base, "http://raw.githubusercontent.com/x.txt"),
        )
    }

    @Test
    fun resolveRedirect_blankOrGarbageRejected() {
        assertNull(IdsSync.resolveRedirect(base, ""))
        // 非 https scheme（如 ftp）即使主机可解析也不放行。
        assertNull(IdsSync.resolveRedirect(base, "ftp://evil.example.com/x"))
        // 无法解析的 Location 直接拒绝。
        assertNull(IdsSync.resolveRedirect(base, "http://[::1"))
    }
}
