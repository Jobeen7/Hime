// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

import com.jobeen.hime.base.speech.cloud.PluginHost

/**
 * 双 JS 宿主策略收敛（纯常量与文档，不改变任一宿主行为）。
 *
 * 已按环节拆分（见 [JsStagePolicy]），不再二选一保短或保长：
 * - 执行预算：语音宿主 EVENT=50ms（音频/消息/关闭回调）、BACKGROUND=500ms
 *   （加载/开始/停止）原样保留；工具栏 Manifest 上限 100～5000ms 仍是同步执行上限。
 * - 等待预算：初始化 2s、开始 10s、音频 3s、消息 5s、结束 35s、调用 180s、
 *   回调 5s，仅作异步等待上限，不得当执行超时阻塞输入线程。
 * - 域名/hosts：统一精确匹配、无通配、小写归一、非空、上限 32、去重，格式从严；
 *   语音能力门与采样率门只对语音扩展生效（冲突处以安全侧更严为准）。
 *
 * 仍未接线（需真机，不得假装完成）：Rhino 会话归属与唯一生产调用链仍未统一——
 * 语音宿主在会话期持有真实 RhinoSession，工具栏宿主仅纯函数校验，真实调用由
 * 宿主承载。本对象只收敛策略，不把任一宿主改成另一宿主的执行器。
 */
object JsHostPolicy {
    val JS_MIN_TIMEOUT_MS: Int = JsRuntimeHost.MIN_TIMEOUT_MS
    val JS_MAX_TIMEOUT_MS: Int = JsRuntimeHost.MAX_TIMEOUT_MS
    val EVENT_BUDGET_MS: Long = PluginHost.EVENT_BUDGET_MS
    val BACKGROUND_BUDGET_MS: Long = PluginHost.BACKGROUND_BUDGET_MS

    enum class HostKind {
        JS_TOOLBAR,
        CLOUD_VOICE,
    }

    data class HostProfile(
        val kind: HostKind,
        val timeoutMinMs: Long,
        val timeoutMaxMs: Long,
        val eventBudgetMs: Long,
        val backgroundBudgetMs: Long,
        val domainRule: String,
        val rhinoOwner: String,
        val liveCaller: String,
    )

    fun profile(kind: HostKind): HostProfile = when (kind) {
        HostKind.JS_TOOLBAR -> HostProfile(
            kind = kind,
            timeoutMinMs = JS_MIN_TIMEOUT_MS.toLong(),
            timeoutMaxMs = JS_MAX_TIMEOUT_MS.toLong(),
            eventBudgetMs = EVENT_BUDGET_MS,
            backgroundBudgetMs = BACKGROUND_BUDGET_MS,
            domainRule = "allowedDomains 精确相等匹配（大小写不敏感、无通配、非空、上限 32、去重）",
            rhinoOwner = "JsRuntimeHost 纯函数校验，不持有真实 RhinoSession；真实调用由宿主承载",
            liveCaller = "无生产调用者（仅测试与 demo 装配）",
        )
        HostKind.CLOUD_VOICE -> HostProfile(
            kind = kind,
            timeoutMinMs = JS_MIN_TIMEOUT_MS.toLong(),
            timeoutMaxMs = JS_MAX_TIMEOUT_MS.toLong(),
            eventBudgetMs = EVENT_BUDGET_MS,
            backgroundBudgetMs = BACKGROUND_BUDGET_MS,
            domainRule = "hosts 列表小写归一、精确匹配，并校验 capabilities 含语音能力与采样率",
            rhinoOwner = "PluginHost 会话期持有真实 RhinoSession 实例",
            liveCaller = "CloudVoiceSession（键盘窗口）",
        )
    }

    /** 环节预算表（执行/等待分开，见 JsStagePolicy）。 */
    fun stageBudget(stage: JsStagePolicy.Stage): JsStagePolicy.StageBudget =
        JsStagePolicy.budget(stage)

    val CHECKLIST: List<String> = listOf(
        "环节预算已拆分：执行 EVENT 50ms / BACKGROUND 500ms 不变，等待上限按环节单列，不得混用",
        "域名/hosts 已统一：精确匹配、无通配、非空、上限 32、去重；语音门只对语音扩展生效",
        "待真机：Rhino 会话归属与唯一生产调用链仍未统一，不得互为替代执行器",
        "待真机：真实 Rhino 端到端（加载/回调/停止）仍需设备验证，本轮不声称完成",
    )
}
