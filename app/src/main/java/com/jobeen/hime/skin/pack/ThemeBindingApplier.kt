// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.pack

import android.content.Context
import androidx.core.content.edit
import com.jobeen.hime.base.feedback.InputFeedbacks
import com.jobeen.hime.data.keyboard.theme.FontChoice
import com.jobeen.hime.data.keyboard.theme.FontRole
import com.jobeen.hime.data.keyboard.theme.GlobalFonts
import com.jobeen.hime.data.manager.KeyboardManager
import com.jobeen.hime.skin.diag.DiagLog
import com.jobeen.hime.skin.icon.IconThemeManager
import com.jobeen.hime.skin.icon.IconThemeStore
import com.jobeen.hime.skin.library.SkinLibraryPrefs
import com.jobeen.hime.skin.runtime.SkinColorMode

/**
 * 主题绑定应用器（§3.2-9）：切主题时应用绑定，换回时恢复用户全局选择。
 *
 * 语义（与“皮肤值＞用户全局＞系统默认”分层衔接）：
 * - 绑定不碰解析分层本身（[GlobalFonts.typefaceFor] 等的皮肤＞全局＞
 *   默认链原样不动）；绑定只在切主题这一刻写用户全局选择，之后各
 *   渲染入口照常按分层读全局值；
 * - 切到带绑定的主题：先把当前用户全局选择存进快照（偏好文件
 *   `theme_binding`），再按绑定覆盖四项（只覆盖绑定写明的字段）；
 * - 换回（切到无绑定主题／切到未知家族／清掉包家族）：先把快照
 *   恢复回用户全局，再清快照；绑 A 切绑 B 时同样先恢复再对 B
 *   重新快照＋应用，A 的绑定不残留；
 * - 无快照时切无绑定主题：什么都不做。
 *
 * 已知口径（快照语义固有）：绑定生效期间用户手动改的全局选择，
 * 换回时会被快照里的切前值覆盖——改动发生在绑定期内，恢复以切前
 * 保存的为准。
 */
object ThemeBindingApplier {

    /** 绑定快照偏好文件（只存切换前的用户全局选择，不存包内容）。 */
    const val PREFS_NAME = "theme_binding"

    private const val KEY_FAMILY = "snapshot.family"
    private const val KEY_ICON_THEME_ID = "snapshot.icon_theme_id"
    private const val KEY_ICON_THEME_NAME = "snapshot.icon_theme_name"
    private const val KEY_LAYOUT_ID = "snapshot.layout_id"
    private const val KEY_SOUND_ENABLED = "snapshot.sound_enabled"
    private const val KEY_SOUND_VOLUME = "snapshot.sound_volume"
    private const val KEY_CUSTOM_SOUND_ENABLED = "snapshot.custom_sound_enabled"
    private const val KEY_CUSTOM_SOUND_PATH = "snapshot.custom_sound_path"

    private fun fontKey(role: FontRole): String = "snapshot.font.${role.stored}"

    /** 切主题前保存的用户全局选择（四项全量）。 */
    data class UserGlobalSnapshot(
        val fonts: Map<FontRole, FontChoice>,
        val iconThemeId: String?,
        val iconThemeName: String?,
        val layoutId: String,
        val soundEnabled: Boolean,
        val soundVolume: Int,
        val customSoundEnabled: Boolean,
        val customSoundPath: String,
    )

    /** 读当前用户全局选择（四项全量；字体 8 角色逐个读）。 */
    fun snapshotOf(context: Context): UserGlobalSnapshot = UserGlobalSnapshot(
        fonts = GlobalFonts.getAllChoices(context),
        iconThemeId = SkinLibraryPrefs.getActiveIconTheme(context),
        iconThemeName = IconThemeStore.getActiveName(context),
        layoutId = KeyboardManager.Keyboard.getActiveCustomLayoutId(context),
        soundEnabled = KeyboardManager.Keyboard.Feedback.getSoundEnabled(context),
        soundVolume = KeyboardManager.Keyboard.Feedback.getSoundVolume(context),
        customSoundEnabled = KeyboardManager.Keyboard.Feedback.isCustomSoundEnabled(context),
        customSoundPath = KeyboardManager.Keyboard.Feedback.getCustomSoundPath(context),
    )

    /** 存快照（familyId＝绑定的来源家族；无快照时 family 键不存在）。 */
    fun saveSnapshot(context: Context, familyId: String, snapshot: UserGlobalSnapshot) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putString(KEY_FAMILY, familyId)
            snapshot.fonts.forEach { (role, choice) ->
                putString(fontKey(role), FontChoice.store(choice))
            }
            if (snapshot.iconThemeId == null) remove(KEY_ICON_THEME_ID)
            else putString(KEY_ICON_THEME_ID, snapshot.iconThemeId)
            if (snapshot.iconThemeName == null) remove(KEY_ICON_THEME_NAME)
            else putString(KEY_ICON_THEME_NAME, snapshot.iconThemeName)
            putString(KEY_LAYOUT_ID, snapshot.layoutId)
            putBoolean(KEY_SOUND_ENABLED, snapshot.soundEnabled)
            putInt(KEY_SOUND_VOLUME, snapshot.soundVolume)
            putBoolean(KEY_CUSTOM_SOUND_ENABLED, snapshot.customSoundEnabled)
            putString(KEY_CUSTOM_SOUND_PATH, snapshot.customSoundPath)
        }
    }

    /** 读快照：familyId to 快照；无快照返回 null。 */
    fun loadSnapshot(context: Context): Pair<String, UserGlobalSnapshot>? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val familyId = prefs.getString(KEY_FAMILY, null) ?: return null
        val fonts = FontRole.entries.associateWith { role ->
            FontChoice.parse(prefs.getString(fontKey(role), null))
        }
        return familyId to UserGlobalSnapshot(
            fonts = fonts,
            iconThemeId = prefs.getString(KEY_ICON_THEME_ID, null),
            iconThemeName = prefs.getString(KEY_ICON_THEME_NAME, null),
            layoutId = prefs.getString(KEY_LAYOUT_ID, "") ?: "",
            soundEnabled = prefs.getBoolean(KEY_SOUND_ENABLED, true),
            soundVolume = prefs.getInt(KEY_SOUND_VOLUME, 100),
            customSoundEnabled = prefs.getBoolean(KEY_CUSTOM_SOUND_ENABLED, false),
            customSoundPath = prefs.getString(KEY_CUSTOM_SOUND_PATH, "") ?: "",
        )
    }

    fun clearSnapshot(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit { clear() }
    }

    /**
     * 应用绑定（只覆盖绑定写明的字段）：
     * - 字体：全 8 角色写同一选择；
     * - 图标：包找得到时按主题页同款口径应用（建编辑器侧主题＋记包
     *   链接 id）；包找不到时只记包链接 id，不动渲染侧活动名（未知包
     *   不把工具栏图标打回默认）；空串＝清掉图标主题；
     * - 布局：自创布局 id，空串＝不用自创布局；
     * - 音效：只覆盖 enabled／volume／customSoundPath 写明的项。
     */
    fun applyBinding(
        context: Context,
        binding: ThemeBinding,
        iconPackOf: (String) -> IconThemePack?,
        iconThemeBytesOf: (IconThemePack) -> ByteArray? = { pack ->
            runCatching {
                context.assets.open(pack.assetPath).use { it.readBytes() }
            }.getOrNull()
        },
    ) {
        binding.font?.let { GlobalFonts.setAllChoices(context, it) }
        binding.iconThemeId?.let { id ->
            if (id.isBlank()) {
                SkinLibraryPrefs.setActiveIconTheme(context, null)
                IconThemeStore.setActiveName(context, null)
                IconThemeManager.invalidate()
                SkinLibraryPrefs.bumpIconThemeRevision(context)
            } else {
                val pack = iconPackOf(id)
                // 全文应用：图标映射必须原样带入（与主题页选中同口径）。
                // 只带名称／作者／版本的空主题落盘会覆盖已保存的全文，
                // 工具栏覆盖随之变空、图标主题等于没生效；全文读不到
                // 时只记包 id、不动已保存主题，不拿空主题冒充应用成功。
                val full = pack?.let { p ->
                    iconThemeBytesOf(p)?.let { IconThemeParser.parseFullTheme(it) }
                }
                if (pack != null && full != null) {
                    IconThemeManager.applyTheme(context, full)
                    SkinLibraryPrefs.setActiveIconTheme(context, id)
                } else {
                    if (pack != null) {
                        DiagLog.w(
                            "theme-binding", "icon_pack_full_theme_unreadable",
                            mapOf("id" to id),
                        )
                    }
                    SkinLibraryPrefs.setActiveIconTheme(context, id)
                    if (pack == null) {
                        DiagLog.w(
                            "theme-binding", "icon_pack_not_found",
                            mapOf("id" to id),
                        )
                    }
                }
            }
        }
        binding.layoutId?.let {
            KeyboardManager.Keyboard.setActiveCustomLayoutId(context, it.ifBlank { null })
        }
        binding.sound?.let { sound ->
            sound.enabled?.let {
                KeyboardManager.Keyboard.Feedback.setSoundEnabled(context, it)
            }
            sound.volume?.let {
                KeyboardManager.Keyboard.Feedback.setSoundVolume(context, it)
            }
            sound.customSoundPath?.let {
                KeyboardManager.Keyboard.Feedback.setCustomSoundEnabled(context, true)
                KeyboardManager.Keyboard.Feedback.setCustomSoundPath(context, it)
            }
        }
    }

    /** 把快照恢复回用户全局选择（四项全量写回）。 */
    fun restoreSnapshot(context: Context, snapshot: UserGlobalSnapshot) {
        GlobalFonts.setChoices(context, snapshot.fonts)
        SkinLibraryPrefs.setActiveIconTheme(context, snapshot.iconThemeId)
        IconThemeStore.setActiveName(context, snapshot.iconThemeName)
        IconThemeManager.invalidate()
        SkinLibraryPrefs.bumpIconThemeRevision(context)
        KeyboardManager.Keyboard.setActiveCustomLayoutId(
            context, snapshot.layoutId.ifBlank { null },
        )
        KeyboardManager.Keyboard.Feedback.setSoundEnabled(context, snapshot.soundEnabled)
        KeyboardManager.Keyboard.Feedback.setSoundVolume(context, snapshot.soundVolume)
        KeyboardManager.Keyboard.Feedback.setCustomSoundEnabled(
            context, snapshot.customSoundEnabled,
        )
        KeyboardManager.Keyboard.Feedback.setCustomSoundPath(context, snapshot.customSoundPath)
    }

    /**
     * M-Y1：主题按键音安装（由 [SkinLibraryPrefs.setActivePackFamily]
     * 在绑定切换后调、由启动流程在包加载后对已生效家族调）：
     * 有音的家族按深浅装变体音；无家族／家族无音／文件缺失时卸载旧音
     * （不留 stale 注册表——切走有音主题后旧音不再响）。
     * `actions[]` 逐动作音（space/enter 专属音）随后补，不与主链路同 PR。
     */
    fun installThemeKeySounds(context: Context, familyId: String?) {
        // M-Y1：按键音安装是切主题的附带动作，失败（无深浅信息／包未加载／
        // 音频子系统不可用）不得炸掉调用方（setActivePackFamily／启动流程）：
        // 失败即卸载旧音（安全态：不留 stale 注册表），只记一条诊断日志。
        runCatching {
            if (familyId == null) {
                InputFeedbacks.clearSkinSounds()
                return
            }
            val install = ThemePackStore.keySoundInstallForFamily(
                context, familyId, SkinColorMode.isDark(context),
            )
            if (install == null) {
                InputFeedbacks.clearSkinSounds()
                return
            }
            InputFeedbacks.installSkinSounds(context, install.second, install.first)
        }.onFailure { e ->
            runCatching { InputFeedbacks.clearSkinSounds() }
            DiagLog.w(
                "theme-key-sound",
                "install_failed",
                mapOf("error" to (e.message ?: e.javaClass.simpleName)),
            )
        }
    }

    /**
     * 主题切换入口（由 [SkinLibraryPrefs.setActivePackFamily] 在值
     * 真正变化后调）：有快照先恢复再清；新家族无绑定／未知时到此为止；
     * 有绑定时重新快照当前（已恢复的）用户全局再应用。
     */
    /**
     * m18：三段各包一层失败隔离——此前恢复→存快照→应用全程无 try/catch，
     * 中途抛错即留半应用态。恢复失败时中止（不把新绑定盖在未恢复的
     * 全局选择上）；存快照失败时中止（无快照就应用，日后无法恢复）；
     * 应用失败时记日志（已应用部分无法回滚，但快照在，下次切换可恢复）。
     */
    fun onThemeSwitch(
        context: Context,
        newFamilyId: String?,
        bindingOf: (String) -> ThemeBinding?,
        iconPackOf: (String) -> IconThemePack?,
        iconThemeBytesOf: ((IconThemePack) -> ByteArray?)? = null,
    ) {
        val restored = runCatching {
            loadSnapshot(context)?.let { (_, snapshot) ->
                restoreSnapshot(context, snapshot)
                clearSnapshot(context)
            }
        }.onFailure {
            DiagLog.w("theme-binding", "restore_snapshot_failed", mapOf("error" to (it.message ?: "?")))
        }
        if (restored.isFailure) return
        if (newFamilyId == null) return
        val binding = runCatching { bindingOf(newFamilyId) }.onFailure {
            DiagLog.w("theme-binding", "binding_lookup_failed", mapOf("error" to (it.message ?: "?")))
        }.getOrNull() ?: return
        if (binding.isEmpty) return
        val saved = runCatching {
            saveSnapshot(context, newFamilyId, snapshotOf(context))
        }.onFailure {
            DiagLog.w("theme-binding", "save_snapshot_failed", mapOf("error" to (it.message ?: "?")))
        }
        if (saved.isFailure) return
        runCatching {
            if (iconThemeBytesOf != null) {
                applyBinding(context, binding, iconPackOf, iconThemeBytesOf)
            } else {
                applyBinding(context, binding, iconPackOf)
            }
        }.onFailure {
            DiagLog.w("theme-binding", "apply_binding_failed", mapOf("error" to (it.message ?: "?")))
        }
    }
}
