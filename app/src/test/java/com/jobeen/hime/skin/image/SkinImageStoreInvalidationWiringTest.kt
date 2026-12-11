// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.image

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * M-R8 接线守门：`SkinImageStore.invalidate()`（世代失效）在主题切换／
 * 皮肤更换时必须被调用，否则世代号永不前进，请求层的“代次已变则
 * 丢弃在途解码结果”分支是死代码，旧主题的迟到解码结果会贴到新主题上。
 * 漏斗四处（各覆盖一类切换）：
 * - `SkinSnapshotFactory.invalidate`／`invalidateAll`：快照失效漏斗
 *   （停用导入皮肤、导入、编辑器／AI 应用、深浅翻转都经此）。
 * - `MergeWiring.activateSkin`：导入皮肤激活（不经快照失效）。
 * - `KeyboardManager.Keyboard.setThemeId`：主题 id 写入（预设／莫奈／
 *   风景／默认／重置；setLight/DarkThemeId 的调用点同函数内必调它）。
 * - `SkinLibraryPrefs.setActivePackFamily`：包家族写入（激活／清除；
 *   内部已有“未变早返”守门，只在真切换时失效）。
 */
class SkinImageStoreInvalidationWiringTest {

    @Test fun snapshotFactoryInvalidation_invalidatesImageStore() {
        val source = mainSource("skin/store/SkinSnapshotFactory.kt")
        assertTrue(
            "SkinSnapshotFactory.invalidate 应调 SkinImageStore.invalidate()",
            source.contains("SkinImageStore.invalidate()"),
        )
    }

    @Test fun activateSkin_invalidatesImageStore() {
        val source = mainSource("data/merge/MergeWiring.kt")
        val body = source.substringAfter("fun activateSkin(")
        assertTrue(
            "MergeWiring.activateSkin 应调 SkinImageStore.invalidate()",
            body.substringBefore("\n    /**").contains("SkinImageStore.invalidate()"),
        )
    }

    @Test fun setThemeId_invalidatesImageStore() {
        val source = mainSource("data/manager/KeyboardManager.kt")
        val body = source.substringAfter("fun setThemeId(")
        assertTrue(
            "KeyboardManager.Keyboard.setThemeId 应调 SkinImageStore.invalidate()",
            body.substringBefore("\n        }").contains("SkinImageStore.invalidate()"),
        )
    }

    @Test fun setActivePackFamily_invalidatesImageStore() {
        val source = mainSource("skin/library/SkinLibraryPrefs.kt")
        val body = source.substringAfter("fun setActivePackFamily(")
        assertTrue(
            "SkinLibraryPrefs.setActivePackFamily 应调 SkinImageStore.invalidate()",
            body.substringBefore("\n    fun ").contains("SkinImageStore.invalidate()"),
        )
    }

    private fun mainSource(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val candidate = File(dir, "src/main/java/com/jobeen/hime/$relative")
            if (candidate.isFile) return candidate.readText()
            dir = dir.parentFile
        }
        throw IllegalStateException("module main root not found: $relative")
    }
}
