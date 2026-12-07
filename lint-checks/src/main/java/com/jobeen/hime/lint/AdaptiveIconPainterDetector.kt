// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.lint

import com.android.tools.lint.detector.api.Category
import com.android.tools.lint.detector.api.Detector
import com.android.tools.lint.detector.api.Implementation
import com.android.tools.lint.detector.api.Issue
import com.android.tools.lint.detector.api.JavaContext
import com.android.tools.lint.detector.api.Scope
import com.android.tools.lint.detector.api.Severity
import com.intellij.psi.PsiMethod
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.jetbrains.uast.UCallExpression

/**
 * (a) painterResource 不得直接加载 adaptive-icon（v0.0.1.4 教训，案例 11）：
 * Compose painterResource 只认矢量与光栅图，mipmap adaptive-icon XML 传它必崩
 * （点“键盘皮肤”闪退）。桌面图标一律走 rememberLauncherIconPainter 光栅化。
 *
 * 判定：调用点是 Compose 的 painterResource（import 判定，lint 测试环境无
 * Compose 依赖、解析不到，故不用 evaluator），且参数引用 R.mipmap.*（恒为
 * adaptive-icon）或 R.drawable.* 且对应 XML 根元素为 adaptive-icon。
 * 其余 painterResource（PNG、vector）不报。参数不是字面量资源引用时放过
 * （fail-open，见实现注释）。
 */
class AdaptiveIconPainterDetector : Detector(), Detector.UastScanner {

    companion object {
        @JvmField
        val ISSUE: Issue = Issue.create(
            id = "HimeAdaptiveIconPainter",
            briefDescription = "painterResource must not load an adaptive icon",
            explanation = """
                `painterResource` only understands vector drawables and raster images. \
                On API 26+ the launcher icon is an adaptive-icon XML, and passing it to \
                `painterResource` crashes (v0.0.1.4: tapping "keyboard skin"). Load launcher \
                icons with `rememberLauncherIconPainter`, which rasterizes the drawable \
                to a bitmap first.
                """.trimIndent(),
            category = Category.CORRECTNESS,
            priority = 8,
            severity = Severity.ERROR,
            implementation = Implementation(
                AdaptiveIconPainterDetector::class.java,
                Scope.JAVA_FILE_SCOPE,
            ),
        )

        // lint 测试的空白模式（TestMode.WHITESPACE）在 token 间插空格；
        // asSourceString / readText 上的正则与包含判定须先归一化空白才稳定。
        private val WHITESPACE = Regex("\\s")
    }

    override fun getApplicableMethodNames(): List<String> = listOf("painterResource")

    override fun visitMethodCall(context: JavaContext, node: UCallExpression, method: PsiMethod) {
        // lint 测试环境无 Compose 依赖，解析不到 painterResource，故用 import
        // 文本判定（实仓代码一律 import androidx.compose.ui.res.painterResource）。
        // 注意：lint 测试的空白模式会在 token 间插空格，故判定前先去掉全部空白。
        val fileText = context.file.readText().replace(WHITESPACE, "")
        if ("importandroidx.compose.ui.res.painterResource" !in fileText &&
            "importandroidx.compose.ui.res.*" !in fileText &&
            "androidx.compose.ui.res.painterResource" !in node.asSourceString()
        ) {
            return
        }
        val arg = node.valueArguments.firstOrNull() ?: return
        val argText = arg.asSourceString().replace(WHITESPACE, "")
        // 参数非字面量资源引用（变量、函数返回值）无法静态判定资源类型，放过。
        for (match in Regex("""R\.(mipmap|drawable)\.([A-Za-z0-9_]+)""").findAll(argText)) {
            val (kind, name) = match.destructured
            if (kind == "mipmap") {
                context.report(
                    ISSUE,
                    node,
                    context.getLocation(node),
                    "Do not pass a mipmap icon to painterResource; it is an adaptive " +
                        "icon and crashes on API 26+. Use rememberLauncherIconPainter instead.",
                )
                return
            }
            if (isAdaptiveIcon(context, name)) {
                context.report(
                    ISSUE,
                    node,
                    context.getLocation(node),
                    "Do not pass adaptive-icon drawable R.drawable.$name to " +
                        "painterResource; it crashes on API 26+. " +
                        "Use rememberLauncherIconPainter instead.",
                )
                return
            }
        }
    }

    private fun isAdaptiveIcon(context: JavaContext, name: String): Boolean {
        val folders = context.project.resourceFolders +
            context.project.generatedResourceFolders
        for (resDir in folders) {
            val drawableDirs = resDir.listFiles()
                ?.filter { it.isDirectory && it.name.startsWith("drawable") }
                ?: continue
            for (dir in drawableDirs) {
                val xml = File(dir, "$name.xml")
                if (xml.isFile && xmlRootElement(xml) == "adaptive-icon") return true
            }
        }
        return false
    }

    private fun xmlRootElement(file: File): String? =
        try {
            DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(file).documentElement?.tagName
        } catch (_: Exception) {
            null
        }
}
