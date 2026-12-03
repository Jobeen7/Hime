// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge
/** 保持 OFFLINE：本文件只留结果契约类型，不执行脚本，不进输入真路径，不得假接 */
/** 脚本执行结果契约（供 live 执行器 ScriptExecutor 使用）：Code/Outcome 类型与步数上限。run() 已删——零生产调用，其清单校验与白名单分发逻辑与 ScriptExecutor.exec 重复。 */
object ScriptSandbox {
    const val MAX_STEPS = 64
    enum class Code { OK, DENIED, TOO_MANY, BAD_ARG }
    data class Outcome(val code: Code, val value: String = "", val stepsUsed: Int = 0)
    fun quota(script: List<String>): String = "steps=${minOf(script.size, MAX_STEPS)}/$MAX_STEPS"
}
