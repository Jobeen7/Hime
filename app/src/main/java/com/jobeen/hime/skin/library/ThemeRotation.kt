// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.library

import android.content.Context
import androidx.core.content.edit

/**
 * 亮／暗多选轮换池（皮肤第二三批 E 组）。
 *
 * 机制对照来源仓 E 最新版：浅色、深色各有一个多选主题池 +
 * 各自的轮换下标；轮换在当前深浅的池内取下一套并回绕；
 * 池成员增删时下标跟随当前选中项，当前项被移除时落到下一
 * 邻居（末项被移除则落到新的末项），空池下标归零。
 *
 * Hime 落点：池成员是主题包家族 id（家族自带深浅变体），
 * 浅池／深池分别在对应深浅下轮换激活家族；成员顺序恒按
 * 库内家族顺序（[orderedIds]）归一，失效 id（包已删）在
 * 读取与轮换时剔除，不激活不存在的家族。
 */
object ThemeRotation {

    data class Pool(val ids: List<String>, val index: Int)

    /** 池内仍存在的成员（按库内顺序）。 */
    fun liveIds(pool: Pool, orderedIds: List<String>): List<String> =
        orderedIds.filter { it in pool.ids }

    /** 当前选中成员；空池为 null。 */
    fun current(pool: Pool, orderedIds: List<String>): String? {
        val live = liveIds(pool, orderedIds)
        if (live.isEmpty()) return null
        return live[pool.index.coerceIn(0, live.size - 1)]
    }

    /**
     * 切换成员资格：已在池内则移除，不在则加入。
     * 下标语义与来源仓 E 一致：加入／移除其他项时当前选中不变；
     * 移除当前项时下标停在原位（即下一邻居），越界钳到末项。
     */
    fun toggle(pool: Pool, id: String, orderedIds: List<String>): Pool {
        val live = liveIds(pool, orderedIds)
        val selected = current(pool, orderedIds)
        val updatedIds = if (id in pool.ids) pool.ids - id else pool.ids + id
        val updatedLive = orderedIds.filter { it in updatedIds }
        if (updatedLive.isEmpty()) return Pool(updatedIds, 0)
        val selectedIndex = updatedLive.indexOf(selected)
        val index = if (selectedIndex >= 0) {
            selectedIndex
        } else {
            pool.index.coerceIn(0, updatedLive.size - 1)
        }
        // 失效成员顺手清掉，池文件不积累已删家族 id。
        return Pool(updatedLive, index)
    }

    /**
     * 轮换到池内下一套：返回新池与要激活的家族 id；
     * 空池返回原池与 null（调用方不切换）。
     */
    fun cycle(pool: Pool, orderedIds: List<String>): Pair<Pool, String?> {
        val live = liveIds(pool, orderedIds)
        if (live.isEmpty()) return Pool(emptyList(), 0) to null
        val nextIndex = (pool.index.coerceIn(0, live.size - 1) + 1) % live.size
        return Pool(live, nextIndex) to live[nextIndex]
    }
}

/**
 * 轮换池持久化：与 [SkinLibraryPrefs] 同偏好文件 `skin_library`
 * （随皮肤选择一起备份／重置），键名独立，不改既有键语义。
 */
object ThemeRotationPrefs {
    private const val PREFS_NAME = "skin_library"
    private const val KEY_LIGHT_IDS = "rotation_light_ids"
    private const val KEY_DARK_IDS = "rotation_dark_ids"
    private const val KEY_LIGHT_INDEX = "rotation_light_index"
    private const val KEY_DARK_INDEX = "rotation_dark_index"
    private const val KEY_RANDOM_ON_SHOW = "random_theme_on_show"

    fun getPool(context: Context, dark: Boolean): ThemeRotation.Pool {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(if (dark) KEY_DARK_IDS else KEY_LIGHT_IDS, null)
        val ids = raw?.split('\n')?.filter { it.isNotBlank() } ?: emptyList()
        val index = prefs.getInt(if (dark) KEY_DARK_INDEX else KEY_LIGHT_INDEX, 0)
        return ThemeRotation.Pool(ids, index)
    }

    /**
     * 每次升起随机选开关（来源仓 D 移植：ThemePrefs
     * randomThemeOnShow，键名 random_theme_on_show、默认关；
     * 与随机生成配色无关，只在已有主题之间轮换）。
     */
    fun isRandomOnShow(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_RANDOM_ON_SHOW, false)

    fun setRandomOnShow(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putBoolean(KEY_RANDOM_ON_SHOW, enabled)
        }
    }

    /**
     * 升起时随机选（来源仓 D 移植：ThemeManager
     * pickRandomThemeFromLibrary——家族表滤掉当前、空则不切、
     * 余者随机挑一激活）。适配点：家族源换 ThemePackStore、
     * 激活换 SkinLibraryPrefs。返回是否切换。
     */
    fun pickRandomOnShow(context: Context): Boolean {
        if (!isRandomOnShow(context)) return false
        val ids = com.jobeen.hime.skin.pack.ThemePackStore.families()
            .map { it.familyId }
        val picked = com.jobeen.hime.skin.random.RandomThemeGenerator
            .pickFromLibrary(ids, SkinLibraryPrefs.getActivePackFamily(context))
            ?: return false
        SkinLibraryPrefs.setActivePackFamily(context, picked)
        return true
    }

    fun setPool(context: Context, dark: Boolean, pool: ThemeRotation.Pool) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putString(
                if (dark) KEY_DARK_IDS else KEY_LIGHT_IDS,
                pool.ids.joinToString("\n"),
            )
            putInt(if (dark) KEY_DARK_INDEX else KEY_LIGHT_INDEX, pool.index)
        }
    }
}
