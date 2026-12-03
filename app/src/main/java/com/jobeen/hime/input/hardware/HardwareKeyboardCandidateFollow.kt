// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input.hardware

/**
 * 外接键盘光标跟随候选条放置（C05，纯函数，可 JVM 单测）。
 *
 * 行为（并入本项的外接键盘光标跟随候选条 + 状态条）：
 * - 跟随光标开且知道光标位置时，候选条贴在光标所在行旁边：
 *   上方放得下放上方，放不下改下方，最后钳制进屏；
 * - 自动避开输入区域开时，候选条压住正在输入的那一行就上下挪开；
 * - 浮窗固定在某一边时，工具条贴那一边不动，候选条仍跟光标，
 *   不知道光标在哪时才贴着工具条放；
 * - 底部候选开且停靠到底边时，候选栏铺满屏幕宽度、贴底。
 *
 * 全部坐标为像素；调用方负责把光标锚点（输入连接的插入点
 * 附近矩形）与候选条实测尺寸传进来。本函数只算位置，不碰视图，
 * 真浮动候选视图待悬浮宿主合入后挂接（见登记注）。
 */
object HardwareKeyboardCandidateFollow {

    /** 候选条与光标/屏幕边缘的间距（像素）。 */
    const val MARGIN_PX = 8

    /** 光标锚点：屏幕坐标的矩形（左/上/右/下，像素）。 */
    data class CursorAnchor(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        val width: Int get() = right - left
        val height: Int get() = bottom - top
    }

    /** 算出的放置位置：左上角屏幕坐标；[dockedBottom] 为底部通栏贴底。 */
    data class Placement(
        val x: Int,
        val y: Int,
        val dockedBottom: Boolean,
        val followsCursor: Boolean,
    )

    fun place(
        anchor: CursorAnchor?,
        cardW: Int,
        cardH: Int,
        viewportW: Int,
        viewportH: Int,
        editor: CursorAnchor?,
        options: HardwareKeyboardOptions,
    ): Placement {
        val w = cardW.coerceIn(1, (viewportW - MARGIN_PX * 2).coerceAtLeast(1))
        val h = cardH.coerceIn(1, (viewportH - MARGIN_PX * 2).coerceAtLeast(1))
        val maxX = (viewportW - w - MARGIN_PX).coerceAtLeast(MARGIN_PX)
        val maxY = (viewportH - h - MARGIN_PX).coerceAtLeast(MARGIN_PX)
        fun clampX(x: Int) = x.coerceIn(MARGIN_PX, maxX)
        fun clampY(y: Int) = y.coerceIn(MARGIN_PX, maxY)

        val anchorInView = anchor != null &&
            anchor.left in 0..viewportW && anchor.top in 0..viewportH
        val follows = options.followCursor && anchorInView

        // 底部候选：停靠到底边时整宽贴底（调用方传整宽 cardW）。
        if (options.bottomBar && options.dockAtEdge &&
            (options.fixedEdge == null || options.fixedEdge == HardwareToolbarEdge.BOTTOM)
        ) {
            return Placement(0, viewportH - h, dockedBottom = true, followsCursor = false)
        }

        // 浮窗固定在某一边：不知道光标、或关了跟随时才贴着工具条放。
        if (options.fixedEdge != null && !follows) {
            return when (options.fixedEdge) {
                HardwareToolbarEdge.TOP ->
                    Placement(clampX((viewportW - w) / 2), MARGIN_PX, false, false)
                HardwareToolbarEdge.BOTTOM ->
                    Placement(clampX((viewportW - w) / 2), maxY, true, false)
                HardwareToolbarEdge.LEFT ->
                    Placement(MARGIN_PX, clampY((viewportH - h) / 2), false, false)
                HardwareToolbarEdge.RIGHT ->
                    Placement(maxX, clampY((viewportH - h) / 2), false, false)
            }
        }

        // 跟随光标：上方优先，放不下改下方；避开输入区域时压行就翻面。
        if (follows && anchor != null) {
            val x = clampX(anchor.left)
            val aboveY = anchor.top - h - MARGIN_PX
            val belowY = anchor.bottom + MARGIN_PX
            var y = if (aboveY >= MARGIN_PX) aboveY else belowY
            if (options.avoidEditor && editor != null &&
                overlaps(x, y, w, h, editor)
            ) {
                val flipped = if (y == aboveY) belowY else aboveY
                if (flipped in MARGIN_PX..maxY &&
                    !overlaps(x, flipped, w, h, editor)
                ) {
                    y = flipped
                }
            }
            return Placement(clampX(x), clampY(y), false, true)
        }

        // 默认：底部居中（不知道光标、或关了跟随）。
        return Placement(
            clampX((viewportW - w) / 2), maxY,
            dockedBottom = false, followsCursor = false,
        )
    }

    private fun overlaps(x: Int, y: Int, w: Int, h: Int, rect: CursorAnchor): Boolean =
        x < rect.right && x + w > rect.left && y < rect.bottom && y + h > rect.top
}

/**
 * 外接键盘状态条内容（C05，纯函数）：状态条只显示当前状态，
 * 不显示输入内容——方案名/中英/全半角/语音态，逗号分隔。
 * 真浮动状态条视图待悬浮宿主合入后挂接；设置页顶端状态行
 * 已用同一模型做实时读数。
 * voiceActive 为 null 表示不知道语音态（设置页没有实时语音态），
 * 只在为 true 时才显示“语音中”，不写假值。
 */
data class HardwareKeyboardStatus(
    val connected: Boolean,
    val schemeLabel: String?,
    val asciiMode: Boolean,
    val punctFullWidth: Boolean,
    val voiceActive: Boolean?,
) {
    fun statusText(): String {
        if (!connected) return "未接外接键盘"
        val parts = mutableListOf<String>()
        parts += schemeLabel?.takeIf { it.isNotBlank() } ?: "输入法"
        parts += if (asciiMode) "英文" else "中文"
        parts += if (punctFullWidth) "全角" else "半角"
        if (voiceActive == true) parts += "语音中"
        return parts.joinToString(" · ")
    }
}

/**
 * 外接键盘显示状态（C05，纯数据 + 转移函数）：
 * 物理键盘连接与屏幕键盘请求是两个独立的生命期——接上外接
 * 键盘不等于立刻收起屏幕键盘，用户显式展开才恢复。
 * [compact] 为真时只留工具条（候选条跟随光标），不占整块键盘。
 */
data class HardwareKeyboardDisplayState(
    val connected: Boolean = false,
    val screenKeyboardRequested: Boolean = false,
) {
    val compact: Boolean get() = connected && !screenKeyboardRequested

    /** 焦点/配置刷新保留显式展开；新接上键盘时不保留。 */
    fun withConnection(value: Boolean): HardwareKeyboardDisplayState = copy(
        connected = value,
        screenKeyboardRequested = value && connected && screenKeyboardRequested,
    )

    fun showOnScreen(): HardwareKeyboardDisplayState =
        if (connected) copy(screenKeyboardRequested = true) else this

    fun collapseToToolbar(): HardwareKeyboardDisplayState =
        if (connected) copy(screenKeyboardRequested = false) else this
}
