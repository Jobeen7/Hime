// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

/**
 * 用户导入的 JS 工具栏插件的宿主侧存储（F16 管理层）。
 *
 * 目录形态（filesDir 下）：
 * - js_toolbar_plugins/<id>/plugin.js（脚本原文）
 * - js_toolbar_plugins/<id>/meta.json（导入时取到的元数据 + 内容摘要）
 *
 * 两处写入按“先脚本后元数据”推进：脚本先以内容摘要命名落盘，
 * 再提交元信息；提交失败或进程中断时，旧元信息仍指向完整的旧脚本。
 * [list] 会在返回前剔除脚本文件已丢失或摘要不符的记录，因此任何一次
 * 读都是“能跑的那批”。覆盖保存时只替换脚本与元信息，不动
 * [JsPluginSecrets] 里已经存下的设置与密钥：那是按插件 id 分键的，
 * 同名插件升级后用户不必重新填一遍密钥。
 */
class JsPluginStore(private val filesDir: File) {

    fun pluginsDir(): File = File(filesDir, DIR_NAME)

    fun pluginDir(id: String): File = File(pluginsDir(), id)

    fun scriptFile(id: String, digest: String?): File =
        File(pluginDir(id), if (digest == null) LEGACY_SCRIPT_NAME else "$id.$digest.js")

    fun metaFile(id: String): File = File(pluginDir(id), META_NAME)

    /** 全部已导入插件；脚本文件缺失或摘要不符的记录会被清掉而不是留在列表里点了报错。 */
    @Synchronized
    fun list(): List<JsPluginRecord> {
        val dir = pluginsDir()
        if (!dir.isDirectory) return emptyList()
        val records = mutableListOf<JsPluginRecord>()
        dir.listFiles()?.forEach { pluginDir ->
            val record = readRecord(pluginDir) ?: return@forEach
            val script = scriptFile(record.meta.id, record.scriptDigest)
            if (!script.isFile) {
                // 孤儿元数据：脚本丢了，整条删掉，不留点了报错的记录。
                runCatching { pluginDir.deleteRecursively() }
                return@forEach
            }
            if (record.scriptDigest != null &&
                digest(script.readBytes()) != record.scriptDigest
            ) {
                runCatching { pluginDir.deleteRecursively() }
                return@forEach
            }
            records += record
        }
        return records.sortedBy { it.importedAt }
    }

    @Synchronized
    fun get(id: String): JsPluginRecord? {
        if (!JsPluginMeta.isValidId(id)) return null
        val record = readRecord(pluginDir(id)) ?: return null
        if (!scriptFile(id, record.scriptDigest).isFile) return null
        return record
    }

    @Synchronized
    fun readScript(id: String): String? {
        val record = get(id) ?: return null
        return runCatching { scriptFile(id, record.scriptDigest).readText() }.getOrNull()
    }

    fun importedIds(): Set<String> = list().map { it.meta.id }.toSet()

    /**
     * 保存（或覆盖）一个插件。
     *
     * 覆盖时只替换脚本与元信息，不动已存的设置与密钥。
     */
    @Synchronized
    fun save(record: JsPluginRecord, script: String): Boolean {
        val id = record.meta.id
        if (!JsPluginMeta.isValidId(id)) return false
        val bytes = script.toByteArray(Charsets.UTF_8)
        if (bytes.size > JsPluginMeta.MAX_SCRIPT_BYTES) return false
        val dir = pluginDir(id)
        if (!dir.isDirectory && !dir.mkdirs()) return false
        val stored = record.copy(scriptDigest = digest(bytes))
        val target = scriptFile(id, stored.scriptDigest)
        return runCatching {
            val staged = File.createTempFile("import-", ".tmp", dir)
            try {
                FileOutputStream(staged).use { output -> output.write(bytes); output.fd.sync() }
                check(staged.renameTo(target)) { "Cannot publish imported plugin script" }
            } finally {
                staged.delete()
            }
            metaFile(id).writeText(stored.encode())
            // 旧摘要的脚本文件不再被引用，清掉。
            dir.listFiles()
                ?.filter { it.name.endsWith(".js") && it != target }
                ?.forEach { it.delete() }
            true
        }.getOrDefault(false)
    }

    /** 删除一个插件：脚本与元数据一起删；已存的密钥由调用方另行按插件清掉。 */
    @Synchronized
    fun delete(id: String): Boolean {
        if (!JsPluginMeta.isValidId(id)) return false
        return runCatching { pluginDir(id).deleteRecursively() }.getOrDefault(false)
    }

    private fun readRecord(dir: File): JsPluginRecord? {
        val meta = File(dir, META_NAME)
        if (!meta.isFile) return null
        val record = runCatching { JsPluginRecord.decode(meta.readText()) }.getOrNull() ?: return null
        if (record.meta.id != dir.name) return null
        return record
    }

    companion object {
        const val DIR_NAME = "js_toolbar_plugins"
        const val META_NAME = "meta.json"
        const val LEGACY_SCRIPT_NAME = "plugin.js"

        fun digest(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256")
            .digest(bytes).joinToString("") { "%02x".format(it) }
    }
}
