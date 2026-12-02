// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.addon

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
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
 * 绑定之外的会话逻辑在 [AddonHostSession]（纯表层，可单测）；本类只
 * 负责发现、bindService、死亡通知与解绑。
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

    private val session: AddonHostSession = AddonHostSession()

    private val lock: Any = Any()
    private var rawBinder: IBinder? = null
    private var deathRecipient: IBinder.DeathRecipient? = null
    private var serviceConnection: ServiceConnection? = null

    public val isConnected: Boolean
        get() = session.isConnected

    public val connectedHandshake: AddonHandshake?
        get() = session.connectedHandshake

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
        val binder = binderRef.get()
        if (!answered || binder == null) {
            runCatching { context.unbindService(connection) }
            return AddonConnectResult.Unavailable(
                if (answered) "addon returned no binder" else "addon did not bind within " + timeoutMillis + " ms",
            )
        }
        val transport = BinderAddonTransport(IHimeAddonService.Stub.asInterface(binder))
        val result = session.connectTransport(transport, hostInfo, listener)
        if (result !is AddonConnectResult.Connected) {
            runCatching { context.unbindService(connection) }
            return result
        }
        val recipient = IBinder.DeathRecipient { connectionLost() }
        runCatching { binder.linkToDeath(recipient, 0) }
        synchronized(lock) {
            rawBinder = binder
            deathRecipient = recipient
            serviceConnection = connection
        }
        return result
    }

    /** 关闭会话并解绑，不报 [Listener.onDisconnected]。 */
    public fun disconnect() {
        session.disconnect()
        val binder: IBinder?
        val recipient: IBinder.DeathRecipient?
        val connection: ServiceConnection?
        synchronized(lock) {
            binder = rawBinder
            recipient = deathRecipient
            connection = serviceConnection
            rawBinder = null
            deathRecipient = null
            serviceConnection = null
        }
        binder?.let { raw ->
            recipient?.let { runCatching { raw.unlinkToDeath(it, 0) } }
        }
        connection?.let { runCatching { context.unbindService(it) } }
    }

    /** 握手里扩展提供的工具；可能时从 live 会话刷新。 */
    public fun tools(): List<AddonToolDescriptor> = session.tools()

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
    ): Boolean = session.runTextTool(requestId, toolId, text)

    public fun cancelRun(requestId: String) {
        session.cancelRun(requestId)
    }

    public fun startVoice(requestId: String): Boolean = session.startVoice(requestId)

    public fun stopVoice() {
        session.stopVoice()
    }

    /** 把面板宿主与当前上下文交给扩展；扩展上报 surface 回来。 */
    public fun openPanel(
        requestId: String,
        panelContext: AddonPanelContext,
        panelHost: AddonPanelHost,
    ): Boolean = session.openPanel(requestId, panelContext, panelHost)

    public fun updatePanelContext(panelContext: AddonPanelContext) {
        session.updatePanelContext(panelContext)
    }

    public fun closePanel() {
        session.closePanel()
    }

    private fun connectionLost() {
        session.markLost()
        val binder: IBinder?
        val recipient: IBinder.DeathRecipient?
        val connection: ServiceConnection?
        synchronized(lock) {
            binder = rawBinder
            recipient = deathRecipient
            connection = serviceConnection
            rawBinder = null
            deathRecipient = null
            serviceConnection = null
        }
        binder?.let { raw ->
            recipient?.let { runCatching { raw.unlinkToDeath(it, 0) } }
        }
        connection?.let { runCatching { context.unbindService(it) } }
    }
}
