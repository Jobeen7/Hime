package com.jobeen.hime.data.manager

import android.content.Context
import androidx.core.content.edit
import com.jobeen.hime.data.keyboard.theme.BoundThemeOverrides
import com.jobeen.hime.data.keyboard.theme.KeyboardTheme
import com.jobeen.hime.skin.image.SkinImageStore
import com.jobeen.hime.skin.library.SkinColorMode

object KeyboardManager {
    const val PREFS_NAME = "keyboard_settings"
    private const val DEFAULT_KEYBOARD_HEIGHT = 24
    private const val DEFAULT_KEYBOARD_HEIGHT_LANDSCAPE = 44
    private const val DEFAULT_PADDING_DP = 4

    object Theme {
        private const val PREFIX = "theme"
        const val MODE_SYSTEM = 0
        const val MODE_LIGHT = 1
        const val MODE_DARK = 2

        /**
         * 应用主题已删除（恒跟随系统）：旧手动值（LIGHT/DARK）在此
         * 一次性迁回跟随系统，幂等。迁移落在本共享读入口而非某
         * 个 Activity：全部页面都经 getMode 读模式，直启的其它页
         * （任务恢复、键盘内直启等，不经过 MainActivity）首次读取
         * 即已迁完，不再短暂沿用旧模式。
         */
        fun migrateToSystem(context: Context) {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            if (prefs.getInt("$PREFIX.mode", MODE_SYSTEM) != MODE_SYSTEM) {
                setMode(context, MODE_SYSTEM)
            }
        }

        fun getMode(context: Context): Int {
            migrateToSystem(context)
            return MODE_SYSTEM
        }

        fun setMode(context: Context, mode: Int) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
                putInt("$PREFIX.mode", mode)
            }
        }
    }

    object Keyboard {
        private const val PREFIX = "keyboard"
        const val KEY_HEIGHT = "$PREFIX.height"
        const val KEY_HEIGHT_LANDSCAPE = "$PREFIX.height_landscape"
        const val KEY_IGNORE_INSETS = "$PREFIX.ignore_insets"
        const val KEY_THEME = "$PREFIX.theme"
        const val KEY_FOLLOW_SYSTEM = "$PREFIX.follow_system"
        const val KEY_LIGHT_THEME = "$PREFIX.light_theme"
        const val KEY_DARK_THEME = "$PREFIX.dark_theme"

        /**
         * 当前启用的自创布局 id（F06 可视化布局编辑器“设为当前布局”写入，
         * 空 = 不用自创布局，走方案默认主键盘）。输入法进程（`:ime`）
         * 在 [com.jobeen.hime.input.keyboard.window.KeyboardStateManager.switchTo]
         * 里读本值：主键盘位请求即改指 `custom:<id>`，下次进键盘即生效；
         * 场景强制键盘（数字／密码）不经该解析，不受影响。id 对应的
         * 文件被删／损坏时键盘构建走既有回退链（记 ERROR 回方案默认），
         * 不空白、不崩溃。
         */
        const val KEY_ACTIVE_CUSTOM_LAYOUT = "$PREFIX.active_custom_layout"

        fun getActiveCustomLayoutId(context: Context): String {
            return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_ACTIVE_CUSTOM_LAYOUT, "").orEmpty()
        }

        /**
         * 生效自创布局 id（皮肤第一批 A，覆盖不改写）：主题绑定
         * 布局覆盖用户选择，空串覆盖＝绑「不用自创布局」；
         * 无绑定回用户选择。键盘运行时读本值，设置页仍读用户值。
         */
        fun getEffectiveCustomLayoutId(context: Context): String =
            BoundThemeOverrides.layoutId(context) ?: getActiveCustomLayoutId(context)

        fun setActiveCustomLayoutId(context: Context, layoutId: String?) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
                if (layoutId.isNullOrBlank()) remove(KEY_ACTIVE_CUSTOM_LAYOUT)
                else putString(KEY_ACTIVE_CUSTOM_LAYOUT, layoutId)
            }
        }

        fun getHeightPercent(context: Context): Int {
            return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getInt("$PREFIX.height", DEFAULT_KEYBOARD_HEIGHT)
                .let { clampHeightPercent(it, false) }
        }

        fun setHeightPercent(context: Context, percent: Int) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
                putInt("$PREFIX.height", clampHeightPercent(percent, false))
            }
        }

        fun getHeightPercentLandscape(context: Context): Int {
            return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getInt("$PREFIX.height_landscape", DEFAULT_KEYBOARD_HEIGHT_LANDSCAPE)
                .let { clampHeightPercent(it, true) }
        }

        fun setHeightPercentLandscape(context: Context, percent: Int) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
                putInt("$PREFIX.height_landscape", clampHeightPercent(percent, true))
            }
        }

        /**
         * App 设置高度百分率钳制（M-R5，纯函数，供单测）：读写同域，
         * 与设置页滑杆域一致——竖屏 20–50、横屏 30–70。备份恢复／
         * 异常 prefs 值（0、负数、300）在此拦下，不得进入高度决议。
         */
        internal fun clampHeightPercent(percent: Int, isLandscape: Boolean): Int =
            if (isLandscape) percent.coerceIn(30, 70) else percent.coerceIn(20, 50)

        fun getIgnoreInsets(context: Context): Boolean {
            return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean("$PREFIX.ignore_insets", false)
        }

        fun setIgnoreInsets(context: Context, ignore: Boolean) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
                putBoolean("$PREFIX.ignore_insets", ignore)
            }
        }

        fun getFollowSystem(context: Context): Boolean {
            migrateRemovedBuiltin(context)
            // 新装无存值时默认跟随系统（已存 true/false 的用户走存值，不受影响）。
            return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_FOLLOW_SYSTEM, true)
        }

        fun getThemeId(context: Context): String {
            migrateRemovedBuiltin(context)
            return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString("$PREFIX.theme", KeyboardTheme.DEFAULT_ID) ?: KeyboardTheme.DEFAULT_ID
        }

        fun setThemeId(context: Context, themeId: String) {
            val changed = getThemeId(context) != themeId
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
                putString("$PREFIX.theme", themeId)
            }
            // M-R8：主题 id 写入即主题切换，图片缓存世代失效。
            SkinImageStore.invalidate()
            if (changed) clearManualIconOnThemeSwitch(context, themeId)
        }

        /**
         * 切主题全跟变（Lee 2026-12-15；v0.0.1.32 真机残留）：
         * 预设主题切换此前不清手动图标，旧图标主题（普蓝白底键）
         * 跨主题压住风景键帽、底行两键纯白、工具栏深蓝图标。
         * 切主题一律清手动标志（绑定图标胜出）；风景主题自带
         * 键帽/工具栏素材，另清活动图标名回默认图标（主题本体
         * 保留在库中，可再选）。同值重选不触发，用户当场自选
         * 图标不受影响。
         */
        private fun clearManualIconOnThemeSwitch(context: Context, themeId: String) {
            runCatching {
                com.jobeen.hime.skin.icon.IconThemeStore
                    .setManualSelection(context, false)
                if (themeId.startsWith("scenery_")) {
                    com.jobeen.hime.skin.icon.IconThemeStore
                        .setActiveName(context, null)
                    // 同清包 id：只清活动名留下包 id 残留（.33 诊断）。
                    com.jobeen.hime.skin.library.SkinLibraryPrefs
                        .setActiveIconTheme(context, null)
                }
                com.jobeen.hime.skin.icon.IconThemeManager.invalidate()
                com.jobeen.hime.skin.library.SkinLibraryPrefs
                    .bumpIconThemeRevision(context)
            }
        }

        fun getLightThemeId(context: Context): String {
            migrateRemovedBuiltin(context)
            return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_LIGHT_THEME, KeyboardTheme.LIGHT_DEFAULT_ID)
                    ?: KeyboardTheme.LIGHT_DEFAULT_ID
        }

        fun setLightThemeId(context: Context, themeId: String) {
            val changed = getLightThemeId(context) != themeId
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
                putString(KEY_LIGHT_THEME, themeId)
            }
            if (changed) clearManualIconOnThemeSwitch(context, themeId)
        }

        fun getDarkThemeId(context: Context): String {
            migrateRemovedBuiltin(context)
            return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_DARK_THEME, KeyboardTheme.DARK_DEFAULT_ID)
                    ?: KeyboardTheme.DARK_DEFAULT_ID
        }

        fun setDarkThemeId(context: Context, themeId: String) {
            val changed = getDarkThemeId(context) != themeId
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
                putString(KEY_DARK_THEME, themeId)
            }
            if (changed) clearManualIconOnThemeSwitch(context, themeId)
        }

        /**
         * 已删内置主题迁移（2026-10-29 批量第 6 项：落日删除；
         * 2026-11-07 WO6 第 3 项：微信绿浅/深删除，v1.1.16.22）：
         * 幂等、仅在存有已删 id 时写回。主主题 id 为已删 id → 改跟随
         * 开、主主题复位暗夜（主主题也必须复位，否则日后关跟随时
         * 会经 byId 复活已删主题）；浅/深槽位为已删 id → 只复位该槽位
         * 到该槽默认值（槽位决定替代，与被删主题的深浅无关，混合槽位
         * 同理：浅槽绿深也回浅色默认）。从不覆盖有效的非已删槽位
         * （陈旧已删主主题＋现成跟随对不应被改写）。非跟随的暗夜/素白
         * 用户不强制迁移（存值仍可解析，库页默认卡对其显示生效中）。
         * 四个读入口各调一次：库页与 KeyboardColors.resolve 经此读入口
         * 统一覆盖，服务与界面行为一致；无已删存值时仅几次读。
         * 决策是纯函数 resolveRemovedBuiltinMigration（主机单测覆盖），
         * 本函数只做偏好读写。
         */
        private fun migrateRemovedBuiltin(context: Context) {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val migration = resolveRemovedBuiltinMigration(
                prefs.getString("$PREFIX.theme", KeyboardTheme.DEFAULT_ID)
                    ?: KeyboardTheme.DEFAULT_ID,
                prefs.getString(KEY_LIGHT_THEME, KeyboardTheme.LIGHT_DEFAULT_ID)
                    ?: KeyboardTheme.LIGHT_DEFAULT_ID,
                prefs.getString(KEY_DARK_THEME, KeyboardTheme.DARK_DEFAULT_ID)
                    ?: KeyboardTheme.DARK_DEFAULT_ID,
            ) ?: return
            prefs.edit {
                if (migration.followSystem) {
                    putBoolean(KEY_FOLLOW_SYSTEM, true)
                }
                putString("$PREFIX.theme", migration.themeId)
                putString(KEY_LIGHT_THEME, migration.lightThemeId)
                putString(KEY_DARK_THEME, migration.darkThemeId)
            }
        }

        /**
         * 已删内置主题 id：微信绿浅/深（wechat-green-light/dark，
         * 2026-11-07 删绿预设，v1.1.16.22；.21 里在
         * KeyboardThemePresets.kt:176/:221）。落日曾在此列
         * （2026-10-29 删），2026-11-18 随内置皮肤选择恢复而
         * 移出——落日预设仍在，选落日须能存住、不被迁回。
         */
        private val REMOVED_BUILTIN_IDS = setOf(
            "wechat-green-light",
            "wechat-green-dark",
        )

        /** 已删内置主题迁移的决策结果：三槽写回值＋主主题被删时是否跟随开。 */
        data class RemovedBuiltinMigration(
            val themeId: String,
            val lightThemeId: String,
            val darkThemeId: String,
            val followSystem: Boolean,
        )

        /**
         * 已删内置主题迁移的纯决策（主机单测覆盖）：
         * - 三槽均无已删 id → 返回 null，不写回；
         * - 主主题为已删 id → 跟随开、主主题复位深色默认（沿用落日口径）；
         * - 浅/深槽位为已删 id → 只复位该槽位到该槽默认值；
         * - 有效的槽位原样保留。
         * 幂等：迁移结果再输入返回 null。
         */
        fun resolveRemovedBuiltinMigration(
            themeId: String,
            lightId: String,
            darkId: String,
        ): RemovedBuiltinMigration? {
            if (themeId !in REMOVED_BUILTIN_IDS &&
                lightId !in REMOVED_BUILTIN_IDS &&
                darkId !in REMOVED_BUILTIN_IDS
            ) return null
            return RemovedBuiltinMigration(
                themeId = if (themeId in REMOVED_BUILTIN_IDS) {
                    KeyboardTheme.DARK_DEFAULT_ID
                } else {
                    themeId
                },
                lightThemeId = if (lightId in REMOVED_BUILTIN_IDS) {
                    KeyboardTheme.LIGHT_DEFAULT_ID
                } else {
                    lightId
                },
                darkThemeId = if (darkId in REMOVED_BUILTIN_IDS) {
                    KeyboardTheme.DARK_DEFAULT_ID
                } else {
                    darkId
                },
                followSystem = themeId in REMOVED_BUILTIN_IDS,
            )
        }

        /** 单主题激活的槽位写回结果：三槽写回值。 */
        data class SingleThemeActivation(
            val themeId: String,
            val lightThemeId: String,
            val darkThemeId: String,
        )

        /**
         * 单主题激活（风景／莫奈式口）的槽位写回决策（纯函数，主机单测覆盖）：
         * 生效 id 在 LIGHT/DARK 模式下只读浅／深槽位（见
         * KeyboardColors.effectiveBuiltinThemeId），单槽激活须把主题 id
         * 同步写进当前模式对应的槽位，否则点卡只写单槽、键盘保持旧主题，
         * Toast 却照常报“已切换”（风景背景真机不生效，2026-12-10）。
         * - LIGHT → 浅槽写主题 id，深槽不动；
         * - DARK → 深槽写主题 id，浅槽不动；
         * - SYSTEM → 单槽本身即生效，两槽不动。
         * 与 activateDefaultTheme / resetToDefault 的三槽写法对齐；#330
         * 只修了风景，莫奈由本批 M-A3 同款推广
         * （见 activateMonetTheme / ThemeImport.apply）。
         */
        fun resolveSingleThemeActivation(
            mode: SkinColorMode,
            themeId: String,
            lightThemeId: String,
            darkThemeId: String,
        ): SingleThemeActivation = when (mode) {
            SkinColorMode.LIGHT -> SingleThemeActivation(themeId, themeId, darkThemeId)
            SkinColorMode.DARK -> SingleThemeActivation(themeId, lightThemeId, themeId)
            SkinColorMode.SYSTEM -> SingleThemeActivation(themeId, lightThemeId, darkThemeId)
        }

        object Padding {
            private const val PREFIX = "keyboard.padding"
            const val KEY_HORIZONTAL = "$PREFIX.horizontal"
            const val KEY_BOTTOM = "$PREFIX.bottom"

            fun getHorizontalDp(context: Context): Int {
                return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getInt("$PREFIX.horizontal", DEFAULT_PADDING_DP)
            }

            fun setHorizontalDp(context: Context, dp: Int) {
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
                    putInt("$PREFIX.horizontal", dp)
                }
            }

            fun getBottomDp(context: Context): Int {
                return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getInt("$PREFIX.bottom", DEFAULT_PADDING_DP)
            }

            fun setBottomDp(context: Context, dp: Int) {
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
                    putInt("$PREFIX.bottom", dp)
                }
            }
        }

        object Feedback {
            private const val PREFIX = "keyboard.feedback"

            /** 按键音效开关（性能页 8 项之一；键名供“偏好全空”判定复用）。 */
            const val KEY_SOUND = "$PREFIX.sound"

            /** 按键振动开关（性能页 8 项之一；键名供“偏好全空”判定复用）。 */
            const val KEY_VIBRATION = "$PREFIX.vibration"

            fun getVibrationEnabled(context: Context): Boolean {
                return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getBoolean(KEY_VIBRATION, true)
            }

            fun setVibrationEnabled(context: Context, enabled: Boolean) {
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
                    putBoolean(KEY_VIBRATION, enabled)
                }
            }

            /** 按键振动是否跟随系统振动设置（默认开启） */
            fun getVibrationFollowSystem(context: Context): Boolean {
                return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getBoolean("$PREFIX.vibration_follow_system", true)
            }

            fun setVibrationFollowSystem(context: Context, enabled: Boolean) {
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
                    putBoolean("$PREFIX.vibration_follow_system", enabled)
                }
            }

            /**
             * 不跟随系统时的振动强度（1~100），默认 100。
             * 跟随系统开启时强度由系统触摸强度设置决定，此值不生效。
             */
            fun getVibrationAmplitude(context: Context): Int {
                return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getInt("$PREFIX.vibration_amplitude", 100).coerceIn(1, 100)
            }

            fun setVibrationAmplitude(context: Context, percent: Int) {
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
                    putInt("$PREFIX.vibration_amplitude", percent.coerceIn(1, 100))
                }
            }

            fun getSoundEnabled(context: Context): Boolean {
                return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getBoolean(KEY_SOUND, true)
            }

            fun setSoundEnabled(context: Context, enabled: Boolean) {
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
                    putBoolean(KEY_SOUND, enabled)
                }
            }

            /** 按键音量（0~100%，默认 100）：作用于出厂音与自定义音效 */
            fun getSoundVolume(context: Context): Int {
                return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getInt("$PREFIX.sound_volume", 100).coerceIn(0, 100)
            }

            fun setSoundVolume(context: Context, percent: Int) {
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
                    putInt("$PREFIX.sound_volume", percent.coerceIn(0, 100))
                }
            }

            /** 自定义按键音开关（默认关闭）：开启且已选文件时播自选音效，否则播出厂音 */
            fun isCustomSoundEnabled(context: Context): Boolean {
                return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getBoolean("$PREFIX.custom_sound", false)
            }

            fun setCustomSoundEnabled(context: Context, enabled: Boolean) {
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
                    putBoolean("$PREFIX.custom_sound", enabled)
                }
            }

            /** 自定义音效文件路径（应用私有目录内文件绝对路径，空 = 未选择） */
            fun getCustomSoundPath(context: Context): String {
                return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getString("$PREFIX.custom_sound_path", "") ?: ""
            }

            // 生效音效（皮肤第一批 A，覆盖不改写）：主题绑定覆盖
            // 用户音效设置，无绑定字段回用户值；反馈层读生效值，
            // 设置页仍读用户值。
            // 生效音效：绑定显式字段 ＞ 绑定音效集（注册表按名解析）
            // ＞ 用户选择；集名解析不到回用户值，不静音、不崩。
            private fun boundSoundSet(
                context: Context,
            ): com.jobeen.hime.data.keyboard.theme.NamedSets.SoundSet? =
                BoundThemeOverrides.soundSet(context)?.let {
                    com.jobeen.hime.data.keyboard.theme.NamedSets
                        .soundSet(context, it)
                }

            fun getEffectiveSoundEnabled(context: Context): Boolean =
                BoundThemeOverrides.soundEnabled(context)
                    ?: boundSoundSet(context)?.enabled
                    ?: getSoundEnabled(context)

            fun getEffectiveSoundVolume(context: Context): Int =
                BoundThemeOverrides.soundVolume(context)
                    ?: boundSoundSet(context)?.volume
                    ?: getSoundVolume(context)

            fun isEffectiveCustomSoundEnabled(context: Context): Boolean =
                BoundThemeOverrides.customSoundEnabled(context)
                    ?: boundSoundSet(context)?.customEnabled
                    ?: isCustomSoundEnabled(context)

            fun getEffectiveCustomSoundPath(context: Context): String =
                BoundThemeOverrides.customSoundPath(context)
                    ?: boundSoundSet(context)?.customPath
                    ?: getCustomSoundPath(context)

            fun setCustomSoundPath(context: Context, path: String) {
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
                    putString("$PREFIX.custom_sound_path", path)
                }
            }

            /** 按压振动时长（毫秒，默认 15；松开振动共用此时长） */
            fun getVibrationDurationMs(context: Context): Int {
                return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getInt("$PREFIX.vibration_duration", 15).coerceIn(5, 100)
            }

            fun setVibrationDurationMs(context: Context, ms: Int) {
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
                    putInt("$PREFIX.vibration_duration", ms.coerceIn(5, 100))
                }
            }

            /** 松开振动（默认关闭）：抬起时补一次按压时长振动，仅按键面参与 */
            fun isReleaseVibrationEnabled(context: Context): Boolean {
                return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getBoolean("$PREFIX.release_vibration", false)
            }

            fun setReleaseVibrationEnabled(context: Context, enabled: Boolean) {
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
                    putBoolean("$PREFIX.release_vibration", enabled)
                }
            }
        }

        object Gesture {
            private const val PREFIX = "keyboard.gesture"
            const val KEY_LONG_PRESS_TIMEOUT = "$PREFIX.long_press_timeout"
            const val KEY_REPEAT_INTERVAL = "$PREFIX.repeat_interval"
            const val KEY_DOUBLE_TAP_TIMEOUT = "$PREFIX.double_tap_timeout"
            const val KEY_MIN_SWIPE_VELOCITY = "$PREFIX.min_swipe_velocity"
            const val KEY_SLIDE_STEP_CHARS = "$PREFIX.slide_step_chars"

            fun getLongPressTimeoutMs(context: Context): Int {
                return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getInt(KEY_LONG_PRESS_TIMEOUT, 250).coerceIn(100, 1000)
            }

            fun setLongPressTimeoutMs(context: Context, ms: Int) {
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
                    putInt(KEY_LONG_PRESS_TIMEOUT, ms.coerceIn(100, 1000))
                }
            }

            fun getRepeatIntervalMs(context: Context): Int {
                return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getInt(KEY_REPEAT_INTERVAL, 100).coerceIn(50, 500)
            }

            fun setRepeatIntervalMs(context: Context, ms: Int) {
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
                    putInt(KEY_REPEAT_INTERVAL, ms.coerceIn(50, 500))
                }
            }

            /** 双击判定窗口（默认 250ms = 旧长按复用口径，不改旧手感） */
            fun getDoubleTapTimeoutMs(context: Context): Int {
                return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getInt(KEY_DOUBLE_TAP_TIMEOUT, 250).coerceIn(100, 1000)
            }

            fun setDoubleTapTimeoutMs(context: Context, ms: Int) {
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
                    putInt(KEY_DOUBLE_TAP_TIMEOUT, ms.coerceIn(100, 1000))
                }
            }

            /** 滑动速度门限（px/s，0 = 不限制 = 旧行为）：低于此平均速度的滑动不产生步进 */
            fun getMinSwipeVelocityPxPerSec(context: Context): Int {
                return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getInt(KEY_MIN_SWIPE_VELOCITY, 0).coerceIn(0, 5000)
            }

            fun setMinSwipeVelocityPxPerSec(context: Context, pxPerSec: Int) {
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
                    putInt(KEY_MIN_SWIPE_VELOCITY, pxPerSec.coerceIn(0, 5000))
                }
            }

            /** 滑动步长：空格慢滑移光标时每步进移动的字符数（默认 1） */
            fun getSlideStepChars(context: Context): Int {
                return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getInt(KEY_SLIDE_STEP_CHARS, 1).coerceIn(1, 5)
            }

            fun setSlideStepChars(context: Context, chars: Int) {
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
                    putInt(KEY_SLIDE_STEP_CHARS, chars.coerceIn(1, 5))
                }
            }
        }

        object Display {
            private const val PREFIX = "keyboard.display"
            const val KEY_HIDE_SYMBOL = "$PREFIX.hide_symbol"
            const val KEY_HIDE_HINT = "$PREFIX.hide_hint"

            /** 隐藏按键符号：图标键的符号字形/工厂图标不绘制（键面空白，仍可点按） */
            fun isHideSymbol(context: Context): Boolean {
                return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getBoolean(KEY_HIDE_SYMBOL, false)
            }

            fun setHideSymbol(context: Context, hide: Boolean) {
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
                    putBoolean(KEY_HIDE_SYMBOL, hide)
                }
            }

            /** 隐藏按键提示：按键上的内置副文字（如九宫格字母）不绘制 */
            fun isHideHint(context: Context): Boolean {
                return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getBoolean(KEY_HIDE_HINT, false)
            }

            fun setHideHint(context: Context, hide: Boolean) {
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
                    putBoolean(KEY_HIDE_HINT, hide)
                }
            }
        }

        object Gap {
            private const val PREFIX = "keyboard.gap"
            const val KEY_HORIZONTAL = "$PREFIX.horizontal"
            const val KEY_VERTICAL = "$PREFIX.vertical"

            private const val DEFAULT_HORIZONTAL_DP = 4
            private const val DEFAULT_VERTICAL_DP = 3

            fun getHorizontalDp(context: Context): Int {
                return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getInt("$PREFIX.horizontal", DEFAULT_HORIZONTAL_DP)
            }

            fun setHorizontalDp(context: Context, dp: Int) {
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
                    putInt("$PREFIX.horizontal", dp)
                }
            }

            fun getVerticalDp(context: Context): Int {
                return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getInt("$PREFIX.vertical", DEFAULT_VERTICAL_DP)
            }

            fun setVerticalDp(context: Context, dp: Int) {
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
                    putInt("$PREFIX.vertical", dp)
                }
            }
        }

        object KeyRadius {
            const val KEY = "keyboard.key_radius"
            private const val DEFAULT_RADIUS_DP = 9

            fun getDp(context: Context): Int {
                return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getInt(KEY, DEFAULT_RADIUS_DP)
            }

            fun setDp(context: Context, dp: Int) {
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
                    putInt(KEY, dp)
                }
            }
        }

        object RippleEffect {
            const val KEY = "keyboard.ripple_effect"

            fun isEnabled(context: Context): Boolean {
                return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getBoolean(KEY, false)
            }

            fun setEnabled(context: Context, enabled: Boolean) {
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
                    putBoolean(KEY, enabled)
                }
            }
        }

        object KeyBorderStroke {
            const val KEY = "keyboard.key_border_stroke"

            fun isEnabled(context: Context): Boolean {
                return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getBoolean(KEY, true)
            }

            fun setEnabled(context: Context, enabled: Boolean) {
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
                    putBoolean(KEY, enabled)
                }
            }

            /**
             * 生效描边：边框开关与描边开关须同时开。描边开关默认开，
             * 故既有用户视觉不变；任一开关关 → 描边色取透明（只画填充）。
             */
            fun isStrokeDrawn(context: Context): Boolean =
                isEnabled(context) && KeyBorderOutline.isEnabled(context)
        }

        /**
         * 按键边框描边第二开关（C6：与“绘制按键边框”并列）：
         * 只控制描边线是否画——关则只画填充不画描边，开则画描边。
         * 默认开，与既有行为一致；设置页 UI 是后续项（等新设置页），
         * 本项只落数据层（偏好键 + 默认值）。
         */
        object KeyBorderOutline {
            const val KEY = "keyboard.key_border_outline"

            fun isEnabled(context: Context): Boolean {
                return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getBoolean(KEY, true)
            }

            fun setEnabled(context: Context, enabled: Boolean) {
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
                    putBoolean(KEY, enabled)
                }
            }
        }

        object ExpandBorder {
            const val KEY = "keyboard.expand_borders"

            fun isEnabled(context: Context): Boolean {
                return !context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getBoolean(KEY, false)
            }

            fun setEnabled(context: Context, enabled: Boolean) {
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
                    putBoolean(KEY, !enabled)
                }
            }
        }

        /**
         * 滑动触发距离（2026-10-28 截图 6 项）：全局设置，dp；
         * 值越小越容易触发滑动（越灵敏）。皮肤级/逐键值优先于此。
         * 读回时钳制到有效区间；默认 36dp，与旧写死行为一致。
         */
        object SwipeThreshold {
            const val KEY = "keyboard.swipe_threshold_dp"
            const val DEFAULT_DP = 36f
            const val MIN_DP = 8f
            const val MAX_DP = 160f

            fun getDp(context: Context): Float {
                return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getFloat(KEY, DEFAULT_DP)
                    .coerceIn(MIN_DP, MAX_DP)
            }

            fun setDp(context: Context, dp: Float) {
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
                    putFloat(KEY, dp.coerceIn(MIN_DP, MAX_DP))
                }
            }
        }

        /**
         * 助记提示（2026-10-29 item-1 拟态）：默认开。关 = 皮肤
         * 附加小字（底部 subLabel、顶部 subLabelTop）不渲染；出厂
         * 副显（如九宫格字母）不受影响（那是键内容，不是提示）。
         * 装配期压制（冷路径），开关变化经窗口刷新重建键盘。
         */
        object Mnemonic {
            const val KEY = "keyboard.mnemonic_enabled"

            fun isEnabled(context: Context): Boolean {
                return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getBoolean(KEY, true)
            }

            fun setEnabled(context: Context, enabled: Boolean) {
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
                    putBoolean(KEY, enabled)
                }
            }
        }

        /**
         * 装饰效果（2026-10-29 item-1 拟态）：默认开。关 = 拟态
         * 双阴影与前景叠加层不渲染；键色、文字、动作不受影响。
         * 阴影在视图层读本开关，前景层在装配期压制。
         */
        object Decoration {
            const val KEY = "keyboard.decoration_enabled"

            fun isEnabled(context: Context): Boolean {
                return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getBoolean(KEY, true)
            }

            fun setEnabled(context: Context, enabled: Boolean) {
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
                    putBoolean(KEY, enabled)
                }
            }
        }
    }
}
