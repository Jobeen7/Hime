// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.base.util

import kotlinx.serialization.json.Json

/**
 * 共享的宽容 JSON 解码器：未知键一律忽略，服务端/包格式演进不炸旧版。
 *
 * 原先各处 `Json { ignoreUnknownKeys = true }` 各建一份（20 余处），
 * 同文件甚至建两份；新代码直接用这里的单例，旧处随手边改动逐步收敛。
 */
object JsonUtil {

    /** 未知键忽略的共享实例（线程安全，可跨处复用）。 */
    val lenient: Json = Json { ignoreUnknownKeys = true }
}
