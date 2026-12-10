// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data

import android.content.Context

/** 旗帜使用记录的最小键值口径（生产走 SharedPreferences，单测走内存实现）。 */
interface FlagPrefs {
    fun getString(key: String): String?
    fun putString(key: String, value: String)
}

internal class SharedPreferencesFlagPrefs(context: Context, name: String) : FlagPrefs {
    private val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)

    override fun getString(key: String): String? = prefs.getString(key, null)

    override fun putString(key: String, value: String) {
        prefs.edit().putString(key, value).apply()
    }
}

/**
 * 旗帜表情使用记录（§3.1-10）：只记最近一次点选的旗帜地区，
 * 供旗帜分类排序时提权。机制取自来源仓同功能提交的最小口径
 * （单条最近地区，不记次数），按 Hime 改写。
 */
class FlagEmojiHistory(internal val prefs: FlagPrefs) {
    companion object {
        const val PREFS_NAME = "flag_emoji"
        const val KEY_RECENT_REGION = "recent_region"

        fun forApp(context: Context): FlagEmojiHistory =
            FlagEmojiHistory(SharedPreferencesFlagPrefs(context, PREFS_NAME))
    }

    /** 最近使用的旗帜地区（两位 ISO 国家码）；无记录或存值非法时为空串。 */
    val recentRegion: String
        get() = prefs.getString(KEY_RECENT_REGION).orEmpty()
            .takeIf { FlagEmoji.countryFlag(it) != null }.orEmpty()

    /** 记一次旗帜点选；非旗帜返回 false、不写。 */
    fun remember(flag: String): Boolean {
        val region = FlagEmoji.regionFromFlag(flag) ?: return false
        if (region != recentRegion) {
            prefs.putString(KEY_RECENT_REGION, region)
        }
        return true
    }
}
