// SPDX-License-Identifier: GPL-3.0-or-later

package com.jobeen.hime.input.neural

import java.io.File

/**
 * 长句重排打分器的原生桥（`rime_jni` 内的字级 GPT-2 前向）。
 *
 * 模型按路径+大小+修改时间在原生侧缓存一份：导入/下载换文件后
 * 下一次打分自动重载。打分只读本地模型文件，不联网、不扫描
 * 目录；任何失败（库未载入、模型损坏、序列超长）返回 null，
 * 调用方原样放行候选。
 */
object NeuralRerankNative {

    @Volatile
    private var libraryLoaded: Boolean? = null

    private fun ensureLoaded(): Boolean {
        libraryLoaded?.let { return it }
        val ok = runCatching { System.loadLibrary("rime_jni") }.isSuccess
        libraryLoaded = ok
        return ok
    }

    /**
     * 给同一段上文下的多条候选打分（越大越通顺），与 [texts]
     * 等长；不可用时返回 null。
     */
    fun score(modelFile: File, texts: List<String>, context: String): List<Float>? {
        if (texts.isEmpty() || !modelFile.isFile) return null
        if (!ensureLoaded()) return null
        val scores = runCatching {
            scoreNative(modelFile.absolutePath, texts.toTypedArray(), context)
        }.getOrNull() ?: return null
        if (scores.size != texts.size) return null
        if (scores.any { !it.isFinite() }) return null
        return scores.toList()
    }

    private external fun scoreNative(
        modelPath: String,
        texts: Array<String>,
        context: String,
    ): FloatArray?
}

/**
 * [NeuralRerankOrder.Scorer] 的生产实现：按模型选择（auto 优先
 * 自训 / wtnn 只自训 / external 只外部）挑已装模型文件，交给
 * 原生打分器。挑不到文件或打分失败返回 null（原样放行）。
 *
 * [nativeScore] 为可注入接缝，单测用假实现验挑选与校验逻辑，
 * 不依赖原生库。
 */
class NeuralRerankScorer(
    private val modelDir: File,
    private val nativeScore: (File, List<String>, String) -> List<Float>? =
        NeuralRerankNative::score,
) : NeuralRerankOrder.Scorer {

    override fun score(texts: List<String>, context: String, kind: String): List<Float>? {
        val file = modelFileFor(modelDir, kind) ?: return null
        val scores = runCatching { nativeScore(file, texts, context) }.getOrNull()
            ?: return null
        if (scores.size != texts.size) return null
        if (scores.any { !it.isFinite() }) return null
        return scores
    }

    companion object {
        /**
         * 按模型选择挑文件：`wtnn` 只认自训、`external` 只认外部、
         * 其余（auto）优先自训、其次外部。文件不存在返回 null。
         */
        fun modelFileFor(dir: File, kind: String): File? {
            val wtnn = NeuralRerankModelPack.wtnnFile(dir)
            val external = NeuralRerankModelPack.externalFile(dir)
            return when (kind) {
                "wtnn" -> wtnn.takeIf { it.isFile }
                "external" -> external.takeIf { it.isFile }
                else -> wtnn.takeIf { it.isFile } ?: external.takeIf { it.isFile }
            }
        }
    }
}
