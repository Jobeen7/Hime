// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.base.util

import android.app.LocaleManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.LocaleList
import android.os.UserManager
import androidx.core.content.edit
import java.util.Locale

/**
 * 应用语言切换（C10）：Hime 原生实现，机制参照 boomker 的重绑模式
 * （选语言 → 存偏好 → 框架 locale / 包裹 context → 生效），名字与
 * 作用域全部按 Hime 来。
 *
 * 与来源的差异（Hime 无对应子系统，故不照搬）：
 * - Hime 用 ComponentActivity + Compose、无 appcompat 依赖，不用
 *   AppCompatDelegate；33+ 走框架 LocaleManager、33 以下走
 *   createConfigurationContext 包裹 + Activity 重建。
 * - 无 gettext 引擎 locale 重绑（Hime 的 Rime 引擎 locale 是方案级，
 *   不由应用语言决定）、无 JS 语音插件重载。
 * - 只提供已有翻译的语言：简体中文（默认）与英文；跟随系统为空串。
 *   繁体中文暂无 values-zh-rTW 翻译，系统级繁体回落简体（见
 *   [normalizeTag]），不冒充已翻译。
 *
 * 生效：33+ 由 LocaleManager 触发 Activity 重建即时生效；33 以下由
 * 调用方在 [select] 成功后重建当前 Activity（外观页如此做）。
 * 切换后无文案缺失的兜底是 Android 资源回落：values-en 未覆盖的键
 * 自动显示中文默认值。
 */
object AppLanguage {
    const val PREFERENCE_KEY = "app_language"
    const val FOLLOW_SYSTEM = ""

    /** 语言变化广播（包内）：输入法服务等不随 Activity 重建的组件可监听刷新。 */
    const val ACTION_LANGUAGE_CHANGED = "com.jobeen.hime.action.APP_LANGUAGE_CHANGED"

    private const val PREFS_NAME = "app_language"
    private const val KEY_TAG = "app_language_tag"
    private const val FRAMEWORK_LOCALE_MIGRATED_KEY = "app_language_framework_migrated"

    const val TAG_ZH_CN = "zh-CN"
    const val TAG_EN = "en"

    /** 选项顺序即弹窗顺序：跟随系统 / 简体中文 / English（语言名用自称，不翻译）。 */
    val supportedTags: List<String> = listOf(FOLLOW_SYSTEM, TAG_ZH_CN, TAG_EN)

    /**
     * 归一化（纯函数）：空 / 未知 / 不支持的语言一律回落跟随系统。
     * 框架侧可能给带地区的 tag（en-US、zh-Hant-TW）：按语种归一，
     * 繁体无翻译故并入简体。
     */
    fun normalizeTag(tag: String?): String {
        if (tag.isNullOrBlank()) return FOLLOW_SYSTEM
        val raw = tag.trim()
        if (raw in supportedTags) return raw
        return when (Locale.forLanguageTag(raw).language) {
            "en" -> TAG_EN
            "zh" -> TAG_ZH_CN
            else -> FOLLOW_SYSTEM
        }
    }

    /** 归一化 tag 对应的 Locale；跟随系统返回 null（调用方用系统 locale）。 */
    fun localeForTag(tag: String): Locale? =
        when (val normalized = normalizeTag(tag)) {
            FOLLOW_SYSTEM -> null
            else -> Locale.forLanguageTag(normalized)
        }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun isUserUnlocked(context: Context): Boolean =
        context.getSystemService(UserManager::class.java)?.isUserUnlocked != false

    /**
     * 当前选择：33+ 以框架 per-app locale 为准（用户也可在系统设置里改），
     * 框架未设时读本应用偏好（33 以下存的旧值，供 [initialize] 迁移）。
     */
    fun selectedTag(context: Context): String {
        if (!isUserUnlocked(context)) return FOLLOW_SYSTEM
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val framework = context.getSystemService(LocaleManager::class.java)
                ?.applicationLocales?.toLanguageTags().orEmpty()
            if (framework.isNotEmpty()) return normalizeTag(framework)
        }
        return normalizeTag(prefs(context).getString(KEY_TAG, FOLLOW_SYSTEM))
    }

    /** 当前生效 locale 的 tag：未选时为系统首选语言（仅供展示／诊断）。 */
    fun currentLocaleTag(context: Context): String =
        selectedTag(context).ifEmpty {
            Resources.getSystem().configuration.locales[0]?.toLanguageTag().orEmpty()
        }

    /** 启动时调用：33+ 把 33 以下存的旧偏好一次性迁入框架 locale。 */
    fun initialize(context: Context) {
        if (!isUserUnlocked(context)) return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val preferences = prefs(context)
        if (preferences.getBoolean(FRAMEWORK_LOCALE_MIGRATED_KEY, false)) return
        val frameworkLocales = context.getSystemService(LocaleManager::class.java)
            ?.applicationLocales
        val savedTag = normalizeTag(preferences.getString(KEY_TAG, FOLLOW_SYSTEM))
        if (frameworkLocales?.isEmpty != false && savedTag.isNotEmpty()) {
            context.getSystemService(LocaleManager::class.java)
                ?.setApplicationLocales(LocaleList.forLanguageTags(savedTag))
        }
        preferences.edit { putBoolean(FRAMEWORK_LOCALE_MIGRATED_KEY, true) }
    }

    /**
     * 选语言：存偏好；33+ 同步写框架 locale（系统自动重建 Activity），
     * 33 以下由调用方重建；随后发包内广播。用户未解锁（直接启动模式）
     * 时返回 false、不写。
     */
    fun select(context: Context, languageTag: String): Boolean {
        if (!isUserUnlocked(context)) return false
        val normalized = normalizeTag(languageTag)
        prefs(context).edit { putString(KEY_TAG, normalized) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.getSystemService(LocaleManager::class.java)?.setApplicationLocales(
                if (normalized.isEmpty()) LocaleList.getEmpty()
                else LocaleList.forLanguageTags(normalized),
            )
        }
        context.sendBroadcast(
            Intent(ACTION_LANGUAGE_CHANGED).setPackage(context.packageName),
        )
        return true
    }

    /** 把应用语言应用到一份配置上（不改原配置）。 */
    fun configurationFor(context: Context, configuration: Configuration): Configuration =
        Configuration(configuration).apply {
            val selected = selectedTag(context)
            if (selected.isNotEmpty()) setLocales(LocaleList.forLanguageTags(selected))
        }

    /** 包裹 context：不继承框架 delegate 的组件（Application、输入法服务）用。 */
    fun wrap(context: Context): Context {
        val tag = selectedTag(context)
        val configuration = Configuration(context.resources.configuration)
        configuration.setLocales(
            if (tag.isEmpty()) Resources.getSystem().configuration.locales
            else LocaleList.forLanguageTags(tag),
        )
        return context.createConfigurationContext(configuration)
    }

    fun wrap(context: Context, configuration: Configuration): Context =
        context.createConfigurationContext(configurationFor(context, configuration))
}
