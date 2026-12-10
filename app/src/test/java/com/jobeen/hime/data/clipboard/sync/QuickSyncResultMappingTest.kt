// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.clipboard.sync

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 守门测试（D 批 D5-N5）：QuickSyncTrigger 接口＋唯一实现＋可变
 * holder 折叠后，SyncResult→QuickSyncResult 的映射是唯一逻辑点，
 * 三分支必须保持旧口径（未配置／成功带三计数／失败带原因）。
 */
class QuickSyncResultMappingTest {

    @Test
    fun notConfigured_mapsToNotConfigured() {
        assertEquals(
            QuickSyncResult.NotConfigured,
            mapQuickSyncResult(ClipSyncCoordinator.SyncResult.NotConfigured),
        )
    }

    @Test
    fun succeeded_carriesAllThreeCounts() {
        assertEquals(
            QuickSyncResult.Succeeded(pulled = 3, pushed = 2, rejected = 1),
            mapQuickSyncResult(
                ClipSyncCoordinator.SyncResult.Succeeded(pulled = 3, pushed = 2, rejected = 1),
            ),
        )
    }

    @Test
    fun failed_carriesReason() {
        assertEquals(
            QuickSyncResult.Failed("timeout"),
            mapQuickSyncResult(ClipSyncCoordinator.SyncResult.Failed("timeout")),
        )
    }
}
