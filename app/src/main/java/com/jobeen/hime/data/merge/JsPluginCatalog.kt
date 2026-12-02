// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

import android.content.Context
import java.io.File

/**
 * JS 工具栏插件目录（F16 管理层）：已导入插件的内存缓存 + 工具栏入口。
 *
 * 与执行解耦：目录只回答“有哪些插件、每个插件有哪些工具栏入口”，
 * 不持有脚本、不跑引擎。工具栏渲染只读内存缓存，不做 IO；
 * 导入／删除后调 [invalidate]，下次 [ensureLoaded] 重新读盘。
 * 传入 Context 时同时并入 F16b 内置预设（[BundledJsApps]）：已导入
 * 同 id 优先，其余预设追加；损坏／缺失的预设不在目录里，如实见
 * [BundledJsApps.failures]，绝不冒充可用。
 */
object JsPluginCatalog {

    /** 一个工具栏入口：插件 id + 应用 id + 显示名。 */
    data class ToolbarAppRef(val pluginId: String, val appId: String, val label: String)

    data class Spec(
        val id: String,
        val label: String,
        val version: String,
        val hosts: Set<String>,
        val apps: List<JsPluginApp>,
        val sourceName: String,
        val importedAt: Long,
    ) {
        val providerId: String get() = JsPluginMeta.PROVIDER_ID_PREFIX + id
    }

    private val lock = Any()
    private var cached: List<Spec>? = null

    @Volatile
    var revision = 0L
        private set

    fun ensureLoaded(store: JsPluginStore, context: Context? = null): List<Spec> = synchronized(lock) {
        cached ?: run {
            val storeSpecs = store.list().map { it.toSpec() }
            val merged = if (context != null) {
                runCatching { mergeBundled(storeSpecs, BundledJsApps.ensureLoaded(context).records) }
                    .getOrElse { storeSpecs }
            } else {
                storeSpecs
            }
            merged.also { cached = it }
        }
    }

    /**
     * 纯函数：内置预设并进目录（F16b 接线）。已导入同 id 优先（用户导入
     * 覆盖预设），其余预设按清单顺序追加；损坏／缺失的预设不在 records
     * 里，故不在目录里（见 [BundledJsApps.failures]）。
     */
    fun mergeBundled(storeSpecs: List<Spec>, bundled: List<JsPluginRecord>): List<Spec> {
        if (bundled.isEmpty()) return storeSpecs
        val known = storeSpecs.map { it.id }.toHashSet()
        val extra = bundled.filter { known.add(it.meta.id) }.map { it.toSpec() }
        return storeSpecs + extra
    }

    /** 只读内存缓存：未加载过返回空，绝不触发 IO（工具栏热路径用）。 */
    fun cached(): List<Spec> = synchronized(lock) { cached.orEmpty() }

    fun toolbarApps(): List<ToolbarAppRef> = cached().flatMap { spec ->
        spec.apps.map { app ->
            ToolbarAppRef(pluginId = spec.providerId, appId = app.id, label = app.label)
        }
    }

    fun specOf(providerId: String): Spec? = cached().firstOrNull { it.providerId == providerId }

    /** 导入／删除后失效全部缓存声明。 */
    fun invalidate() = synchronized(lock) {
        cached = null
        revision++
    }

    /** 仅供单测/进程重置。 */
    fun resetForTest(specs: List<Spec>? = null) = synchronized(lock) {
        cached = specs
    }

    private fun JsPluginRecord.toSpec(): Spec = Spec(
        id = meta.id,
        label = meta.displayName,
        version = meta.version,
        hosts = meta.hosts.toSet(),
        apps = meta.apps,
        sourceName = sourceName,
        importedAt = importedAt,
    )
}
