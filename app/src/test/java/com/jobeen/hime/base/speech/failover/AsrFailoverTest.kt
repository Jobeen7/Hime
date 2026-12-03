// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.base.speech.failover

import com.jobeen.hime.base.speech.cloud.CloudSessionFailure
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** D04 主备引擎与本地兜底：切换策略＋兜底音频缓冲＋会话漫游。 */
class AsrFailoverTest {

    private val primary = AsrEngineRef("builtin.cloud-a", isLocal = false)
    private val backup = AsrEngineRef("builtin.cloud-b", isLocal = false)
    private val local = AsrEngineRef(AsrFailoverChain.LOCAL_ENGINE_ID, isLocal = true)

    private fun chain(withBackup: Boolean = true) = AsrFailoverChain(
        primary = primary,
        backup = if (withBackup) backup else null,
        localFallback = local,
    )

    // ── 链校验 ──

    @Test
    fun chain_rejectsDuplicateIds() {
        runCatching {
            AsrFailoverChain(primary, backup.copy(id = primary.id), local)
        }.exceptionOrNull().let { assertTrue(it is IllegalArgumentException) }
        runCatching {
            AsrFailoverChain(primary, backup, local.copy(id = primary.id))
        }.exceptionOrNull().let { assertTrue(it is IllegalArgumentException) }
    }

    @Test
    fun chain_rejectsLocalPrimaryAndNonLocalFallback() {
        runCatching {
            AsrFailoverChain(primary.copy(isLocal = true), backup, local)
        }.exceptionOrNull().let { assertTrue(it is IllegalArgumentException) }
        runCatching {
            AsrFailoverChain(primary, backup, local.copy(isLocal = false))
        }.exceptionOrNull().let { assertTrue(it is IllegalArgumentException) }
    }

    @Test
    fun chain_allListsPrimaryBackupLocalInOrder() {
        assertEquals(listOf(primary, backup, local), chain().all())
        assertEquals(listOf(primary, local), chain(withBackup = false).all())
    }

    // ── 失败原因映射 ──

    @Test
    fun cloudFailure_mapsToFailoverKind() {
        assertEquals(AsrFailureKind.NETWORK, CloudSessionFailure.NETWORK.toAsrFailureKind())
        assertEquals(AsrFailureKind.ENGINE_ERROR, CloudSessionFailure.GENERIC.toAsrFailureKind())
        assertEquals(AsrFailureKind.BUDGET, CloudSessionFailure.BUDGET.toAsrFailureKind())
        assertEquals(AsrFailureKind.TIMEOUT, CloudSessionFailure.TIMEOUT.toAsrFailureKind())
    }

    // ── 纯策略 ──

    @Test
    fun policy_engineError_goesBackupThenLocalThenTerminal() {
        val c = chain()
        assertEquals(backup, AsrFailoverPolicy.nextAfterFailure(c, primary.id, AsrFailureKind.ENGINE_ERROR, true, setOf(primary.id)))
        assertEquals(local, AsrFailoverPolicy.nextAfterFailure(c, backup.id, AsrFailureKind.ENGINE_ERROR, true, setOf(primary.id, backup.id)))
        assertNull(AsrFailoverPolicy.nextAfterFailure(c, local.id, AsrFailureKind.ENGINE_ERROR, true, setOf(primary.id, backup.id, local.id)))
    }

    @Test
    fun policy_network_skipsBackupStraightToLocal() {
        val c = chain()
        assertEquals(local, AsrFailoverPolicy.nextAfterFailure(c, primary.id, AsrFailureKind.NETWORK, false, setOf(primary.id)))
        // 断网且本地已试过：无下一跳（不再试云端备选）。
        assertNull(AsrFailoverPolicy.nextAfterFailure(c, local.id, AsrFailureKind.NETWORK, false, setOf(primary.id, local.id)))
        // 原因码与网络状态任一指断网都直跳本地。
        assertEquals(local, AsrFailoverPolicy.nextAfterFailure(c, primary.id, AsrFailureKind.ENGINE_ERROR, false, setOf(primary.id)))
    }

    @Test
    fun policy_budgetFailure_canTryBackup() {
        assertEquals(backup, AsrFailoverPolicy.nextAfterFailure(chain(), primary.id, AsrFailureKind.BUDGET, true, setOf(primary.id)))
    }

    @Test
    fun policy_timeout_goesBackup() {
        assertEquals(backup, AsrFailoverPolicy.nextAfterFailure(chain(), primary.id, AsrFailureKind.TIMEOUT, true, setOf(primary.id)))
    }

    @Test
    fun policy_noBackup_goesStraightToLocal() {
        assertEquals(local, AsrFailoverPolicy.nextAfterFailure(chain(withBackup = false), primary.id, AsrFailureKind.ENGINE_ERROR, true, setOf(primary.id)))
    }

    @Test
    fun policy_neverRetriesTriedEngine() {
        val c = chain()
        // 备选已试过（上一轮切过又失败）：直接本地，不回头。
        assertEquals(local, AsrFailoverPolicy.nextAfterFailure(c, primary.id, AsrFailureKind.ENGINE_ERROR, true, setOf(primary.id, backup.id)))
    }

    // ── 音频缓冲 ──

    @Test
    fun buffer_replayReturnsRecordedAudioInOrderUnchanged() {
        val buffer = AsrFailoverAudioBuffer()
        val chunks = listOf(byteArrayOf(1, 2), byteArrayOf(3), byteArrayOf(4, 5, 6))
        chunks.forEach { buffer.record(it) }
        assertEquals(3, buffer.size)
        val replay = buffer.snapshot()
        assertEquals(3, replay.size)
        for (i in chunks.indices) assertTrue(chunks[i].contentEquals(replay[i]))
        // 快照是副本：改快照不影响缓冲，再取仍是原样。
        replay[0][0] = 99
        assertTrue(chunks[0].contentEquals(buffer.snapshot()[0]))
        // 多次取快照结果一致。
        assertTrue(buffer.snapshot()[1].contentEquals(buffer.snapshot()[1]))
    }

    @Test
    fun buffer_recordsCopies_notCallerArray() {
        val buffer = AsrFailoverAudioBuffer()
        val chunk = byteArrayOf(7, 8)
        buffer.record(chunk)
        chunk[0] = 99
        assertTrue(byteArrayOf(7, 8).contentEquals(buffer.snapshot()[0]))
    }

    @Test
    fun buffer_overflowCapsAtMaxAndKeepsRetainedPart() {
        val buffer = AsrFailoverAudioBuffer()
        repeat(AsrFailoverAudioBuffer.MAX_BLOCKS + 10) { buffer.record(byteArrayOf(it.toByte())) }
        assertTrue(buffer.overflowed)
        assertEquals(AsrFailoverAudioBuffer.MAX_BLOCKS, buffer.size)
        assertEquals(AsrFailoverAudioBuffer.MAX_BLOCKS, buffer.snapshot().size)
        buffer.clear()
        assertFalse(buffer.overflowed)
        assertEquals(0, buffer.size)
    }

    // ── 会话漫游 ──

    @Test
    fun session_fullWalk_primaryBackupLocalTerminal() {
        val session = AsrFailoverSession(chain())
        session.begin(primary)
        assertFalse(session.switched)
        assertEquals(setOf(primary.id), session.attemptedEngines)

        // 录几块音频：漫游全程都在缓冲里，随下一跳走。
        val chunks = listOf(byteArrayOf(1), byteArrayOf(2), byteArrayOf(3))
        chunks.forEach { session.recordAudio(it) }
        assertEquals(3, session.recordedChunks)

        val toBackup = session.nextAfterFailure(primary, AsrFailureKind.ENGINE_ERROR, true)
        assertEquals(backup, toBackup)
        assertTrue(session.switched)
        assertEquals(backup, session.currentEngine)
        assertEquals(listOf(primary.id, backup.id), session.attemptedEngines.sorted())
        // 备选会话继续录音：缓冲续接，不是从头。
        session.recordAudio(byteArrayOf(4))
        assertEquals(4, session.recordedChunks)
        val replay = session.replayAudio()
        assertEquals(4, replay.size)
        assertTrue(byteArrayOf(4).contentEquals(replay[3]))

        val toLocal = session.nextAfterFailure(backup, AsrFailureKind.ENGINE_ERROR, true)
        assertEquals(local, toLocal)
        assertEquals(4, session.replayAudio().size)

        val terminal = session.nextAfterFailure(local, AsrFailureKind.ENGINE_ERROR, true)
        assertNull(terminal)
    }

    @Test
    fun session_networkFailure_goesStraightToLocal() {
        val session = AsrFailoverSession(chain())
        session.begin(primary)
        assertEquals(local, session.nextAfterFailure(primary, AsrFailureKind.NETWORK, false))
        assertTrue(session.switched)
        assertNull(session.nextAfterFailure(local, AsrFailureKind.NETWORK, false))
    }

    @Test
    fun session_noBackup_primaryFailsToLocal() {
        val session = AsrFailoverSession(chain(withBackup = false))
        session.begin(primary)
        assertEquals(local, session.nextAfterFailure(primary, AsrFailureKind.ENGINE_ERROR, true))
    }

    @Test
    fun session_beginRejectsEngineOutsideChain() {
        val session = AsrFailoverSession(chain())
        runCatching {
            session.begin(AsrEngineRef("builtin.unknown", isLocal = false))
        }.exceptionOrNull().let { assertTrue(it is IllegalArgumentException) }
    }
}
