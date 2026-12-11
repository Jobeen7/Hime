package com.jobeen.hime.data.keyboard.theme

import android.content.Context
import com.jobeen.hime.data.ThemeStore
import com.jobeen.hime.data.manager.KeyboardManager
import com.jobeen.hime.skin.library.SkinLibraryPrefs

/**
 * 旧主题导入的共享判定（主题设置页顶栏扫码与库页扫码共用，
 * 2026-10-28 库页扫码按前缀分流后抽出；判定与落盘逻辑与
 * 主题设置页既有 importTheme 相同，不得另写一套）：
 * 同 id 覆盖、槽位未满导入、槽位已满且新 id → 需选槽覆盖。
 * 本对象只做判定＋落盘＋生效偏好，不弹任何 UI；满槽时的
 * 选槽对话框由调用方（各页）自行呈现；不记输入/候选内容。
 */
object ThemeImport {
    sealed interface Outcome {
        data class Applied(val theme: KeyboardTheme) : Outcome
        data class NeedsOverwriteSlot(val theme: KeyboardTheme) : Outcome
    }

    /**
     * 导入一主题：同 id 原位替换、槽位未满追加时返回 Applied；
     * 槽位已满（MAX_CUSTOM_THEMES）且为新 id 时返回
     * NeedsOverwriteSlot（调用方弹选槽对话框，选定后调
     * [ThemeStore.overwrite]＋[apply]，与主题设置页既有流程一致）。
     */
    fun import(theme: KeyboardTheme): Outcome =
        if (ThemeStore.import(theme)) Outcome.Applied(theme) else Outcome.NeedsOverwriteSlot(theme)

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
