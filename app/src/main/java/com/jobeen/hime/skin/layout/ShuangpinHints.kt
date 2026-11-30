// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.skin.layout

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.util.UUID

/**
 * 双拼提示（C19）：字母键上显韵母提示。
 *
 * 模型移植自上游的 `ShuangpinHints`（方案卡 §B2 C19 的唯一候选，
 * 证据 HEAD 见方案卡）：一枚预设 = 字母 → 韵母短注的映射表，
 * 快照 = 开关 + 选中预设 + 预设表，JSON 文档格式与上游一致
 * （`{"version", "id", "name", "hints": {"q": "iu"}}`，快照文档
 * 为 `hints.json` 同款字段），校验口径亦一致（未知字段、错版、
 * 错类型一律拒绝，不静默修补）。
 *
 * 与上游的两处差别（均有意为之）：
 * - 上游默认关（用户在设置页手动开）；Hime 本项验收是方案驱动
 *   （切双拼方案即见、切全拼即隐），故未存过提示文档时默认快照
 *   为开启（[ShuangpinHints.defaultSnapshot]），开关仍保留在快
 *   照里、供后续设置页接线。
 * - 上游的提示画在键的副标行；Hime 同样走副标行（`AltText` 的
 *   `altText`，见 [ShuangpinHintOverlay]），不另开绘制通道。
 *   字母键原副标（出厂板的长按标点数字）在提示开启期间被提示
 *   顶替显示，长按行为本身不变；切回全拼即恢复原副标。
 */

/** 双拼提示只覆盖的字母表：26 个小写字母。 */
val ShuangpinAlphabet: Set<Char> = ('a'..'z').toSet()

/** Why a hint document or edit is refused; the settings screen words each one. */
enum class ShuangpinHintProblem {
    TOO_LARGE,
    MALFORMED,
    UNKNOWN_FIELD,
    MISSING_FIELD,
    WRONG_TYPE,
    UNSUPPORTED_VERSION,
    INVALID_ID,
    INVALID_NAME,
    TOO_MANY_HINTS,
    INVALID_LETTER,
    DUPLICATE_LETTER,
    HINT_TOO_LONG,
    HINT_HAS_LINE_BREAK,
    TOO_MANY_PRESETS,
    DUPLICATE_PRESET,
    MISSING_SELECTION,
}

/** [field] names the offending JSON key or letter so a hand-written file can be fixed. */
class ShuangpinHintException(
    val problem: ShuangpinHintProblem,
    val field: String? = null,
) : Exception("shuangpin hints: " + problem.name + (field?.let { " ($it)" } ?: ""))

/**
 * One named set of shuangpin key hints: a letter maps to a short annotation drawn on its key.
 *
 * Display data only; it never changes a key action, the engine input or a layout.
 */
data class ShuangpinHintPreset(
    val id: String,
    val name: String,
    val hints: Map<Char, String>,
    val version: Int = CURRENT_VERSION,
) {
    /** Lowercase letters, blank annotations dropped; idempotent. */
    fun normalized(): ShuangpinHintPreset =
        copy(
            hints =
                buildMap {
                    for ((letter, text) in hints) {
                        val trimmed = text.trim()
                        if (trimmed.isNotEmpty()) put(letter.lowercaseChar(), trimmed)
                    }
                },
        )

    @Throws(ShuangpinHintException::class)
    fun validate() {
        check(version == CURRENT_VERSION, ShuangpinHintProblem.UNSUPPORTED_VERSION, "version")
        check(
            id.isNotEmpty() && id.utf8Size() <= MAXIMUM_ID_BYTES && id.all { it in ID_CHARACTERS },
            ShuangpinHintProblem.INVALID_ID,
            "id",
        )
        check(name.isNotBlank() && name.utf8Size() <= MAXIMUM_NAME_BYTES, ShuangpinHintProblem.INVALID_NAME, "name")
        check(hints.size <= MAXIMUM_HINTS, ShuangpinHintProblem.TOO_MANY_HINTS, "hints")
        for ((letter, text) in hints) {
            check(letter in ShuangpinAlphabet, ShuangpinHintProblem.INVALID_LETTER, letter.toString())
            check(text.utf8Size() <= MAXIMUM_HINT_BYTES, ShuangpinHintProblem.HINT_TOO_LONG, letter.toString())
            check(
                text.none { it == '\n' || it == '\r' || it == '\u0000' },
                ShuangpinHintProblem.HINT_HAS_LINE_BREAK,
                letter.toString(),
            )
        }
    }

    /** A user-editable copy: a new identity, the same hints. */
    fun duplicate(newName: String): ShuangpinHintPreset =
        ShuangpinHintPreset(id = UUID.randomUUID().toString().lowercase(), name = newName, hints = hints)

    /** The one-preset document, as shared between devices. */
    @Throws(ShuangpinHintException::class)
    fun encoded(): String {
        val value = normalized()
        value.validate()
        return ShuangpinHintCodec.pretty.encodeToString(JsonElement.serializer(), value.toJson())
    }

    internal fun toJson(): JsonObject =
        buildJsonObject {
            put(
                "hints",
                JsonObject(
                    hints.toSortedMap().entries.associate { (k, v) ->
                        k.toString() to JsonPrimitive(v)
                    },
                ),
            )
            put("id", id)
            put("name", name)
            put("version", version)
        }

    companion object {
        const val CURRENT_VERSION = 1
        const val MAXIMUM_HINTS = 26

        /** A hint is a small annotation on a phone key; longer text could never be read there. */
        const val MAXIMUM_HINT_BYTES = 16
        const val MAXIMUM_ID_BYTES = 64
        const val MAXIMUM_NAME_BYTES = 128

        /** The standard letter rows, in the order the editor lists them. */
        val LETTER_ROWS: List<String> = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")

        private val ID_CHARACTERS: Set<Char> =
            (('0'..'9') + ('A'..'Z') + ('a'..'z') + listOf('-', '_')).toSet()

        /** Strict: unknown fields, a wrong version and wrong JSON types are refused. */
        @Throws(ShuangpinHintException::class)
        fun decode(text: String): ShuangpinHintPreset = fromJson(ShuangpinHintCodec.root(text))

        internal fun fromJson(root: JsonObject): ShuangpinHintPreset {
            ShuangpinHintCodec.rejectUnknown(root, setOf("version", "id", "name", "hints"))
            val preset =
                ShuangpinHintPreset(
                    id = ShuangpinHintCodec.string(root, "id"),
                    name = ShuangpinHintCodec.string(root, "name"),
                    hints = decodeHints(root["hints"]),
                    version = ShuangpinHintCodec.int(root, "version") ?: CURRENT_VERSION,
                ).normalized()
            preset.validate()
            return preset
        }

        /** Two keys differing only by case are refused instead of merged. */
        private fun decodeHints(value: JsonElement?): Map<Char, String> {
            if (value == null) return emptyMap()
            val table = value as? JsonObject ?: throw ShuangpinHintException(ShuangpinHintProblem.WRONG_TYPE, "hints")
            if (table.size > MAXIMUM_HINTS) throw ShuangpinHintException(ShuangpinHintProblem.TOO_MANY_HINTS, "hints")
            val result = LinkedHashMap<Char, String>()
            for ((key, raw) in table) {
                val letter = key.singleOrNull()?.lowercaseChar()
                if (letter == null || letter !in ShuangpinAlphabet) {
                    throw ShuangpinHintException(ShuangpinHintProblem.INVALID_LETTER, key)
                }
                if (letter in result) throw ShuangpinHintException(ShuangpinHintProblem.DUPLICATE_LETTER, key)
                val text = (raw as? JsonPrimitive)?.takeIf { it.isString }?.content
                result[letter] = text ?: throw ShuangpinHintException(ShuangpinHintProblem.WRONG_TYPE, key)
            }
            return result
        }

        private fun check(
            condition: Boolean,
            problem: ShuangpinHintProblem,
            field: String,
        ) {
            if (!condition) throw ShuangpinHintException(problem, field)
        }
    }
}

/** The presets that ship with the app. */
object ShuangpinHintPresets {
    /** The default snapshot always contains this preset. */
    const val BUILTIN_ID = "xiaohe-26"

    /** The display table of the bundled 小鹤 scheme; it never restricts what the engine accepts. */
    val builtinXiaohe =
        ShuangpinHintPreset(
            id = BUILTIN_ID,
            name = "小鹤双拼提示",
            hints =
                mapOf(
                    'q' to "iu",
                    'w' to "ei",
                    'r' to "uan",
                    't' to "ue",
                    'y' to "un",
                    'u' to "sh",
                    'i' to "ch",
                    'o' to "uo",
                    'p' to "ie",
                    's' to "ong/iong",
                    'd' to "ai",
                    'f' to "en",
                    'g' to "eng",
                    'h' to "ang",
                    'j' to "an",
                    'k' to "ing/uai",
                    'l' to "iang/uang",
                    'z' to "ou",
                    'x' to "ia/ua",
                    'c' to "ao",
                    'v' to "zh/ui",
                    'b' to "in",
                    'n' to "iao",
                    'm' to "ian",
                ),
        )
}

/**
 * The switch, the selection and the presets in one value, so the keyboard can never read a
 * selection whose preset is missing. Off by default upstream: the user opts in.
 */
data class ShuangpinHintSnapshot(
    val enabled: Boolean = false,
    val selectedPresetId: String = ShuangpinHintPresets.BUILTIN_ID,
    val presets: List<ShuangpinHintPreset> = listOf(ShuangpinHintPresets.builtinXiaohe),
    val version: Int = CURRENT_VERSION,
) {
    /** The preset the keyboard draws, or null when hints are off: the renderer's only gate. */
    val activePreset: ShuangpinHintPreset? get() = if (enabled) preset(selectedPresetId) else null

    fun preset(id: String): ShuangpinHintPreset? = presets.firstOrNull { it.id == id }

    val userPresets: List<ShuangpinHintPreset> get() = presets.filter { it.id != ShuangpinHintPresets.BUILTIN_ID }

    /**
     * Strict: an inconsistent snapshot is refused, never repaired, since re-pointing a broken
     * selection at the built-in preset would show hints the user never chose.
     */
    @Throws(ShuangpinHintException::class)
    fun validate() {
        if (version !=
            CURRENT_VERSION
        ) {
            throw ShuangpinHintException(ShuangpinHintProblem.UNSUPPORTED_VERSION, "version")
        }
        if (presets.size >
            MAXIMUM_PRESETS
        ) {
            throw ShuangpinHintException(ShuangpinHintProblem.TOO_MANY_PRESETS, "presets")
        }
        val ids = presets.map { it.id }
        if (ids.toSet().size != ids.size) {
            throw ShuangpinHintException(
                ShuangpinHintProblem.DUPLICATE_PRESET,
                ids
                    .groupBy { it }
                    .entries
                    .first {
                        it.value.size >
                            1
                    }.key,
            )
        }
        if (preset(selectedPresetId) == null) {
            throw ShuangpinHintException(ShuangpinHintProblem.MISSING_SELECTION, selectedPresetId)
        }
        presets.forEach { it.validate() }
    }

    /** The whole settings document (the iOS hints.json). */
    @Throws(ShuangpinHintException::class)
    fun encoded(): String {
        validate()
        val root =
            buildJsonObject {
                put("enabled", enabled)
                putJsonArray("presets") { presets.forEach { add(it.normalized().toJson()) } }
                put("selectedPresetID", selectedPresetId)
                put("version", version)
            }
        val text = ShuangpinHintCodec.pretty.encodeToString(JsonElement.serializer(), root)
        if (text.utf8Size() >
            ShuangpinHintCodec.MAXIMUM_BYTES
        ) {
            throw ShuangpinHintException(ShuangpinHintProblem.TOO_LARGE)
        }
        return text
    }

    companion object {
        const val CURRENT_VERSION = 1
        const val MAXIMUM_PRESETS = 64

        @Throws(ShuangpinHintException::class)
        fun decode(text: String): ShuangpinHintSnapshot = fromJson(ShuangpinHintCodec.root(text))

        private fun fromJson(root: JsonObject): ShuangpinHintSnapshot {
            ShuangpinHintCodec.rejectUnknown(root, setOf("version", "enabled", "selectedPresetID", "presets"))
            val presets =
                when (val raw = root["presets"]) {
                    null -> emptyList()
                    is JsonArray -> {
                        if (raw.size >
                            MAXIMUM_PRESETS
                        ) {
                            throw ShuangpinHintException(ShuangpinHintProblem.TOO_MANY_PRESETS, "presets")
                        }
                        raw.map { element ->
                            val item =
                                element as? JsonObject
                                    ?: throw ShuangpinHintException(ShuangpinHintProblem.WRONG_TYPE, "presets")
                            ShuangpinHintPreset.fromJson(item)
                        }
                    }
                    else -> throw ShuangpinHintException(ShuangpinHintProblem.WRONG_TYPE, "presets")
                }
            val snapshot =
                ShuangpinHintSnapshot(
                    enabled = ShuangpinHintCodec.bool(root, "enabled") ?: false,
                    selectedPresetId = ShuangpinHintCodec.string(root, "selectedPresetID"),
                    presets = presets,
                    version = ShuangpinHintCodec.int(root, "version") ?: CURRENT_VERSION,
                )
            snapshot.validate()
            return snapshot
        }

        /**
         * Reads a single preset or a whole settings file. From a settings file: the preset in use,
         * else the first user preset, so importing a shared file yields something worth keeping.
         */
        @Throws(ShuangpinHintException::class)
        fun decodePresetFile(text: String): ShuangpinHintPreset {
            val root = ShuangpinHintCodec.root(text)
            if ("presets" !in root) return ShuangpinHintPreset.fromJson(root)
            val snapshot = fromJson(root)
            return snapshot.activePreset ?: snapshot.userPresets.firstOrNull()
                ?: snapshot.preset(snapshot.selectedPresetId)!!
        }
    }
}

/**
 * The hint for each letter of a key (one for a 26-key letter, several for a merged key);
 * empty when the key is not a letter key. A key's own corner label wins on a layout the user
 * authored or imported, so hints never cover what its author wrote.
 *
 * Hime 版：上游的 `hints(key, group, labels, preservingSecondaryLabel)`
 * 去掉对上游键类型的依赖——调用方（[com.jobeen.hime.input.keyboard.impl.BaseKeyboard]）
 * 从键面外观取主显文本与副标传入；[hintForKey] 再把每字母的提示
 * 拼成一行副标文本（合并键以空格分隔，如 `"iu ei"`），画在副标行。
 */
object ShuangpinHintOverlay {
    /**
     * 每字母一位提示；空表 = 该键不是字母键（非字母、超 2 字母的
     * 合并键如九宫格键、含非字母字符的键均不参与）。
     */
    fun hintsForLetters(
        letters: List<Char>?,
        labels: Map<Char, String>,
        preservingSecondaryLabel: Boolean,
        hasSecondaryLabel: Boolean,
    ): List<String?> {
        if (letters.isNullOrEmpty() || letters.any { it !in ShuangpinAlphabet }) return emptyList()
        if (preservingSecondaryLabel && hasSecondaryLabel) return letters.map { null }
        return letters.map { letter -> labels[letter]?.takeIf { it.isNotBlank() } }
    }

    /**
     * 一枚键应画的提示副标文本；null = 不画（非字母键、无提示的
     * 字母、或作者自带副标且 [preservingSecondaryLabel] 为真）。
     * 主显 1–2 位小写字母才参与：26 键单字母与 14/15/18 键合并
     * 字母覆盖，九宫格（3–4 字母）与符号／功能键排除——与上游
     * 只在字母覆盖 a–z 一次的布局上画提示同口径。
     */
    fun hintForKey(
        displayText: String,
        secondaryLabel: String?,
        hints: Map<Char, String>,
        preservingSecondaryLabel: Boolean,
    ): String? {
        if (hints.isEmpty()) return null
        if (displayText.length !in 1..2 || displayText.any { it !in ShuangpinAlphabet }) return null
        val columns = hintsForLetters(
            displayText.toList(),
            hints,
            preservingSecondaryLabel,
            hasSecondaryLabel = !secondaryLabel.isNullOrBlank(),
        )
        return columns.filterNotNull().joinToString(" ").takeIf { it.isNotEmpty() }
    }
}

@OptIn(ExperimentalSerializationApi::class)
internal object ShuangpinHintCodec {
    const val MAXIMUM_BYTES = 256 * 1024

    val pretty: Json =
        Json {
            prettyPrint = true
            prettyPrintIndent = "  "
        }

    fun root(text: String): JsonObject {
        if (text.utf8Size() > MAXIMUM_BYTES) throw ShuangpinHintException(ShuangpinHintProblem.TOO_LARGE)
        val element =
            try {
                Json.parseToJsonElement(text)
            } catch (_: IllegalArgumentException) {
                throw ShuangpinHintException(ShuangpinHintProblem.MALFORMED)
            }
        return element as? JsonObject ?: throw ShuangpinHintException(ShuangpinHintProblem.MALFORMED)
    }

    /** A typo in a hand-written file must not be silently dropped. */
    fun rejectUnknown(
        root: JsonObject,
        allowed: Set<String>,
    ) {
        root.keys.sorted().firstOrNull { it !in allowed }?.let {
            throw ShuangpinHintException(ShuangpinHintProblem.UNKNOWN_FIELD, it)
        }
    }

    fun string(
        root: JsonObject,
        key: String,
    ): String {
        val value = root[key] ?: throw ShuangpinHintException(ShuangpinHintProblem.MISSING_FIELD, key)
        return (value as? JsonPrimitive)?.takeIf { it.isString }?.content
            ?: throw ShuangpinHintException(ShuangpinHintProblem.WRONG_TYPE, key)
    }

    /** JSON integers only: true, "1" and 1.5 are refused, not coerced. */
    fun int(
        root: JsonObject,
        key: String,
    ): Int? {
        val value = root[key] ?: return null
        val primitive = value as? JsonPrimitive
        val number = primitive?.takeIf { !it.isString && it.booleanOrNull == null }?.doubleOrNull
        if (number == null ||
            number != Math.rint(number) ||
            number !in Int.MIN_VALUE.toDouble()..Int.MAX_VALUE.toDouble()
        ) {
            throw ShuangpinHintException(ShuangpinHintProblem.WRONG_TYPE, key)
        }
        return number.toInt()
    }

    /** JSON booleans only: a number is refused here, not coerced. */
    fun bool(
        root: JsonObject,
        key: String,
    ): Boolean? {
        val value = root[key] ?: return null
        return (value as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull
            ?: throw ShuangpinHintException(ShuangpinHintProblem.WRONG_TYPE, key)
    }
}

/**
 * 方案 kind → 提示表的解析（纯函数，可 JVM 单测）：
 * 双拼判定与引擎切分器同一口径——方案 `schema/kind` 含
 * `DoublePinyin` 即双拼方案（见 `EngineMessageConverter`；
 * 内置全拼声明 `kind: "PinYin"`，故不命中）。
 */
object ShuangpinHints {
    /** 与引擎切分器同一判定：方案 kind 含 DoublePinyin（大小写不敏感）即双拼。 */
    fun isShuangpinKind(kind: String?): Boolean =
        kind?.contains("DoublePinyin", ignoreCase = true) == true

    /**
     * 未存过提示文档时的快照：开启 + 内置预设。与上游默认关不同——
     * 本项验收是方案驱动（切双拼即见），未存文档时不要求用户先去
     * 设置页开开关；开关本身仍在快照里，后续设置页可接线关掉。
     */
    val defaultSnapshot: ShuangpinHintSnapshot
        get() = ShuangpinHintSnapshot(enabled = true)

    /**
     * 当前方案应画的提示表；空 = 不画。
     * - 非双拼 kind → 空（切全拼即隐）；
     * - 未存文档 → 默认快照（双拼 kind 下即内置表）；
     * - 已存文档但解不出来 → 空（损坏文档不画画，设置页可提示重置，
     *   与上游“解不出的文档画不出提示”同口径）；
     * - 开关关 / 选中预设缺失 → 空。
     */
    fun resolveHints(storedDocument: String?, schemaKind: String?): Map<Char, String> {
        if (!isShuangpinKind(schemaKind)) return emptyMap()
        val snapshot = if (storedDocument == null) {
            defaultSnapshot
        } else {
            runCatching { ShuangpinHintSnapshot.decode(storedDocument) }.getOrNull()
                ?: return emptyMap()
        }
        return snapshot.activePreset?.hints.orEmpty()
    }
}

private fun String.utf8Size(): Int = encodeToByteArray().size
