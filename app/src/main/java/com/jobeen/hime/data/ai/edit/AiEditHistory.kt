// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.ai.edit

import com.jobeen.hime.base.util.JsonUtil
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import java.io.File
import java.util.UUID

/**
 * 历史缓存音频重跑（D06：缓存音频重跑识别／润色；Hime 原生命名）。
 *
 * Hime 现状：没有 ASR 历史表，语音音频只在会话内保留
 * （SherpaSpeechClient.sessionAudio，结算即丢）。本批补最小闭环：
 * 会话结算时调用方把音频＋文本归档进来（文件存音频、JSON 存记录），
 * 重跑时读缓存音频重新识别、或直接拿缓存原文重新润色。
 *
 * 重识别的端口是 [PcmRecognizer]：主进程今天没有可喂 PCM 的识别器
 * （识别跑在 :speech 隔离进程，见 SherpaSpeechClient 的 IPC），
 * 生产适配器需 :speech 侧加 PCM 回放通道，本批只定端口、不伪造
 * 实现——未接适配器时 [AiEditRerunCoordinator.reRecognize] 诚实报
 * `recognizer_unavailable`。重新润色（[repolish]）不依赖识别器，
 * 本批即可端到端工作。
 */
@Serializable
data class AiEditHistoryRecord(
    val id: String,
    val createdMs: Long,
    /** 缓存原文（识别原始文本，重跑的输入）。 */
    val rawText: String,
    /** 当前文本（润色后；未润色时＝原文）。 */
    val text: String,
    val promptPresetId: String? = null,
    val aiPolished: Boolean = false,
    val audioSizeBytes: Long = 0L,
    val hasAudio: Boolean = false,
)

/** 识别音频缓存：PCM（16kHz 单声道 16-bit，与 SpeechIpc 同格式）。 */
interface AiEditAudioCache {
    fun save(id: String, pcm: ByteArray): Boolean
    fun read(id: String): ByteArray?
    fun delete(id: String)
    fun prune(keepIds: Set<String>)
}

/** 历史记录表：元数据（音频本体走 [AiEditAudioCache]）。 */
interface AiEditHistoryStore {
    fun list(): List<AiEditHistoryRecord>
    fun get(id: String): AiEditHistoryRecord?
    fun save(record: AiEditHistoryRecord)
    fun delete(id: String)
}

/**
 * 可喂缓存 PCM 的识别器端口。生产实现待 :speech 进程加 PCM 回放
 * 通道（见本文件头注）；单测用假实现。
 */
fun interface PcmRecognizer {
    suspend fun recognize(pcm16kMono: ByteArray): String?
}

/** 单条音频上限：3000 块 × 1280B（40ms/块，见 SherpaSpeechClient）≈ 120s。 */
const val MAX_HISTORY_AUDIO_BYTES = 3000 * 1280

/** 音频缓存总量上限：超了按最旧先删。 */
const val MAX_HISTORY_AUDIO_TOTAL_BYTES = 20 * 1024 * 1024L

/** 历史记录条数上限：超了删最旧。 */
const val MAX_HISTORY_RECORDS = 20

/** 文件音频缓存：`<dir>/ai_edit_audio/<id>.pcm`。 */
class FileAiEditAudioCache(private val dir: File) : AiEditAudioCache {
    private val audioDir: File get() = File(dir, "ai_edit_audio")

    override fun save(id: String, pcm: ByteArray): Boolean {
        if (pcm.isEmpty() || pcm.size > MAX_HISTORY_AUDIO_BYTES) return false
        return runCatching {
            audioDir.mkdirs()
            File(audioDir, "$id.pcm").writeBytes(pcm)
            pruneTotal()
            true
        }.getOrDefault(false)
    }

    override fun read(id: String): ByteArray? {
        val file = File(audioDir, "$id.pcm")
        return if (file.isFile) runCatching { file.readBytes() }.getOrNull() else null
    }

    override fun delete(id: String) {
        runCatching { File(audioDir, "$id.pcm").delete() }
    }

    override fun prune(keepIds: Set<String>) {
        audioDir.listFiles()?.forEach { file ->
            if (file.name.removeSuffix(".pcm") !in keepIds) runCatching { file.delete() }
        }
    }

    private fun pruneTotal() {
        val files = audioDir.listFiles()?.sortedBy { it.lastModified() } ?: return
        var total = files.sumOf { it.length() }
        for (file in files) {
            if (total <= MAX_HISTORY_AUDIO_TOTAL_BYTES) break
            if (runCatching { file.delete() }.getOrDefault(false)) total -= file.length()
        }
    }
}

/** 内存音频缓存（单测／调用方自带缓存时用）。 */
class InMemoryAiEditAudioCache : AiEditAudioCache {
    private val map = LinkedHashMap<String, ByteArray>()

    override fun save(id: String, pcm: ByteArray): Boolean {
        if (pcm.isEmpty() || pcm.size > MAX_HISTORY_AUDIO_BYTES) return false
        map[id] = pcm.copyOf()
        return true
    }

    override fun read(id: String): ByteArray? = map[id]?.copyOf()
    override fun delete(id: String) {
        map.remove(id)
    }

    override fun prune(keepIds: Set<String>) {
        map.keys.filter { it !in keepIds }.forEach { map.remove(it) }
    }
}

/** 文件历史记录表：`<dir>/ai_edit_history.json`（损坏时视为空表，不崩溃）。 */
class JsonFileAiEditHistoryStore(private val dir: File) : AiEditHistoryStore {
    private val json = JsonUtil.lenient
    private val file: File get() = File(dir, "ai_edit_history.json")

    override fun list(): List<AiEditHistoryRecord> {
        if (!file.isFile) return emptyList()
        return runCatching {
            json.decodeFromString(ListSerializer(AiEditHistoryRecord.serializer()), file.readText())
        }.getOrElse { emptyList() }.sortedByDescending { it.createdMs }
    }

    override fun get(id: String): AiEditHistoryRecord? = list().firstOrNull { it.id == id }

    override fun save(record: AiEditHistoryRecord) {
        val kept = (listOf(record) + list().filter { it.id != record.id })
            .sortedByDescending { it.createdMs }.take(MAX_HISTORY_RECORDS)
        runCatching {
            dir.mkdirs()
            file.writeText(json.encodeToString(ListSerializer(AiEditHistoryRecord.serializer()), kept))
        }
    }

    override fun delete(id: String) {
        val kept = list().filter { it.id != id }
        runCatching {
            file.writeText(json.encodeToString(ListSerializer(AiEditHistoryRecord.serializer()), kept))
        }
    }
}

/** 内存历史记录表（单测用）。 */
class InMemoryAiEditHistoryStore : AiEditHistoryStore {
    private val map = LinkedHashMap<String, AiEditHistoryRecord>()

    override fun list(): List<AiEditHistoryRecord> =
        map.values.sortedByDescending { it.createdMs }

    override fun get(id: String): AiEditHistoryRecord? = map[id]

    override fun save(record: AiEditHistoryRecord) {
        map[record.id] = record
        while (map.size > MAX_HISTORY_RECORDS) map.remove(map.keys.first())
    }

    override fun delete(id: String) {
        map.remove(id)
    }
}

/** 历史重跑结果。 */
sealed interface AiEditRerunResult {
    data class Success(val record: AiEditHistoryRecord) : AiEditRerunResult
    data class Failed(val code: String) : AiEditRerunResult
}

class AiEditRerunCoordinator(
    private val history: AiEditHistoryStore,
    private val audioCache: AiEditAudioCache,
    private val polisher: AiEditPolisher,
    private val presets: List<AiEditPromptPreset> = BUILTIN_POLISH_PRESETS,
    /** 未接 :speech PCM 回放适配器时为 null，重识别报 `recognizer_unavailable`。 */
    private val recognizer: PcmRecognizer? = null,
) {
    /** 归档一次语音会话：文本进记录、音频（有则）进缓存。 */
    fun archive(
        rawText: String,
        polishedText: String? = null,
        presetId: String? = null,
        audio: ByteArray? = null,
    ): AiEditHistoryRecord {
        val id = UUID.randomUUID().toString()
        val hasAudio = audio != null && audio.isNotEmpty() &&
            audioCache.save(id, audio)
        val record = AiEditHistoryRecord(
            id = id,
            createdMs = System.currentTimeMillis(),
            rawText = rawText,
            text = polishedText ?: rawText,
            promptPresetId = presetId,
            aiPolished = polishedText != null,
            // hasAudio 为真蕴含 audio 非空且已缓存成功；此处仍用
            // 安全调用，audio 万一为空时记 0，不崩溃。
            audioSizeBytes = if (hasAudio) audio?.size?.toLong() ?: 0L else 0L,
            hasAudio = hasAudio,
        )
        history.save(record)
        // 记录表封顶淘汰的旧记录，其音频同步清掉：录音不得
        // 在历史保留界之外继续以明文 PCM 留在盘上。
        audioCache.prune(history.list().map { it.id }.toSet())
        return record
    }

    /** 拿缓存原文重新润色（不依赖识别器）：更新记录文本并返回。 */
    suspend fun repolish(recordId: String, presetId: String? = null): AiEditRerunResult {
        val record = history.get(recordId) ?: return AiEditRerunResult.Failed("record_missing")
        val resolution = resolvePolishPreset(presets, presetId ?: record.promptPresetId)
        val preset = when (resolution) {
            is PolishPresetResolution.SkipPolish -> {
                val updated = record.copy(text = record.rawText, aiPolished = false)
                history.save(updated)
                return AiEditRerunResult.Success(updated)
            }
            is PolishPresetResolution.Preset -> resolution.preset
        }
        return when (val result = polisher.polish(preset, record.rawText, resolution)) {
            is AiEditPolishResult.Success -> {
                val updated = record.copy(
                    text = result.text,
                    promptPresetId = preset.id,
                    aiPolished = true,
                )
                history.save(updated)
                AiEditRerunResult.Success(updated)
            }
            is AiEditPolishResult.Failed -> AiEditRerunResult.Failed(result.code)
            is AiEditPolishResult.Unavailable -> AiEditRerunResult.Failed(result.reason)
        }
    }

    /**
     * 用缓存音频重跑识别，再按记录的提示词重新润色：识别失败不改记录；
     * 识别成功后更新原文，
     * 润色失败时文本回落为新识别原文（识别本身已成功，不丢结果）。
     */
    suspend fun reRecognize(recordId: String): AiEditRerunResult {
        val record = history.get(recordId) ?: return AiEditRerunResult.Failed("record_missing")
        val recognizer = recognizer ?: return AiEditRerunResult.Failed("recognizer_unavailable")
        val pcm = audioCache.read(recordId) ?: return AiEditRerunResult.Failed("audio_unavailable")
        val raw = try {
            recognizer.recognize(pcm)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        } ?: return AiEditRerunResult.Failed("recognize_failed")
        if (raw.isBlank()) return AiEditRerunResult.Failed("empty_result")
        val updated = record.copy(rawText = raw, text = raw, aiPolished = false)
        history.save(updated)
        return when (val repolished = repolish(recordId)) {
            is AiEditRerunResult.Success -> repolished
            is AiEditRerunResult.Failed -> AiEditRerunResult.Success(updated)
        }
    }
}
