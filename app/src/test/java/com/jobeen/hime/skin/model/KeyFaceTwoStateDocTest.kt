// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.model

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * M-R9 守门：`KeyFaceStyle` 的“四槽”之名误导后来者以为四态各有贴图。
 * 决定书口径（文档明确两态，不补槽位）：四槽实为“常态／按压 + 左连／
 * 右连选型”（选型优先级 按压 > 左连 > 右连 > 常态）；禁用态只有整体
 * 透明度 0.3 一种表现，无贴图／颜色分支；选中态是候选的概念，键面
 * 没有“选中”态，无贴图／颜色分支。头注须写死该口径。
 */
class KeyFaceTwoStateDocTest {

    @Test fun keyFaceStyleDoc_statesTwoStateSemantics() {
        val doc = mainSource("skin/model/SkinSnapshot.kt")
        assertTrue("KeyFaceStyle 头注应写明四槽是常态/按压 + 左连/右连选型", doc.contains("左连／右连选型") || doc.contains("左连/右连选型"))
        assertTrue("KeyFaceStyle 头注应写明选型优先级 按压 > 左连 > 右连 > 常态", doc.contains("按压 > 左连 > 右连 > 常态"))
        assertTrue("KeyFaceStyle 头注应写明禁用态只有整体透明度 0.3", doc.contains("禁用态") && doc.contains("0.3"))
        assertTrue("KeyFaceStyle 头注应写明键面无选中态", doc.contains("选中态"))
    }

    @Test fun keyFacePainterDoc_statesTwoStateSemantics() {
        val doc = mainSource("skin/editor/KeyFace.kt")
        assertTrue("KeyFacePainter 头注应写明只有常态/按压两态 Drawable", doc.contains("常态/按压两态") || doc.contains("常态／按压两态"))
        assertTrue("KeyFacePainter 头注应写明禁用态只有整体透明度 0.3", doc.contains("禁用态") && doc.contains("0.3"))
        assertTrue("KeyFacePainter 头注应写明键面无选中态", doc.contains("选中态"))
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
