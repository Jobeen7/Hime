// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.clipboard.sync

import android.content.Context
import com.jobeen.hime.base.util.appScope
import com.jobeen.hime.data.clipboard.sync.ClipKind
import com.jobeen.hime.data.clipboard.sync.ClipSyncItem
import com.jobeen.hime.data.clipboard.sync.ClipSyncTransport.ClipCascadeClient
import com.jobeen.hime.data.clipboard.sync.ClipSyncTransport.OneClipClient
import com.jobeen.hime.data.clipboard.sync.ClipSyncTransport.SyncClipboardClient
import com.jobeen.hime.data.database.ClipboardDatabase
import com.jobeen.hime.data.database.ClipboardRecord
import com.jobeen.hime.data.manager.ClipboardManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.IOException
import java.util.concurrent.atomic.AtomicLong

/**
 * F13 跨设备同步协调器（显式触发，不常驻）：
 *
 * - 拉取：按后端取远端条目 → 过滤规则 → 与本地 Room 快照做
 *   [ClipSyncProtocol.diff] → 新条目经 [ClipboardManager.addRemoteEntry]
 *   入库（remoteSource＝1、来源设备＝服务端档案地址）；
 * - 推送：把本地最新一条文本条目推上服务端（SyncClipboard/OneClip；
 *   ClipCascade 走一次 STOMP 会话发送后关闭）；
 * - 未配置服务端时直接返回 [SyncResult.NotConfigured]，不发起任何网络调用；
 *   全部网络错误收敛为 [SyncResult.Failed]，不抛到调用方。
 *
 * 快捷同步（[maybeAutoSync]）：仅在用户开启 quick_sync 且已配置时，
 * 在新复制入库后触发一次 [syncNow]；5 秒内节流一次，避免连续复制
 * 打爆服务端。同步本身不在键盘热路径上跑（IO 线程＋显式触发）。
 */
object ClipSyncCoordinator {

    sealed interface SyncResult {
        data object NotConfigured : SyncResult
        data class Succeeded(
            val pulled: Int,
            val pushed: Int,
            val rejected: Int,
        ) : SyncResult
        data class Failed(val reason: String) : SyncResult
    }

    private val syncMutex = Mutex()
    private val lastAutoSyncAt = AtomicLong(0L)
    private const val AUTO_SYNC_MIN_INTERVAL_MS = 5_000L
    /** B4(a)：历史分页上限（服务端每页约 50 条，20 页即约 1000 条封顶，防失控循环）。 */
    private const val MAX_HISTORY_PAGES = 20

    fun isConfigured(context: Context): Boolean =
        ClipSyncPrefs.loadConfig(context.applicationContext).isConfigured

    /** 新复制入库后的快捷同步钩子（ClipboardManager.addEntry 成功后调用）。 */
    fun maybeAutoSync(context: Context) {
        val app = context.applicationContext
        if (!ClipSyncPrefs.isQuickSyncEnabled(app)) return
        if (!isConfigured(app)) return
        val now = System.currentTimeMillis()
        if (now - lastAutoSyncAt.get() < AUTO_SYNC_MIN_INTERVAL_MS) return
        lastAutoSyncAt.set(now)
        appScope.launch(Dispatchers.IO) {
            when (val r = syncNow(app)) {
                is SyncResult.Failed -> Timber.w("clipboard quick-sync failed: ${r.reason}")
                else -> Unit
            }
        }
    }

    /** 一次完整同步（拉＋推），调用方在 IO 线程或协程内调用。 */
    suspend fun syncNow(context: Context): SyncResult {
        val app = context.applicationContext
        val config = ClipSyncPrefs.loadConfig(app)
        if (!config.isConfigured) return SyncResult.NotConfigured
        return syncMutex.withLock {
            runCatching { syncLocked(app, config) }.getOrElse { e ->
                Timber.w(e, "clipboard sync failed")
                SyncResult.Failed(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    private suspend fun syncLocked(app: Context, config: ClipSyncServerConfig): SyncResult {
        val rules = ClipSyncPrefs.loadFilterRules(app)
        val local = loadLocalItems(app)
        val remote = pullRemote(app, config, ClipSyncPrefs.lastRevision(app))
        val filtered = ClipSyncFilter.applyRules(remote.items, rules)
        val incoming = ClipSyncProtocol.diff(local, filtered.accepted)
        var pulled = 0
        for (item in incoming) {
            if (ClipboardManager.addRemoteEntry(app, item)) pulled++
        }
        val pushed = pushLocal(app, config, local, remote.revision)
        ClipSyncPrefs.recordSync(app, System.currentTimeMillis(), remote.revision)
        if (remote.historyCursor != null) {
            ClipSyncPrefs.recordHistoryCursor(app, remote.historyCursor)
        }
        return SyncResult.Succeeded(pulled, pushed, filtered.rejected.size)
    }

    private data class RemoteSnapshot(
        val items: List<ClipSyncItem>,
        val revision: String?,
        val historyCursor: String? = null,
    )

    private suspend fun pullRemote(
        app: Context,
        config: ClipSyncServerConfig,
        lastRevision: String?,
    ): RemoteSnapshot = withContext(Dispatchers.IO) {
        when (config.backend) {
            ClipSyncBackend.SYNC_CLIPBOARD -> {
                val client = SyncClipboardClient(config)
                // B4(a)：历史分页拉取——modifiedAfter 游标只拉更新部分，
                // seenIds 跨页去重、已删跳过（见 ClipSyncWire.mergeHistoryRecords）；
                // 服务端无历史接口（404/405）或首轮异常时回落到只拉最新一条。
                val cursor = ClipSyncPrefs.lastHistoryCursor(app)
                val seenIds = LinkedHashSet<String>()
                val historyItems = ArrayList<ClipSyncItem>()
                var newCursor: String? = null
                var historySupported: Boolean? = null
                for (page in 1..MAX_HISTORY_PAGES) {
                    val pageRecords = runCatching {
                        client.queryHistoryPage(page, cursor)
                    }.getOrNull() ?: break
                    if (pageRecords.isEmpty()) break
                    historySupported = true
                    val merged = ClipSyncWire.mergeHistoryRecords(pageRecords)
                    if (merged.maxLastModified != null &&
                        (newCursor == null || merged.maxLastModified > newCursor)
                    ) {
                        newCursor = merged.maxLastModified
                    }
                    for (record in merged.records) {
                        val item = ClipSyncItem(
                            id = record.hash.ifEmpty {
                                "h" + ClipSyncWire.fnv1aHex(record.text.toByteArray(Charsets.UTF_8))
                            },
                            kind = ClipSyncPrefs.kindOf(record.text),
                            text = record.text,
                            sourceDevice = "syncclipboard",
                            version = record.version,
                        )
                        if (seenIds.add(item.id)) historyItems.add(item)
                    }
                }
                if (historySupported == true) {
                    val current = runCatching { client.fetchCurrent(lastRevision) }.getOrNull()
                    val revision = current?.revision ?: lastRevision
                    val merged = (historyItems + (current?.item?.let { listOf(it.toSyncItem()) }.orEmpty()))
                        .distinctBy { it.id }
                    return@withContext RemoteSnapshot(merged, revision, newCursor)
                }
                val current = client.fetchCurrent(lastRevision)
                val items = current.item?.let { listOf(it.toSyncItem()) }.orEmpty()
                RemoteSnapshot(items, current.revision)
            }
            ClipSyncBackend.ONE_CLIP -> {
                val client = OneClipClient(config)
                val current = client.fetchCurrent()
                val items = current?.let { listOf(it.toSyncItem()) }.orEmpty()
                RemoteSnapshot(items, current?.hash?.takeIf { it.isNotEmpty() })
            }
            ClipSyncBackend.CLIP_CASCADE -> {
                // ClipCascade 是推送型协议：拉取靠 WebSocket 订阅回调，本次
                // 一次性同步只做推送；远端条目由会话内的回调另外入库。
                RemoteSnapshot(emptyList(), lastRevision)
            }
        }
    }

    private suspend fun pushLocal(
        app: Context,
        config: ClipSyncServerConfig,
        local: List<ClipSyncItem>,
        remoteRevision: String?,
    ): Int {
        val rules = ClipSyncPrefs.loadFilterRules(app)
        // 推送候选：只推本机文本／链接；远端拉回的条目不重推（防回环），
        // 再过一遍过滤规则＋敏感检查（分组排除＋敏感内容不上传）。
        val latest = ClipSyncFilter.applyRules(
            local.filter {
                (it.kind == ClipKind.TEXT || it.kind == ClipKind.LINK) && it.sourceDevice.isEmpty()
            },
            rules,
            checkSensitive = true,
        ).accepted.maxByOrNull { it.version } ?: return 0
        return when (config.backend) {
            ClipSyncBackend.SYNC_CLIPBOARD -> {
                val client = SyncClipboardClient(config)
                val current = runCatching { client.fetchCurrent(remoteRevision) }.getOrNull()
                val remoteText = current?.item?.text
                if (remoteText == latest.text) return 0
                client.putCurrent(
                    ClipSyncWire.SyncClipboardItem(
                        id = latest.id,
                        type = "Text",
                        text = latest.text,
                        hash = ClipSyncWire.fnv1aHex(latest.text.toByteArray(Charsets.UTF_8)),
                        hasData = false,
                        dataName = "",
                        size = latest.text.toByteArray(Charsets.UTF_8).size.toLong(),
                    ),
                )
                1
            }
            ClipSyncBackend.ONE_CLIP -> {
                val client = OneClipClient(config)
                val current = runCatching { client.fetchCurrent() }.getOrNull()
                if (current?.text == latest.text) return 0
                client.uploadText(latest.text)
                1
            }
            ClipSyncBackend.CLIP_CASCADE -> {
                val client = ClipCascadeClient(config)
                try {
                    client.connect { payload ->
                        if (payload.type == "text" && payload.payload.isNotBlank()) {
                            appScope.launch(Dispatchers.IO) {
                                ClipboardManager.addRemoteEntry(
                                    app,
                                    ClipSyncItem(
                                        id = "cc" + ClipSyncWire.fnv1aHex(
                                            payload.payload.toByteArray(Charsets.UTF_8),
                                        ),
                                        kind = ClipKind.TEXT,
                                        text = payload.payload,
                                        sourceDevice = "clipcascade",
                                    ),
                                )
                            }
                        }
                    }
                    client.sendClip(
                        ClipSyncWire.ClipCascadePayload(payload = latest.text, type = "text"),
                    )
                    1
                } finally {
                    client.close()
                }
            }
        }
    }

    private suspend fun loadLocalItems(app: Context): List<ClipSyncItem> =
        withContext(Dispatchers.IO) {
            val db = runCatching { ClipboardDatabase.getInstance(app) }.getOrNull()
                ?: return@withContext emptyList()
            runCatching { db.clipboardDao().getAllActive() }.getOrNull().orEmpty()
                .map { it.toSyncItem() }
        }

    // ── 映射 ──

    fun ClipboardRecord.toSyncItem(): ClipSyncItem = ClipSyncItem(
        id = if (id > 0) "c$id" else "cH" + ClipSyncWire.fnv1aHex(text.toByteArray(Charsets.UTF_8)),
        kind = ClipKind.entries.firstOrNull { it.name == kind } ?: ClipKind.TEXT,
        text = text,
        localUri = localUri,
        sourceDevice = sourceDevice,
        version = (timestamp / 1000).toInt().coerceAtLeast(0),
        isFavorite = isFavorite,
        groupId = groupId,
    )

    fun ClipSyncWire.SyncClipboardItem.toSyncItem(): ClipSyncItem = ClipSyncItem(
        id = id.ifEmpty { "h" + ClipSyncWire.fnv1aHex(text.toByteArray(Charsets.UTF_8)) },
        kind = when (type.lowercase()) {
            "image" -> ClipKind.IMAGE
            "file" -> ClipKind.FILE
            "link", "url" -> ClipKind.LINK
            else -> ClipSyncPrefs.kindOf(text)
        },
        text = text,
        localUri = if (hasData) dataName else "",
        sourceDevice = "syncclipboard",
        version = 0,
    )

    /** 连通性测试（设置页按钮用）：只发一次探测请求，不拉取、不推送、不改库。 */
    suspend fun testConnection(context: Context): Boolean {
        val config = ClipSyncPrefs.loadConfig(context.applicationContext)
        if (!config.isConfigured) return false
        return runCatching {
            when (config.backend) {
                ClipSyncBackend.SYNC_CLIPBOARD -> SyncClipboardClient(config).testConnection()
                ClipSyncBackend.ONE_CLIP -> OneClipClient(config).testConnection()
                ClipSyncBackend.CLIP_CASCADE -> {
                    val client = ClipCascadeClient(config)
                    try {
                        client.login() && client.validateSession()
                    } finally {
                        client.close()
                    }
                }
            }
        }.getOrElse { e ->
            Timber.w(e, "clipboard sync test failed")
            false
        }
    }
}
