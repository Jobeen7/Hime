// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.base.speech

import com.k2fsa.sherpa.onnx.OfflinePunctuation
import com.k2fsa.sherpa.onnx.OfflinePunctuationConfig
import com.k2fsa.sherpa.onnx.OfflinePunctuationModelConfig
import com.jobeen.hime.data.App
import java.io.File

/**
 * 标点模型（E06 自动标点）的唯一入口。
 *
 * 模型是 sherpa-onnx 的 CT-Transformer 中英标点模型（int8，解压后约
 * 72MB，单个 model.int8.onnx 文件，无需 tokens）：打字自动标点（E06）
 * 与语音识别结果补标点（F11 语音后处理）都通过这里操作，指向同一份
 * 文件（App.punctModelDir/model.int8.onnx）——谁先下载，另一边立刻
 * 识别成「已安装」，不会各下一份、也不会各建一套下载通道。下载本身
 * 走 [ModelDownloader]（与语音模型同一份下载通道、同一个模型根），
 * 本对象只管「装好没有、怎么加载、怎么补标点」，不触网络、不写盘。
 *
 * 模型只输出 ，。？、四种标点（上游 CT-Transformer 的输出口径，无
 * 感叹号）：句末兜底标点由调用方（[com.jobeen.hime.input.AutoPunct]）
 * 按用户手打的句末标点补，不由本对象凭空捏一个。
 */
object PunctModel {
    /** 标点模型在模型根下的子目录名（与 [App.punctModelDir] 同口径）。 */
    const val MODEL_ID = "punct_zh_en_int8"

    /** 包内唯一的主模型文件名。 */
    const val PRIMARY_FILE = "model.int8.onnx"

    /** 解压后主模型文件的字节数（上游包内实测值，用于「装全了没有」判定）。 */
    const val MODEL_BYTES = 75_519_198L

    /** 模型包约 72MB（解压后主模型文件大小，供设置页文案取数）。 */
    const val MODEL_MEGABYTES = 72L

    @Volatile
    private var punctuator: OfflinePunctuation? = null

    @Volatile
    private var punctLoaded = false

    /** 指定目录里是否装好了完整标点模型（主模型文件存在且大小吻合）。 */
    fun isInstalled(dir: File): Boolean {
        val model = File(dir, PRIMARY_FILE)
        return model.isFile && model.length() == MODEL_BYTES
    }

    /** 默认模型目录（[App.punctModelDir]）里是否装好了标点模型。 */
    fun isInstalled(): Boolean = isInstalled(App.punctModelDir)

    /** 已安装占用的字节数；未安装返回 0。 */
    fun installedBytes(dir: File = App.punctModelDir): Long {
        val model = File(dir, PRIMARY_FILE)
        return if (model.isFile) model.length() else 0L
    }

    /** 设置页那一行摘要，语音页与自动标点页共用同一句文案。 */
    fun summary(dir: File = App.punctModelDir): String {
        if (!isInstalled(dir)) return "未安装 · 约 $MODEL_MEGABYTES MB"
        val used = installedBytes(dir)
        return if (used > 0L) "已安装 · ${used / (1024 * 1024)} MB" else "已安装"
    }

    /**
     * 给整句补标点。标点模型未安装 / 加载失败 / 推理出错时返回 null
     * （调用方退回「只保留原文」，绝不白删用户打的标点）。
     * CT-Transformer 是字符级分词，只需要 model.int8.onnx。
     * 懒加载、与识别器无关；线程安全（调用方在后台线程调用）。
     */
    @Synchronized
    fun punctuate(text: String): String? {
        val body = text.trim()
        if (body.isEmpty()) return null
        if (!punctLoaded) {
            val dir = App.punctModelDir
            if (!isInstalled(dir)) return null
            val model = File(dir, PRIMARY_FILE)
            if (!model.isFile) return null
            val config = OfflinePunctuationConfig(
                model = OfflinePunctuationModelConfig(
                    ctTransformer = model.absolutePath,
                    numThreads = 1,
                    debug = false,
                    provider = "cpu",
                ),
            )
            val created = runCatching { OfflinePunctuation(null, config) }.getOrNull()
                ?: return null
            punctuator = created
            punctLoaded = true
        }
        val engine = punctuator ?: return null
        return runCatching { engine.addPunctuation(body) }.getOrNull()
            ?.takeIf { it.isNotBlank() }
    }

    /** 释放已加载的标点引擎（模型重装后下次调用重新加载）。 */
    @Synchronized
    fun release() {
        runCatching { punctuator?.release() }
        punctuator = null
        punctLoaded = false
    }

    /**
     * 删除已安装的标点模型（先卸载再删文件：已加载的引擎先
     * [release]，再删整个模型目录；目录不存在也返回 true）。
     * 只删磁盘文件，不清下载清单里的版本记录——调用方（设置页
     * 删除行）须同时清掉 [ModelDownloader] 存的标点清单标识，
     * 否则“已安装”状态会只剩偏好记录、与磁盘实测不一致。
     * 返回 false 表示目录删不掉（调用方提示，不谎报已删）。
     */
    @Synchronized
    fun delete(dir: File = App.punctModelDir): Boolean {
        release()
        if (!dir.exists()) return true
        return runCatching {
            dir.deleteRecursively()
            !dir.exists()
        }.getOrDefault(false)
    }
}
