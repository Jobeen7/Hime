// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.input.neural

import java.io.ByteArrayInputStream
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 长句重排模型包单测：文件头分辨、导入、删除、偏好钳制（纯文件操作，无需 Context）。 */
class NeuralRerankModelPackTest {

    private fun tempDir(): File = Files.createTempDirectory("nnlm-test").toFile()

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
        assertFalse(File(dir, "import.tmp").exists())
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
