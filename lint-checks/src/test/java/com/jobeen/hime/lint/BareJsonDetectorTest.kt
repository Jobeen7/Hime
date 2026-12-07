// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.lint

import com.android.tools.lint.checks.infrastructure.LintDetectorTest
import com.android.tools.lint.detector.api.Detector
import com.android.tools.lint.detector.api.Issue

class BareJsonDetectorTest : LintDetectorTest() {

    override fun getDetector(): Detector = BareJsonDetector()

    override fun getIssues(): List<Issue> = listOf(BareJsonDetector.ISSUE)

    // Minimal kotlinx.serialization.json stub: the lint test classpath has no
    // kotlinx-serialization, so constructor resolution needs this stub.
    private fun jsonStub() = kotlin(
        """
        package kotlinx.serialization.json
        class JsonBuilder {
            var ignoreUnknownKeys: Boolean = false
            var encodeDefaults: Boolean = false
            var prettyPrint: Boolean = false
            var prettyPrintIndent: String = "    "
            var explicitNulls: Boolean = true
            var coerceInputValues: Boolean = false
            var isLenient: Boolean = false
        }
        class Json(builderAction: JsonBuilder.() -> Unit)
        """,
    ).indented()

    fun testBareLenientIsError() {
        lint()
            .files(
                jsonStub(),
                kotlin(
                    """
                    package test.pkg
                    import kotlinx.serialization.json.Json
                    fun test() {
                        val json = Json { ignoreUnknownKeys = true }
                    }
                    """,
                ).indented(),
            )
            .allowMissingSdk()
            .run()
            .expect(
                """
                src/test/pkg/test.kt:4: Error: Use JsonUtil.lenient instead of a bare Json {} with this configuration. [HimeBareJson]
                    val json = Json { ignoreUnknownKeys = true }
                               ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~
                1 errors, 0 warnings
                """,
            )
    }

    fun testBareLenientPrettyIsError() {
        lint()
            .files(
                jsonStub(),
                kotlin(
                    """
                    package test.pkg
                    import kotlinx.serialization.json.Json
                    fun test() {
                        val json = Json { ignoreUnknownKeys = true; prettyPrint = true }
                    }
                    """,
                ).indented(),
            )
            .allowMissingSdk()
            .run()
            .expect(
                """
                src/test/pkg/test.kt:4: Error: Use JsonUtil.lenientPretty instead of a bare Json {} with this configuration. [HimeBareJson]
                    val json = Json { ignoreUnknownKeys = true; prettyPrint = true }
                               ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~
                1 errors, 0 warnings
                """,
            )
    }

    fun testBarePrettyIsError() {
        lint()
            .files(
                jsonStub(),
                kotlin(
                    """
                    package test.pkg
                    import kotlinx.serialization.json.Json
                    fun test() {
                        val json = Json { prettyPrint = true }
                    }
                    """,
                ).indented(),
            )
            .allowMissingSdk()
            .run()
            .expect(
                """
                src/test/pkg/test.kt:4: Error: Use JsonUtil.pretty instead of a bare Json {} with this configuration. [HimeBareJson]
                    val json = Json { prettyPrint = true }
                               ~~~~~~~~~~~~~~~~~~~~~~~~~~~
                1 errors, 0 warnings
                """,
            )
    }

    fun testDifferentConfigIsClean() {
        lint()
            .files(
                jsonStub(),
                kotlin(
                    """
                    package test.pkg
                    import kotlinx.serialization.json.Json
                    fun test() {
                        val json = Json { ignoreUnknownKeys = true; isLenient = true }
                    }
                    """,
                ).indented(),
            )
            .allowMissingSdk()
            .run()
            .expectClean()
    }
}
