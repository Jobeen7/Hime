// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.lint

import com.android.tools.lint.checks.infrastructure.LintDetectorTest
import com.android.tools.lint.detector.api.Detector
import com.android.tools.lint.detector.api.Issue

class TestHelperDuplicationDetectorTest : LintDetectorTest() {

    override fun getDetector(): Detector = TestHelperDuplicationDetector()

    override fun getIssues(): List<Issue> = listOf(TestHelperDuplicationDetector.ISSUE)

    fun testLocalRunWithTempDirIsError() {
        lint()
            .files(
                kotlin(
                    """
                    package test.pkg
                    import java.io.File
                    fun runWithTempDir(block: (File) -> Unit) {
                    }
                    """,
                ).indented(),
            )
            .allowMissingSdk()
            .run()
            .expect(
                """
                src/test/pkg/test.kt:3: Error: Do not define a local runWithTempDir; use com.jobeen.hime.testsupport.runWithTempDir instead. [HimeTestHelperDuplication]
                fun runWithTempDir(block: (File) -> Unit) {
                    ~~~~~~~~~~~~~~
                1 errors, 0 warnings
                """,
            )
    }

    fun testOtherHelperNameIsClean() {
        lint()
            .files(
                kotlin(
                    """
                    package test.pkg
                    import java.io.File
                    fun runWithTempDir_createsAndDeletes() {
                    }
                    """,
                ).indented(),
            )
            .allowMissingSdk()
            .run()
            .expectClean()
    }
}
