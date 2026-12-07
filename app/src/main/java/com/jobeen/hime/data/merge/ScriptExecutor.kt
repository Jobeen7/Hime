// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

import com.jobeen.hime.base.util.FileStamp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 保持 OFFLINE：仅清单校验与白名单纯函数，生产调用见 KeyActionHandler（/script 路径）与 MergeWiring.scriptRun，不进输入真路径，不得假接 */
/** 脚本执行器：仅白名单命令 log/echo/now/len/upper，参数来自 args 表，超步数即停。 */
object ScriptExecutor {
    private val allowed = setOf("log", "echo", "now", "len", "upper")

    /**
     * 真实时钟格式化（A3 收尾）：`now` 不再返回占位 "t"，返回本地时间
     * yyyy-MM-dd HH:mm:ss。用 java.util.Date 而不用 java.time（minSdk 24
     * 且未启用 desugaring，见 SnippetExpander）。每次调用新建格式器，
     * 无共享 SimpleDateFormat 线程问题。生产已有调用（见文件头），真机脚本路径未验。
     */
    internal fun formatNow(now: Date): String =
        FileStamp.formatDisplaySeconds(now.time, Locale.CHINA)

    fun exec(
        commands: List<ScriptExtension.Command>,
        script: List<String>,
        args: Map<String, String>,
        now: Date = Date(),
    ): ScriptSandbox.Outcome {
        // 清单校验先行：非法清单直接拒执行，不进入命令分发
        if (ScriptExtension.validateCommands(commands) != null) return ScriptSandbox.Outcome(ScriptSandbox.Code.BAD_ARG)
        if (script.size > ScriptSandbox.MAX_STEPS) return ScriptSandbox.Outcome(ScriptSandbox.Code.TOO_MANY)
        val outputs = mutableListOf<String>()
        var steps = 0
        for (raw in script) {
            steps++
            val name = raw.trim()
            if (!ScriptExtension.allows(commands, name) || name !in allowed) {
                return ScriptSandbox.Outcome(ScriptSandbox.Code.DENIED, value = outputs.joinToString(" "), stepsUsed = steps)
            }
            val cmd = commands.first { it.name == name }
            if (cmd.paramCount < 0 || cmd.paramCount > 8) return ScriptSandbox.Outcome(ScriptSandbox.Code.BAD_ARG, stepsUsed = steps)
            val arg = (args[name] ?: "").trim()
            outputs.add(when (name) {
                "log", "echo" -> arg
                "now" -> formatNow(now)
                "len" -> arg.length.toString()
                "upper" -> arg.uppercase()
                else -> ""
            })
        }
        return ScriptSandbox.Outcome(ScriptSandbox.Code.OK, value = outputs.joinToString(" "), stepsUsed = steps)
    }
    /** 内置白名单脚本（PREVIEW）：固定 echo/len/upper/now/log 清单执行。
     * script 为命令词列表，arg 为单一参数；超清单词直接拒（DENIED）。
     * 纯函数，适合 JVM 单测与输入路径窄拦截调用。 */
    fun runBuiltin(script: List<String>, arg: String, now: Date = Date()): ScriptSandbox.Outcome {
        val names = listOf("log", "echo", "now", "len", "upper")
        val commands = names.map { ScriptExtension.Command(it, 1) }
        return exec(commands, script, names.associateWith { arg }, now)
    }
}
