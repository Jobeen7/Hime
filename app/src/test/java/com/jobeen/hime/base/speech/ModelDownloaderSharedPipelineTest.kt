// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.base.speech

import com.jobeen.hime.testsupport.runWithTempDir
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * 守门测试（D 批 VA-M4）：语音／编目／标点三条解压安装管线共用
 * [ModelDownloader.extractAndInstallShared] 与
 * [ModelDownloader.installModelFiles] 后，骨架行为必须与旧三份
 * 逐字一致（成功：装好、清阶段目录、删归档；失败：返回 false、
 * 清阶段目录、归档保留；安装前校验失败：抛 IOException、清
 * staging）；编目重装用本条目自己的 locate 规则作在位校验——
 * 旧代码复用语音 replaceModelDirectory（findModel 规则），
 * 非 TRANSDUCER 架构重装时新模型会被判“不完整”删掉并回滚旧
 * 模型（首装因 hadOld=false 跳过在位校验才不受影响），合并
 * 修复此潜伏缺陷，本测试钉死该场景。
 */
class ModelDownloaderSharedPipelineTest {

    private fun buildArchive(file: File, entries: Map<String, ByteArray>) {
        BZip2CompressorOutputStream(FileOutputStream(file)).use { bzOut ->
            TarArchiveOutputStream(bzOut).use { tarOut ->
                for ((name, content) in entries) {
                    val tarEntry = TarArchiveEntry(name)
                    tarEntry.size = content.size.toLong()
                    tarOut.putArchiveEntry(tarEntry)
                    tarOut.write(content)
                    tarOut.closeArchiveEntry()
                }
                tarOut.finish()
            }
        }
    }

    private fun senseVoiceEntry() = OfflineAsrModelEntry(
        id = "test-sensevoice",
        displayName = "Test SenseVoice",
        subtitle = "test",
        arch = AsrModelArch.SENSEVOICE,
        streaming = false,
        sizeBytes = 0L,
        approxRamMb = 0,
        minRamMb = 0,
        tier = AsrTierGroup.COMPACT_FAST,
        downloadUrl = "https://example.invalid/test.tar.bz2",
        archiveName = "test.tar.bz2",
    )

    @Test
    fun extractShared_punctShape_installsAndCleansUp() {
        runWithTempDir { root ->
            val archive = File(root, "punct.tar.bz2")
            buildArchive(archive, mapOf("pkg/model.int8.onnx" to "onnx-bytes".toByteArray()))
            val stageDir = File(root, "stage")
            val modelDir = File(root, "punct")
            val ok = ModelDownloader.extractAndInstallShared(
                archiveFile = archive,
                stageDir = stageDir,
                modelDir = modelDir,
                onExtract = { _, _ -> },
                logName = "punct model",
                shouldExtract = { name -> name.substringAfterLast('/') == PunctModel.PRIMARY_FILE },
                locate = { dir ->
                    dir.walkTopDown().firstOrNull { it.isFile && it.name == PunctModel.PRIMARY_FILE }
                },
                incompleteMessage = "Punct model is incomplete",
                onLocated = {},
                install = { model ->
                    ModelDownloader.installModelFiles(
                        files = listOf(model),
                        modelDir = modelDir,
                        // 夹具只有 10 字节，过不了真规则 PunctModel.isInstalled
                        //（MODEL_BYTES = 75_519_198 精确等长）；此处只验管线
                        //（解压→安装→清理），不用真尺寸规则，真规则由
                        // PunctModel 自己的测试覆盖。
                        isComplete = { File(it, PunctModel.PRIMARY_FILE).isFile },
                        incompleteMessage = "New punct model is incomplete before installation",
                    )
                },
            )
            assertTrue(ok)
            assertEquals("onnx-bytes", File(modelDir, PunctModel.PRIMARY_FILE).readText())
            assertFalse(stageDir.exists())
            assertFalse(archive.exists())
            assertFalse(File(root, "punct.tmp").exists())
        }
    }

    @Test
    fun extractShared_incomplete_returnsFalseAndCleansStage() {
        runWithTempDir { root ->
            val archive = File(root, "punct.tar.bz2")
            buildArchive(archive, mapOf("pkg/junk.txt" to "junk".toByteArray()))
            val stageDir = File(root, "stage")
            val modelDir = File(root, "punct")
            val ok = ModelDownloader.extractAndInstallShared(
                archiveFile = archive,
                stageDir = stageDir,
                modelDir = modelDir,
                onExtract = { _, _ -> },
                logName = "punct model",
                shouldExtract = { name -> name.substringAfterLast('/') == PunctModel.PRIMARY_FILE },
                locate = { dir ->
                    dir.walkTopDown().firstOrNull { it.isFile && it.name == PunctModel.PRIMARY_FILE }
                },
                incompleteMessage = "Punct model is incomplete",
                install = { fail("缺件时不应走到安装") },
            )
            assertFalse(ok)
            assertFalse(stageDir.exists())
            assertFalse(modelDir.exists())
            // 失败不删归档（旧口径：归档只在成功路径删，供下次重试复用校验）。
            assertTrue(archive.exists())
        }
    }

    @Test
    fun installShared_incomplete_throwsAndCleansStaging() {
        runWithTempDir { root ->
            val modelDir = File(root, "punct")
            val stray = File(root, "stray.onnx").apply { writeText("x") }
            try {
                ModelDownloader.installModelFiles(
                    files = listOf(stray),
                    modelDir = modelDir,
                    isComplete = { false },
                    incompleteMessage = "New punct model is incomplete before installation",
                )
                fail("校验失败应抛 IOException")
            } catch (e: IOException) {
                assertTrue(e.message!!.contains("incomplete"))
            }
            assertFalse(File(root, "punct.tmp").exists())
            assertFalse(modelDir.exists())
        }
    }

    @Test
    fun installShared_catalogSenseVoice_reinstallSucceeds() {
        runWithTempDir { root ->
            val entry = senseVoiceEntry()
            val modelDir = File(root, "sensevoice").apply {
                mkdirs()
                File(this, "tokens.txt").writeText("old-tokens")
                File(this, "model.int8.onnx").writeText("old-model")
            }
            val srcDir = File(root, "src").apply { mkdirs() }
            val newTokens = File(srcDir, "tokens.txt").apply { writeText("new-tokens") }
            val newModel = File(srcDir, "model.int8.onnx").apply { writeText("new-model") }
            ModelDownloader.installModelFiles(
                files = listOf(newTokens, newModel),
                modelDir = modelDir,
                isComplete = { CatalogModelFiles.locate(it, entry) != null },
                incompleteMessage = "New catalog model is incomplete before installation",
            )
            assertEquals("new-tokens", File(modelDir, "tokens.txt").readText())
            assertEquals("new-model", File(modelDir, "model.int8.onnx").readText())
            assertFalse(File(root, "sensevoice.old").exists())
            assertFalse(File(root, "sensevoice.tmp").exists())
        }
    }
}
