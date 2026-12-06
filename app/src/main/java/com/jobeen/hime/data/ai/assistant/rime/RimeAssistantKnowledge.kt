/* SPDX-License-Identifier: LGPL-2.1-or-later */

package com.jobeen.hime.data.ai.assistant.rime

import android.content.Context
import com.jobeen.hime.data.RimeAssistantFiles
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

/** Bundled reference data has a separate, exact allowlist; it never reads the profile directory. */
internal class RimeAssistantKnowledge(private val openAsset: (String) -> ByteArray) {
    constructor(context: Context) : this({ name ->
        context.assets.open("assistants/rime/$name").use { it.readBytes() }
    })

    /**
     * Null when no knowledge base is bundled: the rime-knowledge subtree
     * (knowledge/, schema-test/, skills/, rime-prompts.json) is not shipped
     * — no open-source license, only a narrow in-app grant that is explicitly
     * not a grant to this project — so reads degrade to "unavailable" instead
     * of failing. A present manifest is still validated strictly (tampered
     * manifest, bad path or bad hash still throws); only absence degrades.
     * The four top-level prompt files (system.md, SKILL.md, index.md,
     * references/configuration.md) are kept and are read directly, never
     * through this gate.
     */
    private val hashes: Map<String, String>? by lazy {
        val bytes = try {
            openAsset("source-manifest.json")
        } catch (_: Exception) {
            return@lazy null
        }
        val manifest = Json.parseToJsonElement(bytes.toString(Charsets.UTF_8)).jsonObject
        val version = manifest["version"] as? JsonPrimitive
        require(version != null && !version.isString && version.intOrNull == 1) { "Unsupported Rime knowledge manifest" }
        manifest.getValue("files").jsonObject.mapValues { (path, value) ->
            require(path.startsWith("rime-knowledge/") && path.split('/').all { part ->
                part.isNotEmpty() && !part.startsWith('.') && part.all { it.isLetterOrDigit() || it in "_.-" }
            }) { "Invalid Rime knowledge manifest path" }
            val hash = (value as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty()
            require(hash.matches(Regex("[0-9a-f]{64}"))) { "Invalid Rime knowledge source hash" }
            hash
        }.also { require(it.isNotEmpty()) { "Empty Rime knowledge manifest" } }
    }

    /** False when no knowledge base is bundled; knowledge reads then degrade to "unavailable". */
    val isAvailable: Boolean get() = hashes != null

    fun read(request: JsonObject): JsonObject {
        require(request.keys.all { it in setOf("type", "path", "offset", "limit") }) { "Unknown Rime knowledge request field" }
        require(string(request, "type") == "read_knowledge") { "Unsupported Rime knowledge request" }
        val path = string(request, "path")
        val offset = integer(request, "offset", 0)
        val limit = integer(request, "limit", DEFAULT_PAGE_CHARACTERS)
        // 范围是请求形态校验，与知识库是否存在无关：降级态也拒绝越界页。
        require(offset >= 0 && limit in 1..MAX_PAGE_CHARACTERS) { "Invalid Rime knowledge page range" }
        val known = hashes ?: return buildJsonObject {
            put("path", path); put("unavailable", true)
        }
        val hash = known[path] ?: error("Unknown Rime knowledge resource: $path")
        val bytes = openAsset(path)
        require(RimeAssistantFiles.digest(bytes) == hash) { "Rime knowledge source hash mismatch: $path" }
        val content = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
        require(offset <= content.length && !insideSurrogatePair(content, offset)) { "Invalid Rime knowledge offset" }
        var next = minOf(content.length.toLong(), offset.toLong() + limit).toInt()
        if (insideSurrogatePair(content, next)) next--
        require(next > offset || offset == content.length) { "Rime knowledge page limit splits a Unicode code point" }
        return buildJsonObject {
            put("path", path); put("sha256", hash); put("bytes", bytes.size)
            put("offset", offset); put("nextOffset", next); put("totalCharacters", content.length)
            put("complete", next == content.length); put("content", content.substring(offset, next))
        }
    }

    private fun insideSurrogatePair(text: String, offset: Int): Boolean =
        offset > 0 && offset < text.length && text[offset - 1].isHighSurrogate() && text[offset].isLowSurrogate()

    private fun integer(request: JsonObject, name: String, default: Int): Int {
        val value = request[name] ?: return default
        require(value is JsonPrimitive && !value.isString && value.intOrNull != null) { "Rime knowledge $name must be an integer" }
        return value.int
    }

    private fun string(request: JsonObject, name: String): String =
        (request[name] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: error("Rime knowledge $name must be a string")

    companion object {
        const val MAX_REQUESTS = 4
        const val DEFAULT_PAGE_CHARACTERS = 4096
        const val MAX_PAGE_CHARACTERS = 16384
    }
}
