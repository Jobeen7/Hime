// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.clipboard.sync

import android.service.quicksettings.Tile
import com.jobeen.hime.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** F13c：磁贴状态判定与同步结果文案映射（纯函数，不碰框架与传输）。 */
class QuickSyncTileLogicTest {

    @Test fun tileStateConfiguredIsActive() {
        assertEquals(Tile.STATE_ACTIVE, QuickSyncTileLogic.tileState(true))
    }

    @Test fun tileStateUnconfiguredIsUnavailable() {
        assertEquals(Tile.STATE_UNAVAILABLE, QuickSyncTileLogic.tileState(false))
    }

    @Test fun shouldStartSyncOnlyWhenConfiguredAndIdle() {
        assertTrue(QuickSyncTileLogic.shouldStartSync(isConfigured = true, isRunning = false))
        assertFalse(QuickSyncTileLogic.shouldStartSync(isConfigured = true, isRunning = true))
        assertFalse(QuickSyncTileLogic.shouldStartSync(isConfigured = false, isRunning = false))
        assertFalse(QuickSyncTileLogic.shouldStartSync(isConfigured = false, isRunning = true))
    }

    @Test fun messageNotConfigured() {
        val m = QuickSyncTileLogic.message(QuickSyncResult.NotConfigured)
        assertEquals(R.string.clipboard_quick_sync_not_configured, m.resId)
        assertTrue(m.args.isEmpty())
    }

    @Test fun messageSucceeded() {
        val m = QuickSyncTileLogic.message(QuickSyncResult.Succeeded(pulled = 2, pushed = 1, rejected = 0))
        assertEquals(R.string.clipboard_sync_succeeded, m.resId)
        assertEquals(listOf(2, 1, 0), m.args)
    }

    @Test fun messageSucceededWithRejected() {
        val m = QuickSyncTileLogic.message(QuickSyncResult.Succeeded(pulled = 0, pushed = 0, rejected = 3))
        assertEquals(R.string.clipboard_sync_succeeded, m.resId)
        assertEquals(listOf(0, 0, 3), m.args)
    }

    @Test fun messageFailed() {
        val m = QuickSyncTileLogic.message(QuickSyncResult.Failed("timeout"))
        assertEquals(R.string.clipboard_sync_failed, m.resId)
        assertEquals(listOf("timeout"), m.args)
    }

    @Test fun alreadyRunningMessage() {
        val m = QuickSyncTileLogic.alreadyRunningMessage()
        assertEquals(R.string.clipboard_sync_running, m.resId)
        assertTrue(m.args.isEmpty())
    }
}
