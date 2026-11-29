// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

import com.jobeen.hime.base.speech.cloud.PluginHost

/**
 * 双 JS 宿主策略收敛（纯常量与文档，不改变任一宿主行为）。
 *
 * 两套宿主不可强行合并，现状差异如下：
 * - 超时：[JsRuntimeHost] 的 Manifest timeout 为 100～5000ms；
 *   [PluginHost] 的事件预算 50ms、后台预算 500ms，互不覆盖。
 *   事件预算（50ms）比 JsRuntimeHost 下限（100ms）更紧，若要合并必须先拍板以哪个为准。
 * - 匹配：JsRuntimeHost 用 allowedDomains 精确相等匹配（大小写不敏感）；
 *   PluginContract 用 hosts 列表（校验后小写归一）并额外校验 capabilities
 *   （必须含 voice 能力）。两者域名语义不同，勿混用字段。
 * - Rhino 会话：PluginHost 在会话期持有真实 RhinoSession 实例；
 *   JsRuntimeHost 仅做权限/预算/撤销纯函数，真实 Rhino 调用由宿主承载，
 *   本对象不接真实 Rhino 覆盖。
 *
 * 后续真正接线前必须先拍板（见 [CHECKLIST]）：
 * 1) 超时以哪套为准（事件预算 50ms vs Manifest 下限 100ms）；2) 域名/hosts 是否统一为同一字段；
 * 3) Rhino 会话归谁持有（各自独立建实例，还是共享）；4) 谁是唯一生产调用链。
 * 在 4) 拍板前不得把 JsRuntimeHost 接成 PluginHost 的替代执行器，反之亦然。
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
            domainRule = "allowedDomains 精确相等匹配（大小写不敏感）",
            rhinoOwner = "JsRuntimeHost 纯函数校验，不持有真实 RhinoSession；真实调用由宿主承载",
            liveCaller = "无生产调用者（仅测试与 demo 装配）",
        )
        HostKind.CLOUD_VOICE -> HostProfile(
            kind = kind,
            timeoutMinMs = JS_MIN_TIMEOUT_MS.toLong(),
            timeoutMaxMs = JS_MAX_TIMEOUT_MS.toLong(),
            eventBudgetMs = EVENT_BUDGET_MS,
            backgroundBudgetMs = BACKGROUND_BUDGET_MS,
            domainRule = "hosts 列表小写归一，并校验 capabilities 含 voice 能力",
            rhinoOwner = "PluginHost 会话期持有真实 RhinoSession 实例",
            liveCaller = "CloudVoiceSession（键盘窗口）",
        )
    }

    val CHECKLIST: List<String> = listOf(
        "拍板超时以哪套为准：事件预算 50ms 还是 Manifest 下限 100ms",
        "拍板域名/hosts 是否统一为同一字段与同一归一化规则",
        "拍板 Rhino 会话归属：各自独立建实例还是共享",
        "拍板唯一生产调用链，再做接线；当前不得互为替代执行器",
    )
}
