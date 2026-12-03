// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.base.speech

/**
 * D03 本地 ASR 模型目录（纯数据，不触网络、不下载、不写盘）：
 * 7 项本地供应商各一项模型条目，与 AsrVendorRegistry 的本地 7 项
 * 一一对应（vendorId／modelId 同源）。
 *
 * 诚实口径（Q34）：7 项的模型文件下载地址、体积、许可证均未逐项
 * 核对——GigaAm 仅代码有载，README 的本地清单里没有它，下载源
 * 尤其未核对。在逐项核对前，全部 7 项 downloadSourceVerified
 * 均为 false、downloadUrl 均为 null，isDownloadable 一律 false，
 * downloadableModels 一律空集；绝不虚构可下载模型。下载源核对
 * 通过后逐项把对应条目标为已核对并填真实下载地址，不批量翻。
 *
 * 本目录不含 Hime 自有离线模型：离线编目唯一事实源是
 * [OfflineAsrModelCatalog]，可下载与否由 [AsrModelManager.download]
 * 按“发布包布局已核对 + 发布摘要可得”逐项判定。
 */
data class AsrLocalModelEntry(
    val vendorId: String,
    val modelId: String,
    val downloadSourceVerified: Boolean = false,
    val downloadUrl: String? = null,
)

object AsrLocalModelCatalog {
    val ENTRIES: List<AsrLocalModelEntry> = listOf(
        AsrLocalModelEntry(vendorId = "sensevoice", modelId = "sensevoice"),
        AsrLocalModelEntry(vendorId = "funasr_nano", modelId = "funasr_nano"),
        AsrLocalModelEntry(vendorId = "qwen3_asr", modelId = "qwen3_asr"),
        AsrLocalModelEntry(vendorId = "parakeet", modelId = "parakeet"),
        // GigaAm（Q34）：下载源未核对，核对前不接入、不标可下载。
        AsrLocalModelEntry(vendorId = "giga_am", modelId = "giga_am"),
        AsrLocalModelEntry(vendorId = "firered_asr", modelId = "firered_asr"),
        AsrLocalModelEntry(vendorId = "x_asr", modelId = "x_asr"),
    )

    fun all(): List<AsrLocalModelEntry> = ENTRIES

    fun entryFor(vendorId: String?): AsrLocalModelEntry? =
        ENTRIES.firstOrNull { it.vendorId == vendorId }

    fun entryForModel(modelId: String?): AsrLocalModelEntry? =
        ENTRIES.firstOrNull { it.modelId == modelId }

    /** 仅下载源已核对的条目才可下载；当前 7 项全部未核对，一律 false。 */
    fun isDownloadable(modelId: String): Boolean =
        entryForModel(modelId)?.downloadSourceVerified == true &&
            entryForModel(modelId)?.downloadUrl != null

    /** 当前为空集（7 项下载源均未核对）；核对后逐项加入。 */
    fun downloadableModels(): List<AsrLocalModelEntry> =
        ENTRIES.filter { isDownloadable(it.modelId) }

    /** 模型就绪状态：就绪集内为 AVAILABLE，否则 MODEL_NOT_DOWNLOADED。 */
    fun statusOf(modelId: String?, readyModelIds: Set<String>): AsrVendorAvailability =
        if (modelId != null && modelId in readyModelIds) {
            AsrVendorAvailability.AVAILABLE
        } else {
            AsrVendorAvailability.MODEL_NOT_DOWNLOADED
        }
}
