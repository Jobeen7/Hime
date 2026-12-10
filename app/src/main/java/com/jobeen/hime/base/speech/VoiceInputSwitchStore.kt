// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.base.speech

import java.io.File

/**
 * 语音输入总开关：默认开；关闭后空格长按、工具栏语音键、自定义语音按钮
 * 均不启动语音（门控见 KeyboardWindowView 两个语音启动入口）。
 *
 * 存储口径见 [BooleanFileSwitch]（VA-M1 共用实现）：filesDir 下单行
 * 文件（`1`＝开、`0`＝关），缺失／损坏一律默认开（不断现有行为）；
 * 写盘走 tmp 文件＋rename 原子替换；任何 IO 异常吞掉不向上抛；
 * 正式取用一律走 [shared] 单实例（设置页与输入法服务同进程共用同一份）。
 *
 * 写盘失败口径（B-L11）与返回值口径（V-低1）见 [BooleanFileSwitch]。
 */
class VoiceInputSwitchStore(file: File) {

    private val delegate = BooleanFileSwitch(file, defaultOpen = true, parse = { it != "0" })

    val enabled: Boolean get() = delegate.enabled

    /**
     * 请求值写入成功（或已是当前值、无需写盘）返回 true；
     * 写盘失败返回 false，内存保持旧值（B-L11）。
     * 返回值即“最终值是否等于请求值”，调用方据此回写 UI。
     */
    fun setEnabled(value: Boolean): Boolean = delegate.setEnabled(value)

    companion object {
        private val sharedByPath = HashMap<String, VoiceInputSwitchStore>()

        fun shared(file: File): VoiceInputSwitchStore = synchronized(sharedByPath) {
            sharedByPath.getOrPut(file.absolutePath) { VoiceInputSwitchStore(file) }
        }

        /** filesDir 下文件名。 */
        const val FILE_NAME = "voice_input_enabled"
    }
}
