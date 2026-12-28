// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.base.util

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * 共享的宽容 JSON 解码器：未知键一律忽略，服务端/包格式演进不炸旧版。
 *
 * 原先各处 `Json { ignoreUnknownKeys = true }` 各建一份（20 余处），
 * 同文件甚至建两份；新代码直接用这里的单例，旧处随手边改动逐步收敛。
 * （第六遍 w6-g2b C7：main 树 24 处已收敛到这里的 4 个实例；配置
 * 不同的 4 处保留本地实例，见各文件 KDoc：ClipSyncWire 传输口径、
 * CrossDeviceJson/ShuangpinHints 的 2 空格缩进、IconThemeQrCodec 的
 * isLenient 外部文本容忍。）
 */
object JsonUtil {

    /** 未知键忽略的共享实例（线程安全，可跨处复用）。 */
    val lenient: Json = Json { ignoreUnknownKeys = true }

    /**
     * 未知键忽略＋美化写出（默认 4 空格缩进）。
     * 共享方：ThemeStore、SkinCatalog、IconThemeStore（pack 版目录文件），
     * 三处都以同一格式读＋写同一类落盘文件。
     */
    val lenientPretty: Json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
    }

    /** 仅美化写出的共享实例（只编码，不解码）。共享方：AssistantUnifiedDiff。 */
    val pretty: Json = Json { prettyPrint = true }

    /** 皮肤系统落盘口径：未知键忽略＋写出默认值。 */
    val lenientEncodeDefaults: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    /** 皮肤系统落盘口径：写出默认值（严格键）。 */
    val encodeDefaults: Json = Json { encodeDefaults = true }

    /** 皮肤系统落盘口径：未知键忽略＋美化＋不写默认值。 */
    val lenientPrettyNoDefaults: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
        prettyPrint = true
    }

    /** 皮肤系统落盘口径：未知键忽略＋美化＋写出默认值。 */
    val lenientPrettyEncodeDefaults: Json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
    }
}

/**
 * M-F1 安全取型：kotlinx 的 `.jsonPrimitive`／`.jsonArray`／`.jsonObject`
 * 在节点类型不符时抛 `IllegalArgumentException`；解码入口一律用这三个
 * 取型，错型字段返回 null（调用方记 issue／回落），不抛异常。
 */
fun JsonElement?.asSafePrimitive(): JsonPrimitive? = this as? JsonPrimitive
fun JsonElement?.asSafeArray(): JsonArray? = this as? JsonArray
fun JsonElement?.asSafeObject(): JsonObject? = this as? JsonObject
