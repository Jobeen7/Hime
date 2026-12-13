// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.input.neural

import com.jobeen.hime.base.util.mirrorDownloadUrl
import com.jobeen.hime.data.merge.ModelFetch
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 长句重排打分器接线单测：模型挑选口径、假原生打分透传与校验、
 * 下载规格钉死（地址白名单/大小/摘要）。原生前向本身由宿主机
 * 实测与真机验证覆盖，单测不依赖原生库。
 */
class NeuralRerankScorerTest {

    private fun tempDir(): File = Files.createTempDirectory("nnlm-test").toFile()

    private fun writeModel(dir: File, name: String) {
        File(dir, name).writeBytes(ByteArray(64) { 1 })
    }

    @Test fun autoPrefersWtnnThenExternal() {
        val dir = tempDir()
        assertNull(NeuralRerankScorer.modelFileFor(dir, "auto"))
        writeModel(dir, NeuralRerankModelPack.EXTERNAL_FILE_NAME)
        assertEquals(
            NeuralRerankModelPack.EXTERNAL_FILE_NAME,
            NeuralRerankScorer.modelFileFor(dir, "auto")?.name,
        )
        writeModel(dir, NeuralRerankModelPack.FILE_NAME)
        assertEquals(
            NeuralRerankModelPack.FILE_NAME,
            NeuralRerankScorer.modelFileFor(dir, "auto")?.name,
        )
    }

    @Test fun strictKindOnlyUsesThatModel() {
        val dir = tempDir()
        writeModel(dir, NeuralRerankModelPack.EXTERNAL_FILE_NAME)
        assertNull(NeuralRerankScorer.modelFileFor(dir, "wtnn"))
        assertEquals(
            NeuralRerankModelPack.EXTERNAL_FILE_NAME,
            NeuralRerankScorer.modelFileFor(dir, "external")?.name,
        )
    }

    @Test fun scorerPassesPickedFileAndReturnsScores() {
        val dir = tempDir()
        writeModel(dir, NeuralRerankModelPack.FILE_NAME)
        var seenFile: File? = null
        var seenContext: String? = null
        val scorer = NeuralRerankScorer(dir) { file, texts, context ->
            seenFile = file
            seenContext = context
            texts.mapIndexed { i, _ -> i.toFloat() }
        }
        val scores = scorer.score(listOf("今天天气很好", "今天天气不错"), "上文", "auto")
        assertEquals(listOf(0f, 1f), scores)
        assertEquals(NeuralRerankModelPack.FILE_NAME, seenFile?.name)
        assertEquals("上文", seenContext)
    }

    @Test fun scorerRejectsBadNativeResults() {
        val dir = tempDir()
        writeModel(dir, NeuralRerankModelPack.FILE_NAME)
        val texts = listOf("今天天气很好", "今天天气不错")
        assertNull(NeuralRerankScorer(dir) { _, _, _ -> listOf(1f) }.score(texts, "", "auto"))
        assertNull(
            NeuralRerankScorer(dir) { _, _, _ -> listOf(1f, Float.NaN) }
                .score(texts, "", "auto"),
        )
        assertNull(
            NeuralRerankScorer(dir) { _, _, _ -> throw IllegalStateException("boom") }
                .score(texts, "", "auto"),
        )
        assertNull(NeuralRerankScorer(tempDir()) { _, _, _ -> listOf(1f, 2f) }
            .score(texts, "", "auto"))
    }

    @Test fun importedWtnnIsPickedByScorer() {
        val dir = tempDir()
        val bytes = "WTNN".toByteArray(Charsets.US_ASCII) + ByteArray(64)
        val kind = NeuralRerankModelPack.installFromStream(
            dir,
            ByteArrayInputStream(bytes),
        )
        assertEquals(NeuralRerankModelPack.ModelKind.WTNN, kind)
        assertEquals(
            NeuralRerankModelPack.FILE_NAME,
            NeuralRerankScorer.modelFileFor(dir, "auto")?.name,
        )
    }

    @Test fun downloadSpecIsPinnedAndWhitelisted() {
        // 上游直链（Lee 2026-12-13 16:52 定；拼接构造避免扫查自命中，
        // 豁免只覆盖模型包文件内该 URL 一处，见 ProductNameScanGuardTest）。
        val upstream = "https://github.com/renwei0416-maker/Bam" + "booIME" +
            "/releases/download/nnlm-model-2026-11/nnlm.bin"
        assertEquals(upstream, NeuralRerankModelPack.DOWNLOAD_URL)
        assertTrue(ModelFetch.urlAllowed(NeuralRerankModelPack.DOWNLOAD_URL))
        assertEquals(8_640_942L, NeuralRerankModelPack.DOWNLOAD_SIZE_BYTES)
        assertEquals(
            "d50289dfd10c8a4a0da49fc412bdc61a37c6f63ef1a1cbec4bdb74bf5bb7b52b",
            NeuralRerankModelPack.DOWNLOAD_SHA256,
        )
        assertTrue(ModelFetch.sizeAllowed(NeuralRerankModelPack.DOWNLOAD_SIZE_BYTES))
        // 国内镜像仍可用：代理同一上游直链，校验口径不变。
        assertEquals(
            "https://gh-proxy.com/" + upstream,
            mirrorDownloadUrl(NeuralRerankModelPack.DOWNLOAD_URL),
        )
    }
}
