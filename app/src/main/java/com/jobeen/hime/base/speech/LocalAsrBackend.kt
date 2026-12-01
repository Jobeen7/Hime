// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.base.speech

/**
 * F11 本地后端描述 + 本地兜底解析（D03/D04 的接入点，不做注册表、不做 failover）。
 *
 * - [LocalAsrBackendDescriptor]：本地离线后端给 D03 供应商注册表用的
 *   描述（后端 id、支持语言、是否可用、当前活动模型）；D03 注册时
 *   把它作为 `local-offline` 一项登记，不由本项建注册表。
 * - [AsrEngineRouter.resolveLocalFallback]：D04 主备切换失败时调的
 *   本地兜底解析——首选不可用时按语言回退链选第一个就绪且可运行的
 *   离线模型；无则 null（调用方据此报无可用引擎，不冒充成功）。
 */
data class LocalAsrBackendDescriptor(
    val backendId: String = "local-offline",
    val supportedLanguages: Set<AsrLanguage>,
    val available: Boolean,
    val activeModelId: String?,
)

object LocalAsrBackend {
    fun describe(manager: AsrModelManager, store: AsrModelStore): LocalAsrBackendDescriptor {
        val activeId = store.getSelectedModelId()
        val supported = OfflineAsrModelCatalog.MODELS
            .filter { manager.isRunnable(it.id) }
            .flatMap { it.languages }.mapNotNull { lang ->
                AsrLanguage.entries.firstOrNull { it.id == lang }
            }.toSet()
        return LocalAsrBackendDescriptor(
            supportedLanguages = supported,
            available = store.isLegacyReady() ||
                (activeId != null && store.isReady(activeId) && manager.isRunnable(activeId)),
            activeModelId = activeId,
        )
    }
}

object AsrEngineRouter {
    /**
     * 本地兜底：首选可用即返回首选；否则按语言回退链选第一个
     * 就绪且可运行的离线模型；都没有返回 null。
     * [isReadyAndRunnable] 由调用方提供（生产走 [AsrModelManager]）。
     */
    fun resolveLocalFallback(
        preferredId: String?,
        language: AsrLanguage,
        isReadyAndRunnable: (String) -> Boolean,
    ): String? {
        if (preferredId != null && isReadyAndRunnable(preferredId)) return preferredId
        return AsrModelManager.fallbackChain(language).firstOrNull { isReadyAndRunnable(it) }
    }
}
