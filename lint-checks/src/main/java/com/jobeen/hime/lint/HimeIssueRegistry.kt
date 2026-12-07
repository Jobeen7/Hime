// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.lint

import com.android.tools.lint.client.api.IssueRegistry
import com.android.tools.lint.client.api.Vendor
import com.android.tools.lint.detector.api.Issue

/**
 * Hime 自定义规则注册表（nowinandroid NiaIssueRegistry 同款写法）。
 * 经 META-INF/services/com.android.tools.lint.client.api.IssueRegistry 注册，
 * app 由 lintChecks(project(":lint-checks")) 接入。
 */
class HimeIssueRegistry : IssueRegistry() {
    override val vendor: Vendor = Vendor("Hime")

    override val issues: List<Issue>
        get() = listOf(
            AdaptiveIconPainterDetector.ISSUE,
            ExportTimestampDetector.ISSUE,
            BareJsonDetector.ISSUE,
            TestHelperDuplicationDetector.ISSUE,
            DirectBase64Detector.ISSUE,
        )
}
