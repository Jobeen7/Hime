// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.base.speech.external

import com.jobeen.hime.base.speech.BooleanFileSwitch
import java.io.File

/**
 * D05 外部语音总开关：默认关；开启后第三方应用才能经 AIDL 调
 * 用 Hime 语音识别（门控见 ExternalSpeechSessionManager）。
 *
 * 存储口径见 [BooleanFileSwitch]（VA-M1 共用实现）：filesDir
 * 下单行文件（`1`＝开、`0`＝关），缺失／损坏一律默认关（外部
 * 接口默认不对第三方开放——只有显式 `1` 才开，损坏文件不得
 * 误读成开）；写盘走 tmp 文件＋rename 原子替换；任何 IO 异常
 * 吞掉不向上抛；正式取用一律走 [shared] 单实例（设置页与外部
 * 语音服务同进程共用同一份）。
 *
 * 返回值口径与 VoiceInputSwitchStore 同款（B-L11）：setEnabled
 * 返回最终值是否等于请求值——写盘成功／请求值与当前值相同
 * （无需写盘）时 true，写盘失败时 false，内存保持旧值，与磁
 * 盘一致，进程重启后开关不回跳；调用方须按返回值或重读
 * [enabled] 回写 UI。
 */
class ExternalVoiceSwitchStore(file: File) {

    private val delegate = BooleanFileSwitch(file, defaultOpen = false, parse = { it == "1" })

    private val onDisabledListeners =
        java.util.concurrent.CopyOnWriteArrayList<() -> Unit>()

    val enabled: Boolean get() = delegate.enabled

    /**
     * 注册「开关被关掉」监听：关开关必须立即停掉在途的外部
     * 会话（撤销即时生效），不能只拦新会话。服务层注册后调
     * 管理器的 cancelAllSessions。监听异常隔离，不拖垮开关写入。
     */
    fun addOnDisabledListener(listener: () -> Unit) {
        onDisabledListeners.add(listener)
    }

    /**
     * 请求值写入成功（或已是当前值、无需写盘）返回 true；写盘失败
     * 返回 false，内存保持旧值。返回值即“最终值是否等于请求值”。
     */
    fun setEnabled(value: Boolean): Boolean {
        val ok = delegate.setEnabled(value)
        if (ok && !value) {
            onDisabledListeners.forEach { runCatching { it() } }
        }
        return ok
    }

    companion object {
        private val sharedByPath = HashMap<String, ExternalVoiceSwitchStore>()

        fun shared(file: File): ExternalVoiceSwitchStore = synchronized(sharedByPath) {
            sharedByPath.getOrPut(file.absolutePath) { ExternalVoiceSwitchStore(file) }
        }

        /** filesDir 下文件名。 */
        const val FILE_NAME = "external_voice_enabled"
    }
}
