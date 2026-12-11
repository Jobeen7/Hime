// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.backup

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * M-I13 接线守门：还原写盘（`applyPayload` 皮肤段）后须立即失效皮肤内存态
 * ——快照缓存、自定义主题内存态、包清单缓存——不能只等 600ms 后的进程重启
 * （重启前键盘可能已按偏好监听刷新，旧快照会让同 id 新内容继续显示旧外观）。
 */
class RestoreInvalidationWiringTest {

    @Test fun applyPayload_invalidatesThemeCachesAfterWriteThemeFiles() {
        val source = mainSource("data/backup/BackupManager.kt")
        val afterWrite = source.substringAfter("writeThemeFiles(files)")
        val block = afterWrite.substringBefore("onSectionDone?.invoke(RestoreJournal.SECTION_THEMES)")
        assertTrue(block.contains("SkinSnapshotFactory.invalidateAll()"))
        assertTrue(block.contains("ThemeStore.refresh()"))
        assertTrue(block.contains("ThemePackStore.invalidate()"))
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
