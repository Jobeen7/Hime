// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

import android.content.Context
import androidx.core.content.edit

/**
 * 诗词提示（E03 文曲星）偏好。
 *
 * 总开关状态与其它合并功能门控同口径：存在 `merge_prefs`
 *（[MergePrefs.KEY_POETRY]），由 [MergeWiring.syncFromPrefs] 同步进
 * [MergeFeatureGate.Feature.POETRY_PROMPTS]；设置页切换走
 * [MergeWiring.setFeature]（写偏好 + 立即同步门控）。默认关：
 * 未启用时不查词包、不注入候选，不干扰正常输入。
 *
 * 显示与词包启用集存在本文件（`poetry_prompts_settings`），不与
 * 门控混在一起。启用集是白名单：首次按默认表种一次（只种一次，
 * 不覆盖用户的选择）；包标题是可以改的展示名，启用状态一律按
 * 包 id（文件名去掉 `.bwx`）存，用标题当 key 会一改就对不上。
 */
object PoetryPrefs {

    const val PREFS_NAME = "poetry_prompts_settings"

    const val DEFAULT_ENABLED = false

    const val DEFAULT_MAX_DISPLAY = 3

    const val DEFAULT_MIN_TITLE_LEN = 2

    const val DEFAULT_MIN_SEG_LEN = 4

    /** 首次启动默认只开这三个包（其余内置包由用户自己点开）。 */
    val DEFAULT_ENABLED_PACKS = setOf("mingju", "songci1000", "tangshi1000")

    private const val KEY_MAX_DISPLAY = "max_display"
    private const val KEY_MIN_TITLE_LEN = "min_title_len"
    private const val KEY_MIN_SEG_LEN = "min_seg_len"
    private const val KEY_ENABLED_PACKS = "enabled_packs"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isEnabled(context: Context): Boolean =
        context.applicationContext
            .getSharedPreferences(MergeWiring.PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(MergePrefs.KEY_POETRY, DEFAULT_ENABLED)

    fun setEnabled(context: Context, enabled: Boolean) {
        MergeWiring.setFeature(context, MergeFeatureGate.Feature.POETRY_PROMPTS, enabled)
    }

    /** 一次最多注入几条整首候选（1~6，默认 3）。 */
    fun getMaxDisplay(context: Context): Int =
        prefs(context).getInt(KEY_MAX_DISPLAY, DEFAULT_MAX_DISPLAY).coerceIn(1, 6)

    fun setMaxDisplay(context: Context, value: Int) {
        prefs(context).edit { putInt(KEY_MAX_DISPLAY, value.coerceIn(1, 6)) }
    }

    /**
     * 诗名字数门槛：标题键短于这个字数的不提示。
     * 默认 2＝不设限（等于编译期的标题下限）。
     */
    fun getMinTitleLen(context: Context): Int =
        prefs(context).getInt(KEY_MIN_TITLE_LEN, DEFAULT_MIN_TITLE_LEN).coerceIn(1, 8)

    fun setMinTitleLen(context: Context, value: Int) {
        prefs(context).edit { putInt(KEY_MIN_TITLE_LEN, value.coerceIn(1, 8)) }
    }

    /**
     * 分句字数门槛：分句键短于这个字数的不提示。
     * 默认 4＝不设限（等于编译期的分句下限）。
     */
    fun getMinSegLen(context: Context): Int =
        prefs(context).getInt(KEY_MIN_SEG_LEN, DEFAULT_MIN_SEG_LEN).coerceIn(1, 8)

    fun setMinSegLen(context: Context, value: Int) {
        prefs(context).edit { putInt(KEY_MIN_SEG_LEN, value.coerceIn(1, 8)) }
    }

    /**
     * 首次按默认表写入启用集。
     *
     * 两个前提缺一不可：包列表非空（包还没载入之前不写，否则会把
     * 默认值“烧”成空集）；[KEY_ENABLED_PACKS] 不存在（写过就不再
     * 动用户的选择）。已写过的启用集顺带归一化：标题曾被误写进来
     * 时按标题→id 映射回来，认不出来的直接丢掉。
     */
    fun ensureEnabledSeeded(context: Context, packIds: List<String>, titles: List<String> = emptyList()) {
        if (packIds.isEmpty()) return
        val p = prefs(context)
        val stored = p.getStringSet(KEY_ENABLED_PACKS, null)
        if (stored == null) {
            p.edit { putStringSet(KEY_ENABLED_PACKS, packIds.filter { it in DEFAULT_ENABLED_PACKS }.toSet()) }
            return
        }
        val idSet = packIds.toSet()
        val titleToId = titles.zip(packIds).toMap()
        var dirty = false
        val fixed = stored.mapNotNull { key ->
            when {
                key in idSet -> key
                titleToId.containsKey(key) -> {
                    dirty = true
                    titleToId[key]
                }
                else -> {
                    dirty = true
                    null
                }
            }
        }.toSet()
        if (dirty) p.edit { putStringSet(KEY_ENABLED_PACKS, fixed) }
    }

    /** 当前启用的包 id。没种过时按默认表推算，保证设置页与真实行为一致。 */
    private fun enabledPacks(context: Context): Set<String> =
        prefs(context).getStringSet(KEY_ENABLED_PACKS, null)?.toSet() ?: DEFAULT_ENABLED_PACKS

    fun isPackEnabled(context: Context, id: String): Boolean = id in enabledPacks(context)

    fun setPackEnabled(context: Context, id: String, enabled: Boolean) {
        val current = enabledPacks(context).toMutableSet()
        if (enabled) current.add(id) else current.remove(id)
        prefs(context).edit { putStringSet(KEY_ENABLED_PACKS, current) }
    }
}
