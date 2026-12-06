// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input.panel

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * G4-P3-1：工具栏背景异步解码的过期结果丢弃时未 recycle（位图泄漏）。
 * 根因：decodeToolbarBackgroundAsync 的 KDoc 称“旧图由压层入口处回收”，
 * 但入口处 [KawaiiPanelView.applyUserToolbar] 只回收已挂上的 userBarBitmap；
 * 在途解出的位图到主线程回调时才发现代次已过期、直接丢弃，无主、无缓存、
 * 无人回收——快速切换工具栏/主题即累积泄漏。
 *
 * Bitmap.recycle() 在 JVM 单测里跑不起来（无 Robolectric，仓内禁加）；
 * 本测试按仓内既有口径（SceneryThumbnailRecycleGuardTest）扫描源码，
 * 锁定“过期丢弃分支必回收、入口回收必带 isRecycled 守卫”这一约定：
 * 丢弃分支的 recycle 一旦删掉，本测试即红。
 */
class KawaiiPanelBackgroundRecycleTest {

    @Test
    fun staleBackgroundDecode_recyclesDiscardedBitmap() {
        val body = functionBody(kawaiiPanelViewSource(), "private fun decodeToolbarBackgroundAsync(")
        assertTrue("decodeToolbarBackgroundAsync missing", body.isNotEmpty())
        // 过期即丢弃（代次判定仍在，修法不是把过期图挂上）。
        assertTrue("stale decode must still be dropped", body.contains("shouldApplyDeferredCandidates"))
        // 丢弃分支必须回收：解出的位图无主、不进缓存，无人再画它。
        assertTrue("stale decode must recycle the discarded bitmap", body.contains("bitmap?.recycle()"))
    }

    @Test
    fun applyUserToolbar_recycleGuardedByIsRecycled() {
        val body = functionBody(kawaiiPanelViewSource(), "private fun applyUserToolbar(")
        assertTrue("applyUserToolbar missing", body.isNotEmpty())
        // 与 ToolbarRenderer.recycleIconDrawables 同口径：回收前查 isRecycled，
        // 防未来多写点把已回收位图再回收一次。
        assertTrue("userBarBitmap recycle must be guarded by isRecycled", body.contains("isRecycled"))
        assertTrue("userBarBitmap must still be recycled on reapply", body.contains(".recycle()"))
    }

    private fun kawaiiPanelViewSource(): String {
        val root = resolveModuleRoot()
        val file = File(root, "src/main/java/com/jobeen/hime/input/panel/KawaiiPanelView.kt")
        assertTrue("KawaiiPanelView.kt not found under $root", file.isFile)
        return file.readText()
    }

    private fun resolveModuleRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            if (File(dir, "src/main/java/com/jobeen/hime/input/panel/KawaiiPanelView.kt").isFile) return dir
            dir = dir.parentFile
        }
        throw IllegalStateException("module root not found")
    }

    /** 取函数体（含首行签名到配对的右花括号），括号计数配对。 */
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
