// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.clipboard.sync

import android.content.Context
import android.service.quicksettings.Tile
import com.jobeen.hime.R

/**
 * F13c 剪贴板同步快捷触发（QSTile 一键同步的传输接缝）：
 *
 * 磁贴与设置页只认 [QuickSyncTrigger] 这个窄口径——是否已配置 +
 * 跑一次同步 + 三态结果（未配置／成功／失败），不直接依赖任何传输
 * 实现。结果文案与磁贴状态的映射收在 [QuickSyncTileLogic]（纯函数，
 * 单测覆盖），不碰 Android 框架。
 *
 * 默认触发器 [QuickSyncTriggers.default] 委托 F13 的
 * ClipSyncCoordinator（isConfigured → ClipSyncCoordinator.isConfigured，
 * syncNow → ClipSyncCoordinator.syncNow 并把 SyncResult 映射为
 * [QuickSyncResult]）；未配置不联网。
 */
sealed interface QuickSyncResult {
    data object NotConfigured : QuickSyncResult
    data class Succeeded(val pulled: Int, val pushed: Int, val rejected: Int) : QuickSyncResult
    data class Failed(val reason: String) : QuickSyncResult
}

/** 一次同步的触发口径：与 F13 的 ClipSyncCoordinator 同形（是否配置 + 跑一次）。 */
interface QuickSyncTrigger {
    fun isConfigured(context: Context): Boolean
    suspend fun syncNow(context: Context): QuickSyncResult
}

/** 默认触发器：委托 F13 的 ClipSyncCoordinator，映射 SyncResult。 */
object CoordinatedQuickSyncTrigger : QuickSyncTrigger {
    override fun isConfigured(context: Context): Boolean =
        ClipSyncCoordinator.isConfigured(context)

    override suspend fun syncNow(context: Context): QuickSyncResult =
        when (val result = ClipSyncCoordinator.syncNow(context)) {
            ClipSyncCoordinator.SyncResult.NotConfigured -> QuickSyncResult.NotConfigured
            is ClipSyncCoordinator.SyncResult.Succeeded -> QuickSyncResult.Succeeded(
                pulled = result.pulled,
                pushed = result.pushed,
                rejected = result.rejected,
            )
            is ClipSyncCoordinator.SyncResult.Failed -> QuickSyncResult.Failed(result.reason)
        }
}

/** 默认触发器持有者：委托 ClipSyncCoordinator（见文件头注），调用方不动。 */
object QuickSyncTriggers {
    var default: QuickSyncTrigger = CoordinatedQuickSyncTrigger
}

/** 磁贴状态与结果文案的纯逻辑：不碰 Context、不碰框架，单测直接覆盖。 */
object QuickSyncTileLogic {

    data class TileMessage(val resId: Int, val args: List<Any> = emptyList())

    /** 已配置＝ACTIVE（可点），未配置＝UNAVAILABLE（系统置灰、不可点）。 */
    fun tileState(isConfigured: Boolean): Int =
        if (isConfigured) Tile.STATE_ACTIVE else Tile.STATE_UNAVAILABLE

    /** 仅在已配置且无进行中的同步时才可起一次同步。 */
    fun shouldStartSync(isConfigured: Boolean, isRunning: Boolean): Boolean =
        isConfigured && !isRunning

    fun message(result: QuickSyncResult): TileMessage = when (result) {
        QuickSyncResult.NotConfigured ->
            TileMessage(R.string.clipboard_quick_sync_not_configured)
        is QuickSyncResult.Succeeded -> TileMessage(
            R.string.clipboard_sync_succeeded,
            listOf(result.pulled, result.pushed, result.rejected),
        )
        is QuickSyncResult.Failed -> TileMessage(
            R.string.clipboard_sync_failed,
            listOf(result.reason),
        )
    }

    fun alreadyRunningMessage(): TileMessage =
        TileMessage(R.string.clipboard_sync_running)

    /** 文案解析（薄壳）：纯映射在 [message]，此处只做 getString。 */
    fun resolveMessage(context: Context, result: QuickSyncResult): String {
        val m = message(result)
        return context.getString(m.resId, *m.args.toTypedArray())
    }
}
