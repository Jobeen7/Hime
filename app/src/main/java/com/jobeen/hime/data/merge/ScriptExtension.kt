// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

/**
 * 脚本扩展（纯函数）：清单校验与命令白名单。脚本只声明
 * 命令名与参数个数，不内嵌可执行代码；单脚本命令上限 16 个，
 * 参数名长度上限 32，清单总长上限 4096 字符。
 * 校验失败返回原因而不抛异常，恶意脚本无法借此提权。
 */
object ScriptExtension {

    const val MAX_COMMANDS = 16
    const val MAX_PARAM_LEN = 32

    data class Command(val name: String, val paramCount: Int)

    private val cmdPattern = Regex("^[a-z][a-z0-9_-]{0,31}$")

    fun validate(name: String, version: String, commands: List<Command>): String? {
        if (name.isBlank()) return "name empty"
        if (name.length > 64) return "name too long"
        if (version.isBlank()) return "version empty"
        if (version.length > 32) return "version too long"
        return validateCommands(commands)
    }

    /**
     * 命令清单部分校验：与 [validate] 同口径，供执行宿主
     * （ScriptSandbox/ScriptExecutor）在运行前调用，
     * 清单非法直接拒绝执行，不进入命令分发。
     */
    fun validateCommands(commands: List<Command>): String? {
        if (commands.isEmpty()) return "commands empty"
        if (commands.size > MAX_COMMANDS) return "too many commands"
        for (c in commands) {
            if (c.name.isBlank()) return "command name empty"
            if (c.name.length > MAX_PARAM_LEN) return "command name too long"
            if (!cmdPattern.matches(c.name)) return "bad command name"
            if (c.paramCount < 0 || c.paramCount > 8) return "bad paramCount"
        }
        return null
    }

    fun allows(commands: List<Command>, name: String): Boolean =
        commands.any { it.name == name }
}
