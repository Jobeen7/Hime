// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.base.net

import okhttp3.OkHttpClient

/**
 * OkHttp 客户端集中工厂：全库各自建客户端改为走这里，重定向
 * 口径只在三处命名预设里定，不再各处散写；超时仍由调用方自定。
 *
 * - [builder]：无重定向口径；仅用于已有自家降级守卫的调用方
 *   （剪贴板同步的网络拦截器）。
 * - [noSslDowngrade]：禁 https→http 降级跟随，https→https 与
 *   http→http 仍跟随；固定地址下载类客户端的口径。
 * - [noRedirects]：禁一切跟随；只验初始 URL 的检查类客户端
 *   的口径（跟随后初始 URL 的校验即失效）。
 *
 * 共享 built 实例（G2-N-P3-B）：对照 square/okhttp 官方 KDoc
 * “OkHttpClients should be shared…each client holds its own
 * connection pool and thread pools”、“customize a shared
 * OkHttpClient instance with newBuilder()”——每次请求现建客户端
 * 等于每请求新建一套连接池＋线程池。[noRedirectsClient] 是禁跟随
 * 口径的共享实例；调用方经 `newBuilder()` 派生定超时，仍共享
 * 同一连接池。字段级一次 build 的调用方不动。
 */
object HttpClientFactory {
    fun builder(): OkHttpClient.Builder = OkHttpClient.Builder()

    fun noSslDowngrade(): OkHttpClient.Builder =
        OkHttpClient.Builder().followSslRedirects(false)

    fun noRedirects(): OkHttpClient.Builder =
        OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)

    /** 禁一切跟随的共享客户端（见本文件 KDoc）。 */
    val noRedirectsClient: OkHttpClient by lazy { noRedirects().build() }
}
