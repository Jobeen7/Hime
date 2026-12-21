// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime

import com.jobeen.hime.data.keyboard.theme.KeyboardColors
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * S17（M-A1）守门：resolve() 的配色来源优先级。
 * 已激活皮肤快照（Factory）> 编辑器草稿（Store）> 内置主题。
 * 旧代码把草稿分支写在快照分支之前，双激活时导入皮肤配色被静默
 * 丢弃、布局与配色分家；纯决策函数可 JVM 单测，接线（resolve()
 * 经 decideColorSource 取分支）用源码扫描钉死（沿
 * BuiltinThemeScreenStringsTest 既有做法；无 Robolectric）。
 */
class KeyboardColorsResolveDecisionTest {

    private val theme = "amoled"

    @Test
    fun factorySnapshotWinsOverMatchingDraft() {
        // S17 核心：快照已激活 + 草稿主题一致时，快照赢（旧代码返草稿）。
        assertEquals(
            KeyboardColors.ColorSource.FACTORY_SNAPSHOT,
            KeyboardColors.decideColorSource(theme, theme, true),
        )
    }

    @Test
    fun factorySnapshotWinsOverMismatchedDraft() {
        assertEquals(
            KeyboardColors.ColorSource.FACTORY_SNAPSHOT,
            KeyboardColors.decideColorSource("light", theme, true),
        )
    }

    @Test
    fun factorySnapshotWinsWithoutDraft() {
        assertEquals(
            KeyboardColors.ColorSource.FACTORY_SNAPSHOT,
            KeyboardColors.decideColorSource(null, theme, true),
        )
    }

    @Test
    fun matchingDraftWinsWithoutFactorySnapshot() {
        // 无已激活皮肤时，编辑器覆盖层仍须在真机生效。
        assertEquals(
            KeyboardColors.ColorSource.STORE_DRAFT,
            KeyboardColors.decideColorSource(theme, theme, false),
        )
    }

    @Test
    fun mismatchedDraftFallsBackToBuiltin() {
        assertEquals(
            KeyboardColors.ColorSource.BUILTIN,
            KeyboardColors.decideColorSource("light", theme, false),
        )
    }

    @Test
    fun noDraftNoSnapshotFallsBackToBuiltin() {
        assertEquals(
            KeyboardColors.ColorSource.BUILTIN,
            KeyboardColors.decideColorSource(null, theme, false),
        )
    }

    @Test
    fun resolveRoutesThroughDecideColorSource() {
        val source = keyboardColorsSource()
        assertTrue(
            "resolve() 未经 decideColorSource 取分支（S17 接线缺失）",
            source.contains("decideColorSource(draft"),
        )
    }

    private fun keyboardColorsSource(): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val file = File(
                dir,
                "app/src/main/java/com/jobeen/hime/data/keyboard/theme/KeyboardColors.kt",
            )
            if (file.isFile) return file.readText()
            val alt = File(
                dir,
                "src/main/java/com/jobeen/hime/data/keyboard/theme/KeyboardColors.kt",
            )
            if (alt.isFile) return alt.readText()
            dir = dir.parentFile
        }
        throw IllegalStateException("KeyboardColors.kt not found")
    }

    @Test
    fun windowBackground_userOverrideWinsOverThemeAsset() {
        assertEquals(
            "user_background/background_x.png",
            KeyboardColors.effectiveWindowBackgroundAsset(
                "user_background/background_x.png", "scenery/ink.png",
            ),
        )
    }

    @Test
    fun windowBackground_themeAssetWhenNoUserOverride() {
        assertEquals(
            "scenery/ink.png",
            KeyboardColors.effectiveWindowBackgroundAsset(null, "scenery/ink.png"),
        )
        assertEquals(
            null,
            KeyboardColors.effectiveWindowBackgroundAsset(null, "  "),
        )
        assertEquals(
            null,
            KeyboardColors.effectiveWindowBackgroundAsset(null, null),
        )
    }
}
