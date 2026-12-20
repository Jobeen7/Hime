package com.jobeen.hime.data.backup
import android.content.Context
import android.os.Build
import com.jobeen.hime.R
import com.jobeen.hime.base.speech.cloud.AndroidBase64Codec
import com.jobeen.hime.base.speech.cloud.Base64Codec
import com.jobeen.hime.base.util.DigestUtil
import com.jobeen.hime.base.util.appContext
import com.jobeen.hime.data.App
import com.jobeen.hime.data.ThemeStore
import com.jobeen.hime.data.ai.AiBackupCodec
import com.jobeen.hime.data.ai.AiBackupData
import com.jobeen.hime.data.clipboard.sync.ClipSyncPrefs
import com.jobeen.hime.data.database.AIConversation
import com.jobeen.hime.data.database.AIInstruction
import com.jobeen.hime.data.database.AIMessage
import com.jobeen.hime.data.database.AIProvider
import com.jobeen.hime.data.database.AIProviderModel
import com.jobeen.hime.data.database.AISystemPrompt
import com.jobeen.hime.data.database.AIUserPrompt
import com.jobeen.hime.data.database.AppDatabase
import com.jobeen.hime.data.database.CandidatePrefer
import com.jobeen.hime.data.database.CandidateSorting
import com.jobeen.hime.data.database.ClipboardDatabase
import com.jobeen.hime.data.database.ClipboardGroup
import com.jobeen.hime.data.database.ClipboardRecord
import com.jobeen.hime.data.database.dedupeClipboardByText
import com.jobeen.hime.data.database.PhraseRecord
import com.jobeen.hime.data.manager.CandidatePreferCache
import com.jobeen.hime.data.manager.ClipboardManager
import com.jobeen.hime.data.manager.PhraseManager
import com.jobeen.hime.data.merge.MergeFeatureGate
import com.jobeen.hime.data.merge.MergePrefs
import com.jobeen.hime.data.merge.MergeWiring
import com.jobeen.hime.skin.icon.IconThemeStore
import com.jobeen.hime.skin.pack.ThemePackStore
import com.jobeen.hime.base.util.AtomicFiles
import com.jobeen.hime.skin.store.SkinCatalog
import com.jobeen.hime.skin.store.SkinSnapshotFactory
import androidx.room.withTransaction
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber
import com.jobeen.hime.data.merge.KdfUtil
import com.jobeen.hime.engine.rime.daemon.RimeDaemon
import com.jobeen.hime.engine.rime.data.userdict.UserDictManager
import java.io.File
import java.security.SecureRandom
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec



// 自 BackupManager.kt 拆出（god 文件拆分，行为不变）。

/** 备份文件的硬上限：备份只含设置与小型数据库，超过 64MiB 视为异常文件 */
internal const val MAX_BACKUP_BYTES = 64 * 1024 * 1024

/**
 * 带硬上限的流式读取：累计字节一旦超过 [maxBytes] 立即抛错中止，
 * 不会把超大（或恶意）文件先全量读入内存、等读完才被大小检查拦下。
 */
internal fun readBackupBytes(
    input: java.io.InputStream,
    maxBytes: Int = MAX_BACKUP_BYTES,
): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(32 * 1024)
    var total = 0
    while (true) {
        val count = input.read(buffer)
        if (count < 0) break
        total += count
        if (total > maxBytes) throw BackupManager.BackupException("备份文件过大")
        out.write(buffer, 0, count)
    }
    return out.toByteArray()
}

/**
 * 孤儿 AI 消息过滤（L-33，纯函数）：conversationId 不在恢复会话
 * id 集内的消息跳过（外键约束会整表回滚）；null conversationId
 * 是合法值（FK 不约束 NULL），保留。返回（保留的消息，跳过条数）。
 */
internal fun filterOrphanMessages(
    messages: List<com.jobeen.hime.data.database.AIMessage>,
    conversationIds: Set<String>,
): Pair<List<com.jobeen.hime.data.database.AIMessage>, Int> {
    val kept = ArrayList<com.jobeen.hime.data.database.AIMessage>(messages.size)
    var skipped = 0
    for (message in messages) {
        val conversationId = message.conversationId
        if (conversationId != null && conversationId !in conversationIds) {
            skipped++
        } else {
            kept += message
        }
    }
    return kept to skipped
}
