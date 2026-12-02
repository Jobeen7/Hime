// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.addon

import android.os.Bundle
import android.os.RemoteException
import android.view.SurfaceControlViewHost

/**
 * 宿主与扩展会话之间的传输。协商与会话操作只在纯表与类型化模型上跑，
 * Binder 只出现在 [BinderAddonTransport] 这一层适配里。
 *
 * 抽出这一层是为了让整条协议能在 JVM 单测里跑通：测试用
 * [LocalAddonTransport]（见测试源集）把宿主客户端直连示例扩展的
 * [AddonServiceCore]，不经过 Binder；真机走 [BinderAddonTransport]。
 */
public interface AddonTransport {
    /** 版本协商：返回握手表（不兼容时 protocolVersion 为 0）。 */
    public fun negotiate(hostInfo: AddonWireMap): AddonWireMap

    /**
     * 打开会话。[protocolVersion] 是协商出的版本（取自握手），调用方
     * 在调它之前必须先跑 [negotiate] 并核对版本范围。
     */
    public fun openSession(
        hostInfo: AddonWireMap,
        protocolVersion: Int,
        hostFactory: (AddonHostInfo, Int) -> AddonHost,
    ): AddonServiceCore.OpenedSession?

    /** 释放会话（不断开底层的绑定关系，那是调用方的事）。 */
    public fun close()
}

/** 真机传输：把纯表调用翻成 AIDL Binder 调用。 */
internal class BinderAddonTransport(
    private val service: IHimeAddonService,
) : AddonTransport {
    override fun negotiate(hostInfo: AddonWireMap): AddonWireMap =
        runCatching { service.negotiate(hostInfo.toBundle()).toAddonWireMap() }
            .getOrElse { emptyMap() }

    override fun openSession(
        hostInfo: AddonWireMap,
        protocolVersion: Int,
        hostFactory: (AddonHostInfo, Int) -> AddonHost,
    ): AddonServiceCore.OpenedSession? {
        val info = runCatching { addonHostInfoFromWire(hostInfo) }.getOrNull() ?: return null
        val host = hostFactory(info, protocolVersion)
        val stub = HostStub(host)
        val session =
            try {
                service.openSession(hostInfo.toBundle(), stub) ?: return null
            } catch (_: RemoteException) {
                return null
            }
        return AddonServiceCore.OpenedSession(BinderSessionAdapter(session), protocolVersion, host)
    }

    override fun close() {
        runCatching { service.disconnect() }
    }

    /** 把扩展侧的纯 [AddonHost] 桥成跨进程回调 Stub。 */
    private class HostStub(
        private val host: AddonHost,
    ) : IHimeAddonHost.Stub() {
        override fun onToolResults(
            requestId: String,
            results: MutableList<String>,
        ) {
            host.onToolResults(requestId, results)
        }

        override fun onToolFailed(
            requestId: String,
            failure: Bundle,
        ) {
            host.onToolFailed(requestId, addonFailureFromWire(failure.toAddonWireMap()))
        }

        override fun onVoiceText(
            text: String,
            isFinal: Boolean,
        ) {
            host.onVoiceText(text, isFinal)
        }

        override fun onVoiceState(state: String) {
            host.onVoiceState(AddonVoiceState.fromWireName(state) ?: AddonVoiceState.IDLE)
        }

        override fun onWarning(message: String) {
            host.onWarning(message)
        }
    }

    /** 把跨进程的扩展会话桥成纯 [HimeAddonSession]。 */
    private class BinderSessionAdapter(
        private val session: IHimeAddonSession,
    ) : HimeAddonSession {
        override fun tools(): List<AddonToolDescriptor> =
            runCatching {
                session.tools().mapNotNull { bundle ->
                    runCatching { addonToolDescriptorFromWire(bundle.toAddonWireMap()) }.getOrNull()
                }
            }.getOrElse { emptyList() }

        override fun runTextTool(
            requestId: String,
            tool: AddonToolDescriptor,
            text: String,
        ) {
            session.runTextTool(requestId, tool.id, mapOf(AddonKeys.RUN_TEXT to text).toBundle())
        }

        override fun cancelRun(requestId: String) {
            session.cancelRun(requestId)
        }

        override fun startVoice(requestId: String) {
            session.startVoice(requestId, Bundle())
        }

        override fun stopVoice() {
            session.stopVoice()
        }

        override fun openPanel(
            requestId: String,
            context: AddonPanelContext,
            panelHost: AddonPanelHost,
        ) {
            session.openPanel(requestId, context.toWire().toBundle(), PanelHostStub(panelHost))
        }

        override fun updatePanelContext(context: AddonPanelContext) {
            session.updatePanelContext(context.toWire().toBundle())
        }

        override fun closePanel() {
            session.closePanel()
        }

        override fun close() {
            session.close()
        }
    }

    /** 把宿主侧的纯 [AddonPanelHost] 桥成跨进程面板宿主 Stub。 */
    private class PanelHostStub(
        private val panelHost: AddonPanelHost,
    ) : IHimeAddonPanelHost.Stub() {
        override fun onSurfaceReady(
            surface: SurfaceControlViewHost.SurfacePackage?,
            widthPx: Int,
            heightPx: Int,
        ) {
            if (surface != null) panelHost.onSurfaceReady(surface, widthPx, heightPx)
        }

        override fun insertText(request: Bundle): Bundle {
            val write = addonTextWriteFromWire(request.toAddonWireMap()) ?: AddonTextWrite("")
            return panelHost.insertText(write).toWire().toBundle()
        }

        override fun readText(query: Bundle): Bundle {
            val decoded =
                addonTextQueryFromWire(query.toAddonWireMap()) ?: AddonTextQuery(AddonTextScope.BEFORE_CURSOR)
            return panelHost.readText(decoded).toWire().toBundle()
        }

        override fun panelContext(): Bundle = panelHost.panelContext().toWire().toBundle()

        override fun requestPanelSize(
            widthPx: Int,
            heightPx: Int,
        ): Bundle = panelHost.requestPanelSize(widthPx, heightPx).toWire().toBundle()

        override fun closePanel() {
            panelHost.closePanel()
        }
    }
}
