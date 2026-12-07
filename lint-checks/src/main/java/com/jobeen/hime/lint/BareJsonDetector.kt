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
import org.jetbrains.uast.ULambdaExpression

/**
 * (c) 不得用裸 kotlinx.serialization.json.Json{}（用 JsonUtil 的共享实例）：
 * 原先各处 `Json { ignoreUnknownKeys = true }` 各建一份，同文件甚至建两份；
 * 收敛后共享实例只在 JsonUtil.kt 定义。
 *
 * 只报 builder 配置与某个 JsonUtil 共享实例完全相同的构造（{ignoreUnknownKeys}→
 * lenient、{ignoreUnknownKeys, encodeDefaults}→lenientEncodeDefaults、
 * {ignoreUnknownKeys, prettyPrint}→lenientPretty、{prettyPrint}→pretty）。
 * 配置不同的独立实例不报（ClipSyncWire 传输口径、CrossDeviceJson 2 空格缩进、
 * ShuangpinHints 2 空格缩进、IconThemeQrCodec isLenient 外部文本容忍、
 * SkinOverridesTest encodeDefaults=false 测试固件）；空 builder `Json {}` 不报
 * （与宽容口径语义不同，不可直接替换）。
 */
class BareJsonDetector : Detector(), Detector.UastScanner {

    companion object {
        @JvmField
        val ISSUE: Issue = Issue.create(
            id = "HimeBareJson",
            briefDescription = "Use a shared JsonUtil instance instead of a bare Json {}",
            explanation = """
                `Json { ignoreUnknownKeys = true }` (and the other configurations \
                already shared in `JsonUtil`) must not be constructed again in each \
                file: duplicated instances drift apart. Use the matching shared \
                instance from `JsonUtil` (`lenient`, `lenientEncodeDefaults`, \
                `lenientPretty`, `pretty`). Configurations that differ from every \
                shared instance keep their local instance.
                """.trimIndent(),
            category = Category.CORRECTNESS,
            priority = 6,
            severity = Severity.ERROR,
            implementation = Implementation(
                BareJsonDetector::class.java,
                Scope.JAVA_FILE_SCOPE,
            ),
        )
        // JsonUtil 共享配置对照：builder 内赋值的属性集合 -> 共享实例名。
        private val SHARED_CONFIGS = mapOf(
            setOf("ignoreUnknownKeys") to "lenient",
            setOf("ignoreUnknownKeys", "encodeDefaults") to "lenientEncodeDefaults",
            setOf("ignoreUnknownKeys", "prettyPrint") to "lenientPretty",
            setOf("prettyPrint") to "pretty",
        )
    }

    override fun getApplicableConstructorTypes(): List<String> =
        listOf("kotlinx.serialization.json.Json")

    override fun visitConstructor(context: JavaContext, node: UCallExpression, constructor: PsiMethod) {
        if (context.file.name == "JsonUtil.kt") return
        val lambda = node.valueArguments.firstOrNull() as? ULambdaExpression ?: return
        val instance = SHARED_CONFIGS[assignedNames(lambda)] ?: return
        context.report(
            ISSUE,
            node,
            context.getLocation(node),
            "Use JsonUtil.$instance instead of a bare Json {} with this configuration.",
        )
    }

    private fun assignedNames(lambda: ULambdaExpression): Set<String> {
        // builder lambda 只有简单赋值；以源码文本抽赋值左值，比依赖 UAST
        // 赋值节点形态更稳（此 lint 版本 lambda 体表达式只含非末尾语句，
        // 末尾赋值会漏）。
        return Regex("""([A-Za-z_][A-Za-z0-9_]*)\s*=""")
            .findAll(lambda.asSourceString())
            .map { it.groupValues[1] }
            .toSet()
    }
}
