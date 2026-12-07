// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.lint

import com.android.tools.lint.checks.infrastructure.LintDetectorTest
import com.android.tools.lint.detector.api.Detector
import com.android.tools.lint.detector.api.Issue

class AdaptiveIconPainterDetectorTest : LintDetectorTest() {

    override fun getDetector(): Detector = AdaptiveIconPainterDetector()

    override fun getIssues(): List<Issue> = listOf(AdaptiveIconPainterDetector.ISSUE)

    // lint 测试环境无 Compose 依赖，import 解析不到会触发 ResolveChecker；
    // 给 painterResource 一个最小桩（与 Json 桩同款做法）。
    private fun painterResourceStub() = kotlin(
        """
        package androidx.compose.ui.res
        fun painterResource(id: Int): Any = TODO()
        """,
    ).indented()

    fun testAdaptiveIconDrawableIsError() {
        lint()
            .files(
                painterResourceStub(),
                kotlin(
                    """
                    package test.pkg
                    import androidx.compose.ui.res.painterResource
                    fun test() {
                        val p = painterResource(R.drawable.ic_adaptive)
                    }
                    """,
                ).indented(),
                xml(
                    "res/drawable/ic_adaptive.xml",
                    """
                    <adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
                        <background android:drawable="@color/white" />
                        <foreground android:drawable="@drawable/ic_fg" />
                    </adaptive-icon>
                    """,
                ).indented(),
            )
            .allowMissingSdk()
            .run()
            .expect(
                """
                src/test/pkg/test.kt:4: Error: Do not pass adaptive-icon drawable R.drawable.ic_adaptive to painterResource; it crashes on API 26+. Use rememberLauncherIconPainter instead. [HimeAdaptiveIconPainter]
                    val p = painterResource(R.drawable.ic_adaptive)
                            ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~
                1 errors, 0 warnings
                """,
            )
    }

    fun testMipmapIsError() {
        lint()
            .files(
                painterResourceStub(),
                kotlin(
                    """
                    package test.pkg
                    import androidx.compose.ui.res.painterResource
                    fun test() {
                        val p = painterResource(R.mipmap.ic_launcher)
                    }
                    """,
                ).indented(),
                xml(
                    "res/mipmap-anydpi-v26/ic_launcher.xml",
                    """
                    <adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
                        <background android:drawable="@color/white" />
                        <foreground android:drawable="@drawable/ic_fg" />
                    </adaptive-icon>
                    """,
                ).indented(),
            )
            .allowMissingSdk()
            .run()
            .expect(
                """
                src/test/pkg/test.kt:4: Error: Do not pass a mipmap icon to painterResource; it is an adaptive icon and crashes on API 26+. Use rememberLauncherIconPainter instead. [HimeAdaptiveIconPainter]
                    val p = painterResource(R.mipmap.ic_launcher)
                            ~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~
                1 errors, 0 warnings
                """,
            )
    }

    fun testVectorDrawableIsClean() {
        lint()
            .files(
                painterResourceStub(),
                kotlin(
                    """
                    package test.pkg
                    import androidx.compose.ui.res.painterResource
                    fun test() {
                        val p = painterResource(R.drawable.ic_vector)
                    }
                    """,
                ).indented(),
                xml(
                    "res/drawable/ic_vector.xml",
                    """
                    <vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="24dp" android:height="24dp" android:viewportWidth="24" android:viewportHeight="24">
                        <path android:fillColor="#000000" android:pathData="M0,0h24v24H0z" />
                    </vector>
                    """,
                ).indented(),
            )
            .allowMissingSdk()
            .run()
            .expectClean()
    }

    fun testNonResourceArgumentIsClean() {
        lint()
            .files(
                painterResourceStub(),
                kotlin(
                    """
                    package test.pkg
                    import androidx.compose.ui.res.painterResource
                    fun test(resId: Int) {
                        val p = painterResource(resId)
                    }
                    """,
                ).indented(),
            )
            .allowMissingSdk()
            .run()
            .expectClean()
    }
}
