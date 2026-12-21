package com.jobeen.hime.data.keyboard.theme

import android.content.Context
import com.jobeen.hime.data.ThemeStore
import com.jobeen.hime.data.manager.KeyboardManager
import com.jobeen.hime.skin.library.SkinLibraryPrefs

/**
 * 旧主题导入的共享判定（主题设置页顶栏扫码与库页扫码共用，
 * 2026-10-28 库页扫码按前缀分流后抽出；判定与落盘逻辑与
 * 主题设置页既有 importTheme 相同，不得另写一套）：
 * 槽位未满导入、槽位已满 → 需选槽覆盖。导入主题的 id 与已有
 * 自定义主题或内置主题撞名时换新 id 导入：扫码同意不等于同意
 * 静默销毁已有主题，内置 id 也不能被自定义主题冒名占槽。
 * 本对象只做判定＋落盘＋生效偏好，不弹任何 UI；满槽时的
 * 选槽对话框由调用方（各页）自行呈现；不记输入/候选内容。
 */
object ThemeImport {
    sealed interface Outcome {
        data class Applied(val theme: KeyboardTheme) : Outcome
        data class NeedsOverwriteSlot(val theme: KeyboardTheme) : Outcome
    }

    /**
     * 导入一主题：槽位未满追加时返回 Applied；槽位已满
     * （MAX_CUSTOM_THEMES）时返回 NeedsOverwriteSlot（调用方弹
     * 选槽对话框，选定后调 [ThemeStore.overwrite]＋[apply]，
     * 与主题设置页既有流程一致）。id 撞已有自定义/内置主题时
     * 先换新 id，原主题原样保留。
     */
    fun import(theme: KeyboardTheme): Outcome {
        val safe = withFreshIdIfTaken(theme)
        return if (ThemeStore.import(safe)) {
            Outcome.Applied(safe)
        } else {
            Outcome.NeedsOverwriteSlot(safe)
        }
    }

    /** id 已被内置或已有自定义主题占用时换一个新自定义 id。 */
    internal fun withFreshIdIfTaken(theme: KeyboardTheme): KeyboardTheme {
        val customIds = KeyboardThemePresets.customThemes.map { it.id }.toSet()
        val builtinIds = KeyboardThemePresets.ALL
            .filter { it !in KeyboardThemePresets.customThemes }
            .map { it.id }.toSet()
        if (theme.id !in customIds && theme.id !in builtinIds) return theme
        var fresh: String
        do {
            fresh = "custom_" + java.util.UUID.randomUUID().toString().take(8)
        } while (fresh in customIds || fresh in builtinIds)
        return theme.copy(id = fresh)
    }

    /** 与主题设置页 finishImport 相同的生效：只设主题 id，深浅由颜色模式三项决定
     *（跟随系统下槽位对外的固定主题保持原样，见 KeyboardColors.effectiveBuiltinThemeId）。
     * M-A3：单槽写法推广——当前模式把主题 id 同步写进对应槽位
     * （KeyboardManager.Keyboard.resolveSingleThemeActivation，与
     * activateSceneryTheme / activateMonetTheme 同口径）；跟随系统模式下
     * 单槽本身即生效，不多写。返回三槽写回值，调用方同步本地 state。
     * M-A7：apply 各口统一清包家族（QR 导入与选槽覆盖同走本函数），不留
     * 包 + 内置双生效。 */
    fun apply(
        context: Context,
        theme: KeyboardTheme,
    ): KeyboardManager.Keyboard.SingleThemeActivation {
        SkinLibraryPrefs.setActivePackFamily(context, null)
        val lightThemeId = KeyboardManager.Keyboard.getLightThemeId(context)
        val darkThemeId = KeyboardManager.Keyboard.getDarkThemeId(context)
        val activation = KeyboardManager.Keyboard.resolveSingleThemeActivation(
            SkinLibraryPrefs.getColorMode(context),
            theme.id,
            lightThemeId,
            darkThemeId,
        )
        KeyboardManager.Keyboard.setThemeId(context, activation.themeId)
        if (activation.lightThemeId != lightThemeId) {
            KeyboardManager.Keyboard.setLightThemeId(context, activation.lightThemeId)
        }
        if (activation.darkThemeId != darkThemeId) {
            KeyboardManager.Keyboard.setDarkThemeId(context, activation.darkThemeId)
        }
        return activation
    }
}
