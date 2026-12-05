// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.ui.screen

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P0（v0.0.1.2 真机闪退 `Canvas: trying to use a recycled bitmap`）：
 * 风景背景缩略图 [SceneryThumbnail] 把解码出的位图交给 Compose
 * Image 绘制，帧在途时仍可能被引用；`DisposableEffect` 里
 * `onDispose { bitmap.recycle() }` 会在使用中回收，下一帧绘制即崩。
 * 根因修是删掉这处回收（与 SkinImageStore 的 S10 结论同口径，缩略
 * 图长边 ≤256，靠 GC 回收），不是加 `isRecycled` 守卫。
 *
 * Compose 接线本身不在 JVM 单测范围；本测试按仓内既有口径
 * （BackupKdfCopyTest）扫描源码，锁定“缩略图画得出、且永不回收”
 * 这一约定：回收一旦加回来，本测试即红。
 */
class SceneryThumbnailRecycleGuardTest {

    @Test fun sceneryThumbnail_neverRecyclesDrawnBitmap() {
        val source = builtinThemeScreenSource()
        val body = functionBody(source, "private fun SceneryThumbnail(")
        assertTrue("SceneryThumbnail missing", body.isNotEmpty())
        // 位图仍交给 Compose 绘制（不是把 Image 删了“修”闪退）。
        assertTrue("SceneryThumbnail must still draw the bitmap", body.contains("asImageBitmap()"))
        // 绘制中的位图绝不能在 dispose（或任何地方）被回收。
        assertFalse("SceneryThumbnail must not recycle its bitmap", body.contains(".recycle()"))
        assertFalse("SceneryThumbnail must not dispose-recycle", body.contains("DisposableEffect"))
    }

    @Test fun qrDecodeLocalBitmap_stillRecycled() {
        // 边界：decodeQrFromImage 里的 recycle 是另一回事——那张位图只
        // 读像素、从不绘制，finally 里回收是正确且必须保留的；本轮不碰它。
        val source = builtinThemeScreenSource()
        val recycleCount = Regex("""\.recycle\(\)""").findAll(source).count()
        assertTrue("expected exactly one .recycle() in BuiltinThemeScreen", recycleCount == 1)
        val decodeStart = source.indexOf("private fun decodeQrFromImage(")
        val recycleAt = source.indexOf(".recycle()")
        assertTrue("the remaining .recycle() must be inside decodeQrFromImage", decodeStart >= 0 && recycleAt > decodeStart)
    }

    private fun builtinThemeScreenSource(): String {
        val root = resolveModuleRoot()
        val file = File(root, "src/main/java/com/jobeen/hime/ui/screen/BuiltinThemeScreen.kt")
        assertTrue("BuiltinThemeScreen.kt not found under $root", file.isFile)
        return file.readText()
    }

    private fun resolveModuleRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            if (File(dir, "src/main/java/com/jobeen/hime/ui/screen/BuiltinThemeScreen.kt").isFile) return dir
            dir = dir.parentFile
        }
        throw IllegalStateException("module root not found")
    }

    /** 取顶层函数体（含首行签名到配对的右花括号），括号计数配对。 */
    private fun functionBody(source: String, signature: String): String {
        val start = source.indexOf(signature)
        if (start < 0) return ""
        val open = source.indexOf('{', start)
        if (open < 0) return ""
        var depth = 0
        var i = open
        while (i < source.length) {
            when (source[i]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return source.substring(start, i + 1)
                }
            }
            i++
        }
        return ""
    }
}
