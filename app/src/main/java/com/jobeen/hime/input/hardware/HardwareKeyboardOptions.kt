// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input.hardware

/**
 * 硬件键盘（外接/物理键盘）选项（C05）。
 *
 * 结构按外接键盘设置页的通用分段：语言切换、工具快捷键、候选翻页、
 * 候选跟随浮窗、游戏直通。默认值与参考实现一致：语言切换与工具
 * 快捷键默认开、候选跟随默认开、游戏直通默认关、底部通栏默认关。
 * 本类只存值，不读 Android：解析与持久化见 [HardwareKeyboardPrefs]。
 */
data class HardwareKeyboardOptions(
    /** Ctrl + 空格：依次切换已启用的语言。 */
    val ctrlSpace: Boolean = true,
    /** 单独轻按 Shift：在当前语言和英文之间切换。 */
    val shiftTap: Boolean = true,
    /** 候选跟随光标：候选条显示在光标旁边（外接键盘光标跟随候选条）。 */
    val followCursor: Boolean = true,
    /** 自动避开输入区域：候选条不挡住正在输入的地方。 */
    val avoidEditor: Boolean = true,
    /** 靠边停靠：候选条拖到屏幕边缘时贴边停靠。 */
    val dockAtEdge: Boolean = true,
    /** 候选翻页：减号和等号（− 上一页 / = 下一页）。 */
    val pageMinusEquals: Boolean = true,
    /** 候选翻页：中括号（[ 上一页 / ] 下一页）。 */
    val pageBrackets: Boolean = true,
    /** 候选翻页：逗号和句号（, 上一页 / . 下一页，含 < / >）。 */
    val pageCommaPeriod: Boolean = true,
    /** 底部候选：停靠到底边时候选栏铺满屏幕宽度。 */
    val bottomBar: Boolean = false,
    /** 联想也显示在候选条里；关时联想只在工具条上。 */
    val associationInWindow: Boolean = false,
    /** 游戏直通：在游戏里不弹键盘，按键直接给游戏。 */
    val gamePassthrough: Boolean = false,
    /** 工具快捷键（Ctrl+. / Ctrl+回车 / Alt+V / Alt+H）。关后交给应用。 */
    val toolShortcuts: Boolean = true,
    /** 锁定浮窗位置：工具条固定在当前位置，不能拖动。 */
    val lockPosition: Boolean = false,
    /**
     * 浮窗固定在屏幕哪一边；null = 自由拖动（默认）。固定时工具条贴
     * 那一边、不能拖；候选条仍跟到正在打字的那一行旁边，不知道
     * 光标在哪时才贴着工具条放。
     */
    val fixedEdge: HardwareToolbarEdge? = null,
    /** 单独选了直通的应用包名：接外接键盘时不显示工具条，按键直接给应用。 */
    val passthroughApps: Set<String> = emptySet(),
)

/** 外接键盘浮窗可以固定的四条边；[key] 是存在设置里的值。 */
enum class HardwareToolbarEdge(val key: String) {
    TOP("top"),
    BOTTOM("bottom"),
    LEFT("left"),
    RIGHT("right");

    companion object {
        fun fromKey(key: String?): HardwareToolbarEdge? =
            entries.firstOrNull { it.key == key }
    }
}
