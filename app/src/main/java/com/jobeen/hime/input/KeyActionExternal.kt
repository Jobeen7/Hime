package com.jobeen.hime.input

import android.inputmethodservice.InputMethodService
import com.jobeen.hime.base.util.appScope
import com.jobeen.hime.data.merge.EngineLink
import com.jobeen.hime.data.merge.InputPathRouter
import com.jobeen.hime.skin.diag.DiagLog
import kotlinx.coroutines.launch

/**
 * 外部 IPC 域（核验确认项 2 拆分）：从 [KeyActionHandler] 逐字搬移，
 * 行为一字不改。覆盖未配置端点时的编解码回显（同步）与已配置端点
 * 时的真实 Socket IPC（异步）。异步回填骨架与助手域共用
 * [backfillAsyncText]；纪元门由 [KeyActionHandler] 持有、构造时
 * 传入同一实例；提交回调即符号成对域的 commitOrPair。
 */
internal class KeyActionExternal(
    private val service: InputMethodService,
    private val gate: InputKeyGate,
    private val commit: (String) -> Unit,
) {

    /**
     * 外部编解码回显（同步）：未配置端点时的同步路径。
     * 回显与载荷不一致（8192 边界截断）时回退原样并记日志，
     * 绝不静默提交截断尾巴。
     */
    fun runExternalEcho(decision: InputPathRouter.RouteDecision, originalText: String) {
        val decoded = InputPathRouter.codecEcho(decision.payloadText)
        when {
            decoded.isBlank() -> commit(originalText)
            decoded != decision.payloadText -> {
                DiagLog.w(
                    "keymap", "external_echo_truncated",
                    mapOf(
                        "payloadChars" to decision.payloadText.length,
                        "decodedChars" to decoded.length,
                    ),
                )
                commit(originalText)
            }
            else -> commit(decoded)
        }
    }

    /**
     * 外部真 IPC（异步）：已配置端点时经 [InputPathRouter.externalIpc]
     * 发真实 Socket 请求（IO 线程，回填前复检纪元，失败回退原样）。
     * 与助手路径同守卫口径；未配置端点绝不走本路径。
     */
    fun runExternalAsync(
        target: EngineLink.Target,
        decision: InputPathRouter.RouteDecision,
        originalText: String,
    ) {
        val capturedEpoch = gate.capture()
        appScope.launch {
            backfillAsyncText(
                work = {
                    InputPathRouter.externalIpc(decision.payloadText, target)
                        ?.takeIf { it.isNotBlank() }
                },
                originalText = originalText,
                isCurrent = { gate.isCurrent(capturedEpoch) },
                onStale = { DiagLog.w("keymap", "external_stale_dropped", emptyMap()) },
                onFailure = { ex ->
                    DiagLog.w(
                        "keymap", "external_async_failed",
                        mapOf("error" to ex.javaClass.simpleName),
                    )
                },
                commit = { text -> commit(text) },
            )
        }
    }
}
