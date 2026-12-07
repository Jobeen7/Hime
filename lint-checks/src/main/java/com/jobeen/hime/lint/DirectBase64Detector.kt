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
 * (d2) Base64 不得直调 android.util.Base64（C10 残留）：宿主内所有 Base64
 * 操作必经 base/speech/cloud/Base64Codec（生产 Android 实现，JVM 单测注
 * 入 JDK 实现；android.util.Base64 在 JVM 单测里只是桩，验不了编解码）。
 *
 * 豁免：Base64Codec.kt 自身（Android 实现本体）；SecretStore.kt（Keystore
 * 信封格式已钉死 NO_WRAP 双向、由 SecretStore 测试覆盖，N7-P3-2 只点名
 * BackupManager，不动安全核心）。
 */
class DirectBase64Detector : Detector(), Detector.UastScanner {

    companion object {
        @JvmField
        val ISSUE: Issue = Issue.create(
            id = "HimeDirectBase64",
            briefDescription = "Use Base64Codec instead of android.util.Base64 directly",
            explanation = """
                All Base64 operations in the app must go through `Base64Codec` \
                (production: Android implementation; JVM unit tests: injected JDK \
                implementation, because `android.util.Base64` is only a stub on the \
                JVM and cannot verify encoding). Calling `android.util.Base64` \
                directly bypasses that seam and breaks JVM tests.
                """.trimIndent(),
            category = Category.CORRECTNESS,
            priority = 6,
            severity = Severity.ERROR,
            implementation = Implementation(
                DirectBase64Detector::class.java,
                Scope.JAVA_FILE_SCOPE,
            ),
        )
    }

    override fun getApplicableMethodNames(): List<String> =
        listOf("encodeToString", "decode", "encode")

    override fun visitMethodCall(context: JavaContext, node: UCallExpression, method: PsiMethod) {
        val fileName = context.file.name
        if (fileName == "Base64Codec.kt" || fileName == "SecretStore.kt") return
        // 解析优先（实仓可解析时最准）；lint 测试环境解析不到时退到接收者文本。
        val resolvedBase64 = try {
            method.containingClass?.qualifiedName == "android.util.Base64"
        } catch (_: Exception) {
            false
        }
        val receiver = node.receiver?.asSourceString()?.replace(Regex("\\s"), "")
        val textBase64 = receiver == "android.util.Base64" ||
            (receiver == "Base64" &&
                "importandroid.util.Base64" in context.file.readText().replace(Regex("\\s"), ""))
        if (!resolvedBase64 && !textBase64) return
        context.report(
            ISSUE,
            node,
            context.getLocation(node),
            "Do not call android.util.Base64 directly; use Base64Codec instead.",
        )
    }
}
