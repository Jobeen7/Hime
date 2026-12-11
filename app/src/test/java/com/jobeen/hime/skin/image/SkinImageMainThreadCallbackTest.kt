// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.image

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * m14：回调恒主线程护栏——SkinImageStore.request() 的文档称“回调
 * 恒在主线程触发”，但缓存命中与不安全 id 两路曾同步回调（调用方
 * 在后台线程时回调就跑在后台线程，可触视图）。三路现统一经
 * mainHandler.post。Handler/Looper 无法在 JVM 实例化，以源码
 * 扫描钉死（仓库内同类护栏口径）。
 */
class SkinImageMainThreadCallbackTest {

    @Test
    fun `all callback paths go through mainHandler post`() {
        val text = readStore()
        assertTrue(text.contains("mainHandler.post { onBitmap(null) }"))
        assertTrue(text.contains("mainHandler.post { onBitmap(cached) }"))
        assertTrue(text.contains("mainHandler.post { onSheet(null) }"))
        // 同步直调回调不得再出现（decoder.execute 内的 post 除外，
        // 它们本就经 mainHandler）。
        val syncCalls = Regex("""(?m)^\s*on(Bitmap|Sheet)\((cached|null)\)\s*$""")
            .findAll(text).toList()
        assertTrue("仍有同步回调：$syncCalls", syncCalls.isEmpty())
    }

    private fun readStore(): String {
        val root = resolveRepoRoot()
        val file = File(
            root,
            "app/src/main/java/com/jobeen/hime/skin/image/SkinImageStore.kt",
        )
        assertTrue("找不到 SkinImageStore.kt（root=$root）", file.isFile)
        return file.readText()
    }

    private fun resolveRepoRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            if (File(dir, "app/src/main/java").isDirectory) return dir
            dir = dir.parentFile
        }
        throw AssertionError("找不到仓库根目录（user.dir=${System.getProperty("user.dir")}）")
    }
}
