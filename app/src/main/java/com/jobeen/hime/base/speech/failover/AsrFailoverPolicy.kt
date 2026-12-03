// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.base.speech.failover

import com.jobeen.hime.base.speech.cloud.CloudSessionFailure

/**
 * 识别引擎引用：只用供应商 id（配置层字符串），不用品牌名作类名或标识。
 * D03 的供应商注册表合入后，本链的 id 直接取注册表，不另造一套映射。
 */
data class AsrEngineRef(val id: String, val isLocal: Boolean)

    /** 引擎失败原因（只作原因码，不携带识别文本与密钥）。 */
enum class AsrFailureKind {
    /** 网络不可用：云端主备同样不可达，直跳本地。 */
    NETWORK,

    /** 引擎自身失败（加载／解码／服务端报错）。 */
    ENGINE_ERROR,

    /** 引擎超时未给终结事件（响应看门狗到时上报的生产来源）。 */
    TIMEOUT,

    /** 单插件预算耗尽（只停用该插件，备选不受影响）。 */
    BUDGET,
}

/** 云端会话失败原因 → 兜底原因码。 */
fun CloudSessionFailure.toAsrFailureKind(): AsrFailureKind = when (this) {
    CloudSessionFailure.NETWORK -> AsrFailureKind.NETWORK
    CloudSessionFailure.GENERIC -> AsrFailureKind.ENGINE_ERROR
    CloudSessionFailure.BUDGET -> AsrFailureKind.BUDGET
    CloudSessionFailure.TIMEOUT -> AsrFailureKind.TIMEOUT
}

/**
 * 主备链：主引擎（云端）、备用云端（可空）、本地兜底（常驻离线引擎，永不缺席）。
 * 机制照搬参照实现的主备双路（主备双引擎＋本地备用驻留），名字与
 * 结构全部换成 Hime 原生：链上只挂供应商 id，不挂品牌名。
 */
data class AsrFailoverChain(
    val primary: AsrEngineRef,
    val backup: AsrEngineRef?,
    val localFallback: AsrEngineRef = AsrEngineRef(LOCAL_ENGINE_ID, isLocal = true),
) {
    init {
        require(primary.id.isNotBlank()) { "primary id must not be blank" }
        require(!primary.isLocal) { "failover only engages on the cloud path; primary must be cloud" }
        require(backup == null || (backup.id != primary.id && !backup.isLocal)) {
            "backup must be a different cloud engine"
        }
        require(localFallback.isLocal) { "local fallback must be a local engine" }
        require(localFallback.id != primary.id) { "local fallback must differ from primary" }
        require(backup == null || localFallback.id != backup.id) {
            "local fallback must differ from backup"
        }
    }

    /** 链上全部引擎（主 → 备 → 本地）。 */
    fun all(): List<AsrEngineRef> = listOfNotNull(primary, backup, localFallback)

    companion object {
        /** 本地兜底引擎 id：离线识别（随语音进程驻留）。 */
        const val LOCAL_ENGINE_ID = "local"
    }
}

/**
 * 主备切换纯策略（无 Android 依赖，可单测）：
 * - 同一引擎一会话内永不重试；
 * - 断网直跳本地（云端备选同样不可达，不浪费一次切换）；
 * - 预算失败是单插件的，可试备选；
 * - 本地兜底失败即终结（已无下一跳）。
 */
object AsrFailoverPolicy {

    /**
     * 失败后下一跳：[failedId] 为刚失败的引擎，[attempted] 为本会话已试过的
     * 引擎 id（含刚失败的）。无下一跳时返回 null（终结，不再切换）。
     */
    fun nextAfterFailure(
        chain: AsrFailoverChain,
        failedId: String,
        kind: AsrFailureKind,
        networkAvailable: Boolean,
        attempted: Set<String>,
    ): AsrEngineRef? {
        val tried = attempted + failedId
        val candidates: List<AsrEngineRef> = when {
            // 断网：云端全不可达，只剩本地。
            kind == AsrFailureKind.NETWORK || !networkAvailable -> listOf(chain.localFallback)
            else -> listOfNotNull(chain.backup, chain.localFallback)
        }
        return candidates.firstOrNull { it.id !in tried }
    }
}
