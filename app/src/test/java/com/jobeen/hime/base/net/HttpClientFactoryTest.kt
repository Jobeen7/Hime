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

    @Test
    fun noRedirectsClient_isSharedInstance() {
        // G2-N-P3-B：工厂给共享 built 实例，每次请求不再现建客户端
        // （每建一个客户端就多一套连接池＋线程池）。
        assertTrue(HttpClientFactory.noRedirectsClient === HttpClientFactory.noRedirectsClient)
    }

    @Test
    fun noRedirectsClient_newBuilderSharesPoolAndKeepsPolicy() {
        // 对照 square/okhttp KDoc：shared 实例经 newBuilder() 定制，
        // 仍共享同一连接池；重定向口径不变。
        val derived = HttpClientFactory.noRedirectsClient.newBuilder()
            .connectTimeout(5_000, java.util.concurrent.TimeUnit.MILLISECONDS)
            .build()
        assertTrue(derived.connectionPool === HttpClientFactory.noRedirectsClient.connectionPool)
        assertFalse(derived.followRedirects)
        assertFalse(derived.followSslRedirects)
    }
}
