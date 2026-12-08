// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.base.learning

import android.content.Context
import android.content.SharedPreferences
import com.jobeen.hime.base.util.appContext

/**
 * §3.2-1 词库自学习开关与状态（prefs 文件 `smart_learning`，设备本地）。
 *
 * 默认口径（照搬来源）：总开关关；语料积累关；下词联想关；
 * 新词自动入库默认开——但只在总开关开时才生效，设置页文案须写明。
 * 阈值默认 5，可选 3/5/10/20。
 *
 * 注意：智能整句开关与语法模型（GrammarSetup）本次暂缓——Hime
 * 没有逐方案 `<schemaId>.custom.yaml` 写路径（U3 未决），故本类
 * 不设 smartSentenceEnabled / grammarLanguage，不留无消费者的配置。
 */
class SmartLearningSettings(private val prefs: SharedPreferences) {

    var learningEnabled: Boolean
        get() = prefs.getBoolean(KEY_LEARNING_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_LEARNING_ENABLED, value).apply()

    var corpusEnabled: Boolean
        get() = prefs.getBoolean(KEY_CORPUS_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_CORPUS_ENABLED, value).apply()

    var newWordEnabled: Boolean
        get() = prefs.getBoolean(KEY_NEW_WORD_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_NEW_WORD_ENABLED, value).apply()

    var wordPredictionEnabled: Boolean
        get() = prefs.getBoolean(KEY_WORD_PREDICTION_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_WORD_PREDICTION_ENABLED, value).apply()

    var newWordThreshold: Int
        get() = prefs.getInt(KEY_THRESHOLD, DEFAULT_THRESHOLD)
            .let { if (it in THRESHOLD_OPTIONS) it else DEFAULT_THRESHOLD }
        set(value) = prefs.edit()
            .putInt(KEY_THRESHOLD, if (value in THRESHOLD_OPTIONS) value else DEFAULT_THRESHOLD)
            .apply()

    var lastLearningTime: Long
        get() = prefs.getLong(KEY_LAST_TIME, 0L)
        set(value) = prefs.edit().putLong(KEY_LAST_TIME, value).apply()

    var lastImportedCount: Int
        get() = prefs.getInt(KEY_LAST_IMPORTED, 0)
        set(value) = prefs.edit().putInt(KEY_LAST_IMPORTED, value).apply()

    var lastLearningDetail: String
        get() = prefs.getString(KEY_LAST_DETAIL, "") ?: ""
        set(value) = prefs.edit().putString(KEY_LAST_DETAIL, value).apply()

    var learnedWordCount: Int
        get() = prefs.getInt(KEY_LEARNED_COUNT, 0)
        set(value) = prefs.edit().putInt(KEY_LEARNED_COUNT, value).apply()

    companion object {
        const val PREFS_NAME = "smart_learning"
        val THRESHOLD_OPTIONS = listOf(3, 5, 10, 20)
        const val DEFAULT_THRESHOLD = 5

        private const val KEY_LEARNING_ENABLED = "learning_enabled"
        private const val KEY_CORPUS_ENABLED = "corpus_enabled"
        private const val KEY_NEW_WORD_ENABLED = "new_word_enabled"
        private const val KEY_WORD_PREDICTION_ENABLED = "word_prediction_enabled"
        private const val KEY_THRESHOLD = "new_word_threshold"
        private const val KEY_LAST_TIME = "last_learning_time"
        private const val KEY_LAST_IMPORTED = "last_imported_count"
        private const val KEY_LAST_DETAIL = "last_learning_detail"
        private const val KEY_LEARNED_COUNT = "learned_word_count"

        fun fromContext(context: Context): SmartLearningSettings =
            SmartLearningSettings(
                context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE),
            )

        /** 应用内默认入口（与 PeriodicSyncPrefs 同口径）。 */
        fun default(): SmartLearningSettings =
            SmartLearningSettings(appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE))
    }
}
