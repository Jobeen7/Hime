// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.base.learning

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.os.Build

/**
 * §3.2-1 词库自学习：后台定期聚合调度（JobScheduler）。
 *
 * Hime 无 WorkManager 依赖（见 `base/update/UpdateHosts.kt`），故不用
 * 来源的 `PeriodicWorkRequestBuilder`；复用 Hime 已有
 * `PeriodicSyncScheduler` 模式：周期任务 + 跨重启持久化。
 * 触发点以设置页开关为准（开 → schedule，关 → cancel），不在
 * Application 里常驻排定——与 Hime 现有周期同步同口径。
 *
 * 约束映射：电量不低 → `setRequiresBatteryNotLow`；存储不低 →
 * `setRequiresStorageNotLow`（API 26+，minSdk 24 故须守门调用）。
 */
object LearningScheduler {
    /** 新 JOB_ID，避开 PeriodicSyncScheduler 的 0x5EED。 */
    const val JOB_ID = 0x1EAF

    /** 每 6 小时，flex 10 分钟（与来源周期一致）。 */
    const val INTERVAL_MS = 6L * 3600_000L
    const val FLEX_MS = 10L * 60_000L

    /** 用户空闲门：近 60s 无上屏才 deploy（与来源一致）。 */
    const val IDLE_MS = 60_000L

    fun schedule(context: Context) {
        val component = ComponentName(context, LearningJobService::class.java)
        val builder = JobInfo.Builder(JOB_ID, component)
            .setPeriodic(INTERVAL_MS, FLEX_MS)
            .setPersisted(true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            builder.setRequiresBatteryNotLow(true)
            builder.setRequiresStorageNotLow(true)
        }
        val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
        scheduler.schedule(builder.build())
    }

    fun cancel(context: Context) {
        val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
        scheduler.cancel(JOB_ID)
    }

    fun isScheduled(context: Context): Boolean {
        val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
        return scheduler.allPendingJobs.any { it.id == JOB_ID }
    }

    /** 纯函数：总开关关 → 不跑（供单测与 JobService 共用）。 */
    fun shouldRun(learningEnabled: Boolean): Boolean = learningEnabled

    /** 纯函数：空闲门——距上次上屏满 60s 才 deploy；从无上屏记录时允许。 */
    fun shouldDeploy(lastCommitAtMs: Long, nowMs: Long): Boolean =
        nowMs - lastCommitAtMs >= IDLE_MS
}
