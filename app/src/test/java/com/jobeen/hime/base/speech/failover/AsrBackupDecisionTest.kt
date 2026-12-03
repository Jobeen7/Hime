// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.base.speech.failover

import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** S7/D3 失败切换决策核：分类器＋超时预算＋备用路由（纯函数）。 */
class AsrBackupDecisionTest {

    // ── 分类器：原因码 ──

    @Test
    fun classifier_timeoutIsAlreadyWaited_switchImmediately() {
        assertEquals(
            AsrFailureAction.ImmediateFailover,
            AsrFailureClassifier.classify(AsrFailureKind.TIMEOUT),
        )
    }

    @Test
    fun classifier_allKinds_switchImmediately() {
        assertEquals(
            AsrFailureAction.ImmediateFailover,
            AsrFailureClassifier.classify(AsrFailureKind.NETWORK),
        )
        assertEquals(
            AsrFailureAction.ImmediateFailover,
            AsrFailureClassifier.classify(AsrFailureKind.ENGINE_ERROR),
        )
        assertEquals(
            AsrFailureAction.ImmediateFailover,
            AsrFailureClassifier.classify(AsrFailureKind.BUDGET),
        )
    }

    // ── 分类器：原始异常 ──

    @Test
    fun classifier_socketTimeout_waitsForDeadline() {
        assertEquals(
            AsrFailureAction.WaitForTimeout,
            AsrFailureClassifier.classify(SocketTimeoutException("read timed out")),
        )
    }

    @Test
    fun classifier_connectErrors_switchImmediately() {
        assertEquals(
            AsrFailureAction.ImmediateFailover,
            AsrFailureClassifier.classify(UnknownHostException("no host")),
        )
        assertEquals(
            AsrFailureAction.ImmediateFailover,
            AsrFailureClassifier.classify(ConnectException("refused")),
        )
        assertEquals(
            AsrFailureAction.ImmediateFailover,
            AsrFailureClassifier.classify(SSLException("handshake")),
        )
        assertEquals(
            AsrFailureAction.ImmediateFailover,
            AsrFailureClassifier.classify(RuntimeException("unknown")),
        )
    }

    // ── 超时预算 ──

    @Test
    fun calculator_baseTenSeconds_growsWithRecording_capsAtForty() {
        assertEquals(10_000L, AsrTimeoutCalculator.timeoutMs(0L))
        assertEquals(15_000L, AsrTimeoutCalculator.timeoutMs(5_000L))
        assertEquals(40_000L, AsrTimeoutCalculator.timeoutMs(30_000L))
        assertEquals(40_000L, AsrTimeoutCalculator.timeoutMs(100_000L))
        assertEquals(10_000L, AsrTimeoutCalculator.timeoutMs(-5_000L))
    }

    // ── 备用路由 ──

    private fun candidates(vararg usable: Pair<String, Boolean>) =
        usable.map { BackupCandidate(it.first, it.second) }

    @Test
    fun backupRoute_prefersUsableStoredBackup() {
        assertEquals(
            "b",
            resolveBackupPluginId(
                "a", "b",
                candidates("a" to true, "b" to true, "c" to true),
            ),
        )
    }

    @Test
    fun backupRoute_storedUnusable_fallsBackToFirstUsable() {
        assertEquals(
            "c",
            resolveBackupPluginId(
                "a", "b",
                candidates("a" to true, "b" to false, "c" to true),
            ),
        )
    }

    @Test
    fun backupRoute_storedEqualsPrimary_ignored() {
        assertEquals(
            "c",
            resolveBackupPluginId(
                "a", "a",
                candidates("a" to true, "c" to true),
            ),
        )
    }

    @Test
    fun backupRoute_noStored_autoFirstUsable() {
        assertEquals(
            "b",
            resolveBackupPluginId(
                "a", null,
                candidates("a" to true, "b" to true, "c" to true),
            ),
        )
    }

    @Test
    fun backupRoute_storedMissing_fallsBackToAuto() {
        assertEquals(
            "b",
            resolveBackupPluginId(
                "a", "gone",
                candidates("a" to true, "b" to true),
            ),
        )
    }

    @Test
    fun backupRoute_nothingUsable_returnsNull() {
        assertNull(
            resolveBackupPluginId(
                "a", "b",
                candidates("a" to true, "b" to false),
            ),
        )
        assertNull(resolveBackupPluginId("a", null, emptyList()))
    }
}
