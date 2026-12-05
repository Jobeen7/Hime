/* SPDX-License-Identifier: LGPL-2.1-or-later */
package com.jobeen.hime.data.ai.assistant

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.jobeen.hime.input.panel.AssistantMarkdownContent
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.UUID
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/**
 * 表格真机渲染测试（来源：配置助手移植 S1）。
 *
 * 来源在 View TableLayout 上断言“矮格填满整行”并截屏留证；
 * Hime 版是 Compose：行底色画在 Row 自己身上（矮格填不填都不
 * 会漏底色），且 fillMaxHeight＋IntrinsicSize.Min 让格子等高，
 * 故这里断言渲染出的行带颜色齐全、无塌陷，并同样截屏留证。
 * 对照度由 JVM 的 AssistantMarkdownTest（纯调色板）覆盖。
 * 只渲染、不改设置、不碰历史与文件。
 */
class AssistantMarkdownTableDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private fun <T> main(block: () -> T): T =
        FutureTask(block).also(instrumentation::runOnMainSync).get(30, TimeUnit.SECONDS)

    @Test fun tablesRenderWithCompleteRowBandsInLightAndDark() {
        check(context.packageName.endsWith(".debug"))
        val evidence = File(
            requireNotNull(context.getExternalFilesDir(null)),
            "test-evidence/assistant/table-" + UUID.randomUUID(),
        )
        check(evidence.mkdirs())
        val intent = Intent(context, AssistantTestHostActivity::class.java).addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK or
                Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS,
        )
        val activity = instrumentation.startActivitySync(intent) as Activity
        try {
            for ((modeName, dark) in listOf("light" to false, "dark" to true)) {
                val scheme = if (dark) darkColorScheme() else lightColorScheme()
                val style = AssistantMarkdownStyle(
                    bodyText = scheme.onSurface.toArgb(),
                    codeSurface = scheme.surfaceContainerHigh.toArgb(),
                    link = scheme.primary.toArgb(),
                )
                val blocks = AssistantMarkdownParser.parseMarkdown(DEMO, style)
                val table = blocks.filterIsInstance<AssistantMarkdownBlock.Table>().single()
                assertEquals(2, table.header.size)
                assertEquals(5, table.rows.size)
                main {
                    AssistantTestHostActivity.content = {
                        MaterialTheme(colorScheme = scheme) {
                            androidx.compose.foundation.layout.Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .verticalScroll(rememberScrollState())
                                    .padding(12.dp),
                            ) {
                                AssistantMarkdownContent(blocks)
                            }
                        }
                    }
                    activity.recreate()
                }
                instrumentation.waitForIdleSync()
                val bitmap = main {
                    val view = activity.findViewById<android.view.View>(android.R.id.content)
                    assertTrue(view.isShown && view.width > 0 && view.height > 0)
                    Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also {
                        view.draw(Canvas(it))
                    }
                }
                try {
                    // 行带颜色齐全：表头底、奇偶行底都在屏上有可观面积（无塌陷、无漏画）。
                    val headerBg = composite(scheme.secondaryContainer.copy(alpha = 0.45f).toArgb(), scheme.surfaceContainerLow.toArgb())
                    val altBg = composite(scheme.surfaceContainerHigh.copy(alpha = 0.35f).toArgb(), scheme.surfaceContainerLow.toArgb())
                    val bodyBg = scheme.surfaceContainerLow.toArgb()
                    assertTrue("$modeName header band", countNear(bitmap, headerBg) > 200)
                    assertTrue("$modeName alt row band", countNear(bitmap, altBg) > 200)
                    assertTrue("$modeName body row band", countNear(bitmap, bodyBg) > 200)
                    // 非空白：文字像素（深／浅）真实存在。
                    val textColor = scheme.onSurface.toArgb()
                    assertTrue("$modeName text pixels", countNear(bitmap, textColor) > 200)
                    File(evidence, "table-$modeName.png").outputStream().use {
                        check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
                    }
                } finally {
                    bitmap.recycle()
                }
            }
        } finally {
            main { activity.finish() }
            instrumentation.waitForIdleSync()
        }
    }

    /** 前景半透明色盖在底色上的合成结果（与 Compose 渲染一致）。 */
    private fun composite(fg: Int, bg: Int): Int {
        val a = ((fg ushr 24) and 0xff) / 255.0
        fun channel(shift: Int): Int {
            val f = (fg shr shift) and 0xff
            val b = (bg shr shift) and 0xff
            return (f * a + b * (1 - a)).toInt().coerceIn(0, 255)
        }
        return (0xff shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }

    private fun countNear(bitmap: Bitmap, argb: Int, tolerance: Int = 3): Int {
        var count = 0
        for (y in 0 until bitmap.height step 2) {
            for (x in 0 until bitmap.width step 2) {
                val pixel = bitmap.getPixel(x, y)
                if (abs(((pixel shr 16) and 0xff) - ((argb shr 16) and 0xff)) <= tolerance &&
                    abs(((pixel shr 8) and 0xff) - ((argb shr 8) and 0xff)) <= tolerance &&
                    abs((pixel and 0xff) - (argb and 0xff)) <= tolerance
                ) {
                    count++
                }
            }
        }
        return count
    }

    private companion object {
        val DEMO = """
            ## 子方案补丁
            文件与关键内容的只读说明，表格可横向滚动。

            | 文件 | 关键内容 |
            | :--- | :--- |
            | `wanxiang_english.custom.yaml` | 英语混合派生：`english` / 全拼。 |
            | `wanxiang_mixedcode.custom.yaml` | 混合码派生；保持原有拼写接线。 |
            | `wanxiang_abbrev.custom.yaml` | 简拼子方案；保留注释与词库引用。 |
            | `phrase.yaml` | 较长的说明用于检查换行后的整行底色；较长的说明用于检查换行后的整行底色；较长的说明用于检查换行后的整行底色；较长的说明用于检查换行后的整行底色；较长的说明用于检查换行后的整行底色；较长的说明用于检查换行后的整行底色； |
            | `wanxiang_reverse.custom.yaml` | 反查子方案；与主方案保持一致。 |

            正文、**粗体**与 `行内代码` 继续沿用页面主题。
        """.trimIndent()
    }
}
