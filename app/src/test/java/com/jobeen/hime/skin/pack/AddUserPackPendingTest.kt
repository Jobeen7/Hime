// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.pack

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * m-17：addUserPack 待并入合并（纯函数，JVM 可单测）——旧口径
 * loadedReport == null 时静默 return，新建主题发生在加载完成前
 * 就暂不进列表；现暂存、load() 收尾时并入（已在盘里的去重）。
 */
class AddUserPackPendingTest {

    private fun pack(skinId: String) = ThemePack(
        skinId = skinId,
        assetPath = "skin/bundled/themes/$skinId.json",
        name = skinId,
        isDark = false,
        version = "1",
        colors = emptyMap(),
        backgroundImage = null,
    )

    @Test
    fun `pending packs not already on disk are merged`() {
        val merged = ThemePackStore.mergePendingUserPacks(
            packs = listOf(pack("pack:a")),
            pending = listOf(pack("pack:b"), pack("pack:c")),
        )
        assertEquals(listOf("pack:b", "pack:c"), merged.map { it.skinId })
    }

    @Test
    fun `pending pack already loaded from disk is not duplicated`() {
        val merged = ThemePackStore.mergePendingUserPacks(
            packs = listOf(pack("pack:a")),
            pending = listOf(pack("pack:a"), pack("pack:b")),
        )
        assertEquals(listOf("pack:b"), merged.map { it.skinId })
    }

    @Test
    fun `empty pending merges to empty`() {
        assertEquals(
            emptyList<ThemePack>(),
            ThemePackStore.mergePendingUserPacks(listOf(pack("pack:a")), emptyList()),
        )
    }
}
