// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.input.keyboard.key

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * m15：按压插值器复用护栏——interpolatorFor 曾每次按压 new 一个
 * 插值器（按压是热路径）；四档 TimeInterpolator 实现无状态，
 * 现共享实例。View/动画无法在 JVM 实例化，以源码扫描钉死。
 */
class KeyPressInterpolatorReuseTest {

    @Test
    fun `interpolatorFor returns shared instances`() {
        val root = resolveRepoRoot()
        val file = File(
            root,
            "app/src/main/java/com/jobeen/hime/input/keyboard/key/KeyView.kt",
        )
        assertTrue("找不到 KeyView.kt（root=$root）", file.isFile)
        val text = file.readText()
        assertTrue(text.contains("LINEAR_INTERPOLATOR"))
        assertTrue(text.contains("EASE_OUT_INTERPOLATOR"))
        assertTrue(text.contains("EASE_IN_OUT_INTERPOLATOR"))
        assertTrue(text.contains("OVERSHOOT_INTERPOLATOR"))
        // 构造只许出现在四档共享实例的声明处（各一次）；按压路径
        // interpolatorFor 只返回共享实例，不再每次 new。旧断言禁
        // 一切构造写法，连共享声明本身也一并禁掉了。计数时先剥掉
        // AccelerateDecelerateInterpolator()——它内含
        // DecelerateInterpolator() 子串，直接数会把同一处算两次。
        val stripped = text.replace("AccelerateDecelerateInterpolator()", "")
        assertEquals(1, stripped.split("LinearInterpolator()").size - 1)
        assertEquals(1, stripped.split("DecelerateInterpolator()").size - 1)
        assertEquals(1, text.split("AccelerateDecelerateInterpolator()").size - 1)
        assertEquals(1, text.split("OvershootInterpolator(2f)").size - 1)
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
