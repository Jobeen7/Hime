package com.jobeen.hime

import com.jobeen.hime.base.CrashTrap
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 崩溃文件名口径（4.8）：按进程分文件、进程名里的冒号等字符安全
 * 化；识别函数只认现行命名，且不误认其他文件（读取与清理都按它
 * 圈定候选）。旧版单文件名 last_crash.txt 的兼容读/清已于清点
 * D16 拆除，不再算崩溃记录（下方用例已按新口径改判）。
 */
class CrashTrapTest {

    @Test
    fun crashFileName_sanitizesProcessName() {
        assertEquals(
            "last_crash-com.jobeen.hime.txt",
            CrashTrap.crashFileName("com.jobeen.hime"),
        )
        assertEquals(
            "last_crash-com.jobeen.hime_speech.txt",
            CrashTrap.crashFileName("com.jobeen.hime:speech"),
        )
    }

    @Test
    fun crashHeader_includesVersionLineAfterProcess() {
        // 2026-10-31 观察项：崩溃记录须带版本号，否则旧崩溃
        // 在诊断包里会被误认成当前版本的崩溃
        val header = CrashTrap.crashHeader(
            threadName = "main",
            timeMs = 1793282340490L,
            processName = "com.jobeen.hime",
            versionName = "1.1.16.6",
            versionCode = 163L,
        )
        assertTrue(header.startsWith("thread: main\n"))
        assertTrue(header.contains("time: 1793282340490\n"))
        assertTrue(header.contains("process: com.jobeen.hime\n"))
        assertTrue(header.contains("version: 1.1.16.6 (163)\n"))
        assertTrue(header.indexOf("version: ") > header.indexOf("process: "))
    }

    @Test
    fun parseCrashVersion_readsHeaderName() {
        val text = "thread: main\ntime: 1000\nprocess: com.jobeen.hime\n" +
            "version: 0.0.1.10 (123)\njava.lang.RuntimeException: x\n"
        assertEquals("0.0.1.10", CrashTrap.parseCrashVersion(text))
        // 无 version: 行的旧记录 → 未知
        assertNull(CrashTrap.parseCrashVersion("thread: main\nboom\n"))
        // version: unknown（落盘时取不到版本号）同样归未知
        assertNull(CrashTrap.parseCrashVersion("version: unknown (-1)\n"))
    }

    @Test
    fun parseCrashTimeMs_readsHeaderTime() {
        assertEquals(
            1793282340490L,
            CrashTrap.parseCrashTimeMs("thread: main\ntime: 1793282340490\n"),
        )
        assertNull(CrashTrap.parseCrashTimeMs("thread: main\n"))
    }

    @Test
    fun listCrashRecords_sortedByTimeDescSkipsBlank() {
        val dir = File(System.getProperty("java.io.tmpdir"), "crash-rec-${System.nanoTime()}")
            .also { it.mkdirs() }
        File(dir, "last_crash-com.jobeen.hime.txt").writeText(
            "thread: main\ntime: 2000\nprocess: com.jobeen.hime\nversion: 0.0.1.10 (1)\nboom2\n",
        )
        File(dir, "last_crash-com.jobeen.hime.1.txt").writeText(
            // 轮转备份（.1.txt）同样符合崩溃文件名口径，计入
            "thread: main\ntime: 3000\nversion: 0.0.1.10 (1)\nboom3\n",
        )
        File(dir, "last_crash-com.jobeen.hime_speech.txt").writeText(
            "thread: main\ntime: 1000\nversion: 0.0.1.9 (1)\nboom1\n",
        )
        // 空文件跳过
        File(dir, "last_crash-com.jobeen.hime_empty.txt").writeText("   ")
        val records = CrashTrap.listCrashRecords(dir)
        assertEquals(3, records.size)
        assertEquals(3000L, records[0].occurredAtMs)
        assertEquals("0.0.1.10", records[0].versionName)
        assertEquals(2000L, records[1].occurredAtMs)
        assertEquals(1000L, records[2].occurredAtMs)
        assertEquals("0.0.1.9", records[2].versionName)
    }

    @Test
    fun selectCrashes_currentCappedAtThreeUnknownSeparateLatestOther() {
        val records = listOf(
            CrashTrap.CrashRecord("c1", "0.0.1.10", 4000L, "t1"),
            CrashTrap.CrashRecord("c2", "0.0.1.10", 3000L, "t2"),
            CrashTrap.CrashRecord("c3", "0.0.1.10", 2000L, "t3"),
            CrashTrap.CrashRecord("c4", "0.0.1.10", 1000L, "t4"),
            CrashTrap.CrashRecord("old", "0.0.1.9", 5000L, "t5"),
            CrashTrap.CrashRecord("unk", null, 2500L, "t6"),
        )
        val sel = CrashTrap.selectCrashes(records, "0.0.1.10")
        assertEquals(listOf("c1", "c2", "c3"), sel.current.map { it.fileName })
        assertEquals(listOf("unk"), sel.unknownVersion.map { it.fileName })
        assertEquals("old", sel.latestOther?.fileName)
        // 无任何记录时三路皆空
        val empty = CrashTrap.selectCrashes(emptyList(), "0.0.1.10")
        assertTrue(empty.current.isEmpty())
        assertTrue(empty.unknownVersion.isEmpty())
        assertNull(empty.latestOther)
    }

    @Test
    fun isCrashFileName_matchesCurrentNamesOnly() {
        // 原断言：旧版单文件名 last_crash.txt 判 true（兼容读/清）；
        // 新断言（清点 D16）：兼容支已拆，判 false
        assertFalse(CrashTrap.isCrashFileName("last_crash.txt"))
        assertTrue(CrashTrap.isCrashFileName("last_crash-com.jobeen.hime.txt"))
        assertTrue(CrashTrap.isCrashFileName("last_crash-com.jobeen.hime_speech.txt"))
        assertFalse(CrashTrap.isCrashFileName("voice_corrections.tsv"))
        assertFalse(CrashTrap.isCrashFileName("last_crash.txt.bak"))
        assertFalse(CrashTrap.isCrashFileName("crash"))
    }
}
