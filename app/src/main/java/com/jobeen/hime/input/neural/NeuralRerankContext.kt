// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input.neural

/**
 * 长句重排的上下文/日志桥（E07，Hime 原生实现）。
 *
 * 对应参照实现的 NnlmContext 一职：保管「当前编码」「光标前的
 * 上文」与最近一次重排决策摘要，供设置页“上次运行结果”展示。
 * 与参照实现不同：本分支没有原生打分模块，故本桥是纯内存实现，
 * 不含 JNI 调用——打分模块落地时再由它把上文推给原生侧，
 * 不改调用方。
 */
object NeuralRerankContext {

    /** 上文只留末尾这么多个字符（与参照实现一致）。 */
    const val EDITOR_TEXT_KEEP_CHARS: Int = 64

    @Volatile
    private var lastInput: String = ""

    @Volatile
    private var lastContext: String = ""

    @Volatile
    private var editorText: String = ""

    @Volatile
    private var lastStatus: String? = null

    @Volatile
    private var updatedAtMs: Long = 0L

    private fun expireIfStale() {
        if (updatedAtMs > 0L && System.currentTimeMillis() - updatedAtMs > 60_000L) {
            editorText = ""
            lastInput = ""
            lastContext = ""
            updatedAtMs = 0L
        }
    }

    /** 把「光标前的真实上文」推进来（只留末尾 64 字）。 */
    fun pushEditorText(text: String) {
        editorText = text.takeLast(EDITOR_TEXT_KEEP_CHARS)
        updatedAtMs = System.currentTimeMillis()
    }

    fun editorText(): String { expireIfStale(); return editorText }

    /** 记下本批的编码与上文（供打分模块取用）；不改决策摘要。 */
    fun set(input: String, context: String) {
        lastInput = input
        lastContext = context
        updatedAtMs = System.currentTimeMillis()
    }

    fun lastInput(): String { expireIfStale(); return lastInput }

    fun lastContext(): String { expireIfStale(); return lastContext }

    /** 记下一次重排决策摘要（只在变化时更新，避免刷屏）。 */
    fun recordStatus(status: String) {
        if (status != lastStatus) lastStatus = status
    }

    fun recentStatus(): String? = lastStatus

    /** 清空上文（切输入框/关开关时调）；决策摘要保留，供设置页查看。 */
    fun clear() {
        editorText = ""
        lastInput = ""
        lastContext = ""
        updatedAtMs = 0L
    }

    /** 仅单测用：复位全部内存状态。 */
    fun resetForTest() {
        lastInput = ""
        lastContext = ""
        editorText = ""
        lastStatus = null
    }
}
