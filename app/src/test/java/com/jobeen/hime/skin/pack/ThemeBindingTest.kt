// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.pack

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import com.jobeen.hime.base.util.JsonUtil
import com.jobeen.hime.data.keyboard.theme.FontChoice
import com.jobeen.hime.data.keyboard.theme.FontRole
import com.jobeen.hime.data.keyboard.theme.GlobalFonts
import com.jobeen.hime.data.manager.KeyboardManager
import com.jobeen.hime.skin.icon.IconThemeManager
import com.jobeen.hime.skin.icon.IconThemeStore
import com.jobeen.hime.skin.icon.toolbarOverridesOf
import com.jobeen.hime.skin.library.SkinLibraryPrefs
import com.jobeen.hime.testsupport.FakePrefs
import com.jobeen.hime.testsupport.tempDir
import java.io.File
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 主题绑定（§3.2-9）：
 * - 解析：主题包新增 4 个可选绑定字段（字体／图标／布局／音效），
 *   缺失＝无绑定，类型错误＝整包解析失败（诚实报错，不静默丢弃）；
 * - 应用：切主题时应用绑定，换回（切走／切无绑定主题／切未知家族）
 *   时恢复切换前保存的用户全局选择。
 *
 * 测试未跑（本机内存不足，待 CI staging 验证），见报告。
 */
class ThemeBindingTest {

    // ---- 解析：构造最小合法包 JSON ----

    private fun packJson(vararg extra: String): JsonObject {
        val colors = ThemePackParser.REQUIRED_COLOR_ROLES
            .joinToString(",") { "\"$it\": -1" }
        val extraJson = if (extra.isEmpty()) "" else "," + extra.joinToString(",")
        val text = """{"name":"Test Pack","isDark":false,"version":"1",$colors$extraJson}"""
        return JsonUtil.lenient.parseToJsonElement(text).jsonObject
    }

    private fun parse(vararg extra: String): ThemePackResult =
        ThemePackParser.parseObject(packJson(*extra), "pack:test", "skin/bundled/themes/Test.json")

    private fun okPack(vararg extra: String): ThemePack {
        val result = parse(*extra)
        assertTrue("expected Ok, got $result", result is ThemePackResult.Ok)
        return (result as ThemePackResult.Ok).pack
    }

    @Test fun parsesAllFourBindings() {
        val pack = okPack(
            """"bindFont": "serif"""",
            """"bindIconTheme": "icon:wuti"""",
            """"bindLayout": "custom-bound"""",
            """"bindSound": {"enabled": false, "volume": 60, "customSoundPath": "/bound/pop.ogg"}""",
        )
        assertEquals(FontChoice.System("serif"), pack.binding.font)
        assertEquals("icon:wuti", pack.binding.iconThemeId)
        assertEquals("custom-bound", pack.binding.layoutId)
        assertEquals(false, pack.binding.sound?.enabled)
        assertEquals(60, pack.binding.sound?.volume)
        assertEquals("/bound/pop.ogg", pack.binding.sound?.customSoundPath)
        assertFalse(pack.binding.isEmpty)
    }

    @Test fun missingBindingsIsEmpty() {
        val pack = okPack()
        assertTrue(pack.binding.isEmpty)
        assertNull(pack.binding.font)
        assertNull(pack.binding.iconThemeId)
        assertNull(pack.binding.layoutId)
        assertNull(pack.binding.sound)
    }

    @Test fun invalidBindFontTypeFails() {
        val result = parse(""""bindFont": 7""")
        assertTrue("expected Failed, got $result", result is ThemePackResult.Failed)
        assertEquals("invalid_binding_font", (result as ThemePackResult.Failed).reason)
    }

    @Test fun invalidBindIconThemeTypeFails() {
        val result = parse(""""bindIconTheme": true""")
        assertTrue("expected Failed, got $result", result is ThemePackResult.Failed)
        assertEquals("invalid_binding_icon_theme", (result as ThemePackResult.Failed).reason)
    }

    @Test fun invalidBindLayoutTypeFails() {
        val result = parse(""""bindLayout": 3""")
        assertTrue("expected Failed, got $result", result is ThemePackResult.Failed)
        assertEquals("invalid_binding_layout", (result as ThemePackResult.Failed).reason)
    }

    @Test fun invalidBindSoundTypeFails() {
        val result = parse(""""bindSound": "loud"""")
        assertTrue("expected Failed, got $result", result is ThemePackResult.Failed)
        assertEquals("invalid_binding_sound", (result as ThemePackResult.Failed).reason)
    }

    @Test fun invalidBindSoundVolumeFails() {
        val over = parse(""""bindSound": {"volume": 101}""")
        assertTrue("expected Failed, got $over", over is ThemePackResult.Failed)
        assertEquals("invalid_binding_sound", (over as ThemePackResult.Failed).reason)
        val under = parse(""""bindSound": {"volume": -1}""")
        assertTrue("expected Failed, got $under", under is ThemePackResult.Failed)
        assertEquals("invalid_binding_sound", (under as ThemePackResult.Failed).reason)
    }

    @Test fun invalidBindSoundEnabledTypeFails() {
        val result = parse(""""bindSound": {"enabled": "yes"}""")
        assertTrue("expected Failed, got $result", result is ThemePackResult.Failed)
        assertEquals("invalid_binding_sound", (result as ThemePackResult.Failed).reason)
    }

    @Test fun bindFontFollowParses() {
        val pack = okPack(""""bindFont": "follow"""")
        assertEquals(FontChoice.Follow, pack.binding.font)
        assertFalse(pack.binding.isEmpty)
    }

    @Test fun bindFontBundledParses() {
        val pack = okPack(""""bindFont": "bundled:xiaohonghua"""")
        assertEquals(FontChoice.Bundled("xiaohonghua"), pack.binding.font)
        assertFalse(pack.binding.isEmpty)
    }

    @Test fun bindFontBundledUnknownFallsBackToFollow() {
        // 未知串按既有口径落为跟随，不另立失败码（见 ThemeBindingParser）。
        val pack = okPack(""""bindFont": "bundled:nope"""")
        assertEquals(FontChoice.Follow, pack.binding.font)
        assertFalse(pack.binding.isEmpty)
    }

    @Test fun bindSoundEmptyObjectIsEmpty() {
        val pack = okPack(""""bindSound": {}""")
        assertTrue(pack.binding.isEmpty)
    }

    @Test fun blankBindIconThemeMeansBindNone() {
        val pack = okPack(""""bindIconTheme": """"")
        assertEquals("", pack.binding.iconThemeId)
        assertFalse(pack.binding.isEmpty)
    }

    @Test fun blankBindLayoutMeansBindNone() {
        val pack = okPack(""""bindLayout": """"")
        assertEquals("", pack.binding.layoutId)
        assertFalse(pack.binding.isEmpty)
    }

    // ---- 家族绑定：浅／深变体按字段合并，浅色优先 ----

    private fun packWithBinding(
        name: String,
        isDark: Boolean,
        binding: ThemeBinding,
    ) = ThemePack(
        skinId = "pack:test",
        assetPath = "skin/bundled/themes/Test.json",
        name = name,
        isDark = isDark,
        version = "1",
        colors = emptyMap(),
        backgroundImage = null,
        binding = binding,
    )

    @Test fun familyBindingMergesLightAndDark() {
        val light = packWithBinding(
            "Test Light", false,
            ThemeBinding(
                font = FontChoice.System("serif"),
                iconThemeId = "icon:wuti",
            ),
        )
        val dark = packWithBinding(
            "Test Dark", true,
            ThemeBinding(
                iconThemeId = "icon:sise",
                layoutId = "custom-dark",
                sound = ThemeSoundBinding(volume = 40),
            ),
        )
        val family = groupFamilies(listOf(light, dark)).single()
        // E1 m7：绑定取当前深浅的变体优先——浅色下浅色赢，深色下深色赢
        //（旧测试把“恒浅色优先”锁死，已按修法改）。
        val mergedLight = family.binding(isDark = false)
        assertEquals(FontChoice.System("serif"), mergedLight.font)
        assertEquals("icon:wuti", mergedLight.iconThemeId)
        assertEquals("custom-dark", mergedLight.layoutId)
        assertEquals(40, mergedLight.sound?.volume)
        val mergedDark = family.binding(isDark = true)
        assertEquals(FontChoice.System("serif"), mergedDark.font)
        assertEquals("icon:sise", mergedDark.iconThemeId)
        assertEquals("custom-dark", mergedDark.layoutId)
        assertEquals(40, mergedDark.sound?.volume)
    }

    @Test fun familyBindingSingleVariant() {
        val dark = packWithBinding(
            "Test Dark", true,
            ThemeBinding(layoutId = "custom-dark"),
        )
        val family = groupFamilies(listOf(dark)).single()
        assertEquals("custom-dark", family.binding().layoutId)
        assertNull(family.binding().font)
    }

    // ---- 应用：分名 Fake 偏好 + 临时 filesDir ----
    //
    // 不用共享 FakeContext：它不分偏好名全回同一份，而绑定涉及的
    // skin_library 与 icon_theme 偏好文件里有同名键 active_icon_theme，
    // 必须分文件才与生产一致；filesDir 也须指向临时目录（图标主题落盘用）。
    // FakePrefs 复用共享版，只留本地 FakeContext。

    private class FakeContext(val filesDirFile: File) : ContextWrapper(null) {
        private val prefsByName = mutableMapOf<String, FakePrefs>()
        override fun getApplicationContext(): Context = this
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
            prefsByName.getOrPut(name) { FakePrefs() }
        override fun getFilesDir(): File = filesDirFile
    }

    private val filesDir: File = tempDir("theme-binding-test")
    private val context = FakeContext(filesDir)

    @After
    fun tearDown() {
        IconThemeManager.invalidate()
        GlobalFonts.clearCaches()
        filesDir.deleteRecursively()
    }

    private fun setUserGlobals() {
        GlobalFonts.setChoice(context, FontRole.KEY, FontChoice.System("serif"))
        GlobalFonts.setChoice(context, FontRole.CANDIDATE, FontChoice.System("monospace"))
        SkinLibraryPrefs.setActiveIconTheme(context, "icon:sise")
        IconThemeStore.setActiveName(context, "sise")
        KeyboardManager.Keyboard.setActiveCustomLayoutId(context, "custom-user")
        KeyboardManager.Keyboard.Feedback.setSoundEnabled(context, true)
        KeyboardManager.Keyboard.Feedback.setSoundVolume(context, 90)
        KeyboardManager.Keyboard.Feedback.setCustomSoundEnabled(context, true)
        KeyboardManager.Keyboard.Feedback.setCustomSoundPath(context, "/user/sound.ogg")
    }

    private fun assertUserGlobals() {
        assertEquals(FontChoice.System("serif"), GlobalFonts.getChoice(context, FontRole.KEY))
        assertEquals(FontChoice.System("monospace"), GlobalFonts.getChoice(context, FontRole.CANDIDATE))
        for (role in FontRole.entries) {
            if (role == FontRole.KEY || role == FontRole.CANDIDATE) continue
            assertEquals("role $role", FontChoice.Follow, GlobalFonts.getChoice(context, role))
        }
        assertEquals("icon:sise", SkinLibraryPrefs.getActiveIconTheme(context))
        assertEquals("sise", IconThemeStore.getActiveName(context))
        assertEquals("custom-user", KeyboardManager.Keyboard.getActiveCustomLayoutId(context))
        assertTrue(KeyboardManager.Keyboard.Feedback.getSoundEnabled(context))
        assertEquals(90, KeyboardManager.Keyboard.Feedback.getSoundVolume(context))
        assertTrue(KeyboardManager.Keyboard.Feedback.isCustomSoundEnabled(context))
        assertEquals("/user/sound.ogg", KeyboardManager.Keyboard.Feedback.getCustomSoundPath(context))
    }

    private val boundBinding = ThemeBinding(
        font = FontChoice.System("monospace"),
        iconThemeId = "icon:wuti",
        layoutId = "custom-bound",
        sound = ThemeSoundBinding(volume = 50, customSoundPath = "/bound/pop.ogg"),
    )
    private val wutiPack = IconThemePack(
        iconThemeId = "icon:wuti",
        assetPath = "skin/bundled/icon_themes/wuti.json",
        name = "wuti",
        author = "",
        version = 1,
        iconKeys = emptySet(),
    )

    private fun switchToBound() {
        ThemeBindingApplier.onThemeSwitch(
            context, "fam-a",
            bindingOf = { boundBinding },
            iconPackOf = { wutiPack },
            iconThemeBytesOf = {
                """{"name":"wuti","version":1,"icons":{
                  "toolbar.clipboard":"<svg viewBox='0 0 32 32'></svg>",
                  "toolbar.undo":"<svg viewBox='0 0 32 32'></svg>"}}"""
                    .toByteArray()
            },
        )
    }

    @Test fun switchToBoundThemeAppliesBindingsAndSnapshotsGlobals() {
        setUserGlobals()
        switchToBound()
        for (role in FontRole.entries) {
            assertEquals("role $role", FontChoice.System("monospace"), GlobalFonts.getChoice(context, role))
        }
        assertEquals("icon:wuti", SkinLibraryPrefs.getActiveIconTheme(context))
        assertEquals("wuti", IconThemeStore.getActiveName(context))
        assertEquals("custom-bound", KeyboardManager.Keyboard.getActiveCustomLayoutId(context))
        assertTrue(KeyboardManager.Keyboard.Feedback.getSoundEnabled(context))
        assertEquals(50, KeyboardManager.Keyboard.Feedback.getSoundVolume(context))
        assertTrue(KeyboardManager.Keyboard.Feedback.isCustomSoundEnabled(context))
        assertEquals("/bound/pop.ogg", KeyboardManager.Keyboard.Feedback.getCustomSoundPath(context))
        val snapshot = ThemeBindingApplier.loadSnapshot(context)
        assertEquals("fam-a", snapshot?.first)
        assertEquals(FontChoice.System("serif"), snapshot?.second?.fonts?.get(FontRole.KEY))
    }

    @Test fun switchToBoundThemeAppliesFullIconThemeToToolbar() {
        setUserGlobals()
        switchToBound()
        // 绑定应用必须带图标映射全文：只带名称的空主题落盘后
        // 工具栏覆盖为空，图标主题等于没生效。
        val applied = IconThemeManager.activeTheme(context)
        assertTrue("bound icon theme must carry icons", applied.icons.isNotEmpty())
        assertTrue(toolbarOverridesOf(applied).isNotEmpty())
    }

    @Test fun applyAndClearIconThemeBumpRevision() {
        // 编辑器自建主题等不写包 id 的路径靠代次通知已建键盘刷新。
        val before = SkinLibraryPrefs.getIconThemeRevision(context)
        IconThemeManager.applyTheme(
            context,
            com.jobeen.hime.skin.icon.HimeIconTheme(
                name = "custom",
                icons = mapOf("toolbar.clipboard" to "<svg viewBox='0 0 32 32'></svg>"),
            ),
        )
        assertEquals(before + 1, SkinLibraryPrefs.getIconThemeRevision(context))
        IconThemeManager.clearActive(context)
        assertEquals(before + 2, SkinLibraryPrefs.getIconThemeRevision(context))
    }

    @Test fun switchBackRestoresUserGlobals() {
        setUserGlobals()
        switchToBound()
        ThemeBindingApplier.onThemeSwitch(
            context, null,
            bindingOf = { null },
            iconPackOf = { null },
        )
        assertUserGlobals()
        assertNull(ThemeBindingApplier.loadSnapshot(context))
    }

    @Test fun switchToBundledFontThemeAppliesAndRestores() {
        setUserGlobals()
        val binding = ThemeBinding(font = FontChoice.Bundled("fengchuihe"))
        ThemeBindingApplier.onThemeSwitch(
            context, "fam-font",
            bindingOf = { binding },
            iconPackOf = { null },
        )
        // 切主题应用绑定：全 8 角色写同一内置主题字体。
        for (role in FontRole.entries) {
            assertEquals(
                "role $role",
                FontChoice.Bundled("fengchuihe"),
                GlobalFonts.getChoice(context, role),
            )
        }
        val snapshot = ThemeBindingApplier.loadSnapshot(context)
        assertEquals("fam-font", snapshot?.first)
        assertEquals(FontChoice.System("serif"), snapshot?.second?.fonts?.get(FontRole.KEY))
        assertEquals(
            FontChoice.System("monospace"),
            snapshot?.second?.fonts?.get(FontRole.CANDIDATE),
        )
        // 换回：恢复切前用户全局选择，快照清除。
        ThemeBindingApplier.onThemeSwitch(
            context, null,
            bindingOf = { null },
            iconPackOf = { null },
        )
        assertUserGlobals()
        assertNull(ThemeBindingApplier.loadSnapshot(context))
    }

    @Test fun boundToBoundRestoresThenApplies() {
        setUserGlobals()
        switchToBound()
        val bindingB = ThemeBinding(font = FontChoice.System("serif"))
        ThemeBindingApplier.onThemeSwitch(
            context, "fam-b",
            bindingOf = { bindingB },
            iconPackOf = { null },
        )
        // B 只绑字体：其余三项回到用户全局（A 的绑定不残留）。
        for (role in FontRole.entries) {
            assertEquals("role $role", FontChoice.System("serif"), GlobalFonts.getChoice(context, role))
        }
        assertEquals("icon:sise", SkinLibraryPrefs.getActiveIconTheme(context))
        assertEquals("sise", IconThemeStore.getActiveName(context))
        assertEquals("custom-user", KeyboardManager.Keyboard.getActiveCustomLayoutId(context))
        assertEquals(90, KeyboardManager.Keyboard.Feedback.getSoundVolume(context))
        assertEquals("/user/sound.ogg", KeyboardManager.Keyboard.Feedback.getCustomSoundPath(context))
        // 再换回：回到用户全局（B 的字体绑定不残留）。
        ThemeBindingApplier.onThemeSwitch(
            context, null,
            bindingOf = { null },
            iconPackOf = { null },
        )
        assertUserGlobals()
    }

    @Test fun boundToUnboundRestores() {
        setUserGlobals()
        switchToBound()
        ThemeBindingApplier.onThemeSwitch(
            context, "fam-plain",
            bindingOf = { ThemeBinding() },
            iconPackOf = { null },
        )
        assertUserGlobals()
        assertNull(ThemeBindingApplier.loadSnapshot(context))
    }

    @Test fun unknownFamilyRestores() {
        setUserGlobals()
        switchToBound()
        ThemeBindingApplier.onThemeSwitch(
            context, "fam-missing",
            bindingOf = { null },
            iconPackOf = { null },
        )
        assertUserGlobals()
        assertNull(ThemeBindingApplier.loadSnapshot(context))
    }

    @Test fun unknownIconPackSetsIdOnly() {
        setUserGlobals()
        val binding = ThemeBinding(iconThemeId = "icon:missing")
        ThemeBindingApplier.onThemeSwitch(
            context, "fam-x",
            bindingOf = { binding },
            iconPackOf = { null },
        )
        assertEquals("icon:missing", SkinLibraryPrefs.getActiveIconTheme(context))
        // 找不到包文件时不动渲染侧活动名（不把工具栏图标打回默认）。
        assertEquals("sise", IconThemeStore.getActiveName(context))
    }

    @Test fun blankIconBindingClearsIcon() {
        setUserGlobals()
        val binding = ThemeBinding(iconThemeId = "")
        ThemeBindingApplier.onThemeSwitch(
            context, "fam-x",
            bindingOf = { binding },
            iconPackOf = { null },
        )
        assertNull(SkinLibraryPrefs.getActiveIconTheme(context))
        assertNull(IconThemeStore.getActiveName(context))
    }

    @Test fun blankLayoutBindingClearsLayout() {
        setUserGlobals()
        val binding = ThemeBinding(layoutId = "")
        ThemeBindingApplier.onThemeSwitch(
            context, "fam-x",
            bindingOf = { binding },
            iconPackOf = { null },
        )
        assertEquals("", KeyboardManager.Keyboard.getActiveCustomLayoutId(context))
    }

    @Test fun soundBindingOnlyOverridesSpecifiedFields() {
        setUserGlobals()
        val binding = ThemeBinding(sound = ThemeSoundBinding(enabled = false))
        ThemeBindingApplier.onThemeSwitch(
            context, "fam-x",
            bindingOf = { binding },
            iconPackOf = { null },
        )
        assertFalse(KeyboardManager.Keyboard.Feedback.getSoundEnabled(context))
        assertEquals(90, KeyboardManager.Keyboard.Feedback.getSoundVolume(context))
        assertTrue(KeyboardManager.Keyboard.Feedback.isCustomSoundEnabled(context))
        assertEquals("/user/sound.ogg", KeyboardManager.Keyboard.Feedback.getCustomSoundPath(context))
    }

    @Test fun emptyBindingDoesNotSnapshot() {
        setUserGlobals()
        ThemeBindingApplier.onThemeSwitch(
            context, "fam-plain",
            bindingOf = { ThemeBinding() },
            iconPackOf = { null },
        )
        assertUserGlobals()
        assertNull(ThemeBindingApplier.loadSnapshot(context))
    }
}
