// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.lint

import com.android.tools.lint.checks.infrastructure.LintDetectorTest
import com.android.tools.lint.detector.api.Detector
import com.android.tools.lint.detector.api.Issue

class ExportTimestampDetectorTest : LintDetectorTest() {

    override fun getDetector(): Detector = ExportTimestampDetector()

    override fun getIssues(): List<Issue> = listOf(ExportTimestampDetector.ISSUE)

    fun testExportPatternLiteralIsError() {
        lint()
            .files(
                kotlin(
                    """
                    package test.pkg
                    import java.text.SimpleDateFormat
                    import java.util.Locale
                    fun test() {
                        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)
                    }
                    """,
                ).indented(),
            )
            .allowMissingSdk()
            .run()
            .expect(
                """
                src/test/pkg/test.kt:5: Error: Do not construct SimpleDateFormat with the "yyyyMMdd_HHmmss" pattern; use FileStamp instead. [HimeExportTimestamp]
                    val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)
                                ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~
                1 errors, 0 warnings
                """,
            )
    }

    fun testFileStampConstantIsError() {
        lint()
            .files(
                kotlin(
                    """
                    package test.pkg
                    import java.text.SimpleDateFormat
                    import java.util.Locale
                    fun test() {
                        val stamp = SimpleDateFormat(FileStamp.DISPLAY_PATTERN, Locale.getDefault())
                    }
                    """,
                ).indented(),
            )
            .allowMissingSdk()
            .run()
            .expect(
                """
                src/test/pkg/test.kt:5: Error: Do not construct SimpleDateFormat with FileStamp.DISPLAY_PATTERN; use FileStamp.formatDisplay instead. [HimeExportTimestamp]
                    val stamp = SimpleDateFormat(FileStamp.DISPLAY_PATTERN, Locale.getDefault())
                                ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~
                1 errors, 0 warnings
                """,
            )
    }

    fun testProtocolPatternIsClean() {
        lint()
            .files(
                kotlin(
                    """
                    package test.pkg
                    import java.text.SimpleDateFormat
                    import java.util.Locale
                    fun test() {
                        val stamp = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss z", Locale.US)
                    }
                    """,
                ).indented(),
            )
            .allowMissingSdk()
            .run()
            .expectClean()
    }
}
