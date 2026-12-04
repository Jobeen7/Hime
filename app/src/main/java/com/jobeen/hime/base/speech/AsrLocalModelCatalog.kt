// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.base.speech

/**
 * D03 本地 ASR 模型映射（纯数据，不触网络、不下载、不写盘）：
 * 只存 vendorId → modelId 映射，不再自带模型条目。
 *
 * 唯一事实源是 [OfflineAsrModelCatalog.MODELS]（模型事实：架构、体积、
 * 下载地址）；本映射的唯一来源是 [AsrVendorRegistry] 本地 7 项的
 * localModelId，增删模型只改注册表一处，此处自动跟随，不人工对齐。
 *
 * 诚实口径（Q34）：7 项本地模型的下载源均未核对——下载地址、体积、
 * 许可证均未逐项核对，在逐项核对前一律不可下载；下载可否由
 * [AsrModelManager.download] 按“发布包布局已核对 + 发布摘要可得”
 * 逐项判定，绝不虚构可下载模型。就绪判定口径统一见
 * [AsrVendorRegistry.availability]（本地项：modelId 在就绪集内即
 * AVAILABLE，否则 MODEL_NOT_DOWNLOADED）。
 *
 * 本目录不含 Hime 自有离线模型：离线编目唯一事实源是
 * [OfflineAsrModelCatalog]。
 */
object AsrLocalModelCatalog {

    /** vendorId → modelId，派生自注册表本地项，不另存条目。 */
    val MODEL_BY_VENDOR: Map<String, String> =
        AsrVendorRegistry.localVendors()
            .mapNotNull { descriptor -> descriptor.localModelId?.let { descriptor.id to it } }
            .toMap()

    fun modelIdFor(vendorId: String?): String? = vendorId?.let { MODEL_BY_VENDOR[it] }

    fun vendorIdFor(modelId: String?): String? =
        modelId?.let { id -> MODEL_BY_VENDOR.entries.firstOrNull { it.value == id }?.key }
}
