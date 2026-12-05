/* SPDX-License-Identifier: LGPL-2.1-or-later */

package com.jobeen.hime.data.ai.assistant

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CodingErrorAction
import java.util.UUID

/**
 * 待应用提案的持久化：只存脱敏数据（目标、指纹、连接身份、回复
 * JSON、读请求、摘要、差异），不存编辑器、不存密钥、不存读结果正文。
 *
 * 一个工作区一种（kind）只留最后一份已审阅提案，归属用 UUID
 * token 定：新发送／新页面先占 token，旧页面既不能覆盖也不能
 * 清掉它。恢复时仍须经工作区的重读＋重提案校验，存量本身不是
 * 执行授权。
 *
 * Hime 适配（来源：配置助手移植 S1）：构造直接拿 state 文件，
 * 不拿 Context——纯 JVM 单测可用临时目录跑；落点固定在
 * noBackupFilesDir 下（系统备份与用户数据备份都不带走它）。
 */
data class AssistantPendingRecord(
    val target: String,
    val fingerprint: String,
    val connection: AssistantConnection,
    val response: JsonObject,
    val readBatches: List<JsonArray>,
    val summary: String,
    val diff: String,
)

data class AssistantStoredPending(val token: String, val record: AssistantPendingRecord)

class AssistantPendingStore(stateFile: File, kind: String) {
    private val kind = kind.also { AssistantHistoryCodec.key(it) }
    private val stateFile = stateFile.absoluteFile.normalize()
    private val ownerKey = stateFile.path
    private val pathLock by lazy {
        synchronized(pathLocks) { pathLocks.getOrPut(stateFile.absolutePath) { Any() } }
    }

    /** 一次新发送即可替换掉损坏的旧记录，不必先解出它。 */
    suspend fun begin(): String {
        val token = UUID.randomUUID().toString()
        // 先在内存占位再挂起：IO 调度不能让旧 begin 盖掉新 begin，
        // 上一份提案此刻即失去应用能力。
        synchronized(memoryTokens) { memoryTokens[ownerKey] = token }
        return locked { writeState(token, null); token }
    }

    /** 损坏与 IO 失败只上报，不删、不重置存量数据。 */
    suspend fun read(): AssistantStoredPending? = locked {
        val state = readState() ?: return@locked null
        val pending = state.pending?.let { AssistantStoredPending(state.token, decodeRecord(it)) }
        adoptIfUnreserved(state.token)
        pending
    }

    suspend fun save(token: String, record: AssistantPendingRecord): Boolean = locked {
        if (!validToken(token) || readState()?.token != token) return@locked false
        adoptIfUnreserved(token)
        if (!isCurrentInMemory(token)) return@locked false
        writeState(token, encodeRecord(validated(record)))
    }

    /** 归属看信封 token，包括没有提案的空信封。 */
    suspend fun isCurrent(token: String): Boolean = locked {
        if (!validToken(token) || readState()?.token != token) return@locked false
        adoptIfUnreserved(token)
        isCurrentInMemory(token)
    }

    /** 不挂起、不碰磁盘：提案真正执行前一刻用它复核归属。 */
    fun isCurrentInMemory(token: String): Boolean = synchronized(memoryTokens) {
        memoryTokens[ownerKey] == token
    }

    suspend fun clear(token: String): Boolean {
        if (!validToken(token)) return false
        val replacement = UUID.randomUUID().toString()
        var reserved = reserveClear(token, replacement, adopt = false)
        if (!reserved && synchronized(memoryTokens) { memoryTokens.containsKey(ownerKey) }) return false
        return locked {
            if (readState()?.token != token) return@locked false
            if (!reserved) reserved = reserveClear(token, replacement, adopt = true)
            reserved && writeState(replacement, null)
        }
    }

    private fun adoptIfUnreserved(token: String) = synchronized(memoryTokens) {
        if (!memoryTokens.containsKey(ownerKey)) memoryTokens[ownerKey] = token
    }

    private fun reserveClear(token: String, replacement: String, adopt: Boolean): Boolean =
        synchronized(memoryTokens) {
            val current = memoryTokens[ownerKey]
            if (current == token || (adopt && current == null)) {
                memoryTokens[ownerKey] = replacement
                true
            } else false
        }

    private suspend fun <T> locked(operation: () -> T): T = withContext(Dispatchers.IO) {
        synchronized(pathLock) { operation() }
    }

    private data class State(val token: String, val pending: JsonObject?)

    private fun readState(): State? {
        // 纯 java.io 原子写（不用 AtomicFile：JVM 单测跑不了 Android
        // 桩方法）。崩溃恢复：目标缺失时读 .bak（上一次提交前的旧份）。
        val file = when {
            stateFile.exists() -> stateFile
            File(stateFile.path + ".bak").exists() -> File(stateFile.path + ".bak")
            else -> return null
        }
        if (!file.isFile) throw IOException("Invalid assistant pending state file")
        val bytes = file.inputStream().use(::boundedBytes)
        val text = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
        val state = Json.parseToJsonElement(text).jsonObject
        require(state.keys == setOf("version", "token") || state.keys == setOf("version", "token", "pending")) {
            "Unknown assistant pending envelope field"
        }
        val version = state["version"] as? JsonPrimitive
        require(version != null && !version.isString && version.intOrNull == 1) {
            "Unsupported assistant pending version"
        }
        val token = string(state, "token", 36)
        require(validToken(token)) { "Invalid assistant pending token" }
        val pending = state["pending"]
        require(pending == null || pending is JsonObject) { "Invalid assistant pending record" }
        return State(token, pending as? JsonObject)
    }

    private fun writeState(token: String, pending: JsonObject?): Boolean {
        if (!isCurrentInMemory(token)) return false
        val text = buildJsonObject {
            put("version", 1); put("token", token)
            if (pending != null) put("pending", pending)
        }.toString()
        val encoded = Charsets.UTF_8.newEncoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).encode(CharBuffer.wrap(text))
        require(encoded.remaining() <= MAX_BYTES) { "Assistant pending state exceeds the byte limit" }
        val bytes = ByteArray(encoded.remaining()).also { encoded.get(it) }
        val parent = checkNotNull(stateFile.parentFile)
        if (!parent.isDirectory && !parent.mkdirs()) throw IOException("Unable to create assistant pending directory")
        // AtomicFile 在部分文件系统错误上只记日志不抛：先拒掉非文件
        // 形态，免得 startWrite 把它当旧备份或半成品写。
        for (file in listOf(stateFile, File(stateFile.path + ".bak"), File(stateFile.path + ".new"))) {
            if (file.exists() && !file.isFile) throw IOException("Invalid assistant pending state file")
        }
        if (!isCurrentInMemory(token)) return false
        // 同目录写 .new → fsync → 旧份挪 .bak → .new 改名到位 → 删 .bak。
        // 任一步失败都把 .bak 挪回原位，存量不丢。
        val newFile = File(stateFile.path + ".new")
        val bakFile = File(stateFile.path + ".bak")
        if (newFile.exists() && !newFile.delete()) throw IOException("Unable to clear assistant pending write")
        try {
            FileOutputStream(newFile).use { output ->
                output.write(bytes)
                output.flush()
                output.fd.sync()
            }
            if (stateFile.exists() && !stateFile.renameTo(bakFile)) {
                throw IOException("Unable to back up assistant pending state")
            }
            if (!newFile.renameTo(stateFile)) {
                if (bakFile.exists()) bakFile.renameTo(stateFile)
                throw IOException("Unable to commit assistant pending state")
            }
            bakFile.delete()
        } catch (error: Throwable) {
            newFile.delete()
            if (!stateFile.exists() && bakFile.exists()) bakFile.renameTo(stateFile)
            throw error
        }
        return isCurrentInMemory(token)
    }

    private fun boundedBytes(input: InputStream): ByteArray {
        val result = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            if (count > MAX_BYTES - result.size()) throw IOException("Assistant pending state exceeds the byte limit")
            result.write(buffer, 0, count)
        }
        return result.toByteArray()
    }

    private fun validated(record: AssistantPendingRecord): AssistantPendingRecord {
        require(record.target.isNotBlank() && record.target.length <= MAX_TARGET) {
            "Invalid assistant pending target"
        }
        require(record.fingerprint.isNotBlank() && record.fingerprint.length <= MAX_FINGERPRINT) {
            "Invalid assistant pending fingerprint"
        }
        require(record.summary.length <= MAX_SUMMARY && record.diff.length <= MAX_DIFF) {
            "Assistant pending review exceeds the text limit"
        }
        val connection = record.connection
        require(connection.model.isNotBlank() && connection.model.length <= 256 && connection.revision.length <= 128) {
            "Invalid assistant pending connection identity"
        }
        AssistantProtocol.endpoint(connection)
        val response = AssistantProtocol.reply(record.response.toString())
        require(record.readBatches.size <= 4 && record.readBatches.all { it.size <= 16 }) {
            "Too many assistant pending read requests"
        }
        val batches = record.readBatches.map { batch -> JsonArray(batch.map(::readRequest)) }
        return record.copy(response = response, readBatches = batches)
    }

    /** 只认原始的扁平请求参数；结果正文没有存储字段。 */
    private fun readRequest(raw: JsonElement): JsonObject {
        val request = raw as? JsonObject ?: error("Invalid assistant pending read request")
        val type = string(request, "type", 32)
        val allowed = when (type) {
            "context" -> setOf("type")
            "document", "example" -> setOf("type", "name")
            "read_file" -> setOf("type", "path", "startLine", "endLine")
            "read_knowledge" -> setOf("type", "path", "offset", "limit")
            else -> error("Unknown assistant pending read request")
        }
        require(request.keys.all { it in allowed }) { "Unknown assistant pending read field" }
        if (type in setOf("document", "example")) string(request, "name", MAX_TARGET)
        if (type in setOf("read_file", "read_knowledge")) string(request, "path", MAX_TARGET)
        for (name in listOf("startLine", "endLine", "offset", "limit")) {
            val value = request[name] ?: continue
            require(value is JsonPrimitive && !value.isString && value.intOrNull != null &&
                value.int >= if (name == "offset") 0 else 1) {
                "Invalid assistant pending read range"
            }
        }
        return buildJsonObject { request.forEach { (key, value) -> put(key, value) } }
    }

    private fun encodeRecord(record: AssistantPendingRecord): JsonObject = buildJsonObject {
        put("target", record.target); put("fingerprint", record.fingerprint)
        put("connection", buildJsonObject {
            put("endpoint", record.connection.endpoint); put("model", record.connection.model)
            put("protocol", record.connection.protocol); put("revision", record.connection.revision)
        })
        put("response", record.response); put("readBatches", JsonArray(record.readBatches))
        put("summary", record.summary); put("diff", record.diff)
    }

    private fun decodeRecord(value: JsonObject): AssistantPendingRecord {
        require(value.keys == setOf("target", "fingerprint", "connection", "response", "readBatches", "summary", "diff")) {
            "Unknown assistant pending record field"
        }
        val connection = value.getValue("connection").jsonObject
        require(connection.keys == setOf("endpoint", "model", "protocol", "revision")) {
            "Unknown assistant pending connection field"
        }
        return validated(AssistantPendingRecord(
            target = string(value, "target", MAX_TARGET),
            fingerprint = string(value, "fingerprint", MAX_FINGERPRINT),
            connection = AssistantConnection(
                endpoint = string(connection, "endpoint", 4096),
                model = string(connection, "model", 256),
                protocol = string(connection, "protocol", 32),
                revision = string(connection, "revision", 128),
            ),
            response = value.getValue("response").jsonObject,
            readBatches = value.getValue("readBatches").jsonArray.map { it.jsonArray },
            summary = string(value, "summary", MAX_SUMMARY),
            diff = string(value, "diff", MAX_DIFF),
        ))
    }

    private fun string(value: JsonObject, key: String, limit: Int): String {
        val text = value[key] as? JsonPrimitive
        require(text != null && text.isString && text.content.length <= limit) {
            "Invalid assistant pending string field"
        }
        return text.content
    }

    private fun validToken(value: String): Boolean =
        value.length == 36 && runCatching { UUID.fromString(value).toString() == value }.getOrDefault(false)

    companion object {
        const val MAX_BYTES = 8 * 1024 * 1024
        const val MAX_TARGET = 4096
        const val MAX_FINGERPRINT = 256
        const val MAX_SUMMARY = 32 * 1024
        const val MAX_DIFF = 1024 * 1024
        private val pathLocks = mutableMapOf<String, Any>()
        private val memoryTokens = mutableMapOf<String, String>()

        /** 生产入口：`noBackupFilesDir/assistant_pending/<kind>.json`。 */
        fun create(context: android.content.Context, kind: String): AssistantPendingStore {
            val file = File(context.noBackupFilesDir, "assistant_pending/$kind.json")
            return AssistantPendingStore(file, kind)
        }
    }
}
