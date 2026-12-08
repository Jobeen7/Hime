// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.scheme

/** 检测严重程度：顺序即报告排序依据。 */
enum class Severity { FATAL, ERROR, WARNING, INFO }

/** 检测修复动作（只有 4 种）：生成 default.yaml、补进/删出 schema_list、去 BOM。 */
enum class FixKind { CREATE_DEFAULT, APPEND_TO_LIST, REMOVE_FROM_LIST, REMOVE_BOM }

/** 一项可修复内容：目标文件（包内相对路径）、关联 schema id。 */
data class HealthFix(
    val kind: FixKind,
    val targetFile: String,
    val schemaId: String?,
    val detail: String,
)

/** 一条检测项：严重程度、说明、可选修复（null = 只报错不自动修）。 */
data class HealthItem(
    val severity: Severity,
    val message: String,
    val fix: HealthFix?,
)

enum class ReportStatus { HEALTHY, REPAIRABLE, BROKEN }

/** 体检报告：HEALTHY 无问题；REPAIRABLE 有问题但都可修或仅为警告；BROKEN 有修不了的致命/错误。 */
data class HealthReport(
    val status: ReportStatus,
    val items: List<HealthItem>,
) {
    companion object {
        fun of(items: List<HealthItem>): HealthReport {
            val sorted = items.sortedBy { it.severity.ordinal }
            val status = when {
                sorted.isEmpty() -> ReportStatus.HEALTHY
                sorted.any { (it.severity == Severity.FATAL || it.severity == Severity.ERROR) && it.fix == null } ->
                    ReportStatus.BROKEN
                else -> ReportStatus.REPAIRABLE
            }
            return HealthReport(status, sorted)
        }
    }
}
