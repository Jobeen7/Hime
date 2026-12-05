// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.base.net

import com.jobeen.hime.base.speech.cloud.OkHttpNetworkTransport
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 客户端工厂重定向预设回归守门：预设只改重定向开关，
 * 超时仍由各调用方自定；改动任一开关即失败。
 */
class HttpClientFactoryTest {

    @Test
    fun builder_keepsOkHttpDefaults() {
        val client = HttpClientFactory.builder().build()
        assertTrue(client.followRedirects)
        assertTrue(client.followSslRedirects)
    }

    @Test
    fun noSslDowngrade_bansOnlyDowngradeRedirects() {
        val client = HttpClientFactory.noSslDowngrade().build()
        assertTrue(client.followRedirects)
        assertFalse(client.followSslRedirects)
    }

    @Test
    fun noRedirects_bansAllRedirects() {
        val client = HttpClientFactory.noRedirects().build()
        assertFalse(client.followRedirects)
        assertFalse(client.followSslRedirects)
    }

    @Test
    fun networkShimDefaultClient_bansAllRedirects() {
        // G1-A：只验初始 URL 的检查配禁跟随才够用。
        val client = OkHttpNetworkTransport.defaultClient()
        assertFalse(client.followRedirects)
        assertFalse(client.followSslRedirects)
    }
}
