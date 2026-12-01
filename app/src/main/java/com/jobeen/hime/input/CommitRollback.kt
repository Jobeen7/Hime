// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input

import android.view.inputmethod.InputConnection
import com.jobeen.hime.skin.diag.DiagLog
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 上屏回退执行器（E01）。
 *
 * 删掉**最近一笔**上屏：只取账本栈顶那一笔剩下的字数，受
 * [DEFAULT_MAX_CODE_POINTS] 截断，删完按编辑器实际删除量扣账。
 * 一次退一笔；账本空了返回 0，由调用方决定是否提示。
 *
 * 删除口径：优先 `deleteSurroundingTextInCodePoints`（emoji／代理对
 * 按 1 个算），编辑器不支持时退回按 UTF-16 长度算的
 * `deleteSurroundingText`。实际删除量以后读
 * `getTextBeforeCursor` 的差值计量；`deleteSurroundingText*`
 * 在编辑器侧是异步生效的，立刻回读拿到的往往还是旧文本（差值 0），
 * 会把账本卡死，故先等一轮 IPC 再回读；仍量不到就信编辑器返回的
 * ok，按请求量记账；编辑器不提供光标前文本时（部分 WebView／自绘
 * 编辑器）无法核验，删除指令仍然有效，按请求量记账。
 *
 * 调用方须在主线程调用（与输入连接同线程）；组字中的回退由调用方
 * 先清组字（见 KeyActionListener 的 CommitRollbackAction 分支），
 * 否则删除会先吃掉组字串。
 */
object CommitRollback {

    /** 单次回退最多删除的码点数（与原实现默认值一致）。 */
    const val DEFAULT_MAX_CODE_POINTS = 500

    /** 删除后等编辑器落盘再回读的等待时长。 */
    private const val MEASURE_DELAY_MS = 60L

    /** 单次删除的整体超时（含等待与回读）。 */
    private const val DELETE_TIMEOUT_MS = 1500L

    /**
     * 撤回最近一次上屏并按实际删除量扣账。
     * @return 实际删掉的码点数；账本为空或删不动时为 0。
     */
    suspend fun revert(
        ic: InputConnection,
        maxCodePoints: Int = DEFAULT_MAX_CODE_POINTS,
    ): Int {
        val left = CommitRollbackLedger.lastCodePoints()
        if (left <= 0) return 0
        val want = minOf(left, maxCodePoints.coerceAtLeast(1))
        val done = deleteCodePoints(ic, want)
        if (done > 0) CommitRollbackLedger.consume(done)
        return done
    }

    /**
     * 从光标左侧删除 [count] 个码点，返回实际删掉的码点数。
     * 唯一的回退删除实现；手动退格不走这里（手动退格只扣账，见
     * KeyActionListener 的退格分支）。
     */
    suspend fun deleteCodePoints(ic: InputConnection, count: Int): Int {
        if (count <= 0) return 0
        return withTimeoutOrNull(DELETE_TIMEOUT_MS) {
            val window = count * 2 + 16
            val before = runCatching { ic.getTextBeforeCursor(window, 0)?.toString() }
                .getOrNull().orEmpty()
            if (before.isEmpty()) {
                // 编辑器不提供光标前文本。无法核验，但删除指令仍然
                // 有效，按请求量记账。
                val blind = runCatching {
                    ic.beginBatchEdit()
                    val ok = runCatching { ic.deleteSurroundingTextInCodePoints(count, 0) }
                        .getOrDefault(false)
                    if (!ok) runCatching { ic.deleteSurroundingText(count, 0) }
                    ic.endBatchEdit()
                    true
                }.getOrDefault(false)
                return@withTimeoutOrNull if (blind) count else 0
            }

            var ok = false
            ic.beginBatchEdit()
            try {
                ok = runCatching { ic.deleteSurroundingTextInCodePoints(count, 0) }
                    .getOrDefault(false)
                if (!ok) {
                    // 退回：按「末尾 count 个码点占多少 UTF-16 单元」删
                    val cps = before.codePointCount(0, before.length)
                    val take = minOf(count, cps)
                    val start =
                        if (take > 0) before.offsetByCodePoints(before.length, -take)
                        else before.length
                    val utf16 = before.length - start
                    ok = runCatching { ic.deleteSurroundingText(utf16, 0) }.getOrDefault(false)
                }
            } catch (e: Exception) {
                DiagLog.w(
                    "commit-rollback", "delete_failed",
                    mapOf("error" to e.javaClass.simpleName),
                )
            } finally {
                runCatching { ic.endBatchEdit() }
            }

            val beforeCp = before.codePointCount(0, before.length)
            var measured = 0
            if (ok) {
                delay(MEASURE_DELAY_MS)
                val after = runCatching { ic.getTextBeforeCursor(window, 0)?.toString() }
                    .getOrNull().orEmpty()
                measured = beforeCp - after.codePointCount(0, after.length)
            }
            if (measured > 0) measured.coerceAtMost(count) else if (ok) count else 0
        } ?: 0
    }
}
