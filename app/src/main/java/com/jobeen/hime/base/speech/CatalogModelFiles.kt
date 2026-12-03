// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.base.speech

import java.io.File

/**
 * F11 编目模型的文件布局定位（纯函数，不触网络）。
 *
 * 每种架构的“完整”定义只认已核对过的布局，不虚构。布局均已按
 * 上游发布包的公开文件清单核对（包内顶层目录名即资产名）：
 * - [AsrModelArch.TRANSDUCER]：tokens.txt + encoder/decoder/joiner
 *   三件套（与既有 [findSpeechModelFiles] 同口径，见该函数）。
 * - [AsrModelArch.SENSEVOICE]：tokens.txt + model.int8.onnx
 *   （单文件模型）。
 * - [AsrModelArch.PARAFORMER]：离线包（streaming=false）是
 *   tokens.txt + model.int8.onnx（单文件模型）；流式包
 *   （streaming=true）是 tokens.txt + encoder/decoder
 *   （无 joiner）。两种包布局不同，按条目的 streaming 区分。
 * - [AsrModelArch.FIRE_RED_CTC]：tokens.txt + model.int8.onnx
 *   （单文件 CTC 模型）。
 * - [AsrModelArch.FUNASR_NANO]：encoder_adaptor.int8.onnx +
 *   embedding.int8.onnx + llm.int8.onnx + Qwen3-0.6B 分词目录
 *   （tokenizer.json + vocab.json + merges.txt）；本包无
 *   tokens.txt，引擎不传词表路径。
 * - [AsrModelArch.QWEN3_ASR]：conv_frontend.onnx +
 *   encoder.int8.onnx + decoder.int8.onnx + tokenizer 分词目录
 *   （vocab.json + merges.txt + tokenizer_config.json）；本包无
 *   tokens.txt，引擎不传词表路径。
 *
 * 定位是递归的：发布包解压后文件在包名顶层目录下一层，安装后
 * 的模型目录是平铺的，两处都按同一份规则找。多个候选（如整包
 * 同时含 fp32 与 int8）时优先取 int8——编目下载的正是 int8 包。
 */
object CatalogModelFiles {

    /** 某编目条目在 [dir] 中的完整文件集；不完整返回 null。 */
    fun locate(dir: File, entry: OfflineAsrModelEntry): List<File>? {
        if (!dir.isDirectory) return null
        val files = dir.walkTopDown().filter { it.isFile }.toList()
        return when (entry.arch) {
            AsrModelArch.TRANSDUCER -> {
                val tokens = tokensFile(files) ?: return null
                val encoder = onnx(files, "encoder") ?: return null
                val decoder = onnx(files, "decoder") ?: return null
                val joiner = onnx(files, "joiner") ?: return null
                listOf(tokens, encoder, decoder, joiner)
            }
            AsrModelArch.SENSEVOICE -> {
                val tokens = tokensFile(files) ?: return null
                val model = onnx(files, "model") ?: return null
                listOf(tokens, model)
            }
            AsrModelArch.PARAFORMER -> {
                val tokens = tokensFile(files) ?: return null
                if (entry.streaming) {
                    val encoder = onnx(files, "encoder") ?: return null
                    val decoder = onnx(files, "decoder") ?: return null
                    listOf(tokens, encoder, decoder)
                } else {
                    val model = onnx(files, "model") ?: return null
                    listOf(tokens, model)
                }
            }
            AsrModelArch.FIRE_RED_CTC -> {
                val tokens = tokensFile(files) ?: return null
                val model = onnx(files, "model") ?: return null
                listOf(tokens, model)
            }
            AsrModelArch.FUNASR_NANO -> {
                val encoderAdaptor = onnx(files, "encoder_adaptor") ?: return null
                val embedding = onnx(files, "embedding") ?: return null
                val llm = onnx(files, "llm") ?: return null
                val tokenizer = tokenizerDir(
                    dir, "Qwen3-0.6B", listOf("tokenizer.json", "vocab.json", "merges.txt"),
                ) ?: return null
                listOf(encoderAdaptor, embedding, llm, tokenizer)
            }
            AsrModelArch.QWEN3_ASR -> {
                val convFrontend = onnx(files, "conv_frontend") ?: return null
                val encoder = onnx(files, "encoder") ?: return null
                val decoder = onnx(files, "decoder") ?: return null
                val tokenizer = tokenizerDir(
                    dir, "tokenizer", listOf("vocab.json", "merges.txt", "tokenizer_config.json"),
                ) ?: return null
                listOf(convFrontend, encoder, decoder, tokenizer)
            }
        }
    }

    /** 该架构的发布包布局是否已核对（未核对＝不可下载）。全部 8 个编目模型已核对。 */
    fun isLayoutVerified(arch: AsrModelArch): Boolean = true

    /**
     * 解压白名单：编目包只取本条目布局需要的文件，其余一律不解压
     * 进模型目录（不含 .so/.bin，不含测试音频与说明文件）。
     * 分词目录（Qwen3-0.6B / tokenizer）只取目录内的词表文件。
     */
    fun shouldExtract(entryName: String, entry: OfflineAsrModelEntry): Boolean {
        val segments = entryName.split('/').filter { it.isNotEmpty() }
        val fileName = segments.lastOrNull() ?: return false
        if (fileName.equals("tokens.txt", ignoreCase = true)) return true
        val lower = fileName.lowercase()
        val isOnnx = lower.endsWith(".onnx")
        return when (entry.arch) {
            AsrModelArch.TRANSDUCER ->
                isOnnx && (lower.contains("encoder") || lower.contains("decoder") ||
                    lower.contains("joiner"))
            AsrModelArch.SENSEVOICE, AsrModelArch.FIRE_RED_CTC ->
                isOnnx && lower.contains("model")
            AsrModelArch.PARAFORMER ->
                if (entry.streaming) {
                    isOnnx && (lower.contains("encoder") || lower.contains("decoder"))
                } else {
                    isOnnx && lower.contains("model")
                }
            AsrModelArch.FUNASR_NANO ->
                (isOnnx && (lower.contains("encoder_adaptor") ||
                    lower.contains("embedding") || lower.contains("llm"))) ||
                    ("Qwen3-0.6B" in segments &&
                        (lower.endsWith(".json") || lower.endsWith(".txt")))
            AsrModelArch.QWEN3_ASR ->
                (isOnnx && (lower.contains("conv_frontend") ||
                    lower.contains("encoder") || lower.contains("decoder"))) ||
                    ("tokenizer" in segments &&
                        (lower.endsWith(".json") || lower.endsWith(".txt")))
        }
    }

    private fun tokensFile(files: List<File>): File? =
        files.firstOrNull { it.name.equals("tokens.txt", ignoreCase = true) }

    /**
     * 按组件名找 .onnx 文件：多个候选时优先取 int8（编目包即
     * int8 包；整包同时含 fp32 与 int8 时不取错大文件）。
     */
    private fun onnx(files: List<File>, contains: String): File? {
        val candidates = files.filter {
            it.extension.equals("onnx", ignoreCase = true) &&
                it.nameWithoutExtension.contains(contains, ignoreCase = true)
        }
        return candidates.firstOrNull {
            it.nameWithoutExtension.contains("int8", ignoreCase = true)
        } ?: candidates.firstOrNull()
    }

    /** 分词目录：目录名须吻合，且所列词表文件齐全。 */
    private fun tokenizerDir(dir: File, dirName: String, required: List<String>): File? {
        val found = dir.walkTopDown()
            .filter { it.isDirectory && it.name == dirName }
            .firstOrNull() ?: return null
        return found.takeIf { d -> required.all { File(d, it).isFile } }
    }
}
