// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

import com.jobeen.hime.engine.data.EngineMessage

/**
 * 方案选择器行与双拼判定（纯函数）：双拼方案归组、双拼 kind 判定
 * 唯一口径。原挂在已删除的方案目录文件里，随该文件删除迁到此处，
 * 逻辑原样保留。
 */
object SchemaPickerRows {

    /** 方案选择器行：分组头不可选；方案行可为分组子项。 */
    data class Row(
        val schema: EngineMessage.Schema? = null,
        val isGroupHeader: Boolean = false,
        val groupKey: String = "",
        val isGroupChild: Boolean = false,
    ) {
        companion object {
            /** 双拼分组键。 */
            const val GROUP_SHUANGPIN = "shuangpin"
        }
    }

    /**
     * 是否双拼方案：kind 含 DoublePinyin。双拼判定的唯一口径：
     * `EngineMessageConverter.applySchemaKind` 与方案选择器分组都调此处，
     * 不再各写一份。
     */
    fun isDoublePinyinKind(kind: String): Boolean =
        kind.contains("DoublePinyin", ignoreCase = true)

    /**
     * 方案过滤：只留可选项——id 非空、按 id 去重（首个为准），保持原顺序。
     * 启用口径本身在上游（KeyboardStateManager 只传用户启用的方案 id），
     * 这里只防脏数据（空 id、重复 id）进选择器。
     */
    fun filterSelectableSchemes(schemes: List<EngineMessage.Schema>): List<EngineMessage.Schema> {
        val seen = HashSet<String>()
        return schemes.filter { it.id.isNotBlank() && seen.add(it.id) }
    }

    /**
     * 方案选择器行：先过滤，再把双拼方案（内置与自定义不分）归到一个
     * “双拼”分组头下。分组头插在首个双拼方案的位置，组内顺序与原顺序
     * 一致，其余方案顺序不变；无双拼方案时不产生分组头。
     */
    fun buildSchemaPickerRows(schemes: List<EngineMessage.Schema>): List<Row> {
        val selectable = filterSelectableSchemes(schemes)
        val shuangpin = selectable.filter { isDoublePinyinKind(it.kind) }
        if (shuangpin.isEmpty()) {
            return selectable.map { Row(schema = it) }
        }
        val rows = ArrayList<Row>(selectable.size + 1)
        var headerAdded = false
        for (scheme in selectable) {
            if (isDoublePinyinKind(scheme.kind)) {
                if (!headerAdded) {
                    rows += Row(isGroupHeader = true, groupKey = Row.GROUP_SHUANGPIN)
                    rows += shuangpin.map { Row(schema = it, isGroupChild = true) }
                    headerAdded = true
                }
                // 后续双拼已随首个双拼一次归组，不再重复加
            } else {
                rows += Row(schema = scheme)
            }
        }
        return rows
    }
}
