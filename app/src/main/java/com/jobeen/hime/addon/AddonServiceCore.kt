// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.addon

/**
 * 扩展服务一侧的纯协议分发：版本协商与会话打开，不碰 Binder、不碰
 * Bundle，只在纯表（[AddonWireMap]）与类型化模型之间转换。
 *
 * 抽出这一层是为了让整条协议能在 JVM 单测里跑通：[HimeAddonService]
 * 只剩薄薄一层 AIDL 适配（Bundle 转换 + Stub），[LocalAddonTransport]
 * （测试）与示例扩展都直接走这里。
 *
 * 调用方校验由调用方注入：[rejectionReason] 返回拒绝原因，null 表示
 * 放行。生产侧传真实的 [AddonCallers.verify] 结果；测试侧直接给定。
 */
public class AddonServiceCore(
    private val createAddon: () -> HimeAddon,
    private val rejectionReason: () -> String?,
) {
    private val lock: Any = Any()
    private var addonInstance: HimeAddon? = null

    private val addon: HimeAddon
        get() =
            synchronized(lock) {
                addonInstance ?: createAddon().also { addonInstance = it }
            }

    /** 宿主离开：通知扩展释放会话。 */
    public fun disconnect() {
        synchronized(lock) {
            addonInstance?.onDisconnect()
        }
    }

    /**
     * 版本协商：返回握手表。调用方未验证、宿主信息非法或无共同版本时
     * 返回 protocolVersion 为 0 的不兼容握手（带原因），绝不抛异常。
     */
    public fun negotiate(hostInfo: AddonWireMap): AddonWireMap {
        rejectionReason()?.let { reason ->
            return incompatibleHandshake("", "", reason, AddonProtocol.MIN_VERSION, AddonProtocol.MAX_VERSION)
        }
        val info =
            runCatching { addonHostInfoFromWire(hostInfo) }.getOrNull()
                ?: return incompatibleHandshake(
                    "",
                    "",
                    "invalid host info",
                    AddonProtocol.MIN_VERSION,
                    AddonProtocol.MAX_VERSION,
                )
        val implementation = addon
        val range = implementation.supportedProtocolVersions
        val version =
            AddonProtocol.negotiatedVersion(
                hostMinVersion = info.protocolMinVersion,
                hostMaxVersion = info.protocolMaxVersion,
                addonMinVersion = range.first,
                addonMaxVersion = range.last,
            ) ?: return incompatibleHandshake(
                implementation.addonId,
                implementation.addonName,
                "no common protocol version",
                range.first,
                range.last,
            )
        val handshake =
            runCatching { implementation.handshake(HostCallback(info, version, null)) }
                .getOrElse { failure ->
                    return incompatibleHandshake(
                        implementation.addonId,
                        implementation.addonName,
                        "handshake failed: " + failure.message,
                        range.first,
                        range.last,
                    )
                }
        val finalized =
            handshake.copy(
                protocolVersion = version,
                supportedMinVersion = range.first,
                supportedMaxVersion = range.last,
            )
        return finalized.toWire()
    }

    /**
     * 打开一个会话：返回扩展的会话与协商到的协议版本，调用方未验证、
     * 无共同版本或扩展拒绝服务时返回 null，绝不抛异常。
     *
     * [hostFactory] 由调用方提供：core 先算出协商版本，再用该版本造出
     * 回调交给扩展——扩展手里的 [AddonHost.protocolVersion] 永远是
     * 真实协商值，不会先拿到 0 再换。
     */
    public data class OpenedSession(
        public val session: HimeAddonSession,
        public val protocolVersion: Int,
        /** 传给扩展的那个回调（与扩展会话持有的是同一份）。 */
        public val host: AddonHost,
    )

    public fun openSession(
        hostInfo: AddonWireMap,
        hostFactory: (AddonHostInfo, Int) -> AddonHost,
    ): OpenedSession? {
        if (rejectionReason() != null) return null
        val info = runCatching { addonHostInfoFromWire(hostInfo) }.getOrNull() ?: return null
        val implementation = addon
        val range = implementation.supportedProtocolVersions
        val version =
            AddonProtocol.negotiatedVersion(
                hostMinVersion = info.protocolMinVersion,
                hostMaxVersion = info.protocolMaxVersion,
                addonMinVersion = range.first,
                addonMaxVersion = range.last,
            ) ?: return null
        val callback = HostCallback(info, version, hostFactory(info, version))
        val session = runCatching { implementation.openSession(callback) }.getOrNull() ?: return null
        return OpenedSession(session, version, callback)
    }

    private fun incompatibleHandshake(
        addonId: String,
        addonName: String,
        reason: String,
        supportedMinVersion: Int,
        supportedMaxVersion: Int,
    ): AddonWireMap =
        AddonHandshake
            .incompatible(
                addonId = addonId,
                addonName = addonName,
                reason = reason,
                supportedMinVersion = supportedMinVersion,
                supportedMaxVersion = supportedMaxVersion,
            ).toWire()

    private class HostCallback(
        override val hostInfo: AddonHostInfo,
        override val protocolVersion: Int,
        private val host: AddonHost?,
    ) : AddonHost {
        override fun onToolResults(
            requestId: String,
            results: List<String>,
        ) {
            runCatching { host?.onToolResults(requestId, results) }
        }

        override fun onToolFailed(
            requestId: String,
            failure: AddonFailure,
        ) {
            runCatching { host?.onToolFailed(requestId, failure) }
        }

        override fun onVoiceText(
            text: String,
            isFinal: Boolean,
        ) {
            runCatching { host?.onVoiceText(text, isFinal) }
        }

        override fun onVoiceState(state: AddonVoiceState) {
            runCatching { host?.onVoiceState(state) }
        }

        override fun onWarning(message: String) {
            runCatching { host?.onWarning(message) }
        }
    }
}
