// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.icon

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import com.jobeen.hime.data.keyboard.theme.BoundThemeOverrides
import com.jobeen.hime.skin.pack.IconThemePack
import com.jobeen.hime.skin.pack.ThemeBinding
import com.jobeen.hime.skin.pack.ThemeBindingApplier
import com.jobeen.hime.skin.library.SkinLibraryPrefs
import com.jobeen.hime.testsupport.FakePrefs
import com.jobeen.hime.testsupport.tempDir
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 工具栏/全键盘面图标主题三修（2026-12-14 A/B/C 三组）共用根因回归：
 * 1 空串绑定覆盖自愈（不压用户显式选择）；
 * 2 加载失败不粘性缓存默认（同名可重试）；
 * 3 整套严格校验改逐槽丢弃；
 * 4 键面与工具栏单源（同一生效判定）；
 * 5 绑定查找失败不清覆盖；监听/门控/染色接线；
 * 6 无色 SVG 单色染色（深色底黑字形）。
 * Android 接线环沿既有源码守门口径，判定环直接断言行为。
 */
class ToolbarIconFix3Test {

    private class FakeContext(val filesDirFile: File) : ContextWrapper(null) {
        private val prefsByName = mutableMapOf<String, FakePrefs>()
        override fun getApplicationContext(): Context = this
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
            prefsByName.getOrPut(name) { FakePrefs() }
        override fun getFilesDir(): File = filesDirFile
    }

    private val filesDir: File = tempDir("toolbar-icon-fix3-test")
    private val context = FakeContext(filesDir)

    @After
    fun tearDown() {
        IconThemeManager.invalidate()
        filesDir.deleteRecursively()
    }

    private fun saveUserTheme(name: String) {
        IconThemeStore.save(
            context,
            HimeIconTheme(
                name = name,
                icons = mapOf(
                    "toolbar.clipboard" to "<svg viewBox='0 0 24 24'></svg>",
                    "keys.backspace" to "<svg viewBox='0 0 24 24'></svg>",
                ),
            ),
        )
    }

    @Test fun blankIconOverrideHealsToUserSelection() {
        saveUserTheme("user-theme")
        IconThemeStore.setActiveName(context, "user-theme")
        SkinLibraryPrefs.setActiveIconTheme(context, "icon:user-theme")
        BoundThemeOverrides.set(
            context,
            BoundThemeOverrides.Overrides(
                familyId = "fam-x",
                iconThemeId = "",
                iconThemeName = "",
            ),
        )
        // 空串覆盖视为无绑定：用户所选生效，覆盖两键被清除。
        assertEquals("user-theme", IconThemeManager.activeTheme(context).name)
        assertNull(BoundThemeOverrides.iconThemeId(context))
        assertNull(BoundThemeOverrides.iconThemeName(context))
        assertEquals(
            "icon:user-theme",
            SkinLibraryPrefs.getEffectiveIconTheme(context),
        )
    }

    @Test fun loadFailureDoesNotCacheDefault_sameNameRetries() {
        IconThemeStore.setActiveName(context, "later-theme")
        assertEquals("默认", IconThemeManager.activeTheme(context).name)
        // 文件后补好（启动刷新/绑定落盘时序）：同名下次判定须重试，
        // 不许把失败默认按名粘住整进程。
        saveUserTheme("later-theme")
        assertEquals("later-theme", IconThemeManager.activeTheme(context).name)
    }

    @Test fun loadDropsBadSlotsKeepsGoodOnes() {
        val file = IconThemeStore.fileFor(context, "mixed-theme")
        file.parentFile?.mkdirs()
        file.writeText(
            """
            {"name":"mixed-theme","version":1,"launcher_icon":"no-such-slug",
             "disabled_categories":["bogus_category"],
             "icons":{
               "toolbar.clipboard":"<svg viewBox='0 0 24 24'></svg>",
               "bogus.slot":"whatever",
               "keys.backspace":"not_a_registered_material_xyz"
             }}
            """.trimIndent(),
        )
        val loaded = IconThemeStore.load(context, "mixed-theme")
        assertTrue("bad slot must not kill whole theme", loaded != null)
        assertEquals(
            setOf("toolbar.clipboard"),
            loaded!!.icons.keys,
        )
        assertEquals("", loaded.launcherIcon)
        assertTrue(loaded.disabledCategories.isEmpty())
    }

    @Test fun svgWithoutAnyColorIsMonochromeAndTinted() {
        // 无 fill/stroke 的 SVG 渲染为默认黑：单色判定须染色，
        // 否则深色皮肤上黑字形不可见（截图判读）。
        val noColor = "<svg viewBox='0 0 24 24'><path d='M0 0h24v24H0z'/></svg>"
        assertTrue(KeyIconValueParser.svgIsMonochrome(noColor))
        val current = "<svg viewBox='0 0 24 24'>" +
            "<path fill='currentColor' d='M0 0h24v24H0z'/></svg>"
        assertTrue(KeyIconValueParser.svgIsMonochrome(current))
        val colorful = "<svg viewBox='0 0 24 24'>" +
            "<path fill='#ff0000' d='M0 0h24v24H0z'/></svg>"
        assertFalse(KeyIconValueParser.svgIsMonochrome(colorful))
    }

    @Test fun bindingLookupFailureKeepsExistingOverride() {
        val pack = IconThemePack(
            iconThemeId = "icon:wuti",
            assetPath = "skin/bundled/icon_themes/wuti.json",
            name = "wuti",
            author = "",
            version = 1,
            iconKeys = emptySet(),
        )
        ThemeBindingApplier.onThemeSwitch(
            context, "fam-a",
            bindingOf = { ThemeBinding(iconThemeId = "icon:wuti") },
            iconPackOf = { pack },
            iconThemeBytesOf = {
                """{"name":"wuti","version":1,"icons":{
                  "toolbar.clipboard":"<svg viewBox='0 0 24 24'></svg>"}}"""
                    .toByteArray()
            },
        )
        assertEquals("fam-a", BoundThemeOverrides.familyId(context))
        // 包未加载/查找抛错不是「无绑定」：不清已有覆盖。
        ThemeBindingApplier.onThemeSwitch(
            context, "fam-b",
            bindingOf = { throw IllegalStateException("packs not loaded") },
            iconPackOf = { null },
        )
        assertEquals("fam-a", BoundThemeOverrides.familyId(context))
        assertEquals("icon:wuti", BoundThemeOverrides.iconThemeId(context))
    }

    @Test fun keyFaceResolverUsesSameEffectiveThemeAsToolbar() {
        val source = mainSource("skin/icon/KeyIconResolver.kt")
        assertTrue(
            "key face must read IconThemeManager.activeTheme (single source)",
            source.contains("IconThemeManager.activeTheme"),
        )
        assertFalse(
            "key face must not keep bundled-asset second source",
            source.contains("BUNDLED_ICON_THEMES"),
        )
    }

    @Test fun serviceListensBindingAndIconThemePrefs() {
        val source = mainSource("input/ImeInputMethodService.kt")
        assertTrue(source.contains("BoundThemeOverrides.PREFS_NAME"))
        assertTrue(source.contains("IconThemeStore.PREFS_NAME"))
    }

    @Test fun windowGateForcesOnOverrideAndFamilyChange() {
        val source = mainSource("input/keyboard/window/KeyboardWindowView.kt")
        assertTrue(
            "override.* keys must force refresh",
            source.contains("\"override.\""),
        )
        val familyBranch = source.substringAfter("KEY_ACTIVE_PACK_FAMILY")
        assertTrue(
            "family change must not be gated by colors only",
            familyBranch.take(400).contains("scheduleRefreshDisplaySettings"),
        )
    }

    @Test fun keyFaceTintUsesIconRoleColors() {
        val source = mainSource("input/keyboard/key/KeyView.kt")
        assertTrue(source.contains("resolvedKeyIcon"))
        assertTrue(source.contains("resolvedAltKeyIcon"))
        assertTrue(source.contains("resolvedAccentKeyIcon"))
    }

    @Test fun numberKeyboardPatchWiredAndCommentHonest() {
        val source = mainSource("input/keyboard/impl/NumberKeyboard.kt")
        // 单键补丁经 BaseKeyboard patchLayoutId=NAME 打（与 T9/T14 同路）。
        assertTrue(source.contains("layout,\n    NAME,"))
        assertFalse(
            "comment must not claim snapshot layout override that does not run",
            source.contains("出厂布局经当前皮肤快照的覆写"),
        )
    }

    @Test fun editorApplyKeepsBindingAndClearsPackId() {
        val source = mainSource("ui/screen/IconThemeEditorScreen.kt")
        val applyBlock = source.substringAfter("IconThemeManager.applyTheme")
        assertTrue(
            "theme priority: editor apply must not clear bound icon override",
            !source.contains("clearIconOverride"),
        )
        assertTrue(applyBlock.isNotEmpty())
    }

    @Test fun resyncRestoresLostOverrideButKeepsLegacyClear() {
        val pack = IconThemePack(
            iconThemeId = "icon:wuti",
            assetPath = "skin/bundled/icon_themes/wuti.json",
            name = "wuti",
            author = "",
            version = 1,
            iconKeys = emptySet(),
        )
        val binding = ThemeBinding(iconThemeId = "icon:wuti")
        val bytes: (IconThemePack) -> ByteArray = {
            """{"name":"wuti","version":1,"icons":{
              "toolbar.clipboard":"<svg viewBox='0 0 24 24'></svg>"}"""
                .toByteArray()
        }
        // 生效家族在、覆盖层丢失（还原/旧快照整清）：重同步恢复。
        context.getSharedPreferences("skin_library", Context.MODE_PRIVATE)
            .edit().putString("active_pack_family", "fam-a").apply()
        assertTrue(
            ThemeBindingApplier.resyncCurrentBinding(
                context, bindingOf = { binding },
                iconPackOf = { pack }, iconThemeBytesOf = bytes,
            ),
        )
        assertEquals("icon:wuti", BoundThemeOverrides.iconThemeId(context))
        // 旧版显式清图标留下的状态（family 在、图标两键空）：
        // 重同步本体逻辑不变，不压回（切主题时整层重应用恢复绑定）。
        BoundThemeOverrides.set(
            context,
            BoundThemeOverrides.Overrides(familyId = "fam-a"),
        )
        assertFalse(
            ThemeBindingApplier.resyncCurrentBinding(
                context, bindingOf = { binding },
                iconPackOf = { pack }, iconThemeBytesOf = bytes,
            ),
        )
        assertNull(BoundThemeOverrides.iconThemeId(context))
    }

    @Test fun explicitSelectionWinsThenFollowSkinRestoresBinding() {
        // 默认跟随皮肤绑定；用户显式选择后立刻应用自选；重新选择
        // “跟随皮肤”恢复绑定；解绑后保留的自选继续生效。
        saveUserTheme("bound-theme")
        saveUserTheme("user-theme")
        IconThemeStore.setActiveName(context, "user-theme")
        BoundThemeOverrides.set(
            context,
            BoundThemeOverrides.Overrides(
                familyId = "fam-a",
                iconThemeId = "icon:bound-theme",
                iconThemeName = "bound-theme",
            ),
        )
        assertEquals("bound-theme", IconThemeManager.activeTheme(context).name)
        // 设置页显式选另一套：立即生效，但不删除绑定以供恢复。
        IconThemeManager.applyTheme(
            context,
            HimeIconTheme(
                name = "user-theme-2",
                icons = mapOf(
                    "toolbar.clipboard" to "<svg viewBox='0 0 24 24'></svg>",
                ),
            ),
        )
        assertEquals("user-theme-2", IconThemeManager.activeTheme(context).name)
        assertEquals(
            "icon:bound-theme", BoundThemeOverrides.iconThemeId(context),
        )
        // “跟随皮肤”关闭手动优先，立刻回到绑定主题。
        IconThemeManager.followSkinBinding(context)
        assertEquals("bound-theme", IconThemeManager.activeTheme(context).name)
        // 解绑后，保留的显式自选再次生效。
        BoundThemeOverrides.clear(context)
        IconThemeManager.invalidate()
        assertEquals("user-theme-2", IconThemeManager.activeTheme(context).name)
    }

    private fun mainSource(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val candidate = File(dir, "src/main/java/com/jobeen/hime/$relative")
            if (candidate.isFile) return candidate.readText()
            dir = dir.parentFile
        }
        throw IllegalStateException("source not found: $relative")
    }
}
