// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.base.speech.cloud

import android.os.Handler
import android.os.Looper

/**
 * 响应看门狗定时器（云端会话的“处理超时”回调）。
 *
 * 形态：[schedule] 布防（超时未到先取消上一轮）、[cancel] 撤防、
 * 到时只调一次 [onTimeout]。默认走主线程 Handler 延时；单测
 * 注入调度器（与宽限调度器同款签名：返回取消句柄）。
 * 调度本身抛错（主线程 Handler 不可用等）时静默无看门狗——
 * 会话继续走原失败路径，定时器自身绝不成为故障源。
 */
class AsrProcessingTimeout(
    private val scheduler: ((Long, () -> Unit) -> (() -> Unit))? = null,
) {
    private var cancel: (() -> Unit)? = null

    /**
     * 布防代次：每次 [schedule] 生成新令牌，任务到时只认当前令牌。
     * 已撤防／已被重布取代的旧任务即便被调度器事后触发也是空操作——
     * 测试替身手动触发与主线程 Handler 的竞态都不得让已撤防的
     * 看门狗再调 [onTimeout]。
     */
    @Volatile
    private var currentToken: Any? = null

    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    /** 是否已布防（未到时／未撤防时为 true）。 */
    val isScheduled: Boolean get() = cancel != null

    /** 布防：上一轮未到时先撤，再按 [timeoutMs] 重新布防。 */
    fun schedule(timeoutMs: Long, onTimeout: () -> Unit) {
        cancel()
        val token = Any()
        currentToken = token
        val run = scheduler ?: { delay, task -> defaultScheduler(delay, task) }
        cancel = runCatching {
            run(timeoutMs) {
                if (currentToken === token) {
                    currentToken = null
                    cancel = null
                    onTimeout()
                }
            }
        }.getOrNull()
        if (cancel == null) currentToken = null
    }

    /** 撤防（已到时／未布防时均为空操作）。 */
    fun cancel() {
        runCatching { cancel?.invoke() }
        cancel = null
        currentToken = null
    }

    /** 默认调度：主线程 Handler 延时＋可取消（与宽限调度器同口径）。 */
    private fun defaultScheduler(delay: Long, task: () -> Unit): () -> Unit {
        val runnable = Runnable { task() }
        runCatching { mainHandler.postDelayed(runnable, delay) }
        return { runCatching { mainHandler.removeCallbacks(runnable) } }
    }
}
