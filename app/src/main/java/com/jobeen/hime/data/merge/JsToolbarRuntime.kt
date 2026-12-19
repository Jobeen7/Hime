// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

import com.jobeen.hime.base.net.CleartextPrefs
import com.jobeen.hime.base.net.HttpClientFactory
import com.jobeen.hime.base.speech.cloud.BridgeFunction
import com.jobeen.hime.base.speech.cloud.RhinoSession
import com.jobeen.hime.base.speech.cloud.ScriptBudgetExceeded
import com.jobeen.hime.base.speech.cloud.sanitizeScriptError
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.URI
import java.util.concurrent.TimeUnit
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import org.mozilla.javascript.NativeObject
import org.mozilla.javascript.ScriptableObject

/**
 * 宿主侧联网被拒：白名单外域名。由桥接抛出，运行时把它翻成
 * [JsToolbarRuntime.RunOutcome.Denied]（诚实提示），而不是当插件崩溃记。
 */
class JsFetchDenied(val reason: String) : RuntimeException(reason)

/** 宿主侧联网：一次 GET，返回响应文本；失败抛异常，由调用方翻成 Failed。 */
fun interface HostFetcher {
    fun get(url: String, authHeader: String?): String
}

/**
 * JS 工具栏插件运行时（F16 运行时层）。
 *
 * 插件契约（宿主侧约定，写进代码即契约）：
 * - 顶层调用一次 `register({...})` 自报 manifest（id／名称／版本／域名／
 *   能力／工具栏应用入口），宿主捕获后按导入策略校验；
 * - 可选 `describe()` 返回字段声明 JSON 数组（设置页与运行入参共用）；
 * - 工具栏入口函数 `run(text, settingsJson)`：text 为当前选中文本
 *   （无选区为空串），settingsJson 为普通设置项的 JSON（密钥绝不在内）；
 *   返回替换文本字符串，或 `{text: ...}` 对象；返回与输入相同视为无改动。
 * - 桥接 `hime`：`hime.log(msg)` 写宿主日志行；`hime.fetch(url, authField?)`
 *   由宿主代发 GET——域名必须在 manifest 声明内，否则诚实拒绝；
 *   authField 命名一个 secret 字段时宿主按字段名取密钥组装
 *   `Authorization: Bearer` 请求头，密钥值永不进脚本。
 *
 * 安全与隔离（复用语音宿主的沙箱，不另建引擎）：
 * - 每次运行新建独立会话，用完即弃，会话间、插件间无共享全局态；
 * - 解释执行 + 全拒 ClassShutter + 危险顶层名删除（见 RhinoSession）；
 * - 每次求值／调用都带墙钟预算（manifest timeoutMs，默认 2000ms，
 *   100～5000ms），超限杀实例、不重试、不静默恢复；
 * - 插件崩溃只产生 Failed 结果，绝不抛到调用方、绝不影响键盘。
 *
 * 预览与撤销：[preview] 只算出替换文本不提交；[run] 在预览结果与输入
 * 不同时提交并把原文压进 [undoStack]；[undo] 取出原文由调用方恢复。
 * 线程纪律：本类方法是同步的，必须在工作线程调用（会话线程绑定），
 * 绝不在输入线程上跑。
 */
class JsToolbarRuntime(
    private val sessionFactory: () -> RhinoSession = { RhinoSession.create() },
    private val fetcher: HostFetcher = UrlConnectionFetcher.Default,
    private val secretLookup: (pluginId: String, field: String) -> String? = { _, _ -> null },
    private val cleartextAllowed: () -> Boolean = { CleartextPrefs.allowCleartext },
) {

    sealed interface ImportResult {
        data class Success(
            val meta: JsPluginMeta,
            val fieldCount: Int,
            /** 已有同名导入插件，保存会覆盖它（设置与密钥保留）。 */
            val replacesExisting: Boolean,
        ) : ImportResult

        data class Failure(
            val reason: JsPluginImportPolicy.Reason,
            val detail: String = "",
        ) : ImportResult
    }

    sealed interface RunOutcome {
        data class Success(val output: String, val consoleLines: List<String>) : RunOutcome
        /** 白名单外域名等宿主拒绝：带可展示的原因，不当崩溃记。 */
        data class Denied(val reason: String) : RunOutcome
        /** 插件崩溃／超时／入口缺失：只含异常类名与行号，绝不含源码与输入文本。 */
        data class Failed(val kind: String, val line: Int) : RunOutcome
    }

    val undoStack = JsRuntimeHost.UndoStack()

    /**
     * 读插件的字段声明（F16 管理层，设置页用）：跑一遍脚本求 `describe()`，
     * 解析失败／无 `describe` 返回空表，不抛异常、不拦设置页打开。
     * 与 [inspect] 同款沙箱求值：只读声明，不执行插件入口；必须在
     * 工作线程调用。
     */
    fun describeFields(script: String): List<JsPluginField> {
        val session = sessionFactory()
        return try {
            installBridge(session, manifest = null, pluginId = "", console = mutableListOf())
            runCatching { session.eval(script, "plugin", DEFAULT_TIMEOUT_MS.toLong()) }
                .getOrElse { return emptyList() }
            val described = runCatching {
                session.evalToString(
                    "JSON.stringify(typeof describe === 'function' ? describe() : [])",
                    DEFAULT_TIMEOUT_MS.toLong(),
                )
            }.getOrNull() ?: return emptyList()
            JsPluginFields.parse(described)
        } finally {
            runCatching { session.close() }
        }
    }

    /** 导入识别：真的在引擎里跑一遍，而不是按关键字猜源码。 */
    fun inspect(
        script: String,
        locale: String = "zh-CN",
        // 默认带内置预设 id：导入不得冒名内置插件继承其设置与密钥；
        // 调用方不传也不能漏掉这道门。
        builtInIds: Set<String> = BundledJsApps.BUNDLED_PRESETS
            .mapTo(HashSet()) { JsPluginMeta.PROVIDER_ID_PREFIX + it.pluginId },
        importedIds: Set<String> = emptySet(),
    ): ImportResult {
        val size = script.toByteArray(Charsets.UTF_8).size
        JsPluginImportPolicy.checkSize(size)?.let { return ImportResult.Failure(it, size.toString()) }
        val session = sessionFactory()
        return try {
            installBridge(session, manifest = null, pluginId = "", console = mutableListOf())
            runCatching { session.eval(script, "plugin", DEFAULT_TIMEOUT_MS.toLong()) }.getOrElse { error ->
                return ImportResult.Failure(
                    JsPluginImportPolicy.Reason.LOAD_FAILED,
                    sanitizeScriptError(error).kind,
                )
            }
            val metaJson = runCatching {
                session.evalToString("JSON.stringify(__registerArg)", DEFAULT_TIMEOUT_MS.toLong())
            }.getOrNull()
            val meta = metaJson?.takeIf { it != "undefined" && it != "null" }
                ?.let { JsPluginMeta.parse(it) }
                ?: return ImportResult.Failure(JsPluginImportPolicy.Reason.NO_PLUGIN)
            if (meta.id.isBlank()) {
                return ImportResult.Failure(JsPluginImportPolicy.Reason.NO_PLUGIN)
            }
            JsPluginImportPolicy.validate(meta, builtInIds)?.let { reason ->
                return ImportResult.Failure(reason, meta.rejectedHosts.joinToString(", "))
            }
            // 字段数只是给用户看的“这个插件要填几项”；解析失败不算导入失败——
            // 设置页打不开字段是插件自己的问题，不该拦住导入。
            val fieldCount = runCatching {
                val described = session.evalToString(
                    "JSON.stringify(typeof describe === 'function' ? describe() : [])",
                    DEFAULT_TIMEOUT_MS.toLong(),
                )
                JsPluginFields.parse(described).size
            }.getOrElse { 0 }
            ImportResult.Success(meta, fieldCount, meta.id in importedIds)
        } finally {
            runCatching { session.close() }
        }
    }

    /** 试运行：算出替换文本，不提交、不压撤销栈（沙箱页预览用）。 */
    fun preview(
        meta: JsPluginMeta,
        script: String,
        input: String,
        values: Map<String, String> = emptyMap(),
    ): RunOutcome = execute(meta, script, input, values, commit = null)

    /**
     * 运行并提交：预览结果与输入不同时调 commit 提交替换文本，
     * 并把原文压进撤销栈；相同视为无改动，不提交、不压栈。
     */
    fun run(
        meta: JsPluginMeta,
        script: String,
        input: String,
        values: Map<String, String> = emptyMap(),
        commit: (String) -> Unit,
    ): RunOutcome = execute(meta, script, input, values, commit = commit)

    /** 取出最近一次运行的原文；没有可撤销的返回 null。 */
    fun undo(): String? = undoStack.undo("")

    private fun execute(
        meta: JsPluginMeta,
        script: String,
        input: String,
        values: Map<String, String>,
        commit: ((String) -> Unit)?,
    ): RunOutcome {
        val manifest = manifestOf(meta)
        val console = mutableListOf<String>()
        val session = sessionFactory()
        try {
            installBridge(session, manifest, meta.providerId, console)
            runCatching { session.eval(script, "plugin", manifest.timeoutMs.toLong()) }.getOrElse { error ->
                return failedOf(error)
            }
            if (session.getFunction("run") == null) {
                return RunOutcome.Failed("missing-run", -1)
            }
            val settingsJson = Json.encodeToString(values)
            val result = try {
                session.callFunction(
                    "run",
                    arrayOf(input, settingsJson),
                    manifest.timeoutMs.toLong(),
                )
            } catch (denied: JsFetchDenied) {
                return RunOutcome.Denied(denied.reason)
            } catch (error: Throwable) {
                return failedOf(error)
            }
            val output = resultToText(result)
                ?: return RunOutcome.Failed("bad-result", -1)
            if (output.length > MAX_OUTPUT_CHARS) {
                return RunOutcome.Failed("output-too-large", -1)
            }
            if (commit != null && output != input) {
                commit(output)
                undoStack.apply(input, output)
            }
            return RunOutcome.Success(output, console.toList())
        } catch (denied: JsFetchDenied) {
            return RunOutcome.Denied(denied.reason)
        } catch (error: Throwable) {
            return failedOf(error)
        } finally {
            runCatching { session.close() }
        }
    }

    private fun failedOf(error: Throwable): RunOutcome.Failed {
        if (error is ScriptBudgetExceeded) return RunOutcome.Failed("timeout", -1)
        val info = sanitizeScriptError(error)
        return RunOutcome.Failed(info.kind, info.line)
    }

    private fun resultToText(result: Any?): String? = when (result) {
        null, org.mozilla.javascript.Undefined.instance -> null
        is String -> result
        is Number, is Boolean -> result.toString()
        is NativeObject -> {
            val text = ScriptableObject.getProperty(result, "text")
            if (text is String) text else null
        }
        else -> org.mozilla.javascript.Context.toString(result)
    }

    /** 桥接 `hime`：log 写宿主日志行；fetch 由宿主代发、白名单门控。 */
    private fun installBridge(
        session: RhinoSession,
        manifest: JsRuntimeHost.Manifest?,
        pluginId: String,
        console: MutableList<String>,
    ) {
        val hime = NativeObject()
        hime.put(
            "log",
            hime,
            BridgeFunction { args ->
                if (console.size < MAX_CONSOLE_LINES) {
                    console += args.firstOrNull()?.toString().orEmpty().take(MAX_CONSOLE_LINE_CHARS)
                }
                null
            },
        )
        var fetchCount = 0
        hime.put(
            "fetch",
            hime,
            BridgeFunction { args ->
                if (++fetchCount > MAX_FETCHES_PER_RUN) {
                    throw JsFetchDenied("too many fetches in one run")
                }
                val url = args.getOrNull(0)?.toString().orEmpty()
                val authField = args.getOrNull(1)?.toString()?.takeIf { it.isNotBlank() }
                fetchChecked(manifest, pluginId, url, authField)
            },
        )
        session.putBridge("hime", hime)
    }

    private fun fetchChecked(
        manifest: JsRuntimeHost.Manifest?,
        pluginId: String,
        url: String,
        authField: String?,
    ): String {
        if (manifest == null) throw JsFetchDenied("network unavailable during inspection")
        // 端口先验：URI 解析器遇到非法端口直接抛错，hostOf 只能报
        // "not an http(s) URL"；端口是原始 authority 文本的属性，先验
        // 才能诚实报 "invalid port"。非 http(s) 时 checkedPort 返回 null，
        // 不影响后续 hostOf 的判断。
        checkedPort(url)
        val host = hostOf(url) ?: throw JsFetchDenied("not an http(s) URL")
        // 与 NetworkShim 同口径：URL 里带 userinfo（`user:pass@`）一律拒绝，
        // 哪怕 host 已声明——凭据不得进 URL。
        if (hasUserInfo(url)) throw JsFetchDenied("userinfo in URL is not allowed")
        val https = url.startsWith("https://", ignoreCase = true)
        // 明文只到本地地址（公网 IP 字面量不算内网），且与 WebDAV 共用
        // CleartextPrefs 总开关（默认关、开启须二次确认）：插件不能绕过
        // 用户从未开启的明文许可。
        if (!https && !JsStagePolicy.isPrivateOrLocalHost(host)) {
            throw JsFetchDenied("plain http is only allowed to a local address")
        }
        if (!https && !cleartextAllowed()) {
            throw JsFetchDenied("plain http is disabled; enable it in advanced settings")
        }
        if (!JsRuntimeHost.canRequest(manifest, host)) {
            throw JsFetchDenied("the host $host is not declared")
        }
        // 密钥永不走明文：http 请求不附 Authorization，哪怕开关已开。
        val authHeader = if (!https) null else authField?.let { field ->
            secretLookup(pluginId, field)?.let { "Bearer $it" }
        }
        return fetcher.get(url, authHeader)
    }

    /**
     * 取 URL 的 host（P1-2）：走标准解析器 [URI.host]，userinfo 不进 host——
     * 手写 authority 切分漏剥 userinfo 时，`https://<白名单域名>:443@<攻击域名>/`
     * 会被误认成白名单域名。非法 URL 返回 null（拒绝，不静默放行）。
     */
    private fun hostOf(url: String): String? {
        if (!url.startsWith("https://", ignoreCase = true) &&
            !url.startsWith("http://", ignoreCase = true)
        ) return null
        val host = runCatching { URI(url).host }.getOrNull() ?: return null
        return host.lowercase().takeIf { it.isNotEmpty() }
    }

    private fun hasUserInfo(url: String): Boolean =
        runCatching { URI(url).userInfo }.getOrNull() != null

    /**
     * 校验 URL 的显式端口：无端口返回 null；端口非数字、为空
     * （`host:`）、超出 1..65535 一律拒绝，不静默当默认端口——
     * 否则非法端口会原样进 fetcher，由底层按各自口径处理（有的
     * 截断、有的当默认端口），校验形同虚设。
     */
    private fun checkedPort(url: String): Int? {
        val start = when {
            url.startsWith("https://", ignoreCase = true) -> 8
            url.startsWith("http://", ignoreCase = true) -> 7
            else -> return null
        }
        val authority = url.substring(start).substringBefore('/').substringBefore('?').substringBefore('#')
        // userinfo（`user:pass@`）里的冒号不是端口分隔符，先去掉。
        val hostPort = authority.substringAfterLast('@')
        val portText = if (hostPort.startsWith("[")) {
            val afterBracket = hostPort.substringAfter(']', missingDelimiterValue = "")
            if (!afterBracket.startsWith(":")) return null
            afterBracket.removePrefix(":")
        } else {
            if (':' !in hostPort) return null
            hostPort.substringAfter(':')
        }
        val port = portText.toIntOrNull() ?: throw JsFetchDenied("invalid port in URL")
        if (port !in 1..65535) throw JsFetchDenied("invalid port in URL")
        return port
    }

    companion object {
        /** manifest 未声明超时时的默认执行预算（100～5000ms 内）。 */
        const val DEFAULT_TIMEOUT_MS = 2000

        /** 响应体上限 64 KiB（与脚本运行上限同口径）。 */
        const val MAX_RESPONSE_BYTES = 64 * 1024

        /** 单次运行的输入文本上限 64 KiB 字符。 */
        const val MAX_INPUT_CHARS = 65_536

        const val MAX_OUTPUT_CHARS = 65_536
        const val MAX_CONSOLE_LINES = 200
        const val MAX_CONSOLE_LINE_CHARS = 1000
        const val MAX_FETCHES_PER_RUN = 8

        fun manifestOf(meta: JsPluginMeta): JsRuntimeHost.Manifest = JsRuntimeHost.Manifest(
            name = meta.displayName,
            version = meta.version,
            allowedDomains = meta.hosts,
            // 零域名是合法的纯本地插件：不走 JsRuntimeHost.validate 的
            // 非空域名要求（空表意味着任何联网都会被 canRequest 拒绝）。
            timeoutMs = DEFAULT_TIMEOUT_MS,
            enabled = true,
        )
    }
}

/**
 * 默认宿主联网：OkHttp GET，5 秒连接／读取超时（D9：与全库同一套 HTTP 栈，
 * 不再另起 HttpURLConnection；客户端注入仅供单测伪造服务端）。
 *
 * S1 安全边界：
 * - 禁跟随重定向：客户端走 [HttpClientFactory.noRedirects]，
 *   3xx 响应直接按失败处理（不跟随、不逐跳重校验——重定向目标可能在白名单外，
 *   跟随即绕过 [JsToolbarRuntime.fetchChecked] 的域名校验）。
 * - 流式限长读取：分块读入，累计超 [JsToolbarRuntime.MAX_RESPONSE_BYTES]
 *   （64 KiB）即停并按失败处理，超大响应体绝不全量进内存；Content-Length
 *   已声明超限时连读都不读，直接失败。
 */
class UrlConnectionFetcher(
    private val client: OkHttpClient = HttpClientFactory.noRedirects()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        // 总时限：慢速滴答响应也不能无限拖住一次运行。
        .callTimeout(10, TimeUnit.SECONDS)
        .build(),
) : HostFetcher {
    override fun get(url: String, authHeader: String?): String {
        val request = Request.Builder().url(url).get().apply {
            if (authHeader != null) header("Authorization", authHeader)
        }.build()
        client.newCall(request).execute().use { response ->
            val code = response.code
            if (code in 300..399) {
                throw IllegalStateException("redirect not followed")
            }
            if (code != 200) {
                throw IllegalStateException("http $code")
            }
            val body = response.body ?: throw IllegalStateException("http $code")
            if (body.contentLength() > JsToolbarRuntime.MAX_RESPONSE_BYTES) {
                throw IllegalStateException("response too large")
            }
            val bytes = body.byteStream().use { readCapped(it) }
            return String(bytes, Charsets.UTF_8)
        }
    }

    /** 分块读响应体，累计超 [JsToolbarRuntime.MAX_RESPONSE_BYTES] 即停并抛错。 */
    private fun readCapped(input: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8 * 1024)
        var total = 0
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
            if (total > JsToolbarRuntime.MAX_RESPONSE_BYTES) {
                throw IllegalStateException("response too large")
            }
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    companion object {
        val Default = UrlConnectionFetcher()
    }
}
