// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

/**
 * 统一备份（纯函数）：备份清单组装与完整性校验。条目上限 512，
 * 每个条目记录相对路径、字节数与校验和；加密由调用方在文件层
 * 完成，本模块只校验清单，不做 IO，不占大内存。
 *
 * 还原分两段：[verify] 先完整校验清单（解析失败零写入），
 * 再由 [restoreEntries] 过滤设备本地条目后才进入写入段。
 */
object UnifiedBackup {

    const val MAX_ENTRIES = 512
    const val SCHEMA = 1

    /**
     * 设备本地路径：还原时整表跳过回写（路径为清单条目的 file 名，
     * 含 .xml 后缀或子目录前缀均命中），内容为本机状态而非用户数据：
     * 语音模型/更新记录、数据库维护标记、同步账号配置、多目录状态。
     */
    val DEVICE_LOCAL_PATHS: Set<String> = setOf(
        "speech_model_prefs",
        "wanxiang_update",
        "db_maintenance",
        "user_dict_sync",
        "scheme_dirs",
    )

    data class Entry(val path: String, val bytes: Long, val checksum: String)

    data class Manifest(val schema: Int, val entries: List<Entry>)

    private fun isHex8(s: String): Boolean = s.length == 8 && s.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
    private fun isSafePath(s: String): Boolean =
        s.isNotBlank() && !s.startsWith("/") && !s.contains("..") && !s.contains("\\")

    fun isDeviceLocalPath(path: String): Boolean {
        val base = path.substringAfterLast('/').substringAfterLast('\\')
        val stem = base.removeSuffix(".xml")
        return stem in DEVICE_LOCAL_PATHS
    }

    /** 还原写入段：去掉设备本地条目，保留其余待写条目。 */
    fun restoreEntries(manifest: Manifest): List<Entry> =
        manifest.entries.filter { !isDeviceLocalPath(it.path) }

    fun build(entries: List<Entry>): Manifest? {
        if (entries.any { !isSafePath(it.path) || it.bytes < 0 || !isHex8(it.checksum) }) return null
        if (entries.distinctBy { it.path }.size != entries.size) return null
        if (entries.size > MAX_ENTRIES) return null
        return Manifest(SCHEMA, entries)
    }

    /** 校验清单：schema、路径、条目数全部合法才返回 true。 */
    fun verify(manifest: Manifest): Boolean {
        if (manifest.schema != SCHEMA) return false
        if (manifest.entries.size > MAX_ENTRIES) return false
        if (manifest.entries.isEmpty()) return false
        return manifest.entries.all { isSafePath(it.path) && it.bytes >= 0 && isHex8(it.checksum) } &&
            manifest.entries.distinctBy { it.path }.size == manifest.entries.size
    }
}
