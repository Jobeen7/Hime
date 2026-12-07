// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.lint

import com.android.tools.lint.checks.infrastructure.LintDetectorTest
import com.android.tools.lint.detector.api.Detector
import com.android.tools.lint.detector.api.Issue

class DirectBase64DetectorTest : LintDetectorTest() {

    override fun getDetector(): Detector = DirectBase64Detector()

    override fun getIssues(): List<Issue> = listOf(DirectBase64Detector.ISSUE)

    fun testDirectEncodeIsError() {
        lint()
            .files(
                kotlin(
                    """
                    package test.pkg
                    fun test() {
                        val s = android.util.Base64.encodeToString(byteArrayOf(1), android.util.Base64.NO_WRAP)
                    }
                    """,
                ).indented(),
            )
            .allowMissingSdk()
            .run()
            .expect(
                """
                src/test/pkg/test.kt:3: Error: Do not call android.util.Base64 directly; use Base64Codec instead. [HimeDirectBase64]
                    val s = android.util.Base64.encodeToString(byteArrayOf(1), android.util.Base64.NO_WRAP)
                            ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~
                1 errors, 0 warnings
                """,
            )
    }

    fun testCodecReceiverIsClean() {
        lint()
            .files(
                kotlin(
                    """
                    package test.pkg
                    interface Base64Codec {
                        fun encodeToString(bytes: ByteArray): String
                    }
                    fun test(codec: Base64Codec) {
                        val s = codec.encodeToString(byteArrayOf(1))
                    }
                    """,
                ).indented(),
            )
            .allowMissingSdk()
            .run()
            .expectClean()
    }
}
