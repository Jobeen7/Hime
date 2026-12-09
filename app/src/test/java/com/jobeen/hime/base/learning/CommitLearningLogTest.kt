// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.base.learning

import com.jobeen.hime.testsupport.runWithTempDir
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * §3.2-1 词库自学习：采集日志（CommitLearningLog）测试。
 * 先写失败测试（RED）再写实现；测试未在本地跑过，待 CI 验证。
 */
class CommitLearningLogTest {

    private fun logWithClock(root: File, now: Long = 1_700_000_000_000L, maxBytes: Long = 2L * 1024 * 1024): CommitLearningLog {
        var clock = now
        return CommitLearningLog(File(root, "learning"), maxLogBytes = maxBytes, nowMs = { clock })
    }

    private fun lines(log: CommitLearningLog): List<String> {
        log.awaitWrites()
        val file = File(log.learningDir, "learning_log.jsonl")
        return if (file.isFile) file.readLines(Charsets.UTF_8) else emptyList()
    }

    @Test
    fun record_wholeConsumption_writesOneJsonlLine() {
        runWithTempDir { root ->
            val log = logWithClock(root)
            log.recordPending("你好", "nihao", "luna_pinyin", allowLearn = true)
            log.resolvePending("")
            val got = lines(log)
            assertEquals(1, got.size)
            assertTrue(got[0].contains("\"w\":\"你好\""))
            assertTrue(got[0].contains("\"c\":\"nihao\""))
            assertTrue(got[0].contains("\"s\":\"luna_pinyin\""))
            assertTrue(got[0].contains("\"t\":1700000000000"))
        }
    }

    @Test
    fun record_intermediateCommit_alignsConsumedSegment() {
        runWithTempDir { root ->
            val log = logWithClock(root)
            // 逐词上屏：组字码 nihaotian，选“你好”后剩余 tian，消耗段应为 nihao（R1 口径：以代码为准）
            log.recordPending("你好", "nihaotian", "luna_pinyin", allowLearn = true)
            log.resolvePending("tian")
            val got = lines(log)
            assertEquals(1, got.size)
            assertTrue(got[0].contains("\"c\":\"nihao\""))
        }
    }

    @Test
    fun record_disallowedField_notLoggedButRefreshesIdleClock() {
        runWithTempDir { root ->
            val log = logWithClock(root)
            // 密码框 / 禁止个性化学习字段：不记日志，但 lastCommitAtMs 仍刷新（供后台空闲判断）
            log.recordPending("你好", "nihao", "luna_pinyin", allowLearn = false)
            log.resolvePending("")
            assertTrue(lines(log).isEmpty())
            assertTrue(log.isRecentlyCommitted())
        }
    }

    @Test
    fun record_singleChar_notLogged() {
        runWithTempDir { root ->
            val log = logWithClock(root)
            log.recordPending("你", "ni", "luna_pinyin", allowLearn = true)
            log.resolvePending("")
            assertTrue(lines(log).isEmpty())
        }
    }

    @Test
    fun record_fiveChars_notLogged() {
        runWithTempDir { root ->
            val log = logWithClock(root)
            log.recordPending("你好世界啊", "nihaoshijiea", "luna_pinyin", allowLearn = true)
            log.resolvePending("")
            assertTrue(lines(log).isEmpty())
        }
    }

    @Test
    fun record_nonChinese_notLogged() {
        runWithTempDir { root ->
            val log = logWithClock(root)
            log.recordPending("你好a", "nihaoa", "luna_pinyin", allowLearn = true)
            log.resolvePending("")
            assertTrue(lines(log).isEmpty())
            log.recordPending("你好，", "nihao", "luna_pinyin", allowLearn = true)
            log.resolvePending("")
            assertTrue(lines(log).isEmpty())
        }
    }

    @Test
    fun record_shortCodePerChar_notLogged() {
        runWithTempDir { root ->
            val log = logWithClock(root)
            // 简拼：2 字只配 2 码，每字 <2 码，对不齐不采
            log.recordPending("你好", "nh", "luna_pinyin", allowLearn = true)
            log.resolvePending("")
            assertTrue(lines(log).isEmpty())
        }
    }

    @Test
    fun record_uppercaseOrSlashCode_notLogged() {
        runWithTempDir { root ->
            val log = logWithClock(root)
            log.recordPending("你好", "Nihao", "luna_pinyin", allowLearn = true)
            log.resolvePending("")
            log.recordPending("你好", "/nihao", "luna_pinyin", allowLearn = true)
            log.resolvePending("")
            assertTrue(lines(log).isEmpty())
        }
    }

    @Test
    fun record_emptySchema_notLogged() {
        runWithTempDir { root ->
            val log = logWithClock(root)
            log.recordPending("你好", "nihao", "", allowLearn = true)
            log.resolvePending("")
            assertTrue(lines(log).isEmpty())
        }
    }

    @Test
    fun resolvePending_nonSuffixDropsSample() {
        runWithTempDir { root ->
            val log = logWithClock(root)
            log.recordPending("你好", "nihao", "luna_pinyin", allowLearn = true)
            // 剩余码不是消耗前码的后缀：对不齐，宁可丢样本也不猜错码写进词典
            log.resolvePending("xyz")
            assertTrue(lines(log).isEmpty())
        }
    }

    @Test
    fun record_secondCommitDropsUnresolvedPending() {
        runWithTempDir { root ->
            val log = logWithClock(root)
            log.recordPending("你好", "nihao", "luna_pinyin", allowLearn = true)
            log.recordPending("世界", "shijie", "luna_pinyin", allowLearn = true)
            log.resolvePending("")
            val got = lines(log)
            assertEquals(1, got.size)
            assertTrue(got[0].contains("\"w\":\"世界\""))
        }
    }

    @Test
    fun append_overMaxBytes_rollsToDotOne() {
        runWithTempDir { root ->
            val log = logWithClock(root, maxBytes = 120L)
            repeat(3) {
                log.recordPending("你好", "nihao", "luna_pinyin", allowLearn = true)
                log.resolvePending("")
            }
            log.awaitWrites()
            val rolled = File(log.learningDir, "learning_log.jsonl.1")
            assertTrue(rolled.isFile)
            assertTrue(rolled.readLines(Charsets.UTF_8).isNotEmpty())
            assertEquals(1, lines(log).size)
        }
    }

    @Test
    fun clear_deletesLogAndRolled() {
        runWithTempDir { root ->
            val log = logWithClock(root, maxBytes = 60L)
            repeat(3) {
                log.recordPending("你好", "nihao", "luna_pinyin", allowLearn = true)
                log.resolvePending("")
            }
            log.clear()
            assertFalse(File(log.learningDir, "learning_log.jsonl").exists())
            assertFalse(File(log.learningDir, "learning_log.jsonl.1").exists())
        }
    }

    @Test
    fun isRecentlyCommitted_windowExpiresAfter60s() {
        runWithTempDir { root ->
            var clock = 1_700_000_000_000L
            val log = CommitLearningLog(File(root, "learning"), nowMs = { clock })
            assertFalse(log.isRecentlyCommitted())
            log.recordPending("你好", "nihao", "luna_pinyin", allowLearn = true)
            assertTrue(log.isRecentlyCommitted())
            clock += 59_999L
            assertTrue(log.isRecentlyCommitted())
            clock += 1L
            assertFalse(log.isRecentlyCommitted())
        }
    }

    @Test
    fun lastEntryTimeMs_readsLastLineTimestamp() {
        runWithTempDir { root ->
            val log = logWithClock(root, now = 1_700_000_000_000L)
            assertEquals(0L, log.lastEntryTimeMs())
            log.recordPending("你好", "nihao", "luna_pinyin", allowLearn = true)
            log.resolvePending("")
            log.awaitWrites()
            assertEquals(1_700_000_000_000L, log.lastEntryTimeMs())
        }
    }
}
