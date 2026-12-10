// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.base.speech

import java.io.File

/**
 * 单行文件布尔开关（VA-M1：[VoiceInputSwitchStore] 与
 * [com.jobeen.hime.base.speech.external.ExternalVoiceSwitchStore] 两份
 * 87 行同构实现的唯一实现；差异只在三处参数——缺省值、缺省读口径、
 * 文件名，各由调用方传入）。
 *
 * 存储口径为故障隔离模式简化版：filesDir 下单行文件（`1`＝开、`0`＝关），
 * 缺失／损坏一律取缺省值；写盘走 tmp 文件＋rename 原子替换；任何 IO
 * 异常吞掉不向上抛；正式取用一律走各 store 的 [shared] 单实例。
 *
 * 写盘失败口径（B-L11）：内存值只在写盘成功后才翻转——写盘失败
 * （tmp rename 与回落写盘双败）时内存保持旧值，与磁盘一致，进程
 * 重启后开关不回跳；失败的 tmp 残留清掉，下次 setEnabled 可重试。
 *
 * 返回值口径（V-低1）：setEnabled 返回最终值是否等于请求值——
 * 写盘成功／请求值与当前值相同（无需写盘）时 true，写盘失败时
 * false。调用方不得无条件按拨动值改 UI：须按返回值或重读
 * [enabled] 回写，否则写盘失败时 UI 与 store 分叉。
 *
 * 安全口径（外部开关）：默认关的调用方传 `defaultOpen = false` 与
 * `parse = { it == "1" }`——只有显式 `1` 才开，损坏文件不得误读成开。
 */
internal class BooleanFileSwitch(
    private val file: File,
    private val defaultOpen: Boolean,
    private val parse: (String) -> Boolean,
) {

    private val lock = Any()
    private var loaded = false
    private var enabledField = defaultOpen

    val enabled: Boolean
        get() = synchronized(lock) {
            ensureLoadedLocked()
            enabledField
        }

    /**
     * 请求值写入成功（或已是当前值、无需写盘）返回 true；
     * 写盘失败返回 false，内存保持旧值（B-L11）。
     * 返回值即“最终值是否等于请求值”，调用方据此回写 UI。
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
        enabledField = runCatching { file.readText().trim() }.getOrNull()?.let(parse) ?: defaultOpen
    }

    /** 写盘新值，成功返回 true；失败返回 false（不改内存值，见类注释）。 */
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
}
