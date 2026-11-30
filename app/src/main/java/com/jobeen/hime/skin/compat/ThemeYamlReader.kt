// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.compat

/**
 * YAML 主题解析薄入口：走 [ThemeModelBuilder]（手写节点树直读）。
 * 旧的两空格子集解析已删除——真实主题文件是嵌套模型（颜色/配色方案/
 * 预置键盘），子集会静默丢字段，不得冒充直读。
 */
object ThemeYamlReader {

    fun parse(yamlText: String, fallbackId: String): CompatLayout? {
        if (yamlText.isBlank()) return null
        return ThemeModelBuilder.parseTheme(yamlText, fallbackId)?.layout
    }
}
