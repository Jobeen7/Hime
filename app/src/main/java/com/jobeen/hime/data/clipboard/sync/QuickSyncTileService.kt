// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.clipboard.sync

import android.content.ComponentName
import android.app.KeyguardManager
import android.content.Context
import android.os.Build
import android.graphics.drawable.Icon
import android.service.quicksettings.TileService
import android.widget.Toast
import com.jobeen.hime.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

/**
 * F13c 剪贴板同步快捷开关（QSTile）：
 *
 * 下拉快捷设置里点一下 → 跑一次跨设备同步 → Toast 提示结果。
 * 一次性触发，不切换开关、不启动常驻服务、不另建传输：同步本身走
 * [quickSyncNow]（委托 F13 的 ClipSyncCoordinator，
 * 见 QuickSyncTrigger.kt 文件头注）。
 * 未配置时磁贴为 UNAVAILABLE（系统置灰）；进行中的同步再次点按只
 * 提示“正在同步”，不重复起跑。
 */
class QuickSyncTileService : TileService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val running = AtomicBoolean(false)

    override fun onStartListening() {
        super.onStartListening()
        refreshTile()
    }

    override fun onTileAdded() {
        super.onTileAdded()
        refreshTile()
    }

    override fun onClick() {
        super.onClick()
        // 锁屏时不直接同步（会推送最新剪贴板并拉取远端条目）：
        // 先要求解锁，解锁后才跑。
        if (Build.VERSION.SDK_INT >= 26 && isLocked) {
            unlockAndRun { startSync() }
            return
        }
        if (Build.VERSION.SDK_INT < 26) {
            val keyguard = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
            if (keyguard?.isKeyguardLocked == true) return
        }
        startSync()
    }

    private fun startSync() {
        if (!isQuickSyncConfigured(this)) {
            toast(QuickSyncTileLogic.message(QuickSyncResult.NotConfigured))
            return
        }
        if (!running.compareAndSet(false, true)) {
            toast(QuickSyncTileLogic.alreadyRunningMessage())
            return
        }
        scope.launch {
            val result = runCatching { quickSyncNow(this@QuickSyncTileService) }
                .getOrElse { QuickSyncResult.Failed(it.message ?: it.javaClass.simpleName) }
            running.set(false)
            withContext(Dispatchers.Main) {
                toast(QuickSyncTileLogic.message(result))
                refreshTile()
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun refreshTile() {
        val tile = qsTile ?: return
        tile.label = getString(R.string.quick_sync_tile_label)
        tile.icon = Icon.createWithResource(this, R.drawable.ic_keyboard_clipboard_cloud)
        tile.state = QuickSyncTileLogic.tileState(isQuickSyncConfigured(this))
        tile.updateTile()
    }

    private fun toast(message: QuickSyncTileLogic.TileMessage) {
        Toast.makeText(
            this,
            getString(message.resId, *message.args.toTypedArray()),
            Toast.LENGTH_SHORT,
        ).show()
    }

    companion object {
        /** 设置页改动同步配置后调用，通知系统重读磁贴状态。 */
        fun requestTileRefresh(context: Context) {
            requestListeningState(
                context,
                ComponentName(context, QuickSyncTileService::class.java),
            )
        }
    }
}
