// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.inputmethod.InputConnection
import com.jobeen.hime.base.speech.PunctModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import timber.log.Timber
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 自动标点（E06）。
 *
 * 每次上屏都会进来一次（[onCommitted]，由 MessageHandler 的 Commit
 * 通道在提交真正落屏后调用），但真正干活的只有「这次上屏让文本跨过
 * 了一个句末标点」的情形：先把光标前那一段抠出来交给标点模型，模型
 * 返回整段重写后的文本，我们再整段替换掉。判定全部在本地、几微秒；
 * 模型只在命中时跑（10–40 ms，后台线程）。
 *
 * 四条硬约束：
 * 1. 只改「光标前、上一个段界之后」那一段，前面的文字一概不动；
 * 2. 用户手打的句末标点**不送模型**（只用来判断这句打完了），最终标点一律以模型为准；
 *    模型没给出结果时保留原样，绝不白删用户打的标点；
 * 3. 改写前回读一次光标前文本，和当初抠出来的完全一致才动手（防止用户已经继续打字）；
 * 4. 回退记账先 [CommitRollbackLedger.consume] 掉原来那几次上屏、再
 *    [CommitRollbackLedger.record] 新文本，这样上屏回退一次删掉的是
 *    用户看到的整句。
 *
 * 密码框不进本函数：调用方（MessageHandler）只在非密码框才调，
 * 与上屏回退的记账口径一致。
 *
 * 标点模型与语音共用同一份下载与缓存（[PunctModel]，模型目录
 * App.punctModelDir）：本函数只在模型已安装时才跑，未安装即静默
 * 返回，不触发下载、不提示（下载入口在语音设置页的标点模型行）。
 */
object AutoPunct {
    private const val WINDOW = 256

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    // 主线程 Handler 必须懒加载：对象初始化时（单测里）主 Looper 可能
    // 尚未就绪，建 Handler 会抛错；只在真正要回主线程改写时才建。
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val busy = AtomicBoolean(false)

    @Volatile
    private var lastHash = 0

    /** 上次「攒够 N 字兜底」触发时，光标前的汉字总数；用于避免过阈值后每打一个字都跑模型。 */
    @Volatile
    private var lastFallbackHanzi = 0

    /** 由 MessageHandler 的 Commit 通道在提交落屏后调用。不会抛异常。 */
    fun onCommitted(
        context: Context,
        ic: InputConnection,
        committed: String,
    ) {
        if (committed.isEmpty()) return
        val settings = try {
            AutoPunctPrefs.load(context)
        } catch (e: Exception) {
            Timber.w(e, "AutoPunct: read prefs failed")
            return
        }
        if (!settings.enabled) return
        if (!PunctModel.isInstalled()) return

        val before =
            runCatching { ic.getTextBeforeCursor(WINDOW, 0)?.toString() }.getOrNull()
                ?: return
        if (before.isEmpty()) return

        val segment =
            AutoPunctParser.findSegment(
                before = before,
                justCommitted = committed,
                enders = settings.enders,
                minHanzi = settings.minHanzi,
                maxHanzi = settings.maxHanzi,
                fallbackHanzi = settings.fallbackHanzi,
            ) ?: return

        if (segment.fallback) {
            val total = AutoPunctParser.hanziCount(before)
            val need = settings.fallbackHanzi
            if (need > 0 && lastFallbackHanzi > 0 && total - lastFallbackHanzi < need) return
            lastFallbackHanzi = total
        }

        val hash = segment.raw.hashCode()
        if (hash == lastHash) return
        if (!busy.compareAndSet(false, true)) return

        scope.launch {
            try {
                val out = runCatching { PunctModel.punctuate(segment.text) }.getOrNull()
                val fixed = out?.trim().orEmpty()
                if (fixed.isEmpty() || fixed == segment.text ||
                    !isPunctuationOnlyChange(segment.text, fixed)
                ) {
                    // 模型没改动（或没结果）→ 原样保留，连用户手打的那个标点也不动。
                    lastHash = hash
                    busy.set(false)
                    return@launch
                }
                main.post {
                    try {
                        rewrite(ic, segment, fixed, hash)
                    } finally {
                        busy.set(false)
                    }
                }
            } catch (e: Throwable) {
                Timber.w(e, "AutoPunct: 推理失败")
                busy.set(false)
            }
        }
    }

    private fun rewrite(
        ic: InputConnection,
        segment: AutoPunctParser.Segment,
        fixed: String,
        hash: Int,
    ) {
        val now =
            runCatching { ic.getTextBeforeCursor(segment.raw.length, 0)?.toString() }.getOrNull()
        if (now != segment.raw) return

        val finalText = assemble(segment, fixed) ?: return
        if (finalText == segment.raw) {
            lastHash = hash
            return
        }

        // 先删后写，两步各验返回值：删失败即停手（原文还在，不补写，
        // 否则会把改写文本追加在未删的原文后面造成重复）；删成功但写
        // 失败时把原文写回恢复。
        val deleted = runCatching { ic.deleteSurroundingText(segment.codePoints, 0) }
            .getOrDefault(false)
        if (!deleted) return
        val committed = runCatching { ic.commitText(finalText, 1) }.getOrDefault(false)
        if (!committed) {
            runCatching { ic.commitText(segment.raw, 1) }
            return
        }

        CommitRollbackLedger.consume(segment.codePoints)
        CommitRollbackLedger.record(finalText)
        lastHash = hash
    }

    /**
     * 把模型输出拼成最终要上屏的文本：
     * 模型输出 + （必要时补一个句末标点）+ 用户手打的右引号／右括号。
     * 纯函数，供单测。
     */
    /** 模型输出只许改标点/空白，非标点字符序列必须与原文一致。 */
    internal fun isPunctuationOnlyChange(original: String, fixed: String): Boolean {
        fun core(s: String) = s.filter { it.isLetterOrDigit() }
        return core(original) == core(fixed) && fixed.length <= original.length + 32
    }

    internal fun assemble(
        segment: AutoPunctParser.Segment,
        fixed: String,
    ): String? {
        var s = fixed.trimEnd()
        if (s.isEmpty()) return null
        if (!AutoPunctParser.isTerminalPunct(s.last())) {
            s += if (segment.lastEnder.isNotEmpty()) segment.lastEnder else "。"
        }
        return if (segment.closers.isEmpty() || s.endsWith(segment.closers)) {
            s
        } else {
            s + segment.closers
        }
    }
}
