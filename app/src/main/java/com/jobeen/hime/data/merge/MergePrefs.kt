// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

/**
 * 合并偏好键名（纯常量）：统一各功能模块的设置键，避免散落硬编码。
 */
object MergePrefs {

    const val KEY_NEIGHBOR_CORRECT = "merge_neighbor_correct"
    const val KEY_FUZZY_SOUND = "merge_fuzzy_sound"
    const val KEY_CLIPBOARD_CHUNK_ON = "merge_clipboard_chunk_on"
    const val KEY_SCHEME = "merge_scheme"
    const val KEY_FLOATING_SCALE = "merge_floating_scale"
    const val KEY_CLIPBOARD_SYNC = "merge_clipboard_sync"
    const val KEY_AI = "merge_ai"
    const val KEY_AI_ENDPOINT = "merge_ai_endpoint"
    const val KEY_BACKUP_ON = "merge_backup_on"
    const val KEY_SCRIPT_ALLOW = "merge_script_allow"
    const val KEY_FLOATING_ON = "merge_floating_on"
    const val KEY_MULTILANG = "merge_multilang"
    const val KEY_EXTERNAL = "merge_external"
    /** 悬浮形态按屏宽高比例存取的几何（-1 未设，走默认）；宽/高比例、位置比例各一。 */
    const val KEY_FLOATING_X_RATIO = "merge_floating_x_ratio"
    const val KEY_FLOATING_Y_RATIO = "merge_floating_y_ratio"
    const val KEY_FLOATING_W_RATIO = "merge_floating_w_ratio"
    const val KEY_FLOATING_H_RATIO = "merge_floating_h_ratio"
    const val KEY_EXTERNAL_ENDPOINT = "merge_external_endpoint"
    const val KEY_LAYOUT = "merge_layout"
    /** 模糊音启用组（逗号分隔 id），空 = 未显式配置走全组。 */
    const val KEY_FUZZY_GROUPS = "merge_fuzzy_groups"
    /** 双拼提示文档（C19，ShuangpinHintSnapshot JSON；空 = 未存过，走默认快照）。 */
    const val KEY_SHUANGPIN_HINTS = "merge_shuangpin_hints"
    /** 当前自定义布局 id（空 = 未应用）。 */
    const val KEY_CURRENT_CUSTOM_LAYOUT = "merge_current_custom_layout"
    /** 邻近键纠错学习计数（NeighborLearnStore 编码，空 = 未学过）。 */
    const val KEY_NEIGHBOR_LEARNED = "merge_neighbor_learned"
    /** 最近一次应用的皮肤包布局 id（空 = 未应用）。 */
    const val KEY_BDS_SKIN = "merge_bds_skin"
    /** 部件反查 IDS 开关（E08；默认关，与源实现一致）。 */
    const val KEY_IDS_LOOKUP = "merge_ids_lookup"
    /** 外语学习总开关（E04；默认关，与源实现一致）。 */
    const val KEY_LANGUAGE_LEARNING = "merge_language_learning"
    /** 外语学习只显示命中项（E04；默认开，与源实现一致）。 */
    const val KEY_LANGUAGE_LEARNING_HITS_ONLY = "merge_language_learning_hits_only"
    /** 诗词提示开关（E03；默认关，未启用时不查词包、不注入候选）。 */
    const val KEY_POETRY = "merge_poetry_prompts"
    /** 键盘内截图开关（E02；默认关，截屏另须无障碍授权）。 */
    const val KEY_KB_SCREENSHOT = "merge_kb_screenshot"
    /** 联系人联想开关（C07；默认关，打开时才要通讯录权限）。 */
    const val KEY_CONTACTS_SUGGEST = "merge_contacts_suggest"
    /** 计算器候选开关（F15；默认开，关时算式不再注入候选栏首位）。 */
    const val KEY_CALCULATOR = "merge_calculator"
    /** 分体激活态（F07；off/automatic/always，默认 automatic：仅宽面分）。 */
    const val KEY_SPLIT_ACTIVATION = "merge_split_activation"
    /** 九键分体数字在右（§3.2-19；默认 false = 左数字、右字母，中缝对调按钮写盘）。 */
    const val KEY_T9_SPLIT_NUMBERS_RIGHT = "merge_t9_split_numbers_right"
    /** 单手模式（F07；0 关、1 左、2 右，默认关）。 */
    const val KEY_ONE_HAND_MODE = "merge_one_hand_mode"
    /** 横屏封顶居中（F07；默认关，开后横屏超宽屏封顶 960dp 居中）。 */
    const val KEY_LANDSCAPE_CENTER = "merge_landscape_center"
    /** 常用句学习总开关（F08；默认关，见 SentenceLearner）。 */
    const val KEY_SENTENCE_LEARNING = "merge_sentence_learning"
    /** 已学整句编码（F08，SentenceLearnStore；空 = 未学过）。 */
    const val KEY_SENTENCE_LEARNED = "merge_sentence_learned"
    /** 空格滑行移光标开关（C20；默认开，关时空格滑行不再移光标）。 */
    const val KEY_SPACE_CURSOR_DRAG = "merge_space_cursor_drag"
    /** 上屏回退总开关（E01；默认开，关时退格右滑不回退）。 */
    const val KEY_COMMIT_ROLLBACK = "merge_commit_rollback"
    /** 上屏回退单次最多回退码点数（E01；默认 500，范围 50..1000）。 */
    const val KEY_COMMIT_ROLLBACK_MAX = "merge_commit_rollback_max"
    /** 候选降权计数编码（F08，CandidateWeightStore；空 = 未降权过）。 */
    const val KEY_CANDIDATE_DEMOTED = "merge_candidate_demoted"

    fun defaultFor(key: String): String = when (key) {
        KEY_NEIGHBOR_CORRECT -> "true"
        KEY_FUZZY_SOUND -> "true"
        KEY_CLIPBOARD_CHUNK_ON -> "false"
        KEY_SCHEME -> "wanxiang"
        KEY_FLOATING_SCALE -> "0.72"
        KEY_CLIPBOARD_SYNC -> "false"
        KEY_AI -> "false"
        KEY_AI_ENDPOINT -> ""
        KEY_BACKUP_ON -> "false"
        KEY_SCRIPT_ALLOW -> "false"
        KEY_FLOATING_ON -> "false"
        KEY_MULTILANG -> "false"
        KEY_EXTERNAL -> "false"
        KEY_FLOATING_X_RATIO -> "-1.0"
        KEY_FLOATING_Y_RATIO -> "-1.0"
        KEY_FLOATING_W_RATIO -> "-1.0"
        KEY_FLOATING_H_RATIO -> "-1.0"
        KEY_EXTERNAL_ENDPOINT -> ""
        KEY_LAYOUT -> "false"
        KEY_FUZZY_GROUPS -> ""
        KEY_CURRENT_CUSTOM_LAYOUT -> ""
        KEY_NEIGHBOR_LEARNED -> ""
        KEY_BDS_SKIN -> ""
        KEY_SHUANGPIN_HINTS -> ""
        KEY_SPLIT_ACTIVATION -> "automatic"
        KEY_ONE_HAND_MODE -> "0"
        KEY_LANDSCAPE_CENTER -> "false"
        KEY_LANGUAGE_LEARNING -> "false"
        KEY_LANGUAGE_LEARNING_HITS_ONLY -> "true"
        KEY_SENTENCE_LEARNING -> "false"
        KEY_SENTENCE_LEARNED -> ""
        KEY_SPACE_CURSOR_DRAG -> "true"
        KEY_COMMIT_ROLLBACK -> "true"
        KEY_COMMIT_ROLLBACK_MAX -> "500"
        KEY_CANDIDATE_DEMOTED -> ""
        KEY_IDS_LOOKUP -> "false"
        KEY_POETRY -> "false"
        KEY_KB_SCREENSHOT -> "false"
        KEY_CONTACTS_SUGGEST -> "false"
        KEY_CALCULATOR -> "true"
        KEY_T9_SPLIT_NUMBERS_RIGHT -> "false"
        else -> ""
    }
}
