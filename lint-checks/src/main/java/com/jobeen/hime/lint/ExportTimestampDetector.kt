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
import org.jetbrains.uast.UCallExpression

/**
 * (b) 出口／展示时间戳不得手写 SimpleDateFormat（FileStamp 是唯一口径）：
 * 各处原来手写 "yyyyMMdd-HHmmss" 等格式串，一改多处漏改；收敛后格式串只在
 * FileStamp.kt 定义，调用方用 FileStamp.stamp/exportStamp/formatDisplay。
 *
 * 只报 FileStamp 口径的格式串（字面量，或 FileStamp.*_PATTERN 常量引用），
 * 不报协议／解析用格式：FileStamp.kt 自身定义豁免；ClipSyncWire.kt 的
 * 多格式回落解析数组豁免；WebDAV HTTP 日期、日志时间、统计月桶（"yyyyMM"/
 * "yyyy"）等非 FileStamp 口径格式不在本规则内。
 */
class ExportTimestampDetector : Detector(), Detector.UastScanner {

    companion object {
        @JvmField
        val ISSUE: Issue = Issue.create(
            id = "HimeExportTimestamp",
            briefDescription = "Use FileStamp instead of SimpleDateFormat for timestamps",
            explanation = """
                Timestamp formats live in exactly one place, `FileStamp` \
                (`stamp`, `exportStamp`, `formatDisplay`, `formatDisplaySeconds`). \
                Constructing `SimpleDateFormat` with a `FileStamp` pattern (literal or \
                `FileStamp.*_PATTERN` constant) duplicates that format and drifts when \
                the format changes. Use the `FileStamp` function instead.
                """.trimIndent(),
            category = Category.CORRECTNESS,
            priority = 6,
            severity = Severity.ERROR,
            implementation = Implementation(
                ExportTimestampDetector::class.java,
                Scope.JAVA_FILE_SCOPE,
            ),
        )
        // FileStamp 口径的格式串：文件名戳字面量与展示格式字面量。
        private val FILENAME_PATTERNS = setOf(
            "yyyyMMdd", "yyyyMMdd-HHmmss", "yyyyMMdd-HHmm", "yyyyMMdd_HHmmss",
        )
        private val DISPLAY_LITERAL_PATTERNS = setOf(
            "yyyy-MM-dd HH:mm", "yyyy-MM-dd HH:mm:ss",
        )
        private val PATTERN_TO_FILE_STAMP_FN = mapOf(
            "DAY_PATTERN" to "dayStamp",
            "STAMP_PATTERN" to "stamp",
            "EXPORT_PATTERN" to "exportStamp",
            "DISPLAY_PATTERN" to "formatDisplay",
            "DISPLAY_SECONDS_PATTERN" to "formatDisplaySeconds",
        )
    }

    override fun getApplicableConstructorTypes(): List<String> =
        listOf("java.text.SimpleDateFormat")

    override fun visitConstructor(context: JavaContext, node: UCallExpression, constructor: PsiMethod) {
        val fileName = context.file.name
        if (fileName == "FileStamp.kt" || fileName == "ClipSyncWire.kt") return
        val arg = node.valueArguments.firstOrNull() ?: return
        // 字面量格式串：以源码文本判定（ULiteralExpression.value 在此 lint
        // 版本对 Kotlin 字符串字面量取不到值；源码文本的引号即字面量标志）。
        val argText = arg.asSourceString()
        if (argText.startsWith("\"") && argText.endsWith("\"")) {
            val literal = argText.removeSurrounding("\"")
            if (literal in FILENAME_PATTERNS || literal in DISPLAY_LITERAL_PATTERNS) {
                context.report(
                    ISSUE,
                    node,
                    context.getLocation(node),
                    "Do not construct SimpleDateFormat with the \"$literal\" pattern; " +
                        "use FileStamp instead.",
                )
            }
            return
        }
        // 非常量格式串（变量、拼接）无法静态判定，放过。
        // 空白模式会在 token 间插空格，正则前先归一化。
        val match = Regex("""FileStamp\.(DAY|STAMP|EXPORT|DISPLAY|DISPLAY_SECONDS)_PATTERN""")
            .find(argText.replace(Regex("\\s"), "")) ?: return
        val constName = match.value.substringAfter(".")
        val fn = PATTERN_TO_FILE_STAMP_FN[constName] ?: return
        context.report(
            ISSUE,
            node,
            context.getLocation(node),
            "Do not construct SimpleDateFormat with FileStamp.$constName; " +
                "use FileStamp.$fn instead.",
        )
    }
}
