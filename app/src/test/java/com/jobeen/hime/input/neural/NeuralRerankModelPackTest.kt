// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.input.neural

import com.jobeen.hime.data.merge.ModelFetch
import com.jobeen.hime.testsupport.tempDir
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 长句重排模型包单测：文件头分辨、导入、删除、偏好钳制（纯文件操作，无需 Context）。 */
class NeuralRerankModelPackTest {

    private fun wtnnBytes(): ByteArray = "WTNN".toByteArray(Charsets.US_ASCII) + ByteArray(8)

    private fun externalBytes(): ByteArray {
        // 外部格式头：版本 1 + 小端长度 11 + 体内 "TFL"（偏移 9）。
        val head = ByteArray(16)
        head[0] = 1
        head[1] = 11
        head[9] = 'T'.code.toByte()
        head[10] = 'F'.code.toByte()
        head[11] = 'L'.code.toByte()
        return head
    }

    @Test fun detectKind_recognizesWtnnMagic() {
        val dir = tempDir()
        val file = File(dir, "model.bin").apply { writeBytes(wtnnBytes()) }
        assertEquals(NeuralRerankModelPack.ModelKind.WTNN, NeuralRerankModelPack.detectKind(file))
    }

    @Test fun detectKind_recognizesExternalFormat() {
        val dir = tempDir()
        val file = File(dir, "model.bin").apply { writeBytes(externalBytes()) }
        assertEquals(
            NeuralRerankModelPack.ModelKind.EXTERNAL,
            NeuralRerankModelPack.detectKind(file),
        )
    }

    @Test fun detectKind_rejectsUnknownAndShortFiles() {
        val dir = tempDir()
        val garbage = File(dir, "garbage.bin").apply { writeBytes(ByteArray(32) { 0x7F }) }
        assertNull(NeuralRerankModelPack.detectKind(garbage))
        val short = File(dir, "short.bin").apply { writeBytes("WT".toByteArray()) }
        assertNull(NeuralRerankModelPack.detectKind(short))
        assertNull(NeuralRerankModelPack.detectKind(File(dir, "missing.bin")))
        // 外部格式：长度字段超出文件即拒收。
        val badLen = externalBytes().also { it[1] = 100 }
        val badFile = File(dir, "bad.bin").apply { writeBytes(badLen) }
        assertNull(NeuralRerankModelPack.detectKind(badFile))
    }

    @Test fun installFromStream_wtnnLandsAtNnlmBin() {
        val dir = NeuralRerankModelPack.modelDir(tempDir())
        val kind = NeuralRerankModelPack.installFromStream(dir, ByteArrayInputStream(wtnnBytes()))
        assertEquals(NeuralRerankModelPack.ModelKind.WTNN, kind)
        assertTrue(NeuralRerankModelPack.isInstalled(dir))
        assertTrue(NeuralRerankModelPack.anyInstalled(dir))
        assertEquals(
            listOf(NeuralRerankModelPack.InstalledModel(NeuralRerankModelPack.ModelKind.WTNN, 12L)),
            NeuralRerankModelPack.installedModels(dir),
        )
        assertEquals(12, NeuralRerankModelPack.wtnnFile(dir).length())
    }

    @Test fun installFromStream_externalLandsAtExternalBin() {
        val dir = NeuralRerankModelPack.modelDir(tempDir())
        val kind = NeuralRerankModelPack.installFromStream(
            dir,
            ByteArrayInputStream(externalBytes()),
        )
        assertEquals(NeuralRerankModelPack.ModelKind.EXTERNAL, kind)
        assertTrue(NeuralRerankModelPack.isExternalInstalled(dir))
        assertFalse(NeuralRerankModelPack.isInstalled(dir))
        // 两种模型可并存。
        NeuralRerankModelPack.installFromStream(dir, ByteArrayInputStream(wtnnBytes()))
        assertEquals(2, NeuralRerankModelPack.installedModels(dir).size)
    }

    @Test fun installFromStream_rejectsUnrecognizedWithoutLeavingTempFile() {
        val dir = NeuralRerankModelPack.modelDir(tempDir())
        var failed = false
        try {
            NeuralRerankModelPack.installFromStream(
                dir,
                ByteArrayInputStream(ByteArray(32) { 0x7F }),
            )
        } catch (e: IllegalArgumentException) {
            failed = true
        }
        assertTrue(failed)
        assertFalse(NeuralRerankModelPack.anyInstalled(dir))
        assertNoImportTempFiles(dir)
    }

    /** 导入临时文件一律唯一名（G4-P3-3）：断言目录内不留任何 import-*.tmp。 */
    private fun assertNoImportTempFiles(dir: File) {
        val leftovers = dir.listFiles()
            ?.filter { it.name.startsWith("import-") && it.name.endsWith(".tmp") }
            .orEmpty()
        assertTrue("leftover import temp files: $leftovers", leftovers.isEmpty())
    }

    /**
     * 并发导入互不干扰（G4-P3-3）：两次导入同时拷盘，各得其所。
     * 两路流的首读在 CyclicBarrier 处会合，强制拷盘期重叠——旧
     * 固定名 import.tmp 下两路写同一文件，必有一路装错种类或抛错。
     */
    @Test fun installFromStream_concurrentImportsDoNotInterfere() {
        val dir = NeuralRerankModelPack.modelDir(tempDir())
        val barrier = CyclicBarrier(2)
        val errors = listOf(AtomicReference<Throwable>(), AtomicReference<Throwable>())
        val kinds = listOf(AtomicReference<NeuralRerankModelPack.ModelKind?>(), AtomicReference<NeuralRerankModelPack.ModelKind?>())
        val streams = listOf(wtnnBytes(), externalBytes())
        val threads = streams.mapIndexed { i, bytes ->
            Thread {
                try {
                    kinds[i].set(
                        NeuralRerankModelPack.installFromStream(
                            dir,
                            GatedByteStream(bytes, barrier),
                        ),
                    )
                } catch (e: Throwable) {
                    errors[i].set(e)
                }
            }.apply { start() }
        }
        threads.forEach { it.join(30_000) }
        assertNull("import 0 failed: ${errors[0].get()}", errors[0].get())
        assertNull("import 1 failed: ${errors[1].get()}", errors[1].get())
        assertEquals(NeuralRerankModelPack.ModelKind.WTNN, kinds[0].get())
        assertEquals(NeuralRerankModelPack.ModelKind.EXTERNAL, kinds[1].get())
        assertEquals(12, NeuralRerankModelPack.wtnnFile(dir).length())
        assertEquals(16, NeuralRerankModelPack.externalFile(dir).length())
        assertNoImportTempFiles(dir)
    }

    /**
     * rename 回退分支拷盘抛错也不留 tmp（G4-P3-3）：目标位置已有
     * 非空目录时 renameTo 失败、copyTo 随之抛错，旧代码只在超限／
     * 不识分支删 tmp，回退分支漏删。
     */
    @Test fun installFromStream_renameFallbackFailureDeletesTemp() {
        val dir = NeuralRerankModelPack.modelDir(tempDir())
        File(dir, NeuralRerankModelPack.FILE_NAME).apply {
            mkdirs()
            File(this, "keep").writeText("x")
        }
        var failed = false
        try {
            NeuralRerankModelPack.installFromStream(dir, ByteArrayInputStream(wtnnBytes()))
        } catch (e: Exception) {
            failed = true
        }
        assertTrue(failed)
        assertNoImportTempFiles(dir)
    }

    /** 首读在 barrier 处会合、随后一次性交出全部字节的输入流（并发重叠夹具）。 */
    private class GatedByteStream(
        private val bytes: ByteArray,
        private val barrier: CyclicBarrier,
    ) : InputStream() {
        private var pos = 0
        private var gated = false

        override fun read(): Int {
            gate()
            if (pos >= bytes.size) return -1
            return bytes[pos++].toInt() and 0xFF
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            gate()
            if (pos >= bytes.size) return -1
            val n = minOf(len, bytes.size - pos)
            bytes.copyInto(b, off, pos, pos + n)
            pos += n
            return n
        }

        private fun gate() {
            if (!gated) {
                gated = true
                barrier.await(10, TimeUnit.SECONDS)
            }
        }
    }

    /** 超限流：超限即抛错，不落模型、不留临时文件（流按需生成，不占大内存）。 */
    @Test fun installFromStream_rejectsOverLimitStreamAndDeletesTemp() {
        val dir = NeuralRerankModelPack.modelDir(tempDir())
        var failed = false
        try {
            NeuralRerankModelPack.installFromStream(
                dir,
                RepeatingByteStream(ModelFetch.MAX_MODEL_BYTES.toLong() + 1),
            )
        } catch (e: IllegalStateException) {
            failed = true
        }
        assertTrue(failed)
        assertFalse(NeuralRerankModelPack.anyInstalled(dir))
        assertNoImportTempFiles(dir)
    }

    /** 按需生成固定字节的输入流：读满 totalBytes 后返回 -1，不预分配大数组。 */
    private class RepeatingByteStream(private var remaining: Long) : InputStream() {
        override fun read(): Int {
            if (remaining <= 0) return -1
            remaining--
            return 0
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (remaining <= 0) return -1
            val n = minOf(len.toLong(), remaining).toInt()
            b.fill(0, off, off + n)
            remaining -= n
            return n
        }
    }

    @Test fun delete_removesModelAndIsIdempotent() {
        val dir = NeuralRerankModelPack.modelDir(tempDir())
        NeuralRerankModelPack.installFromStream(dir, ByteArrayInputStream(wtnnBytes()))
        assertTrue(NeuralRerankModelPack.delete(dir, NeuralRerankModelPack.ModelKind.WTNN))
        assertFalse(NeuralRerankModelPack.anyInstalled(dir))
        assertTrue(NeuralRerankModelPack.delete(dir, NeuralRerankModelPack.ModelKind.WTNN))
    }

    @Test fun coerce_clampsOutOfRangePrefs() {
        assertEquals(2, NeuralRerankModelPack.coerceMaxSentences(1))
        assertEquals(15, NeuralRerankModelPack.coerceMaxSentences(99))
        assertEquals(2, NeuralRerankModelPack.coerceMinChars(0))
        assertEquals(15, NeuralRerankModelPack.coerceMinChars(16))
        assertEquals(0, NeuralRerankModelPack.coerceMargin(-1))
        assertEquals(20, NeuralRerankModelPack.coerceMargin(21))
        assertEquals(24, NeuralRerankModelPack.coerceContextChars(7))
        assertEquals(8, NeuralRerankModelPack.coerceContextChars(8))
        assertEquals("auto", NeuralRerankModelPack.coerceModelKind("bogus"))
        assertEquals("external", NeuralRerankModelPack.coerceModelKind("external"))
    }

    @Test fun modelDir_isNnlmUnderSharedDataDir() {
        val shared = tempDir()
        assertEquals(File(shared, "nnlm"), NeuralRerankModelPack.modelDir(shared))
        assertEquals("nnlm.bin", NeuralRerankModelPack.FILE_NAME)
        assertEquals("nnlm_external.bin", NeuralRerankModelPack.EXTERNAL_FILE_NAME)
    }
}
