// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.addon

import android.os.RemoteException

/**
 * 协议的宿主会话：协商、开会话与会话级调用，不碰 Context、不碰
 * Binder，只走 [AddonTransport]。
 *
 * [AddonHostClient] 在它外面包一层绑定（bindService、死亡通知、
 * 解绑）；单测直接用本类 + 进程内传输直连示例扩展，不经过 Binder。
 * 传输死了（扩展进程崩溃）时本类关门并经 [AddonHostClient.Listener.onDisconnected]
 * 上报；绑定关系的收尾（解绑）是客户端的事。
 */
public class AddonHostSession {
    private class Live(
        val transport: AddonTransport,
        val session: HimeAddonSession,
        val handshake: AddonHandshake,
    )

    private val lock: Any = Any()
    private var live: Live? = null
    private var activeListener: AddonHostClient.Listener? = null

    public val isConnected: Boolean
        get() = synchronized(lock) { live != null }

    public val connectedHandshake: AddonHandshake?
        get() = synchronized(lock) { live?.handshake }

    /**
     * 在已建好的传输上协商并打开一个会话。
     */
    public fun connectTransport(
        transport: AddonTransport,
        hostInfo: AddonHostInfo,
        listener: AddonHostClient.Listener,
    ): AddonConnectResult {
        disconnect()
        activeListener = listener
        val handshake =
            try {
                addonHandshakeFromWire(transport.negotiate(hostInfo.toWire()))
            } catch (failure: RemoteException) {
                activeListener = null
                return AddonConnectResult.Unavailable("addon died during negotiation")
            } catch (failure: RuntimeException) {
                activeListener = null
                return AddonConnectResult.Unavailable("bad handshake: " + failure.message)
            }
        if (!handshake.isCompatible) {
            activeListener = null
            listener.onIncompatible(handshake)
            return AddonConnectResult.Incompatible(handshake)
        }
        if (handshake.protocolVersion !in hostInfo.protocolMinVersion..hostInfo.protocolMaxVersion) {
            activeListener = null
            listener.onIncompatible(handshake)
            return AddonConnectResult.Incompatible(handshake)
        }
        val opened =
            try {
                transport.openSession(hostInfo.toWire(), handshake.protocolVersion) { info, version ->
                    ListenerHost(info, version, listener)
                }
            } catch (failure: RemoteException) {
                activeListener = null
                return AddonConnectResult.Unavailable("addon died while opening the session")
            }
        if (opened == null) {
            activeListener = null
            return AddonConnectResult.Unavailable("addon refused the session")
        }
        synchronized(lock) {
            live = Live(transport, opened.session, handshake)
        }
        listener.onConnected(handshake)
        return AddonConnectResult.Connected(handshake)
    }

    /** 关闭会话，不报 [AddonHostClient.Listener.onDisconnected]。 */
    public fun disconnect() {
        val old =
            synchronized(lock) {
                val current = live
                live = null
                current
            }
        activeListener = null
        if (old == null) return
        runCatching { old.session.close() }
        runCatching { old.transport.close() }
    }

    /**
     * 传输从外部断了（扩展进程死、绑定亡）：关门并通知 listener。
     * 绑定关系的收尾（解绑）由调用方做。
     */
    public fun markLost() {
        val old =
            synchronized(lock) {
                val current = live ?: return
                live = null
                current
            }
        runCatching { old.transport.close() }
        activeListener?.onDisconnected()
    }

    /** 握手里扩展提供的工具；可能时从 live 会话刷新。 */
    public fun tools(): List<AddonToolDescriptor> {
        val session = currentSession() ?: return emptyList()
        return try {
            session.tools()
        } catch (failure: RemoteException) {
            markLost()
            emptyList()
        }
    }

    /**
     * 启动一次文本工具运行；结果经 listener 回传。
     *
     * 只传调用方明确给出的文本：本方法自己永不读编辑器、候选词、
     * 剪贴板或词典（见 [AddonPanelGate] 的防泄漏门）。
     */
    public fun runTextTool(
        requestId: String,
        toolId: String,
        text: String,
    ): Boolean {
        val session = currentSession() ?: return false
        val tool = session.tools().firstOrNull { it.id == toolId } ?: return false
        return try {
            session.runTextTool(requestId, tool, text)
            true
        } catch (failure: RemoteException) {
            markLost()
            false
        }
    }

    public fun cancelRun(requestId: String) {
        val session = currentSession() ?: return
        try {
            session.cancelRun(requestId)
        } catch (failure: RemoteException) {
            markLost()
        }
    }

    public fun startVoice(requestId: String): Boolean {
        val session = currentSession() ?: return false
        return try {
            session.startVoice(requestId)
            true
        } catch (failure: RemoteException) {
            markLost()
            false
        }
    }

    public fun stopVoice() {
        val session = currentSession() ?: return
        try {
            session.stopVoice()
        } catch (failure: RemoteException) {
            markLost()
        }
    }

    /** 把面板宿主与当前上下文交给扩展；扩展上报 surface 回来。 */
    public fun openPanel(
        requestId: String,
        panelContext: AddonPanelContext,
        panelHost: AddonPanelHost,
    ): Boolean {
        val session = currentSession() ?: return false
        return try {
            session.openPanel(requestId, panelContext, panelHost)
            true
        } catch (failure: RemoteException) {
            markLost()
            false
        }
    }

    public fun updatePanelContext(panelContext: AddonPanelContext) {
        val session = currentSession() ?: return
        try {
            session.updatePanelContext(panelContext)
        } catch (failure: RemoteException) {
            markLost()
        }
    }

    public fun closePanel() {
        val session = currentSession() ?: return
        try {
            session.closePanel()
        } catch (failure: RemoteException) {
            markLost()
        }
    }

    private fun currentSession(): HimeAddonSession? = synchronized(lock) { live?.session }

    /** 把扩展侧的纯 [AddonHost] 桥到客户端 Listener。 */
    private class ListenerHost(
        override val hostInfo: AddonHostInfo,
        override val protocolVersion: Int,
        private val listener: AddonHostClient.Listener,
    ) : AddonHost {
        override fun onToolResults(
            requestId: String,
            results: List<String>,
        ) {
            listener.onToolResults(requestId, results)
        }

        override fun onToolFailed(
            requestId: String,
            failure: AddonFailure,
        ) {
            listener.onToolFailed(requestId, failure)
        }

        override fun onVoiceText(
            text: String,
            isFinal: Boolean,
        ) {
            listener.onVoiceText(text, isFinal)
        }

        override fun onVoiceState(state: AddonVoiceState) {
            listener.onVoiceState(state)
        }

        override fun onWarning(message: String) {
            listener.onWarning(message)
        }
    }
}
