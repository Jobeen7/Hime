// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.addon

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.RemoteException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** [AddonHostClient.connect] 的结果。 */
public sealed interface AddonConnectResult {
    public data class Connected(
        public val handshake: AddonHandshake,
    ) : AddonConnectResult

    /** 服务已安装但无共同协议版本；什么都没跑。 */
    public data class Incompatible(
        public val handshake: AddonHandshake,
    ) : AddonConnectResult

    /** 无服务可绑、无应答，或扩展拒绝了会话。 */
    public data class Unavailable(
        public val reason: String,
    ) : AddonConnectResult
}

/** 宿主绑定用的标志。 */
public object AddonBinding {
    /**
     * 输入法用的标志：它的前台能力（含作为可见输入法享有的麦克风路径）
     * 随绑定带到扩展进程。
     */
    public const val IME_FLAGS: Int = Context.BIND_AUTO_CREATE or Context.BIND_INCLUDE_CAPABILITIES
}

/**
 * 协议的宿主侧：发现扩展服务、绑定、协商并转发调用。
 *
 * 扩展侧的对端是 [HimeAddonService]。每次调用都容忍扩展死亡或崩溃：
 * 断掉的 binder 标为连接丢失、经 [Listener.onDisconnected] 上报，
 * 没有方法会把异常抛进键盘。
 *
 * 会话级调用走 [AddonTransport]（纯表层）；[connect] 只负责绑定，
 * [connectTransport] 只负责协商与开会话——后者是测试缝：单测用
 * 进程内传输直连示例扩展，不经过 Binder。
 */
public class AddonHostClient(
    public val context: Context,
) {
    /** 一个连接的回调。所有方法都有空默认实现，只需实现需要的。 */
    public interface Listener {
        public fun onConnected(handshake: AddonHandshake) {}

        public fun onIncompatible(handshake: AddonHandshake) {}

        public fun onUnavailable(reason: String) {}

        /** 扩展进程死亡或绑定断开；客户端已断开。 */
        public fun onDisconnected() {}

        public fun onToolResults(
            requestId: String,
            results: List<String>,
        ) {}

        public fun onToolFailed(
            requestId: String,
            failure: AddonFailure,
        ) {}

        public fun onVoiceText(
            text: String,
            isFinal: Boolean,
        ) {}

        public fun onVoiceState(state: AddonVoiceState) {}

        public fun onWarning(message: String) {}
    }

    private class Live(
        val rawBinder: IBinder?,
        val transport: AddonTransport,
        val session: HimeAddonSession,
        val handshake: AddonHandshake,
        val deathRecipient: IBinder.DeathRecipient?,
        val serviceConnection: ServiceConnection?,
    )

    private val lock: Any = Any()
    private var live: Live? = null
    private var activeListener: Listener? = null

    public val isConnected: Boolean
        get() = synchronized(lock) { live != null }

    public val connectedHandshake: AddonHandshake?
        get() = synchronized(lock) { live?.handshake }

    /** 已安装且发布了扩展服务的包，按 PackageManager 顺序。 */
    public fun discover(): List<ComponentName> {
        val intent = Intent(AddonProtocol.SERVICE_ACTION)

        @Suppress("DEPRECATION")
        val services = context.packageManager.queryIntentServices(intent, PackageManager.GET_SERVICES)
        return services.mapNotNull { info -> info.serviceInfo?.let { ComponentName(it.packageName, it.name) } }
    }

    /**
     * 绑定、协商并打开一个会话。[bindFlags] 接受 [AddonBinding.IME_FLAGS]
     * （键盘用）或默认的普通前台绑定。
     */
    public fun connect(
        component: ComponentName,
        hostInfo: AddonHostInfo,
        listener: Listener,
        bindFlags: Int = Context.BIND_AUTO_CREATE,
        timeoutMillis: Long = 5_000,
    ): AddonConnectResult {
        disconnect()
        val latch = CountDownLatch(1)
        val binderRef = AtomicReference<IBinder?>(null)
        val connection =
            object : ServiceConnection {
                override fun onServiceConnected(
                    name: ComponentName?,
                    service: IBinder?,
                ) {
                    binderRef.set(service)
                    latch.countDown()
                }

                override fun onServiceDisconnected(name: ComponentName?) {
                    connectionLost()
                }

                override fun onBindingDied(name: ComponentName?) {
                    connectionLost()
                }

                override fun onNullBinding(name: ComponentName?) {
                    latch.countDown()
                }
            }
        val intent = Intent(AddonProtocol.SERVICE_ACTION).setComponent(component)
        val bound =
            try {
                context.bindService(intent, connection, bindFlags)
            } catch (failure: RuntimeException) {
                false
            }
        if (!bound) {
            return AddonConnectResult.Unavailable("addon service is not installed or cannot be bound")
        }
        val answered = latch.await(timeoutMillis, TimeUnit.MILLISECONDS)
        val rawBinder = binderRef.get()
        if (!answered || rawBinder == null) {
            runCatching { context.unbindService(connection) }
            return AddonConnectResult.Unavailable(
                if (answered) "addon returned no binder" else "addon did not bind within " + timeoutMillis + " ms",
            )
        }
        val deathRecipient = IBinder.DeathRecipient { connectionLost() }
        runCatching { rawBinder.linkToDeath(deathRecipient, 0) }
        val transport = BinderAddonTransport(IHimeAddonService.Stub.asInterface(rawBinder))
        val result = connectTransport(transport, hostInfo, listener)
        if (result !is AddonConnectResult.Connected) {
            runCatching { rawBinder.unlinkToDeath(deathRecipient, 0) }
            runCatching { context.unbindService(connection) }
            return result
        }
        synchronized(lock) {
            val current = live
            if (current != null) {
                live = current.copy(
                    rawBinder = rawBinder,
                    deathRecipient = deathRecipient,
                    serviceConnection = connection,
                )
            }
        }
        return result
    }

    /**
     * 在已建好的传输上协商并打开一个会话（不绑定）。[connect] 内部也走
     * 这里；测试直接传进程内传输调用它。
     */
    public fun connectTransport(
        transport: AddonTransport,
        hostInfo: AddonHostInfo,
        listener: Listener,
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
            live = Live(null, transport, opened.session, handshake, null, null)
        }
        listener.onConnected(handshake)
        return AddonConnectResult.Connected(handshake)
    }

    /** 关闭会话并解绑，不报 [Listener.onDisconnected]。 */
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
        old.rawBinder?.let { binder ->
            old.deathRecipient?.let { runCatching { binder.unlinkToDeath(it, 0) } }
        }
        old.serviceConnection?.let { runCatching { context.unbindService(it) } }
    }

    /** 握手里扩展提供的工具；可能时从 live 会话刷新。 */
    public fun tools(): List<AddonToolDescriptor> {
        val session = currentSession() ?: return emptyList()
        return try {
            session.tools()
        } catch (failure: RemoteException) {
            connectionLost()
            emptyList()
        }
    }

    /**
     * 启动一次文本工具运行；结果经 [Listener.onToolResults] / onToolFailed
     * 回传。
     *
     * 只传调用方明确给出的文本：本方法自己永不读编辑器、候选词、剪贴板
     * 或词典（见 [AddonPanelGate] 的防泄漏门）。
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
            connectionLost()
            false
        }
    }

    public fun cancelRun(requestId: String) {
        val session = currentSession() ?: return
        try {
            session.cancelRun(requestId)
        } catch (failure: RemoteException) {
            connectionLost()
        }
    }

    public fun startVoice(requestId: String): Boolean {
        val session = currentSession() ?: return false
        return try {
            session.startVoice(requestId)
            true
        } catch (failure: RemoteException) {
            connectionLost()
            false
        }
    }

    public fun stopVoice() {
        val session = currentSession() ?: return
        try {
            session.stopVoice()
        } catch (failure: RemoteException) {
            connectionLost()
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
            connectionLost()
            false
        }
    }

    public fun updatePanelContext(panelContext: AddonPanelContext) {
        val session = currentSession() ?: return
        try {
            session.updatePanelContext(panelContext)
        } catch (failure: RemoteException) {
            connectionLost()
        }
    }

    public fun closePanel() {
        val session = currentSession() ?: return
        try {
            session.closePanel()
        } catch (failure: RemoteException) {
            connectionLost()
        }
    }

    private fun currentSession(): HimeAddonSession? = synchronized(lock) { live?.session }

    private fun connectionLost() {
        val old =
            synchronized(lock) {
                val current = live ?: return
                live = null
                current
            }
        runCatching { old.transport.close() }
        old.rawBinder?.let { binder ->
            old.deathRecipient?.let { runCatching { binder.unlinkToDeath(it, 0) } }
        }
        old.serviceConnection?.let { runCatching { context.unbindService(it) } }
        activeListener?.onDisconnected()
    }

    /** 把扩展侧的纯 [AddonHost] 桥到客户端 [Listener]。 */
    private class ListenerHost(
        override val hostInfo: AddonHostInfo,
        override val protocolVersion: Int,
        private val listener: Listener,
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
