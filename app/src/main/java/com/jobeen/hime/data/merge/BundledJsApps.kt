// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

import android.content.Context
import com.jobeen.hime.skin.diag.DiagLog
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import org.mozilla.javascript.Context as RhinoContext

/**
 * 内置 JS 应用预设（F16b）：3 个预设按 js+meta 形态随包发行、接入 F16 的插件目录。
 *
 * 清单制，不扫 assets 目录：3 个预设的资产文件名与稳定 id、显示名在
 * [BUNDLED_PRESETS] 里显式列出（启动期与热路径一律不做 assets 全量扫描）。
 * llm-assistant 只在此处计一次：F12 的原生 AI 助手（登记 `ai_assistant`）
 * 是另一套面板，预设的 JS 应用入口 `llm_assistant` 以 `js.llm_assistant`
 * 命令挂进工具栏，两者不重复出现；[RESERVED_APP_IDS] 把原生助手 id 钉死，
 * 预设应用 id 撞上即拒装。
 *
 * 安装 = manifest 校验 + 脚本校验（缺一不可）：
 * manifest 须解析通过、id 与清单一致、无非法域名、无未知权限、应用入口
 * 非空且唯一；脚本须 ≤256 KiB、Rhino 只解析不执行（语法错直接拒装）、
 * 脚本里须有与 manifest 一致的插件注册与应用入口声明（自述与清单对不上
 * 即拒装）。安装只做校验与登记，不联网、不执行插件体；真正执行等 F16
 * 的插件运行时提供宿主桥（`foxy` 注册／网络／编辑器／对话框）后才发生，
 * 本批不自造第二套运行时。
 *
 * 加载时机：首次进插件目录时 [load] 解析一次并常驻内存，热路径只读缓存。
 * 损坏／缺失的内置预设：跳过该项并记错 + 进 [LoadReport.failures]（插件
 * 目录如实展示），绝不静默回落到默认插件冒充该预设可用。
 */
object BundledJsApps {

    /** 资产文件基名 → 稳定插件 id → 显示名（3 个预设；映射是清单的一部分，不现算）。 */
    data class PresetEntry(
        val assetBase: String,
        val pluginId: String,
        val displayName: String,
    )

    val BUNDLED_PRESETS: List<PresetEntry> = listOf(
        PresetEntry("bilibili-translate", "bilibili-translate", "哔哩哔哩翻译"),
        PresetEntry("llm-assistant", "llm-assistant", "LLM 助手"),
        PresetEntry("youdao-free-translate", "youdao-free-translate", "有道翻译"),
    )

    const val JS_APP_ASSET_DIR = "js-apps/bundled"

    /**
     * 不声明静态 hosts 的预设：端点由用户在插件设置里填写，宿主按实际
     * 地址逐项授权。空 hosts 合法，不代表可任意联网；运行时无声明域名
     * 即无默认放行。
     */
    const val DYNAMIC_HOSTS_PLUGIN_ID = "llm-assistant"

    /** 原生能力占用的应用 id：JS 预设不得占用（F12 原生助手登记 id）。 */
    val RESERVED_APP_IDS: Set<String> = setOf("ai_assistant")

    data class PresetFailure(
        val pluginId: String,
        val assetPath: String,
        val reason: String,
    )

    data class LoadReport(
        val records: List<JsPluginRecord>,
        val failures: List<PresetFailure>,
    )

    sealed interface InstallResult {
        data class Ok(val record: JsPluginRecord) : InstallResult
        data class Fail(val pluginId: String, val reason: String) : InstallResult
    }

    @Volatile
    private var loadedReport: LoadReport? = null

    /** 已安装的内置预设记录（未加载时为空；调用方用 [load] 或 [ensureLoaded] 取报告）。 */
    fun records(): List<JsPluginRecord> = loadedReport?.records.orEmpty()

    fun failures(): List<PresetFailure> = loadedReport?.failures.orEmpty()

    fun recordById(pluginId: String): JsPluginRecord? = records().firstOrNull { it.meta.id == pluginId }

    /** 取一个内置预设的脚本原文（设置页读字段声明用）；清单外 id 或缺失返回 null。 */
    fun readScript(context: Context, pluginId: String): String? {
        val entry = BUNDLED_PRESETS.firstOrNull { it.pluginId == pluginId } ?: return null
        return readAssetBytes(context, "$JS_APP_ASSET_DIR/${entry.assetBase}.js")
            ?.toString(Charsets.UTF_8)
    }

    fun isLoaded(): Boolean = loadedReport != null

    /** 源码树资产根下缺失的清单项（单测用；与布局包／风景资产同口径）。 */
    fun missingInSourceTree(assetsRoot: File): List<String> {
        val root = File(assetsRoot, JS_APP_ASSET_DIR)
        val missing = ArrayList<String>()
        for (entry in BUNDLED_PRESETS) {
            if (!File(root, "${entry.assetBase}.js").isFile) missing += "${entry.pluginId}.js"
            if (!File(root, "${entry.assetBase}.json").isFile) missing += "${entry.pluginId}.json"
        }
        return missing
    }

    /**
     * 安装一个预设（纯函数，不触 Android 运行时）：manifest 校验 + 脚本
     * 校验 + 注册声明核对，三者全过才返回记录；任一环节失败返回原因，
     * 不抛异常。
     */
    fun install(pluginId: String, metaJson: String, scriptText: String): InstallResult {
        val meta = JsPluginMeta.parse(metaJson) ?: return InstallResult.Fail(pluginId, "bad_meta")
        if (meta.id != pluginId) return InstallResult.Fail(pluginId, "id_mismatch")
        if (!JsPluginMeta.isValidId(meta.id)) return InstallResult.Fail(pluginId, "bad_id")
        if (meta.name.isBlank()) return InstallResult.Fail(pluginId, "name_empty")
        if (meta.version.isBlank()) return InstallResult.Fail(pluginId, "version_empty")
        if (meta.rejectedHosts.isNotEmpty()) {
            return InstallResult.Fail(pluginId, "rejected_hosts:${meta.rejectedHosts.first()}")
        }
        if (meta.apps.isEmpty()) return InstallResult.Fail(pluginId, "apps_empty")
        for (app in meta.apps) {
            if (app.id in RESERVED_APP_IDS) return InstallResult.Fail(pluginId, "app_id_reserved:${app.id}")
        }
        val scriptBytes = scriptText.toByteArray(Charsets.UTF_8)
        if (scriptBytes.size > JsPluginMeta.MAX_SCRIPT_BYTES) {
            return InstallResult.Fail(pluginId, "script_too_large")
        }
        val syntaxError = checkScriptSyntax(scriptText, "$pluginId.js")
        if (syntaxError != null) return InstallResult.Fail(pluginId, "script_syntax:$syntaxError")
        if (!declaresRegistration(scriptText, meta)) {
            return InstallResult.Fail(pluginId, "registration_mismatch")
        }
        return InstallResult.Ok(
            JsPluginRecord(
                meta = meta,
                sourceName = "bundled:$pluginId",
                importedAt = 0L,
                scriptDigest = sha256Hex(scriptBytes),
            ),
        )
    }

    /**
     * 批量安装 3 个预设：逐个安装，另加跨预设去重（插件 id 与应用入口 id
     * 全局唯一；llm-assistant 只出现一次，多一次即报重复，不静默覆盖）。
     */
    fun installAll(inputs: List<Triple<String, String, String>>): LoadReport {
        val records = ArrayList<JsPluginRecord>()
        val failures = ArrayList<PresetFailure>()
        val seenPluginIds = HashSet<String>()
        val seenAppIds = HashSet<String>()
        for ((pluginId, metaJson, scriptText) in inputs) {
            val assetPath = "$JS_APP_ASSET_DIR/$pluginId"
            if (!seenPluginIds.add(pluginId)) {
                failures.add(PresetFailure(pluginId, assetPath, "duplicate_plugin_id"))
                continue
            }
            when (val result = install(pluginId, metaJson, scriptText)) {
                is InstallResult.Ok -> {
                    var appClash = false
                    for (app in result.record.meta.apps) {
                        if (!seenAppIds.add(app.id)) {
                            failures.add(PresetFailure(pluginId, assetPath, "duplicate_app_id:${app.id}"))
                            appClash = true
                        }
                    }
                    if (!appClash) records.add(result.record)
                }
                is InstallResult.Fail -> failures.add(PresetFailure(pluginId, assetPath, result.reason))
            }
        }
        return LoadReport(records = records, failures = failures)
    }

    /**
     * Rhino 只解析、不执行：脚本语法错返回错误摘要，语法通过返回 null。
     * 解析不产生任何宿主调用（无网络、无编辑器、无对话框），恶意脚本
     * 在此环节只能暴露语法，不能拿到能力。
     *
     * 语言版本与生产引擎一致（RhinoSandbox：解释执行 + ES6）：宿主引擎
     * 的语言版本上限就是 ES6，async/await 与展开语法在此解析不过——
     * 预设脚本必须写成 ES6 形态（Promise 链 + Object.assign/concat），
     * 否则安装时就拒收，不等到运行时才暴露。
     */
    fun checkScriptSyntax(scriptText: String, sourceName: String): String? {
        val cx = RhinoContext.enter()
        return try {
            cx.optimizationLevel = -1
            cx.languageVersion = RhinoContext.VERSION_ES6
            cx.compileString(scriptText, sourceName, 1, null)
            null
        } catch (e: Exception) {
            e.javaClass.simpleName + ": " + (e.message ?: "")
        } finally {
            RhinoContext.exit()
        }
    }

    /**
     * 注册声明核对（静态文本核对，不执行脚本）：脚本须含有插件注册调用、
     * manifest 的插件 id 字面量与每个应用入口 id 字面量（单／双引号均可）。
     * 自述与清单对不上说明脚本与 manifest 不是同一套，直接拒装。
     */
    fun declaresRegistration(scriptText: String, meta: JsPluginMeta): Boolean {
        if (!scriptText.contains("foxy.plugin.register")) return false
        if (!containsIdLiteral(scriptText, meta.id)) return false
        return meta.apps.all { app ->
            scriptText.contains("foxy.app.register") && containsIdLiteral(scriptText, app.id)
        }
    }

    private fun containsIdLiteral(scriptText: String, id: String): Boolean =
        scriptText.contains("\"$id\"") || scriptText.contains("'$id'")

    /** 脚本字节的 SHA-256（小写 hex），作记录的 content-addressed 摘要。 */
    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    /**
     * 加载 3 个内置预设（进程内一次；重复调用返回缓存报告）。
     * 读 assets -> 安装；任一环节对单项失败只影响该项。
     */
    @Synchronized
    fun load(context: Context): LoadReport {
        loadedReport?.let { return it }
        val inputs = ArrayList<Triple<String, String, String>>()
        val failures = ArrayList<PresetFailure>()
        for (entry in BUNDLED_PRESETS) {
            val metaPath = "$JS_APP_ASSET_DIR/${entry.assetBase}.json"
            val scriptPath = "$JS_APP_ASSET_DIR/${entry.assetBase}.js"
            val metaBytes = readAssetBytes(context, metaPath)
            val scriptBytes = readAssetBytes(context, scriptPath)
            if (metaBytes == null) {
                failures.add(PresetFailure(entry.pluginId, metaPath, "asset_missing"))
                DiagLog.e("js-apps", "preset_asset_missing", mapOf("pluginId" to entry.pluginId))
                continue
            }
            if (scriptBytes == null) {
                failures.add(PresetFailure(entry.pluginId, scriptPath, "asset_missing"))
                DiagLog.e("js-apps", "preset_asset_missing", mapOf("pluginId" to entry.pluginId))
                continue
            }
            inputs.add(
                Triple(
                    entry.pluginId,
                    metaBytes.toString(Charsets.UTF_8),
                    scriptBytes.toString(Charsets.UTF_8),
                ),
            )
        }
        val installed = installAll(inputs)
        val report = LoadReport(
            records = installed.records,
            failures = failures + installed.failures,
        )
        for (failure in report.failures) {
            DiagLog.e(
                "js-apps", "preset_install_failed",
                mapOf("pluginId" to failure.pluginId, "reason" to failure.reason),
            )
        }
        loadedReport = report
        return report
    }

    /** 未加载时加载并返回报告（插件目录调用；启动后恒命中缓存）。 */
    fun ensureLoaded(context: Context): LoadReport =
        loadedReport ?: load(context)

    /** 测试／重载用：清进程缓存（下次 load 重新读盘）。 */
    @Synchronized
    fun clearCacheForTest() {
        loadedReport = null
    }

    // ---- 内部 ----

    /** 有界读 assets（上限 256 KiB + 1，超限返回 null 并记错）。 */
    private fun readAssetBytes(context: Context, assetPath: String): ByteArray? {
        return runCatching {
            context.assets.open(assetPath).use { input ->
                val cap = JsPluginMeta.MAX_SCRIPT_BYTES + 1
                val buf = ByteArray(8192)
                val out = java.io.ByteArrayOutputStream()
                var total = 0
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > cap) return null
                    out.write(buf, 0, n)
                }
                out.toByteArray()
            }
        }.getOrElse {
            if (it is IOException) {
                DiagLog.w(
                    "js-apps", "asset_read_failed",
                    mapOf("path" to assetPath, "error" to it.javaClass.simpleName),
                )
            }
            null
        }
    }
}
