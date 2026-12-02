// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.base.speech.external

import java.io.File

/**
 * D05 外部语音总开关：默认关；开启后第三方应用才能经 AIDL 调
 * 用 Hime 语音识别（门控见 ExternalSpeechSessionManager）。
 *
 * 存储口径与 VoiceInputSwitchStore 同款故障隔离模式：filesDir
 * 下单行文件（`1`＝开、`0`＝关），缺失／损坏一律默认关（外部
 * 接口默认不对第三方开放）；写盘走 tmp 文件＋rename 原子替换；
 * 任何 IO 异常吞掉不向上抛；正式取用一律走 [shared] 单实例
 * （设置页与外部语音服务同进程共用同一份）。
 *
 * 返回值口径与 VoiceInputSwitchStore 同款（B-L11）：setEnabled
 * 返回最终值是否等于请求值——写盘成功／请求值与当前值相同
 * （无需写盘）时 true，写盘失败时 false，内存保持旧值，与磁
 * 盘一致，进程重启后开关不回跳；调用方须按返回值或重读
 * [enabled] 回写 UI。
 */
class ExternalVoiceSwitchStore(private val file: File) {

    private val lock = Any()
    private var loaded = false
    private var enabledField = false

    val enabled: Boolean
        get() = synchronized(lock) {
            ensureLoadedLocked()
            enabledField
        }

    /**
     * 请求值写入成功（或已是当前值、无需写盘）返回 true；写盘失败
     * 返回 false，内存保持旧值。返回值即“最终值是否等于请求值”。
     */
    fun setEnabled(value: Boolean): Boolean {
        synchronized(lock) {
            ensureLoadedLocked()
            if (enabledField == value) return true
            if (persistLocked(value)) {
                enabledField = value
                return true
            }
            return false
        }
    }

    private fun ensureLoadedLocked() {
        if (loaded) return
        loaded = true
        // 默认关：只有显式 `1` 才开（与 VoiceInputSwitchStore 的
        // 默认开口径相反——外部接口默认不对第三方开放，损坏文件
        // 不得误读成开）。
        enabledField = runCatching { file.readText().trim() }.getOrNull()?.let { it == "1" } ?: false
    }

    /** 写盘新值，成功返回 true；失败返回 false（不改内存值）。 */
    private fun persistLocked(value: Boolean): Boolean {
        val parent = file.parentFile ?: return false
        val text = if (value) "1" else "0"
        val tmp = File(parent, file.name + ".tmp")
        return runCatching {
            tmp.writeText(text)
            if (!tmp.renameTo(file)) {
                file.writeText(text)
                tmp.delete()
            }
            true
        }.onFailure {
            runCatching { tmp.delete() }
        }.getOrDefault(false)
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
