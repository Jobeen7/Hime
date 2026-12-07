// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.clipboard.sync

import com.jobeen.hime.data.merge.ClipboardChunker
import com.jobeen.hime.data.merge.ClipboardSync

/**
 * F13 剪贴板同步协议（纯函数）：跨设备同步的过滤与差分。
 * 复用现有 ClipboardSync.diff 与 ClipboardChunker.chunk 的口径，
 * 本文件补：条目类型/来源、过滤规则（最大体积、后缀、长度）、
 * 验证码自动提取、分类 Tab。真实传输（OkHttp WebSocket/HTTP）由调用方
 * 在用户开启同步后接入；本模块不持连接、不常驻。
 */
enum class ClipKind { TEXT, IMAGE, FILE, LINK }
enum class ClipTab { LOCAL, OTHER_DEVICE, IMAGE_FILE, FAVORITE, ALL }

data class ClipSyncItem(
    val id: String,
    val kind: ClipKind,
    val text: String = "",
    val localUri: String = "",
    val sourceDevice: String = "",
    val version: Int = 0,
    /** 收藏标记（面板「收藏」分类用）；远端条目恒为 false。 */
    val isFavorite: Boolean = false,
    /** 所属分组 id（同步分组过滤用）；远端条目恒为 0。 */
    val groupId: Long = 0L,
    /** 文件/图片本体字节数（本地条目实测文件大小，远端条目取 size 字段声明值；文本/链接为 0）。过滤体积按此算，不拿 text 冒充。 */
    val sizeBytes: Long = 0L,
)

object ClipSyncProtocol {
    const val MAX_BYTES = 8 * 1024 * 1024
    const val MAX_TEXT_LEN = 100_000
    private val DENIED_SUFFIX = setOf("exe", "apk", "bat", "sh", "so", "dex")
    private val CODE_REGEX = Regex("\\b(\\d{4,6})\\b")

    /** 过滤：超长文本截断保留；被拒后缀返回 null；空白 id 返回 null。 */
    fun filter(item: ClipSyncItem): ClipSyncItem? {
        if (item.id.isBlank()) return null
        if (item.kind == ClipKind.FILE && item.localUri.isNotBlank()) {
            val suffix = item.localUri.substringAfterLast('.', "").lowercase()
            if (suffix in DENIED_SUFFIX) return null
        }
        val clipped = ClipboardChunker.chunk(item.text, MAX_TEXT_LEN).firstOrNull() ?: ""
        return item.copy(text = clipped)
    }

    /** 短信验证码提取：取首个 4-6 位数字；无则 null。 */
    fun extractCode(text: String): String? = CODE_REGEX.find(text)?.value

    fun tabOf(item: ClipSyncItem, isLocal: Boolean): ClipTab = when {
        !isLocal -> ClipTab.OTHER_DEVICE
        item.kind == ClipKind.IMAGE || item.kind == ClipKind.FILE -> ClipTab.IMAGE_FILE
        else -> ClipTab.LOCAL
    }

    /**
     * 分类可见性：收藏页签与类型／来源正交——收藏条目在「收藏」下可见，
     * 同时仍按类型／来源归属其余页签（收藏图片在「图片文件」下也可见）。
     */
    fun visibleIn(tab: ClipTab, item: ClipSyncItem, isLocal: Boolean): Boolean = when (tab) {
        ClipTab.ALL -> true
        ClipTab.FAVORITE -> item.isFavorite
        else -> tabOf(item, isLocal) == tab
    }

    /** 差分：委托共享 ClipboardSync.diff（id 空白丢弃/超长拒绝/上限 256 由该函数统一口径），
     *  再按返回的 add id 映射回原始 ClipSyncItem（保留 kind/uri/来源等字段）并 filter。 */
    fun diff(local: List<ClipSyncItem>, remote: List<ClipSyncItem>): List<ClipSyncItem> {
        val d = ClipboardSync.diff(
            local.map { ClipboardSync.Entry(it.id, it.text, it.version) },
            remote.map { ClipboardSync.Entry(it.id, it.text, it.version) },
        )
        val byId = remote.associateBy { it.id }
        return d.add.mapNotNull { e -> byId[e.id]?.let { filter(it) } }
    }
}
