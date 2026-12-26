// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input.keyboard.window

import android.view.inputmethod.EditorInfo

/**
 * 回车键类型文本（重点候选 8-8，纯函数）：
 * imeOptions 动作 → 与 MultiReturnAction 同口径的动作名；
 * 未指定／其他 → ENTER（回车键默认显示）。
 */
object ReturnKeyTypeText {

    fun fromImeAction(action: Int): String = when (action) {
        EditorInfo.IME_ACTION_GO -> "GO"
        EditorInfo.IME_ACTION_SEND -> "SEND"
        EditorInfo.IME_ACTION_SEARCH -> "SEARCH"
        EditorInfo.IME_ACTION_NEXT -> "NEXT"
        EditorInfo.IME_ACTION_PREVIOUS -> "PREVIOUS"
        EditorInfo.IME_ACTION_DONE -> "DONE"
        else -> "ENTER"
    }

    /**
     * imeOptions 动作 → 回车键中文文案（自定义布局文字回车键用；
     * 内置图标回车键另走图标，不用此表）。
     * 未指定／其他 → 换行（回车默认行为）。
     */
    /** 动作名（GO/SEND/…）→ 中文文案；未知回落换行。 */
    fun labelForName(name: String?): String = when (name?.uppercase()) {
        "GO", "NEXT", "CONTINUE" -> "前往"
        "SEND" -> "发送"
        "SEARCH" -> "搜索"
        "PREVIOUS" -> "上一步"
        "DONE" -> "完成"
        else -> "换行"
    }

    /**
     * imeOptions 动作 → 皮肤包 returnKeyType 枚举值（包内
     * notification 条件表口径：0 默认/1 前往/2 搜索/4 下一步/
     * 7 发送/9 完成）；无对应值回落 0，文案仍按 labelFor。
     */
    fun packValueFor(action: Int): Int = when (action) {
        EditorInfo.IME_ACTION_GO -> 1
        EditorInfo.IME_ACTION_SEARCH -> 2
        EditorInfo.IME_ACTION_NEXT -> 4
        EditorInfo.IME_ACTION_SEND -> 7
        EditorInfo.IME_ACTION_DONE -> 9
        else -> 0
    }

    fun labelFor(action: Int): String = when (action) {
        EditorInfo.IME_ACTION_GO -> "前往"
        EditorInfo.IME_ACTION_SEND -> "发送"
        EditorInfo.IME_ACTION_SEARCH -> "搜索"
        EditorInfo.IME_ACTION_NEXT -> "前往"
        EditorInfo.IME_ACTION_PREVIOUS -> "上一步"
        EditorInfo.IME_ACTION_DONE -> "完成"
        else -> "换行"
    }
}
