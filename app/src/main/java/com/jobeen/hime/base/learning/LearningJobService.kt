// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.base.learning

import android.app.job.JobParameters
import android.app.job.JobService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import timber.log.Timber

/**
 * §3.2-1 词库自学习：后台定期聚合任务（每 6 小时）。
 *
 * 复用 `PeriodicSyncJobService` 模式：系统按间隔唤醒 → 建独立引擎
 * 会话 → 跑一轮聚合（[LearningRunner.runRound]）→ 销毁会话。
 * 总开关关 → 不跑、不重排；异常只记日志、不抛崩溃；被系统打断时
 * 返回 true（下次周期重跑）。
 */
class LearningJobService : JobService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartJob(params: JobParameters): Boolean {
        if (!LearningScheduler.shouldRun(SmartLearningSettings.default().learningEnabled)) {
            jobFinished(params, false)
            return false
        }
        scope.launch {
            runCatching {
                LearningRunner.runRound(this@LearningJobService)
            }.onFailure { Timber.w(it, "Smart learning round failed") }
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        scope.cancel()
        return true
    }
}
