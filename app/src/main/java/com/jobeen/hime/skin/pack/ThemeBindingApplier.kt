// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.pack

import android.content.Context
import androidx.core.content.edit
import com.jobeen.hime.base.feedback.InputFeedbacks
import com.jobeen.hime.data.keyboard.theme.BoundThemeOverrides
import com.jobeen.hime.data.keyboard.theme.FontChoice
import com.jobeen.hime.data.keyboard.theme.FontRole
import com.jobeen.hime.data.keyboard.theme.GlobalFonts
import com.jobeen.hime.data.manager.KeyboardManager
import com.jobeen.hime.base.log.DiagLog
import com.jobeen.hime.skin.icon.IconThemeManager
import com.jobeen.hime.skin.icon.IconThemeStore
import com.jobeen.hime.skin.library.SkinLibraryPrefs
import com.jobeen.hime.skin.runtime.SkinColorMode

/**
 * 主题绑定应用器（§3.2-9，皮肤第一批 A 改覆盖不改写）：
 *
 * - 切到带绑定主题：绑定五项只写覆盖层 [BoundThemeOverrides]，
 *   用户全局选择（字体 8 角色／图标主题／自创布局／音效）原样
 *   不动；各渲染入口读生效值＝绑定覆盖＞用户选择。
 * - 换回（切无绑定／未知家族／清家族）：清覆盖层，用户选择
 *   （含绑定期内用户改的）即刻生效，无需快照恢复。
 * - 绑 A 切绑 B：覆盖层整层替换，A 不残留。
 * - 旧快照（覆盖语义前版本写入）首次切换时一次性恢复并清除，
 *   之后不再写快照。
 *
 * 对照来源仓 D 源码：ThemeManager.syncBoundResources 只同步
 * 覆盖（图标 boundThemeOverrideName、字体集 boundFontSetName），
 * 用户所选另存不改写；布局／音效 D 只有字段未应用，Hime 五项
 * 全覆盖。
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
        // 只清 snapshot.*（三修）：旧口径整文件 clear() 会连
        // override.* 绑定覆盖层一起抹掉且不自愈。
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            remove(KEY_FAMILY); remove(KEY_ICON_THEME_ID)
            remove(KEY_ICON_THEME_NAME); remove(KEY_LAYOUT_ID)
            remove(KEY_SOUND_ENABLED); remove(KEY_SOUND_VOLUME)
            remove(KEY_CUSTOM_SOUND_ENABLED); remove(KEY_CUSTOM_SOUND_PATH)
            FontRole.entries.forEach { remove(fontKey(it)) }
        }
    }

    /**
     * 应用绑定到覆盖层（只覆盖绑定写明的字段，用户全局不动）：
     * - 字体／字体集：覆盖串落层，生效解析见 GlobalFonts；
     * - 图标：包找得到时全文存入图标主题库（只存文件、不记用户
     *   活动名），覆盖层记包 id＋主题名；包找不到时覆盖层记原
     *   值（名字按名加载、找不到回默认图标，不打回用户主题）；
     *   空串＝无图标绑定（不写覆盖，用户选择生效）；
     * - 布局：覆盖 id，空串＝绑「不用自创布局」；
     * - 音效：只覆盖 enabled／volume／customSoundPath／音效集名
     *   写明的项。
     */
    fun applyBinding(
        context: Context,
        familyId: String,
        binding: ThemeBinding,
        iconPackOf: (String) -> IconThemePack?,
        iconThemeBytesOf: (IconThemePack) -> ByteArray? = { pack ->
            runCatching {
                context.assets.open(pack.assetPath).use { it.readBytes() }
            }.getOrNull()
        },
    ) {
        var iconId: String? = null
        var iconName: String? = null
        binding.iconThemeId?.let { id ->
            if (id.isBlank()) {
                // 空串绑定＝无图标绑定（三修）：不写空串覆盖，
                // 用户显式选择照常生效。
                iconId = null
                iconName = null
            } else {
                val pack = iconPackOf(id)
                val full = pack?.let { p ->
                    iconThemeBytesOf(p)?.let { IconThemeParser.parseFullTheme(it) }
                }
                if (pack != null && full != null) {
                    // 全文只存库不记活动名：用户活动名不被绑定改写，
                    // 渲染侧按覆盖名加载全文（工具栏覆盖不为空）。
                    IconThemeStore.save(context, full)
                    IconThemeStore.recordBundledHash(context, full)
                    iconId = pack.iconThemeId
                    iconName = full.name
                } else {
                    if (pack != null) {
                        DiagLog.w(
                            "theme-binding", "icon_pack_full_theme_unreadable",
                            mapOf("id" to id),
                        )
                    } else {
                        DiagLog.w(
                            "theme-binding", "icon_pack_not_found",
                            mapOf("id" to id),
                        )
                    }
                    iconId = id
                    iconName = id.removePrefix("icon:")
                }
            }
        }
        BoundThemeOverrides.set(
            context,
            BoundThemeOverrides.Overrides(
                familyId = familyId,
                font = binding.font?.let { FontChoice.store(it) },
                fontSet = binding.fontSet,
                iconThemeId = iconId,
                iconThemeName = iconName,
                layoutId = binding.layoutId,
                soundSet = binding.sound?.setName,
                soundEnabled = binding.sound?.enabled,
                soundVolume = binding.sound?.volume,
                customSoundEnabled =
                    if (binding.sound?.customSoundPath != null) true else null,
                customSoundPath = binding.sound?.customSoundPath,
            ),
        )
        // 主题优先、切主题全跟变（Lee 2026-12-15）：切主题一律清
        // 显式自选标志——带绑定时绑定图标胜出，无图标绑定时也不
        // 留旧手动图标跨主题残留（复测 B）；自选主题本体保留。
        IconThemeStore.setManualSelection(context, false)
        IconThemeManager.invalidate()
        SkinLibraryPrefs.bumpIconThemeRevision(context)
        GlobalFonts.clearCaches()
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
     * 逐动作音与三档音共用一张已加载文件表；切走主题时一并清除。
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
            InputFeedbacks.installSkinSounds(context, install.files, install.tiers, install.actions)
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
     * 绑定重同步（三修，对照来源仓 D 启动扫描后 syncThemeBinding）：
     * 启动与同家族重选时按当前生效家族核对覆盖层——覆盖层丢失
     * （family 键不在）或与生效家族脱节时按绑定重应用；无家族而
     * 覆盖残留时清除；覆盖层与家族一致时核对绑定内容。主题
     * 优先：用户自选不清绑定覆盖（只存待恢复值），本函数不
     * 因自选改动覆盖层；旧版显式清图标留下的空图标键状态
     * 本体逻辑不变，切主题整层重应用时恢复绑定。
     * 查找失败保留现状。返回是否改动了覆盖层。
     */
    fun resyncCurrentBinding(
        context: Context,
        bindingOf: (String) -> ThemeBinding?,
        iconPackOf: (String) -> IconThemePack?,
        iconThemeBytesOf: ((IconThemePack) -> ByteArray?)? = null,
        // 同家族重选（用户当场再选同一皮肤）须清手动图标回绑定；
        // 启动重同步不清（手动选择跨重启保留）。
        clearManualIcon: Boolean = false,
    ): Boolean {
        val familyId = SkinLibraryPrefs.getActivePackFamily(context)
        val overrideFamily = BoundThemeOverrides.familyId(context)
        if (familyId == null) {
            if (overrideFamily == null) return false
            BoundThemeOverrides.clear(context)
            IconThemeManager.invalidate()
            SkinLibraryPrefs.bumpIconThemeRevision(context)
            GlobalFonts.clearCaches()
            return true
        }
        if (overrideFamily == familyId) {
            // 层在且同家族：自愈空串图标覆盖；再核图标覆盖内容
            // 与当前绑定一致且文件可加载（四修，来源仓每次现算
            // 的等价自愈）：绑定目标已删/损坏/升级变更时重应用。
            // 图标两键为 null（无图标绑定或旧版显式清的残留）
            // 不在此压回，切主题整层重应用时恢复。
            if (BoundThemeOverrides.healBlankIconOverride(context)) return true
            val boundId = BoundThemeOverrides.iconThemeId(context)
                ?: return false
            val binding = runCatching { bindingOf(familyId) }.getOrNull()
                ?: return false
            val expectedId = binding.iconThemeId?.takeIf { it.isNotBlank() }
                ?: return false
            val boundName = BoundThemeOverrides.iconThemeName(context)
            val loadable = boundName != null && runCatching {
                com.jobeen.hime.skin.icon.IconThemeStore.load(context, boundName)
            }.getOrNull() != null
            if (boundId == expectedId && loadable) {
                if (clearManualIcon &&
                    com.jobeen.hime.skin.icon.IconThemeStore.hasManualSelection(context)
                ) {
                    com.jobeen.hime.skin.icon.IconThemeStore
                        .setManualSelection(context, false)
                    IconThemeManager.invalidate()
                    SkinLibraryPrefs.bumpIconThemeRevision(context)
                    return true
                }
                return false
            }
            return runCatching {
                if (iconThemeBytesOf != null) {
                    applyBinding(context, familyId, binding, iconPackOf, iconThemeBytesOf)
                } else {
                    applyBinding(context, familyId, binding, iconPackOf)
                }
                true
            }.onFailure {
                DiagLog.w(
                    "theme-binding", "binding_resync_failed",
                    mapOf("error" to (it.message ?: "?")),
                )
            }.getOrDefault(false)
        }
        val binding = runCatching { bindingOf(familyId) }.onFailure {
            DiagLog.w(
                "theme-binding", "binding_resync_lookup_failed",
                mapOf("error" to (it.message ?: "?")),
            )
        }.getOrElse { return false }
        if (binding == null || binding.isEmpty) {
            if (overrideFamily == null) return false
            BoundThemeOverrides.clear(context)
            IconThemeManager.invalidate()
            SkinLibraryPrefs.bumpIconThemeRevision(context)
            GlobalFonts.clearCaches()
            return true
        }
        return runCatching {
            if (iconThemeBytesOf != null) {
                applyBinding(context, familyId, binding, iconPackOf, iconThemeBytesOf)
            } else {
                applyBinding(context, familyId, binding, iconPackOf)
            }
            true
        }.onFailure {
            DiagLog.w(
                "theme-binding", "binding_resync_failed",
                mapOf("error" to (it.message ?: "?")),
            )
        }.getOrDefault(false)
    }

    /**
     * 主题切换入口（由 [SkinLibraryPrefs.setActivePackFamily] 在值
     * 真正变化后调）：旧快照一次性恢复清除；新家族无绑定／未知时
     * 清覆盖层回用户选择；有绑定时整层替换覆盖。失败隔离：旧快照
     * 恢复失败中止（不把新覆盖盖在未恢复的全局上）；应用失败记
     * 日志并清覆盖（回用户选择的安全态）。
     */
    fun onThemeSwitch(
        context: Context,
        newFamilyId: String?,
        bindingOf: (String) -> ThemeBinding?,
        iconPackOf: (String) -> IconThemePack?,
        iconThemeBytesOf: ((IconThemePack) -> ByteArray?)? = null,
    ) {
        val migrated = runCatching {
            loadSnapshot(context)?.let { (_, snapshot) ->
                restoreSnapshot(context, snapshot)
                clearSnapshot(context)
            }
        }.onFailure {
            DiagLog.w("theme-binding", "restore_snapshot_failed", mapOf("error" to (it.message ?: "?")))
        }
        if (migrated.isFailure) return
        // 查找失败（包未加载等）不是「无绑定」（三修）：保留已有
        // 覆盖层，不清；下次启动/重选重同步自愈。
        var lookupFailed = false
        val binding = if (newFamilyId == null) {
            null
        } else {
            runCatching { bindingOf(newFamilyId) }.onFailure {
                lookupFailed = true
                DiagLog.w("theme-binding", "binding_lookup_failed", mapOf("error" to (it.message ?: "?")))
            }.getOrNull()
        }
        if (lookupFailed) return
        if (newFamilyId == null || binding == null || binding.isEmpty) {
            // 切无绑定主题清手动残留（切主题全跟变，复测 B）。
            val hadManual =
                com.jobeen.hime.skin.icon.IconThemeStore.hasManualSelection(context)
            if (hadManual) {
                com.jobeen.hime.skin.icon.IconThemeStore.setManualSelection(context, false)
            }
            if (BoundThemeOverrides.hasAny(context) || hadManual) {
                BoundThemeOverrides.clear(context)
                IconThemeManager.invalidate()
                SkinLibraryPrefs.bumpIconThemeRevision(context)
                GlobalFonts.clearCaches()
            }
            return
        }
        runCatching {
            if (iconThemeBytesOf != null) {
                applyBinding(context, newFamilyId, binding, iconPackOf, iconThemeBytesOf)
            } else {
                applyBinding(context, newFamilyId, binding, iconPackOf)
            }
        }.onFailure {
            DiagLog.w("theme-binding", "apply_binding_failed", mapOf("error" to (it.message ?: "?")))
            runCatching { BoundThemeOverrides.clear(context) }
        }
    }
}
