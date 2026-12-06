// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.clipboard.sync

import java.io.IOException
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P3-6：剪贴板同步跨站重定向——同站跟随、跨站拒绝、降级拒绝。
 *
 * 直接测 [ClipSyncTransport.RedirectGuardInterceptor.checkRedirect]
 * （纯函数，不走真 socket）：网络拦截器伪造服务端走不通——
 * ConnectInterceptor 在网络拦截器之前就为跳转建连，跟随会去连真
 * socket（本轮红测实测 SocketTimeout），与 ClipCascade 的应用
 * 拦截器伪造不是一回事。
 */
class ClipSyncTransportRedirectTest {

    private fun checkRedirect(originalUrl: String, currentUrl: String) =
        ClipSyncTransport.RedirectGuardInterceptor.checkRedirect(
            originalUrl.toHttpUrl(),
            currentUrl.toHttpUrl(),
        )

    @Test
    fun crossHostRedirect_refused() {
        val error = assertThrows(IOException::class.java) {
            checkRedirect("https://a.example/start", "https://other.example/target")
        }
        assertTrue(error.message?.contains("cross-host") == true)
    }

    @Test
    fun sameHostRedirect_followed() {
        checkRedirect("https://a.example/start", "https://a.example/target")
    }

    @Test
    fun downgradeRedirect_stillRefused() {
        val error = assertThrows(IOException::class.java) {
            checkRedirect("https://a.example/start", "http://a.example/target")
        }
        assertTrue(error.message?.contains("HTTPS to HTTP") == true)
    }

    @Test
    fun sameHostHttpUpgrade_followed() {
        checkRedirect("http://a.example/start", "https://a.example/target")
    }

    @Test
    fun newClient_installsRedirectGuard() {
        assertTrue(
            ClipSyncTransport.newClient().networkInterceptors.any {
                it === ClipSyncTransport.RedirectGuardInterceptor
            },
        )
    }
}
