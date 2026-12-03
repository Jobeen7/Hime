// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.base.speech

import com.jobeen.hime.base.update.MirrorRule
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * D13：模型下载走用户方案镜像——下载 URL 生成处统一过一遍
 * 用户选中的镜像规则（[ModelDownloader.userMirroredModelUrl]）。
 * 规则校验（pattern 限 256 字、样本 URL 试替换拦 `$1` 非法引用/
 * 尾部反斜杠）与选中态持久化由 [UpdateMirror] 侧覆盖，本文件
 * 只钉模型侧的改写口径：未选/不匹配/改写后非 https 时走默认
 * 代理地址，不丢回直连。
 */
class ModelDownloaderMirrorTest {

    private val assetName =
        "sherpa-onnx-x-asr-160ms-streaming-zipformer-transducer-zh-en-punct-int8-2026-06-05.tar.bz2"
    private val directUrl =
        "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/$assetName"
    private val defaultUrl = "https://gh-proxy.org/$directUrl"

    @Test
    fun directDownloadUrlIsPlainGithubUrl() {
        val target = ModelDownloader.SpeechModelTarget(
            assetName,
            "a".repeat(64),
            tag = "asr-models",
        )
        assertEquals(directUrl, target.directDownloadUrl)
        assertEquals(defaultUrl, target.downloadUrl)
    }

    @Test
    fun noRuleUsesDefaultProxyUrl() {
        assertEquals(
            defaultUrl,
            ModelDownloader.userMirroredModelUrl(directUrl, null),
        )
    }

    @Test
    fun matchingRuleRewritesDirectUrl() {
        val rule = MirrorRule("id", "主镜像", "github\\.com", "mirror.example")
        assertEquals(
            "https://mirror.example/k2-fsa/sherpa-onnx/releases/download/asr-models/$assetName",
            ModelDownloader.userMirroredModelUrl(directUrl, rule),
        )
    }

    @Test
    fun groupReferenceRuleRewritesDirectUrl() {
        val rule = MirrorRule("id", "分组", "(github)\\.com", "\$1.example")
        assertEquals(
            "https://github.example/k2-fsa/sherpa-onnx/releases/download/asr-models/$assetName",
            ModelDownloader.userMirroredModelUrl(directUrl, rule),
        )
    }

    @Test
    fun nonMatchingRuleKeepsDefaultProxyUrlInsteadOfDirect() {
        // 规则已选但不匹配模型地址：不得丢回直连（国内基本不可达），
        // 仍走未选规则时的默认代理地址。
        val rule = MirrorRule("id", "不相关", "example\\.org", "mirror.example")
        assertEquals(
            defaultUrl,
            ModelDownloader.userMirroredModelUrl(directUrl, rule),
        )
    }

    @Test
    fun httpRewriteIsRejectedAndKeepsDefaultProxyUrl() {
        // 改写后降级为明文 http：不采纳，仍走默认代理地址。
        val rule = MirrorRule("id", "明文", "https://github\\.com", "http://mirror.example")
        assertEquals(
            defaultUrl,
            ModelDownloader.userMirroredModelUrl(directUrl, rule),
        )
    }
}
