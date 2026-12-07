/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 */
package com.jobeen.hime.skin.icon

import android.content.res.Resources
import androidx.annotation.StringRes
import com.jobeen.hime.R
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * 图标主题诊断异常（第七遍 G3-P2-3）：只存 strings.xml 模板 id＋参数，
 * 由展示方按当前语言解析；[message] 仅供日志，不直接展示。
 */
class IconThemeDiagException(@StringRes val template: Int, val args: List<Any> = emptyList()) :
    IllegalArgumentException("IconThemeDiagException(template=$template, args=$args)") {
    fun format(resources: Resources): String =
        resources.getString(template, *args.toTypedArray())
}

/**
 * 图标主题二维码编解码（C25，B1.6）。
 *
 * 由参考实现的 IconThemeQrTransferCodec 移植并按 Hime 口径改写：
 * - 载荷仍为 `{schema, iconTheme}` 信封，schema 校验不变；
 * - 不用分块／压缩传输：Hime 没有 xz 依赖，且图标主题载荷很小
 *   （名 + 桌面 slug + 若干短映射，通常 < 2KB），单张二维码
 *   即可承载；沿用 Hime 既有单码口径（ThemeCode `IMEKBTHEME:`），
 *   前缀 `HIMEICONTHEME:` + 信封 JSON 即为码文。
 * - 兼容旧版裸主题 JSON（无前缀、无 schema 的 HimeIconTheme
 *   文档），与参考导入器的 legacy 分支同口径。
 * 解码失败一律抛 [IconThemeDiagException]（模板 id＋参数），
 * 调用方据此诚实报错，绝不静默回落。
 */
object IconThemeQrCodec {
    const val SCHEMA = "hime-icon-theme-qr-v1"
    const val PREFIX = "HIMEICONTHEME:"

    // isLenient 保留，不收敛为 JsonUtil.lenient：解码对象是扫码/粘贴来的外部文本，
    // 宽松解析（无引号键、尾随逗号等）是兼容口径；编码侧不受 isLenient 影响。
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    @OptIn(ExperimentalSerializationApi::class)
    @Serializable
    private data class IconThemeSharePayload(
        @kotlinx.serialization.EncodeDefault(kotlinx.serialization.EncodeDefault.Mode.ALWAYS)
        val schema: String = SCHEMA,
        val iconTheme: HimeIconTheme,
    )

    fun encode(theme: HimeIconTheme): String {
        val payload = IconThemeSharePayload(iconTheme = theme.normalized())
        return PREFIX + json.encodeToString(payload)
    }

    fun decode(raw: String): HimeIconTheme {
        val text = raw.trim()
        if (text.isEmpty()) throw IconThemeDiagException(R.string.icon_theme_qr_empty)
        val body = when {
            text.startsWith(PREFIX) -> text.removePrefix(PREFIX)
            text.startsWith("IMEKBTHEME:") -> throw IconThemeDiagException(R.string.icon_theme_qr_theme_code)
            text.startsWith("HIME") && text.contains(":") ->
                throw IconThemeDiagException(R.string.icon_theme_qr_wrong_type)
            else -> text
        }
        if (body.isBlank()) throw IconThemeDiagException(R.string.icon_theme_qr_empty)
        return decodeJson(body)
    }

    fun decodeJson(raw: String): HimeIconTheme {
        val text = raw.trim()
        return try {
            if (detectSchema(text) == null) {
                json.decodeFromString<HimeIconTheme>(text)
            } else {
                val payload = json.decodeFromString(IconThemeSharePayload.serializer(), text)
                if (payload.schema != SCHEMA) {
                    throw IconThemeDiagException(
                        R.string.icon_theme_qr_unsupported_schema,
                        listOf(payload.schema),
                    )
                }
                payload.iconTheme
            }
        } catch (e: IconThemeDiagException) {
            throw e
        } catch (e: Exception) {
            throw IconThemeDiagException(R.string.icon_theme_qr_unparsable, listOf(e.message.orEmpty()))
        }
    }

    fun detectSchema(raw: String): String? =
        runCatching {
            json.parseToJsonElement(raw).jsonObject["schema"]?.jsonPrimitive?.content
        }.getOrNull()
}
