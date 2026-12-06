// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

import com.jobeen.hime.base.util.DigestUtil
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** E08 IDS 数据同步：下载失败 / 损坏拒收 / 成功推广+备份 / 回滚（不联网，注入 fetcher）。 */
class IdsSyncTest {

    private val sampleA = (
        "林\t⿰木木\n杏\t⿱木口\n森\t⿱木林\n好\t⿰女子\n" +
            "明\t⿰日月\n木\t木\n口\t口\n休\t⿰亻木\n"
        ).toByteArray(Charsets.UTF_8)

    private val sampleB = (
        "林\t⿰木木\n杏\t⿱木口\n森\t⿱木林\n好\t⿰女子\n" +
            "明\t⿰日月\n木\t木\n口\t口\n休\t⿰亻木\n从\t⿰人人\n"
        ).toByteArray(Charsets.UTF_8)

    private fun padToMinSize(bytes: ByteArray): ByteArray {
        // 校验下限 1KB：测试样本用注释行补足（注释行不计条目、不影响解析）。
        // 样本末尾必须先补换行再拼注释，否则首条注释会粘在样本行尾，
        // 把 `#` 读成笔画组叶部件（如 `⿰木#` 被当成合法式）。
        val base = if (bytes.isEmpty() || bytes.last() == '\n'.code.toByte()) {
            bytes
        } else {
            bytes + "\n".toByteArray(Charsets.UTF_8)
        }
        if (base.size >= 1024) return base
        val pad = "# test padding\n".repeat((1024 - base.size) / 15 + 1)
        return base + pad.toByteArray(Charsets.UTF_8)
    }

    private fun syncOk(url: String, dir: java.io.File, fetcher: (String) -> ByteArray?) =
        IdsSync.sync(url, dir, null, false, 1, fetcher)

    @Test fun verifyRejectsBadData() {
        assertTrue(
            IdsDataManager.verifyBytes(
                padToMinSize("林\t⿰木".toByteArray(Charsets.UTF_8)), null, 1
            ) is IdsDataManager.VerifyResult.Failed
        )
        assertTrue(
            IdsDataManager.verifyBytes(
                padToMinSize("<html>not ids</html>".toByteArray(Charsets.UTF_8)), null, 1
            ) is IdsDataManager.VerifyResult.Failed
        )
        assertTrue(
            IdsDataManager.verifyBytes(
                padToMinSize("x".toByteArray(Charsets.UTF_8)), null, 1
            ) is IdsDataManager.VerifyResult.Failed
        )
        val good = padToMinSize(sampleA)
        assertTrue(
            IdsDataManager.verifyBytes(good, null, 1)
                is IdsDataManager.VerifyResult.Ok
        )
        val sha = DigestUtil.sha256Hex(good)
        assertTrue(
            IdsDataManager.verifyBytes(good, sha, 1)
                is IdsDataManager.VerifyResult.Ok
        )
        assertTrue(
            IdsDataManager.verifyBytes(good, "00" + sha.drop(2), 1)
                is IdsDataManager.VerifyResult.Failed
        )
    }

    @Test fun downloadFailureKeepsPrevious() {
        val tmp = Files.createTempDirectory("ids-test").toFile()
        try {
            val dir = IdsDataManager.dataDir(tmp)
            IdsDataManager.liveFile(dir).writeBytes(padToMinSize(sampleA))
            val result = syncOk(
                "https://raw.githubusercontent.com/example/ids.txt", dir
            ) { null }
            assertTrue(result is IdsSync.Result.Failed)
            val failed = result as IdsSync.Result.Failed
            assertEquals("download_failed", failed.reason)
            assertTrue(failed.keptPrevious)
            assertEquals(
                padToMinSize(sampleA).toList(),
                IdsDataManager.liveFile(dir).readBytes().toList(),
            )
        } finally {
            tmp.deleteRecursively()
        }
    }

    @Test fun corruptDataRejectedKeepsPrevious() {
        val tmp = Files.createTempDirectory("ids-test").toFile()
        try {
            val dir = IdsDataManager.dataDir(tmp)
            IdsDataManager.liveFile(dir).writeBytes(padToMinSize(sampleA))
            val result = syncOk(
                "https://raw.githubusercontent.com/example/ids.txt", dir
            ) { padToMinSize("<html>error</html>".toByteArray(Charsets.UTF_8)) }
            assertTrue(result is IdsSync.Result.Failed)
            val failed = result as IdsSync.Result.Failed
            assertTrue(failed.reason.startsWith("verify_failed:"))
            assertTrue(failed.keptPrevious)
            assertEquals(
                padToMinSize(sampleA).toList(),
                IdsDataManager.liveFile(dir).readBytes().toList(),
            )
        } finally {
            tmp.deleteRecursively()
        }
    }

    @Test fun successPromotesAndRollbackRestores() {
        val tmp = Files.createTempDirectory("ids-test").toFile()
        try {
            val dir = IdsDataManager.dataDir(tmp)
            IdsDataManager.liveFile(dir).writeBytes(padToMinSize(sampleA))
            val result = syncOk(
                "https://raw.githubusercontent.com/example/ids.txt", dir
            ) { padToMinSize(sampleB) }
            assertTrue(result is IdsSync.Result.Success)
            assertEquals(9, (result as IdsSync.Result.Success).entries)
            // 新 live 含“从”，备份为旧数据。
            val liveChars = IdsDataManager.loadEntries(dir).map { it.char }
            assertTrue(liveChars.contains("从"))
            val backupChars = IdsDataManager.backupFile(dir)
                .readLines(Charsets.UTF_8)
                .mapNotNull { IdsLookup.parseIdsLine(it) }.map { it.char }
            assertTrue(!backupChars.contains("从"))
            // 回滚恢复旧数据。
            assertTrue(IdsDataManager.rollback(dir))
            val rolledChars = IdsDataManager.loadEntries(dir).map { it.char }
            assertTrue(!rolledChars.contains("从"))
            assertTrue(rolledChars.contains("林"))
        } finally {
            tmp.deleteRecursively()
        }
    }

    @Test fun unconfiguredUrlFailsHonestly() {
        val tmp = Files.createTempDirectory("ids-test").toFile()
        try {
            val dir = IdsDataManager.dataDir(tmp)
            val result = syncOk("", dir) { ByteArray(0) }
            assertTrue(result is IdsSync.Result.Failed)
            assertEquals("not_configured", (result as IdsSync.Result.Failed).reason)
        } finally {
            tmp.deleteRecursively()
        }
    }

    /** 上游文本实况：行内标注 + 笔画-only 行可通过校验；含算子坏行拒收。 */
    @Test fun verifyRealFormatLines() {
        val real = (
            "杏\t⿱木口(.,H)\n林\t⿰木木\n" +
                "口\t#(-丨𠃍-一z)(.);#(-𠃊𠃍z)(y);⿴〢二(q3162)\n" +
                "一\t#(H)(.);{一}#(T)(t)\n"
            ).toByteArray(Charsets.UTF_8)
        val ok = IdsDataManager.verifyBytes(padToMinSize(real), null, 1)
        assertTrue(ok is IdsDataManager.VerifyResult.Ok)
        assertEquals(3, (ok as IdsDataManager.VerifyResult.Ok).entries)
        val bad = (
            "杏\t⿱木口(.,H)\n坏\t⿰木\n"
            ).toByteArray(Charsets.UTF_8)
        val failed = IdsDataManager.verifyBytes(padToMinSize(bad), null, 1)
        assertTrue(failed is IdsDataManager.VerifyResult.Failed)
        assertTrue((failed as IdsDataManager.VerifyResult.Failed).reason.startsWith("bad_line:"))
    }

    /** 默认数据地址：上游文本源实测地址，且在 ModelFetch 白名单内。 */
    @Test fun defaultUrlIsVerifiedUpstreamSource() {
        assertEquals(
            "https://raw.githubusercontent.com/Carlson24/librime-ids-reverse/master/data/ids_lv1.txt",
            IdsSync.DEFAULT_IDS_URL,
        )
        assertTrue(ModelFetch.urlAllowed(IdsSync.DEFAULT_IDS_URL))
    }

    /** w5-http G2-D9：OkHttp 版 httpFetch 直取 200、非 200 返回 null（本地服务器，不联网）。 */
    @Test fun httpFetchDirect200AndNon200Null() {
        val payload = "hello-ids".toByteArray(Charsets.UTF_8)
        val server = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/ok") { exchange ->
            exchange.sendResponseHeaders(200, payload.size.toLong())
            exchange.responseBody.write(payload)
            exchange.responseBody.close()
        }
        server.createContext("/missing") { exchange ->
            exchange.sendResponseHeaders(404, -1)
            exchange.close()
        }
        server.start()
        try {
            val port = server.address.port
            assertEquals(
                "hello-ids",
                IdsSync.httpFetch("http://127.0.0.1:$port/ok")?.toString(Charsets.UTF_8),
            )
            assertEquals(null, IdsSync.httpFetch("http://127.0.0.1:$port/missing"))
        } finally {
            server.stop(0)
        }
    }
}
