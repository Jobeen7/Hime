// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.input.keyboard.key

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * M-R2 接线守门：`KeyView.spriteDrawableFor` 不得再硬编码空表；
 * 裁剪用的表取回调时刻的当前快照（`SkinSnapshotFactory.peekActive()`，
 * 与 KeyView.logKeyFaceOnce 同一取法；代次已变时 SkinImageStore 请求层
 * 已丢弃回调，不会用新快照的表裁旧 sheet）。
 */
class SpriteMapsWiringTest {

    @Test fun spriteDrawableFor_usesCurrentSnapshotMapsNotEmptyMap() {
        val source = File(
            resolveMainRoot(),
            "input/keyboard/key/KeyView.kt",
        ).readText()
        assertFalse(
            "spriteDrawableFor 不得再传 emptyMap()",
            source.contains("val spriteMaps: Map<String, Map<String, com.jobeen.hime.skin.model.SpriteFrame>> = emptyMap()"),
        )
        assertTrue(
            "spriteDrawableFor 应取回调时刻当前快照的 spriteMaps",
            source.contains("peekActive()?.spriteMaps"),
        )
    }

    private fun resolveMainRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            if (File(dir, "src/main/java/com/jobeen/hime/input/keyboard/key/KeyView.kt").isFile) {
                return File(dir, "src/main/java/com/jobeen/hime")
            }
            dir = dir.parentFile
        }
        throw IllegalStateException("module main root not found")
    }
}
