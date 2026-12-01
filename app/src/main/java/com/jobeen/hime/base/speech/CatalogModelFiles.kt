// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.base.speech

import java.io.File

/**
 * F11 编目模型的文件布局定位（纯函数，不触网络）。
 *
 * 每种架构的“完整”定义只认已核对过的布局，不虚构：
 * - [AsrModelArch.TRANSDUCER]：tokens.txt + encoder/decoder/joiner
 *   三件套（与既有 [findSpeechModelFiles] 同口径）。
 * - [AsrModelArch.SENSEVOICE]：tokens.txt + model.int8.onnx
 *   （单文件模型；第二件套口径与参考实现的 SenseVoice 目录
 *   检查一致：model.int8.onnx + tokens.txt）。
 * - [AsrModelArch.PARAFORMER]：tokens.txt + encoder/decoder
 *  （无 joiner；文件清单与参考实现的 Paraformer 条目一致）。
 * - [AsrModelArch.FIRE_RED_CTC] / [AsrModelArch.FUNASR_NANO] /
 *   [AsrModelArch.QWEN3_ASR]：发布包文件布局未核对，返回 null——
 *   不猜测、不把“下了包”报成“已就绪”。
 */
object CatalogModelFiles {

    /** 某架构在 [dir] 中的完整文件集；不完整/布局未核对返回 null。 */
    fun locate(dir: File, arch: AsrModelArch): List<File>? {
        if (!dir.isDirectory) return null
        return when (arch) {
            AsrModelArch.TRANSDUCER -> {
                val files = findSpeechModelFiles(dir) ?: return null
                listOf(files.tokens, files.encoder, files.decoder, files.joiner)
            }
            AsrModelArch.SENSEVOICE -> {
                val tokens = File(dir, "tokens.txt").takeIf { it.isFile } ?: return null
                val model = dir.listFiles().orEmpty().firstOrNull {
                    it.isFile && it.extension.equals("onnx", ignoreCase = true) &&
                        it.nameWithoutExtension.contains("model", ignoreCase = true)
                } ?: return null
                listOf(tokens, model)
            }
            AsrModelArch.PARAFORMER -> {
                val tokens = File(dir, "tokens.txt").takeIf { it.isFile } ?: return null
                val files = dir.listFiles().orEmpty().filter { it.isFile }
                fun pick(prefix: String) = files.firstOrNull {
                    it.extension.equals("onnx", ignoreCase = true) &&
                        it.nameWithoutExtension.contains(prefix, ignoreCase = true)
                }
                val encoder = pick("encoder") ?: return null
                val decoder = pick("decoder") ?: return null
                listOf(tokens, encoder, decoder)
            }
            AsrModelArch.FIRE_RED_CTC,
            AsrModelArch.FUNASR_NANO,
            AsrModelArch.QWEN3_ASR -> null
        }
    }

    /** 该架构的发布包布局是否已核对（未核对＝不可下载）。 */
    fun isLayoutVerified(arch: AsrModelArch): Boolean = when (arch) {
        AsrModelArch.TRANSDUCER,
        AsrModelArch.SENSEVOICE,
        AsrModelArch.PARAFORMER -> true
        AsrModelArch.FIRE_RED_CTC,
        AsrModelArch.FUNASR_NANO,
        AsrModelArch.QWEN3_ASR -> false
    }

    /**
     * 解压白名单：编目包只取 tokens.txt 与 .onnx 模型文件，
     * 其余一律不解压进模型目录（与既有单模型白名单同口径，
     * 不含 .so/.bin）。
     */
    fun shouldExtract(entryName: String): Boolean {
        val fileName = entryName.substringAfterLast('/')
        if (fileName.equals("tokens.txt", ignoreCase = true)) return true
        val lower = fileName.lowercase()
        return lower.endsWith(".onnx") &&
            (lower.contains("encoder") || lower.contains("decoder") ||
                lower.contains("joiner") || lower.contains("model"))
    }
}
