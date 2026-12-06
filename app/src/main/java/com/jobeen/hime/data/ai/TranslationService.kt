// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.ai

import com.jobeen.hime.base.net.BoundedRead.bodyStringAtMost
import com.jobeen.hime.base.net.HttpClientFactory
import com.jobeen.hime.base.util.JsonUtil
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * F12 翻译服务：在线翻译（多服务商免 key 端点）＋离线翻译（Foxlet 引擎，
 * 短语手册为有限兜底）＋AI 翻译（走助手引擎）。
 *
 * 在线层（在线翻译服务／翻译协议：服务商端点、语言映射、分块、
 * 回包解析口径），代码为 Hime 自有实现；
 * 服务商枚举与语言表：Microsoft／腾讯／火山／哔哩哔哩／Google。
 * 离线层（F12b）：Foxlet `.aar`（`app/libs/foxlet-v0.5.0.aar`）＋翻译包管理
 *（[TranslationPackManager]，包落盘 `model/translation/`）；路由形态仍为
 * [OfflineTranslationCatalog]（直达优先、否则经英文中转）。
 * [OfflineTranslator] 只换引擎实现（短语手册 ↔ Foxlet），不改面板与路由。
 */
enum class TranslationVendor(val id: String, val label: String) {
    MICROSOFT("microsoft", "微软"),
    TENCENT("tencent", "腾讯交互翻译"),
    VOLCENGINE("volcengine", "火山翻译"),
    BILIBILI("bilibili", "哔哩哔哩 Index"),
    GOOGLE("google", "Google"),
    ;

    companion object {
        fun byId(id: String): TranslationVendor? = entries.firstOrNull { it.id == id.trim().lowercase() }
    }
}

object TranslationLanguages {
    val ALL: LinkedHashMap<String, String> = linkedMapOf(
        "auto" to "自动识别",
        "zh-Hans" to "简体中文",
        "zh-Hant" to "繁体中文",
        "en" to "英语",
        "ja" to "日语",
        "ko" to "韩语",
        "fr" to "法语",
        "de" to "德语",
        "es" to "西班牙语",
        "ru" to "俄语",
        "pt" to "葡萄牙语",
        "it" to "意大利语",
        "ar" to "阿拉伯语",
    )

    val CODES: Set<String> get() = ALL.keys

    fun nameOrNull(code: String): String? = ALL[code]

    fun isSupported(code: String): Boolean = code in ALL
}

/** 翻译结果：成功带译文；失败带稳定错误码，不抛异常。 */
sealed interface TranslationResult {
    data class Ok(val text: String) : TranslationResult
    data class Fail(val code: String, val message: String = "") : TranslationResult
}

/**
 * 在线翻译协议（纯函数，可单测）：分块、请求构造、回包解析。
 * 不碰网络；真实请求由 [OnlineTranslator] 经注入的 [TranslationHttp] 发出。
 */
object TranslationProtocol {
    const val MAX_INPUT = 12000
    const val CHUNK_BUDGET = 1000
    const val BILIBILI_CHUNK_BUDGET = 2000
    const val TIMEOUT_MS = 50_000L

    data class BuiltRequest(
        val url: String,
        val method: String = "POST",
        /** JSON 请求体（`contentType` 为 JSON 时有效）。 */
        val jsonBody: String? = null,
        /** 表单参数（Google 免 key 端点用）。 */
        val formParams: Map<String, String> = emptyMap(),
    )

    /**
     * 按预算分块：尽量在空白／句末标点处断开，超长无断点时硬切；
     * 码点边界切分，不劈开代理对。
     */
    fun chunks(text: String, budget: Int): List<String> {
        require(budget > 0) { "budget 必须为正" }
        val parts = mutableListOf<String>()
        var offset = 0
        while (offset < text.length) {
            val limit = text.offsetByCodePoints(offset, minOf(budget, text.codePointCount(offset, text.length)))
            val boundary = if (limit < text.length) {
                (limit - 1 downTo offset + (limit - offset) / 2)
                    .firstOrNull { text[it].isWhitespace() || text[it] in "。！？.!?;；" }
            } else {
                null
            }
            val end = boundary?.plus(1) ?: limit
            parts += text.substring(offset, end)
            offset = end
        }
        return parts
    }

    fun chunkBudget(vendor: TranslationVendor): Int =
        if (vendor == TranslationVendor.BILIBILI) BILIBILI_CHUNK_BUDGET else CHUNK_BUDGET

    /** 校验翻译输入：空／超长／语言非法返回错误文案，否则 null。 */
    fun validate(text: String, source: String, target: String): String? {
        if (text.isBlank()) return "没有可翻译的文字"
        if (text.length > MAX_INPUT) return "最多翻译 $MAX_INPUT 字"
        if (target !in TranslationLanguages.CODES || target == "auto") return "请选择目标语言"
        if (source !in TranslationLanguages.CODES) return "原文语言不支持"
        return null
    }

    fun buildRequest(vendor: TranslationVendor, text: String, source: String, target: String): BuiltRequest {
        val from = language(vendor, source, isSource = true)
        val to = language(vendor, target)
        return when (vendor) {
            TranslationVendor.MICROSOFT -> {
                val url = "https://edge.microsoft.com/translate/translatetext".toHttpUrl().newBuilder()
                    .addQueryParameter("from", if (source == "auto") "" else from)
                    .addQueryParameter("to", to)
                    .addQueryParameter("isEnterpriseClient", "false").build().toString()
                BuiltRequest(url = url, jsonBody = "[\"${escapeJsonString(text)}\"]")
            }
            TranslationVendor.TENCENT -> {
                val body = buildString {
                    append("{\"header\":{\"fn\":\"auto_translation\",\"client_key\":\"hime-translate\"},")
                    append("\"type\":\"plain\",\"model_category\":\"normal\",")
                    append("\"source\":{\"text_list\":[\"").append(escapeJsonString(text)).append("\"],\"lang\":\"").append(from).append("\"},")
                    append("\"target\":{\"lang\":\"").append(to).append("\"}}")
                }
                BuiltRequest(url = "https://transmart.qq.com/api/imt", jsonBody = body)
            }
            TranslationVendor.VOLCENGINE -> {
                val body = buildString {
                    append("{\"target_language\":\"").append(to).append("\",\"text\":\"").append(escapeJsonString(text)).append("\"")
                    if (source != "auto") append(",\"source_language\":\"").append(from).append("\"")
                    append("}")
                }
                BuiltRequest(url = "https://translate.volcengine.com/crx/translate/v1/", jsonBody = body)
            }
            TranslationVendor.BILIBILI -> {
                val name = if (source == "auto") "" else languageName(source)
                val content = "Translate the following $name text into ${languageName(target)}. " +
                    "Preserve code, formulas, names and links. Output only the translation without explanation.\n\n$text"
                val body = "{\"model\":\"Index-Translate-35B-A3B\",\"messages\":[{\"role\":\"user\",\"content\":\"" +
                    escapeJsonString(content) + "\"}],\"temperature\":0,\"stream\":false,\"max_tokens\":4096," +
                    "\"chat_template_kwargs\":{\"enable_thinking\":false}}"
                BuiltRequest(url = "https://index-translate.bilibili.com/v1/chat/completions", jsonBody = body)
            }
            TranslationVendor.GOOGLE -> {
                val url = "https://translate.googleapis.com/translate_a/t".toHttpUrl().newBuilder()
                    .addQueryParameter("client", "gtx")
                    .addQueryParameter("sl", from)
                    .addQueryParameter("tl", to)
                    .addQueryParameter("dt", "t").build().toString()
                BuiltRequest(url = url, formParams = mapOf("q" to text))
            }
        }
    }

    /** 回包解析：各服务商的回包形态不同，解析失败／空正文返回 null（调用方转失败）。 */
    fun parseReply(vendor: TranslationVendor, body: String, source: String): String? {
        val value = runCatching { JsonUtil.lenient.parseToJsonElement(body) }.getOrNull() ?: return null
        val text: String? = when (vendor) {
            TranslationVendor.MICROSOFT -> runCatching {
                value.jsonArray[0].jsonObject.getValue("translations")
                    .jsonArray[0].jsonObject.getValue("text").jsonPrimitive.content
            }.getOrNull()?.let { decodeHtml(it) }
            TranslationVendor.TENCENT -> runCatching {
                val root = value.jsonObject
                check(root.getValue("header").jsonObject.getValue("ret_code").jsonPrimitive.content == "succ")
                root.getValue("auto_translation").jsonArray.joinToString("") { it.jsonPrimitive.content }
            }.getOrNull()
            TranslationVendor.VOLCENGINE -> runCatching {
                val root = value.jsonObject
                check(root.getValue("base_resp").jsonObject.getValue("status_code").jsonPrimitive.intOrNull == 0)
                root.getValue("translation").jsonPrimitive.content
            }.getOrNull()
            TranslationVendor.BILIBILI -> chatResult(body)
            TranslationVendor.GOOGLE -> runCatching {
                // 实际回包三层嵌套：[[["译文","原文",…]],…]；容错单层 ["译文"]。
                val first = value.jsonArray[0]
                val second = (first as? JsonArray)?.getOrNull(0)
                val third = (second as? JsonArray)?.getOrNull(0)
                ((third as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull
                    ?: (second as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull
                    ?: (first as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull)
                    ?: error("no text")
            }.getOrNull()
        }
        return text?.takeIf { it.isNotBlank() }
    }

    /** Chat Completions 形态回包取 `choices[0].message.content`（哔哩哔哩用）。 */
    fun chatResult(body: String): String? {
        val root = runCatching { JsonUtil.lenient.parseToJsonElement(body) as? JsonObject }.getOrNull() ?: return null
        val first = (root["choices"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return null
        val content = (first["message"] as? JsonObject)?.get("content")
        return (content as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: (first["text"] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
    }

    fun language(vendor: TranslationVendor, tag: String, isSource: Boolean = false): String = when {
        vendor == TranslationVendor.GOOGLE && tag == "zh-Hans" -> "zh-CN"
        vendor == TranslationVendor.GOOGLE && tag == "zh-Hant" -> "zh-TW"
        vendor in listOf(TranslationVendor.TENCENT, TranslationVendor.VOLCENGINE) && tag == "zh-Hans" -> "zh"
        vendor in listOf(TranslationVendor.TENCENT, TranslationVendor.VOLCENGINE) && tag == "zh-Hant" && isSource -> "zh"
        vendor == TranslationVendor.TENCENT && tag == "zh-Hant" -> "zh-tw"
        else -> tag
    }

    private fun languageName(tag: String): String = Locale.forLanguageTag(tag).getDisplayName(Locale.ENGLISH)

    private fun escapeJsonString(text: String): String = buildString {
        for (c in text) {
            when (c) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (c < ' ') append("\\u%04x".format(c.code)) else append(c)
            }
        }
    }

    private fun decodeHtml(text: String): String = text
        .replace(Regex("&#(?:0*39);|&#x0*27;", RegexOption.IGNORE_CASE), "'")
        .replace("&quot;", "\"").replace("&gt;", ">").replace("&lt;", "<").replace("&amp;", "&")
}

/** 在线翻译的 HTTP 传输口（可注入假实现做单测；生产用 [OkHttpTranslationHttp]）。 */
interface TranslationHttp {
    /** 执行一次翻译请求，返回响应体全文；网络失败抛异常（调用方转失败）。 */
    fun execute(request: TranslationProtocol.BuiltRequest): String
}

class OkHttpTranslationHttp(
    // w5-http G2-D8：走工厂 noRedirects 预设（翻译走固定厂商地址，重定向无业务需要）。
    private val client: OkHttpClient = HttpClientFactory.noRedirects().build(),
) : TranslationHttp {
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    override fun execute(request: TranslationProtocol.BuiltRequest): String {
        val builder = Request.Builder().url(request.url)
            .header("User-Agent", "Hime-Translate")
        if (request.formParams.isNotEmpty()) {
            val form = FormBody.Builder()
            request.formParams.forEach { (k, v) -> form.add(k, v) }
            builder.post(form.build())
        } else {
            builder.post((request.jsonBody ?: "").toRequestBody(jsonType))
        }
        val call = client.newBuilder()
            .connectTimeout(TranslationProtocol.TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .readTimeout(TranslationProtocol.TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .writeTimeout(TranslationProtocol.TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .build().newCall(builder.build())
        call.execute().use { resp ->
            // w5-http G4-P2-1：翻译响应有界读（1 MiB），超限抛错、调用方按网络失败计。
            val body = resp.bodyStringAtMost()
            check(resp.isSuccessful) { "翻译接口返回 ${resp.code}" }
            return body
        }
    }
}

/**
 * 在线翻译器：分块逐段翻译再拼接，段首段尾空白原样保留；
 * 同语直通（不联网）；任一段失败即整体失败（不返回半截译文）。
 */
class OnlineTranslator(
    private val http: TranslationHttp,
) {
    suspend fun translate(vendorId: String, text: String, source: String, target: String): TranslationResult {
        val vendor = TranslationVendor.byId(vendorId)
            ?: return TranslationResult.Fail("unknown_vendor", "请选择翻译服务")
        TranslationProtocol.validate(text, source, target)?.let {
            return TranslationResult.Fail("invalid_input", it)
        }
        if (source == target) return TranslationResult.Ok(text)
        val budget = TranslationProtocol.chunkBudget(vendor)
        return try {
            val out = StringBuilder()
            for (part in TranslationProtocol.chunks(text, budget)) {
                if (part.isBlank()) {
                    out.append(part)
                    continue
                }
                val start = part.indexOfFirst { !it.isWhitespace() }
                val end = part.indexOfLast { !it.isWhitespace() } + 1
                out.append(part.substring(0, start))
                val body = http.execute(
                    TranslationProtocol.buildRequest(vendor, part.substring(start, end), source, target),
                )
                val translated = TranslationProtocol.parseReply(vendor, body, source)
                    ?: return TranslationResult.Fail("empty_result", "翻译服务未返回正文")
                out.append(translated.trim())
                out.append(part.substring(end))
            }
            TranslationResult.Ok(out.toString())
        } catch (e: Exception) {
            TranslationResult.Fail("network", e.message.orEmpty())
        }
    }
}

/**
 * 离线翻译语言对路由（Foxlet 形态预留，纯函数）：直达优先，否则经英文中转；
 * 无路由返回空表——调用方据此报 `offline_pack_missing`，不编造译文。
 */
object OfflineTranslationCatalog {
    data class Pack(val source: String, val target: String)

    fun route(installed: List<Pack>, source: String, target: String): List<Pack> {
        if (source == target) return emptyList()
        installed.firstOrNull { it.source == source && it.target == target }?.let { return listOf(it) }
        val first = installed.firstOrNull { it.source == source && it.target == "en" } ?: return emptyList()
        val second = installed.firstOrNull { it.source == "en" && it.target == target } ?: return emptyList()
        return listOf(first, second)
    }
}

/**
 * 离线翻译引擎口（可换实现；全程不联网）。
 * 默认实现是 [PhrasebookOfflineEngine]（F12 的短语手册）；
 * 支持的设备上由 [OfflineTranslator.ensureFoxletEngine] 换成
 * [FoxletOfflineEngine]（Foxlet 包翻译）。
 */
interface OfflineTranslationEngine {
    suspend fun translate(text: String, source: String, target: String): TranslationResult
}

/**
 * 离线翻译器（F12 形态，短语手册引擎）：同语直通＋内置常用短语手册；
 * 手册命中不了时返回 `offline_pack_missing`，不编造译文。
 * F12b 保留它作 Foxlet 之前的有限兜底：包不齐时只答手册内的常用短语，
 * 绝不用手册冒充包翻译（已安装列表与路由只认磁盘上的真实包）。
 */
object PhrasebookOfflineEngine : OfflineTranslationEngine {
    /** 中文 → 英文常用短语（精确匹配，去首尾空白后比对）。 */
    val PHRASE_ZH_EN: Map<String, String> = linkedMapOf(
        "你好" to "Hello",
        "谢谢" to "Thank you",
        "再见" to "Goodbye",
        "早上好" to "Good morning",
        "晚上好" to "Good evening",
        "对不起" to "Sorry",
        "没关系" to "You're welcome",
        "请问" to "Excuse me",
        "我爱你" to "I love you",
        "今天天气很好" to "The weather is nice today",
        "你叫什么名字" to "What's your name?",
        "我很好" to "I'm fine",
        "我很好，谢谢" to "I'm fine, thank you",
        "请帮帮我" to "Please help me",
        "多少钱" to "How much is it?",
        "在哪里" to "Where is it?",
    )

    /** 英文 → 中文常用短语（比对时忽略大小写）。 */
    val PHRASE_EN_ZH: Map<String, String> = linkedMapOf(
        "hello" to "你好",
        "thank you" to "谢谢",
        "goodbye" to "再见",
        "good morning" to "早上好",
        "good evening" to "晚上好",
        "sorry" to "对不起",
        "you're welcome" to "没关系",
        "excuse me" to "请问",
        "i love you" to "我爱你",
        "what's your name?" to "你叫什么名字",
        "i'm fine" to "我很好",
        "please help me" to "请帮帮我",
        "how much is it?" to "多少钱",
        "where is it?" to "在哪里",
    )

    override suspend fun translate(text: String, source: String, target: String): TranslationResult {
        if (text.isBlank()) return TranslationResult.Fail("invalid_input", "没有可翻译的文字")
        if (source == "auto") return TranslationResult.Fail("invalid_input", "离线翻译请指定原文语言")
        if (source == target) return TranslationResult.Ok(text)
        if (text.length > TranslationProtocol.MAX_INPUT) {
            return TranslationResult.Fail("invalid_input", "最多翻译 ${TranslationProtocol.MAX_INPUT} 字")
        }
        val trimmed = text.trim()
        val hit = when {
            source == "zh-Hans" && target == "en" -> PHRASE_ZH_EN[trimmed]
            source == "en" && target == "zh-Hans" -> PHRASE_EN_ZH[trimmed.lowercase(Locale.ROOT)]
            else -> null
        }
        if (hit != null) return TranslationResult.Ok(hit)
        return TranslationResult.Fail(
            "offline_pack_missing",
            "离线翻译包未安装（该语言方向需下载离线翻译包），请改用在线翻译或 AI 翻译",
        )
    }
}

/**
 * 离线翻译入口（F12b）：只换引擎实现，不改面板与路由。
 * 默认引擎是短语手册；支持的设备上首次离线翻译前由调用方调
 * [ensureFoxletEngine] 换成 Foxlet 引擎（幂等、惰性——构造时不碰
 * 原生库，Foxlet 实例只在首次翻译／预热时创建；门控失败时保持手册）。
 */
object OfflineTranslator {
    @Volatile
    private var engine: OfflineTranslationEngine = PhrasebookOfflineEngine

    /** 换引擎（单测与接线用；生产只经 [ensureFoxletEngine] 换 Foxlet）。 */
    fun useEngine(next: OfflineTranslationEngine) {
        engine = next
    }

    /** 回到短语手册引擎（单测清理用）。 */
    fun resetEngine() {
        engine = PhrasebookOfflineEngine
    }

    /** 当前引擎是否为 Foxlet 引擎（接线自查用）。 */
    fun isFoxletEngine(): Boolean = engine is FoxletOfflineEngine

    /**
     * 支持的设备上把引擎换成 Foxlet（已换过则不做任何事）。
     * 不支持的设备直接返回，不初始化 Foxlet。
     */
    fun ensureFoxletEngine(context: android.content.Context) {
        if (engine is FoxletOfflineEngine) return
        if (!FoxletGate.supported()) return
        val backend = FoxletPackBackend(context)
        engine = FoxletOfflineEngine(backend, RealFoxletClient(context))
    }

    suspend fun translate(text: String, source: String, target: String): TranslationResult =
        engine.translate(text, source, target)

    /**
     * 预热当前方向的包（包页下载完成后调用；失败静默——翻译时按需加载，
     * 预热只是让首次翻译更快）。不支持的设备上不做任何事。
     */
    suspend fun warmUpFoxletPacks(context: android.content.Context, source: String, target: String) {
        ensureFoxletEngine(context)
        (engine as? FoxletOfflineEngine)?.warmUp(source, target)
    }
}

/** 翻译入口路由（纯决策）：`offline` 走离线，`ai` 走助手引擎，其余走在线服务商。 */
object TranslationRouter {
    enum class Route { ONLINE, OFFLINE, AI }

    fun resolve(vendorId: String): Route = when (vendorId.trim().lowercase()) {
        "offline" -> Route.OFFLINE
        "ai" -> Route.AI
        else -> Route.ONLINE
    }

    /** 翻译面板的服务商列表：在线 5 家＋离线＋AI。 */
    val VENDOR_OPTIONS: List<Pair<String, String>> =
        TranslationVendor.entries.map { it.id to it.label } +
            listOf("offline" to "离线翻译", "ai" to "AI 翻译")
}
