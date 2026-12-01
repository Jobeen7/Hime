// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.base.speech

/**
 * F11 识别文本终稿链（纯函数）：纠错词表 → 二次校正把关。
 *
 * 顺序固定：先按用户词表替换（[VoiceCorrections]，默认关），再把
 * 第一遍（流式预览）与第二遍（定稿）过 [SecondPassGate]——无词组
 * 模型时把关放行（返回第二遍），不虚构“已校正”。
 * 标点归一（[FinalTextNormalizer.normalizeFinal]）不在此链内：
 * 服务端已在发 FINAL 前做过，客户端不再重复做。
 */
object SpeechFinalizer {

    /** 定稿：纠错词表后过二次校正把关。 */
    fun finalize(
        preview: String?,
        final: String,
        corrections: VoiceCorrections?,
        gate: SecondPassGate?,
    ): String {
        var text = final
        if (corrections != null) text = corrections.apply(text)
        if (gate != null && !preview.isNullOrBlank()) text = gate.merge(preview, text)
        return text
    }

    /** 预览：只过纠错词表，不把关（预览本身就是第一遍）。 */
    fun finalizePartial(partial: String, corrections: VoiceCorrections?): String =
        if (corrections == null) partial else corrections.apply(partial)
}
