// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.store

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * M-A6（N2 边界无 enforcement）：导入 id 可撞外观命名空间——
 * `wallpaper` / `preset-*` 均通过 ID_PATTERN；外观覆盖层与导入皮肤
 * 同落盘格式 `skins/<id>/overrides/<id>.json`，删导入皮肤可能误删
 * 外观数据。修法：保留字表进写入路径（isValidSkinId），派生名撞
 * 保留字时改名。
 */
class SkinImporterReservedIdTest {

    @Test fun wallpaper_isReserved() {
        assertTrue(SkinImporter.isReservedSkinId("wallpaper"))
        assertFalse(SkinImporter.isValidSkinId("wallpaper"))
    }

    @Test fun presetPrefix_isReserved() {
        for (id in listOf("preset-moyun", "preset-sumo", "preset-x")) {
            assertTrue(id, SkinImporter.isReservedSkinId(id))
            assertFalse(id, SkinImporter.isValidSkinId(id))
        }
    }

    @Test fun builtinThemeIds_areReserved() {
        // 内置主题 id 全表（KeyboardThemePresets.ALL）：编辑器侧命名空间。
        val builtinIds = listOf(
            "amoled", "light", "monet",
            "native_scenic", "native_glass", "native_minimal",
            "scenery_black_gold", "scenery_ink_lotus", "scenery_moon_sea",
            "scenery_cherry_creek", "scenery_koi_pond", "scenery_spring_steed",
            "scenery_crimson_wall",
        )
        for (id in builtinIds) {
            assertTrue(id, SkinImporter.isReservedSkinId(id))
            assertFalse(id, SkinImporter.isValidSkinId(id))
        }
        // 前缀口径：将来新增的 native_*/scenery_* 内置主题同样保留。
        assertTrue(SkinImporter.isReservedSkinId("native_future"))
        assertTrue(SkinImporter.isReservedSkinId("scenery_future"))
    }

    @Test fun ordinaryIds_stayValid() {
        for (id in listOf("my-skin_1", "skin-abcdef12", "a", "A-1_b")) {
            assertFalse(id, SkinImporter.isReservedSkinId(id))
            assertTrue(id, SkinImporter.isValidSkinId(id))
        }
        assertFalse(SkinImporter.isValidSkinId(""))
        assertFalse(SkinImporter.isValidSkinId("has space"))
        assertFalse(SkinImporter.isValidSkinId("a/b"))
    }
}
