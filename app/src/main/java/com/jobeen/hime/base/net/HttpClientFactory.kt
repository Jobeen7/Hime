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
 */
object HttpClientFactory {
    fun builder(): OkHttpClient.Builder = OkHttpClient.Builder()

    fun noSslDowngrade(): OkHttpClient.Builder =
        OkHttpClient.Builder().followSslRedirects(false)

    fun noRedirects(): OkHttpClient.Builder =
        OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
}
