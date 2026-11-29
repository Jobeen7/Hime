// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

/**
 * 合并功能登记表（纯函数）：把 14 项已登记清单收敛为可门控的
 * 功能大类，状态供设置页展示与后续移植里程碑使用。
 * 本表仅做登记，不加载任何重依赖，性能影响可忽略。
 * 状态语义：floating_keyboard PREVIEW 仅几何 clamp 已被 KeyboardWindowGeometry 复用；
 * external_rime_ipc PREVIEW 仅编解码回显；script_extension OFFLINE 执行器零生产调用。
 */
object FeatureRegistry {

    enum class Category { LAYOUT, SCHEME, INPUT_STYLE, FLOATING, CLIPBOARD, BACKUP, AI_PLUGIN, ENGINE }

    enum class Status { READY, GATED, PLANNED, PREVIEW, OFFLINE }

    data class Entry(val id: String, val category: Category, val status: Status)

    val entries: List<Entry> = listOf(
        Entry("layout_yaml_import", Category.LAYOUT, Status.OFFLINE),
        Entry("layout_ini_import", Category.LAYOUT, Status.OFFLINE),
        Entry("layout_converter", Category.LAYOUT, Status.OFFLINE),
        Entry("scheme_presets", Category.SCHEME, Status.READY),
        Entry("neighbor_correct", Category.INPUT_STYLE, Status.READY),
        Entry("fuzzy_sound", Category.INPUT_STYLE, Status.PREVIEW),
        Entry("clipboard_chunk", Category.CLIPBOARD, Status.READY),
        Entry("floating_keyboard", Category.FLOATING, Status.PREVIEW),
        Entry("clipboard_sync", Category.CLIPBOARD, Status.OFFLINE),
        Entry("ai_assistant", Category.AI_PLUGIN, Status.PREVIEW),
        Entry("multilang_engine", Category.ENGINE, Status.PREVIEW),
        Entry("external_rime_ipc", Category.ENGINE, Status.PREVIEW),
        Entry("script_extension", Category.AI_PLUGIN, Status.OFFLINE),
        Entry("backup_unified", Category.BACKUP, Status.READY)
    )

    fun byCategory(category: Category): List<Entry> = entries.filter { it.category == category }

    fun readyIds(): List<String> = entries.filter { it.status == Status.READY }.map { it.id }
}
