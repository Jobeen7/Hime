// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.addon

import android.app.Service
import android.content.Intent
import android.os.Binder
import android.os.Bundle
import android.os.IBinder
import android.view.SurfaceControlViewHost

/**
 * 扩展继承的服务基类。它拥有每个扩展都必须相同的东西：Binder 管道、
 * 调用方校验、协议版本协商，以及“不兼容或未验证的调用方什么都跑不了”
 * 的保证。
 *
 * 扩展只需实现 [createAddon] 与 [HimeAddon] / [HimeAddonSession] 接口。
 * 本类 fail-closed：扩展代码的异常变成失败回调或直接丢弃，永不让键盘
 * 进程崩溃或挂住。
 *
 * 协议分发在 [AddonServiceCore]（纯表层，可单测）；这里只做 Bundle
 * 转换与 AIDL Stub 适配。
 */
public abstract class HimeAddonService : Service() {
    /**
     * 谁能绑定到这里。默认只接受包名与签名证书都对得上的 Hime 输入法，
     * 不重写它的扩展在填入 Hime 公布的证书指纹前拒绝所有人。
     */
    protected open val callerPolicy: AddonCallerPolicy = AddonCallerPolicy.DEFAULT

    /** 创建扩展实现；首次被接受的调用到来时懒创建一次。 */
    protected abstract fun createAddon(): HimeAddon

    private val core: AddonServiceCore by lazy {
        AddonServiceCore(
            createAddon = { createAddon() },
            rejectionReason = {
                when (val decision = AddonCallers.verify(this, Binder.getCallingUid(), callerPolicy)) {
                    is CallerDecision.Accepted -> null
                    is CallerDecision.Rejected -> decision.reason
                }
            },
        )
    }

    override fun onBind(intent: Intent?): IBinder? {
        if (intent?.action != AddonProtocol.SERVICE_ACTION) return null
        return serviceBinder
    }

    override fun onUnbind(intent: Intent?): Boolean {
        core.disconnect()
        return false
    }

    override fun onDestroy() {
        core.disconnect()
        super.onDestroy()
    }

    private val serviceBinder: IHimeAddonService.Stub =
        object : IHimeAddonService.Stub() {
            override fun negotiate(hostInfo: Bundle): Bundle =
                runCatching { core.negotiate(hostInfo.toAddonWireMap()).toBundle() }
                    .getOrElse {
                        AddonHandshake
                            .incompatible("", "", "invalid host info", AddonProtocol.MIN_VERSION, AddonProtocol.MAX_VERSION)
                            .toWire()
                            .toBundle()
                    }

            override fun openSession(
                hostInfo: Bundle,
                host: IHimeAddonHost?,
            ): IHimeAddonSession? {
                if (host == null) return null
                val opened =
                    core.openSession(hostInfo.toAddonWireMap()) { info, version ->
                        BinderHostCallback(info, version, host)
                    } ?: return null
                return SessionBinder(opened.host, opened.session)
            }

            override fun disconnect() {
                core.disconnect()
            }
        }

    /** 把跨进程的宿主回调桥成扩展侧的 [AddonHost]。 */
    private class BinderHostCallback(
        override val hostInfo: AddonHostInfo,
        override val protocolVersion: Int,
        private val binder: IHimeAddonHost,
    ) : AddonHost {
        override fun onToolResults(
            requestId: String,
            results: List<String>,
        ) {
            runCatching { binder.onToolResults(requestId, results) }
        }

        override fun onToolFailed(
            requestId: String,
            failure: AddonFailure,
        ) {
            runCatching { binder.onToolFailed(requestId, failure.toWire().toBundle()) }
        }

        override fun onVoiceText(
            text: String,
            isFinal: Boolean,
        ) {
            runCatching { binder.onVoiceText(text, isFinal) }
        }

        override fun onVoiceState(state: AddonVoiceState) {
            runCatching { binder.onVoiceState(state.wireName) }
        }

        override fun onWarning(message: String) {
            runCatching { binder.onWarning(message) }
        }
    }

    private class SessionBinder(
        private val host: AddonHost,
        private val session: HimeAddonSession,
    ) : IHimeAddonSession.Stub() {
        private var panel: PanelBridge? = null

        override fun tools(): List<Bundle> =
            runCatching { session.tools().map { it.toWire().toBundle() } }.getOrElse { emptyList() }

        override fun runTextTool(
            requestId: String,
            toolId: String,
            request: Bundle,
        ) {
            val text = request.getString(AddonKeys.RUN_TEXT) ?: ""
            val tool = runCatching { session.tools().firstOrNull { it.id == toolId } }.getOrNull()
            if (tool == null) {
                host.onToolFailed(requestId, AddonFailure(AddonFailureCode.NOT_SUPPORTED, "unknown tool: " + toolId))
                return
            }
            runCatching { session.runTextTool(requestId, tool, text) }.onFailure { failure ->
                host.onToolFailed(requestId, AddonFailure(AddonFailureCode.INTERNAL_ERROR, failure.message))
            }
        }

        override fun cancelRun(requestId: String) {
            runCatching { session.cancelRun(requestId) }
        }

        override fun startVoice(
            requestId: String,
            options: Bundle,
        ) {
            runCatching { session.startVoice(requestId) }.onFailure { failure ->
                host.onToolFailed(requestId, AddonFailure(AddonFailureCode.INTERNAL_ERROR, failure.message))
            }
        }

        override fun stopVoice() {
            runCatching { session.stopVoice() }
        }

        override fun openPanel(
            requestId: String,
            context: Bundle,
            panelHost: IHimeAddonPanelHost?,
        ) {
            val decoded = runCatching { addonPanelContextFromWire(context.toAddonWireMap()) }.getOrNull()
            if (decoded == null || panelHost == null) {
                host.onToolFailed(requestId, AddonFailure(AddonFailureCode.INVALID_REQUEST, "panel context missing"))
                return
            }
            val bridge = PanelBridge(panelHost, decoded)
            panel = bridge
            runCatching { session.openPanel(requestId, decoded, bridge) }.onFailure { failure ->
                panel = null
                host.onToolFailed(requestId, AddonFailure(AddonFailureCode.INTERNAL_ERROR, failure.message))
            }
        }

        override fun updatePanelContext(context: Bundle) {
            val decoded = runCatching { addonPanelContextFromWire(context.toAddonWireMap()) }.getOrNull() ?: return
            panel?.update(decoded)
            runCatching { session.updatePanelContext(decoded) }
        }

        override fun closePanel() {
            panel = null
            runCatching { session.closePanel() }
        }

        override fun close() {
            panel = null
            runCatching { session.close() }
        }
    }

    private class PanelBridge(
        private val host: IHimeAddonPanelHost,
        initialContext: AddonPanelContext,
    ) : AddonPanelHost {
        private var latestContext: AddonPanelContext = initialContext

        fun update(context: AddonPanelContext) {
            latestContext = context
        }

        override fun onSurfaceReady(
            surface: SurfaceControlViewHost.SurfacePackage,
            widthPx: Int,
            heightPx: Int,
        ) {
            runCatching { host.onSurfaceReady(surface, widthPx, heightPx) }
        }

        override fun insertText(write: AddonTextWrite): AddonWriteResult =
            runCatching { addonWriteResultFromWire(host.insertText(write.toWire().toBundle()).toAddonWireMap()) }
                .getOrElse { AddonWriteResult(applied = false, blockReason = AddonWriteBlockReason.NOT_APPLIED) }

        override fun readText(query: AddonTextQuery): AddonTextResult =
            runCatching { addonTextResultFromWire(host.readText(query.toWire().toBundle()).toAddonWireMap()) }
                .getOrElse { AddonTextResult(blockReason = AddonReadBlockReason.NO_EDITOR) }

        override fun panelContext(): AddonPanelContext =
            runCatching { addonPanelContextFromWire(host.panelContext().toAddonWireMap()) }
                .getOrElse { latestContext }

        override fun requestPanelSize(
            widthPx: Int,
            heightPx: Int,
        ): AddonPanelContext =
            runCatching {
                val applied = addonPanelContextFromWire(host.requestPanelSize(widthPx, heightPx).toAddonWireMap())
                latestContext = applied
                applied
            }.getOrElse { latestContext }

        override fun closePanel() {
            runCatching { host.closePanel() }
        }
    }
}
