// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge
import com.jobeen.hime.data.clipboard.sync.ClipSyncWire
import com.jobeen.hime.base.util.DigestUtil

/** 备份文件 IO（纯抽象）：清单、摘要；Android 文件读写由调用方承载。 */
object BackupIo {
    const val MAX_BYTES = 8 * 1024 * 1024
    data class Blob(val path: String, val bytes: ByteArray)
    interface Store { fun write(path: String, bytes: ByteArray): Boolean; fun read(path: String): ByteArray?; fun list(): List<String> }
    class MemoryStore : Store {
        private val m = linkedMapOf<String, ByteArray>()
        override fun write(path: String, bytes: ByteArray): Boolean { if (path.isBlank() || path.contains("..") || bytes.size > MAX_BYTES) return false; m[path] = bytes.copyOf(); return true }
        override fun read(path: String): ByteArray? = m[path]?.copyOf()
        override fun list(): List<String> = m.keys.toList()
    }
    /** FNV-1a 32 位十六进制：转发唯一实现 [ClipSyncWire.fnv1aHex]，不另起口径。 */
    fun fnv1a(bytes: ByteArray): String = ClipSyncWire.fnv1aHex(bytes)
    /** 清单摘要：SHA-256（P3-2，与修订令牌同口径；32 位 FNV-1a 碰撞会误认清单完好）。 */
    fun sha256(bytes: ByteArray): String = DigestUtil.sha256Hex(bytes)
    fun pack(manifest: UnifiedBackup.Manifest, store: Store): Boolean {
        if (!UnifiedBackup.verify(manifest)) return false
        val payload = manifest.entries.joinToString("\n") { "${it.path}|${it.bytes}|${it.checksum}" }.toByteArray(Charsets.UTF_8)
        return store.write("manifest.txt", payload) && store.write("manifest.digest", sha256(payload).toByteArray(Charsets.UTF_8))
    }
    fun unpack(store: Store): UnifiedBackup.Manifest? {
        val payload = store.read("manifest.txt") ?: return null
        val digest = store.read("manifest.digest")?.toString(Charsets.UTF_8) ?: return null
        if (sha256(payload) != digest) return null
        val entries = payload.toString(Charsets.UTF_8).lines().filter { it.isNotBlank() }.mapNotNull { line -> val p = line.split("|"); if (p.size != 3) null else UnifiedBackup.Entry(p[0], p[1].toLongOrNull() ?: -1, p[2]) }
        return UnifiedBackup.build(entries)
    }
}
