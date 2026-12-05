// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime

import com.jobeen.hime.base.net.CleartextPrefs
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 明文总开关的判定口径（G1 P1-G / G4 P2-7）：默认禁、显式 opt-in 才放行。
 * 只测纯函数 [CleartextPrefs.httpAllowed]；开关本身的默认值 false 与
 * 持久化走 SharedPreferences，JVM 单测无 Robolectric，不由本文件证明
 * （默认值见 CleartextPrefs.allowCleartext 的 getBoolean 缺省值）。
 */
class CleartextPrefsTest {

    @Test
    fun httpBlocked_whenSwitchOff() {
        assertFalse(CleartextPrefs.httpAllowed("http://192.168.1.10/dav", false))
    }

    @Test
    fun httpAllowed_whenSwitchOn() {
        assertTrue(CleartextPrefs.httpAllowed("http://192.168.1.10/dav", true))
    }

    @Test
    fun httpsAlwaysAllowed() {
        assertTrue(CleartextPrefs.httpAllowed("https://dav.example.com/dav", false))
        assertTrue(CleartextPrefs.httpAllowed("https://dav.example.com/dav", true))
    }

    @Test
    fun httpPrefixIsCaseSensitive_likeGate() {
        // 与 WebDavSync.checkConfigured() 的 startsWith 同口径：大写 HTTP
        // 不走明文分支（前置校验已要求小写 http:// 或 https:// 开头，
        // 大写地址在外层即被拒绝，不会落到本判定）。
        assertTrue(CleartextPrefs.httpAllowed("HTTP://192.168.1.10/dav", false))
    }
}
