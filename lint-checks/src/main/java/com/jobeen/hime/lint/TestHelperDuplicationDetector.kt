// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.lint

import com.android.tools.lint.client.api.UElementHandler
import com.android.tools.lint.detector.api.Category
import com.android.tools.lint.detector.api.Detector
import com.android.tools.lint.detector.api.Implementation
import com.android.tools.lint.detector.api.Issue
import com.android.tools.lint.detector.api.JavaContext
import com.android.tools.lint.detector.api.Scope
import com.android.tools.lint.detector.api.Severity
import org.jetbrains.uast.UElement
import org.jetbrains.uast.UMethod

/**
 * (d1) 测试不得自带 runWithTempDir（C14 回归）：共享 helper 在
 * testsupport/TestSupport.kt，新增测试文件自带本地同名函数即重复
 * （ClipSyncCoordinatorTest 曾自带一份，前缀不同而已，语义相同）。
 *
 * 只报与共享 helper 同名的函数定义（runWithTempDir／runWithTempDirSuspend），
 * TestSupport.kt 自身定义豁免。shortcut: 只认这两个名字，第二个共享 helper
 * 重复时须把名字加进本规则（见 lint-checks/README.md）。
 */
class TestHelperDuplicationDetector : Detector(), Detector.UastScanner {

    companion object {
        @JvmField
        val ISSUE: Issue = Issue.create(
            id = "HimeTestHelperDuplication",
            briefDescription = "Do not redefine the shared runWithTempDir test helper",
            explanation = """
                The shared temporary-directory test helper lives in \
                `testsupport/TestSupport.kt` (`runWithTempDir` / \
                `runWithTempDirSuspend`). Defining a local function with the same \
                name in another test file duplicates it (a C14 regression: the \
                copies drift apart). Delete the local copy and import the shared one.
                """.trimIndent(),
            category = Category.TESTING,
            priority = 5,
            severity = Severity.ERROR,
            implementation = Implementation(
                TestHelperDuplicationDetector::class.java,
                Scope.JAVA_FILE_SCOPE,
            ),
        )
    }

    override fun getApplicableUastTypes(): List<Class<out UElement>> =
        listOf(UMethod::class.java)

    // Detector 本身没有 visitMethod(JavaContext, UMethod)（lint 32：UMethod
    // 分发走 UElementHandler），故在此覆写 createUastHandler。
    override fun createUastHandler(context: JavaContext): UElementHandler =
        object : UElementHandler() {
            override fun visitMethod(node: UMethod) {
                if (node.name !in setOf("runWithTempDir", "runWithTempDirSuspend")) return
                if (context.file.name == "TestSupport.kt") return
                context.report(
                    ISSUE,
                    node,
                    context.getNameLocation(node),
                    "Do not define a local ${node.name}; " +
                        "use com.jobeen.hime.testsupport.${node.name} instead.",
                )
            }
        }
}
