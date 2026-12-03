// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

import com.jobeen.hime.skin.layout.LayoutModel

/**
 * 按方案生成布局的档位表（F05，Job C G06，纯函数）。
 *
 * 一档 = 一种可生成的布局形态；档位是否可配只由方案画像决定，
 * 与磁盘现状无关（“已添加”由调用方按已存布局 id 另行判定）：
 * - 26 键：画像须为拉丁字母方案（注音 [SchemaKeyProfile.Kind.UNKNOWN]
 *   的生成器会默默产出一张通用 26 键板，与生成器“注音不由本项生成”
 *   的口径相悖，故此处直接判不可用，不把通用板冒充成注音布局）。
 * - 笔画板：仅笔画型画像可用（[MergeWiring.autoLayoutStrokes] 本身
 *   对非笔画型返回 null，此处只把 null 翻成原因）。
 * - 折叠 9/14/18：仅音节型画像可用（同理，生成器返回 null 即不可折叠）。
 */
object AutoLayoutTiers {

    /** 可配档位（顺序即对话框内顺序）。 */
    enum class Tier(val nameSuffix: String) {
        KEYS26("26键"),
        STROKES("笔画板"),
        FOLDED9("折叠9键"),
        FOLDED14("折叠14键"),
        FOLDED18("折叠18键"),
    }

    /** 档位不可用的原因（调用方按此取展示文案，不猜字符串）。 */
    enum class UnavailableReason {
        NO_PROFILE,
        NOT_LATIN,
        NOT_STROKES,
        NOT_FOLDABLE,
    }

    /** 一档的生成结果：model 非空即可生成；为空时 [unavailableReason] 必非空。 */
    data class TierOption(
        val tier: Tier,
        val model: LayoutModel?,
        val unavailableReason: UnavailableReason?,
    )

    /** 生成名（用户可见的布局名；重名时调用方再调 [uniqueName] 加后缀）。 */
    fun generatedName(presetName: String, tier: Tier): String =
        "自动·$presetName·${tier.nameSuffix}"

    /** 方案的全部档位（含不可用档，不隐藏；原因随档给出）。 */
    fun optionsFor(presetId: String): List<TierOption> {
        val profile = MergeWiring.autoLayoutProfile(presetId)
            ?: return Tier.entries.map { TierOption(it, null, UnavailableReason.NO_PROFILE) }
        val keys26 = if (profile.kind == SchemaKeyProfile.Kind.UNKNOWN) {
            null
        } else {
            MergeWiring.autoLayoutKeys26(presetId)
        }
        fun foldedOption(keyCount: Int): TierOption {
            val tier = when (keyCount) {
                9 -> Tier.FOLDED9
                14 -> Tier.FOLDED14
                else -> Tier.FOLDED18
            }
            val model = MergeWiring.autoLayoutFolded(presetId, keyCount)
            return TierOption(
                tier,
                model,
                if (model == null) UnavailableReason.NOT_FOLDABLE else null,
            )
        }
        val strokes = MergeWiring.autoLayoutStrokes(presetId)
        return listOf(
            TierOption(
                Tier.KEYS26,
                keys26,
                if (keys26 == null) UnavailableReason.NOT_LATIN else null,
            ),
            TierOption(
                Tier.STROKES,
                strokes,
                if (strokes == null) UnavailableReason.NOT_STROKES else null,
            ),
            foldedOption(9),
            foldedOption(14),
            foldedOption(18),
        )
    }

    /**
     * 重名加后缀：base 未被占用返回原样；已被占用返回 base（2）、
     * base（3）……（与“新建布局”重名口径一致：只加后缀，不改名）。
     */
    fun uniqueName(base: String, existingNames: Collection<String>): String {
        if (base !in existingNames) return base
        var n = 2
        while ("$base（$n）" in existingNames) n++
        return "$base（$n）"
    }
}
