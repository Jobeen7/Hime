// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.addon

import android.content.ComponentName
import android.content.Context
import android.view.inputmethod.InputConnection

/**
 * 扩展的宿主编排：发现、开关、连接、工具/语音/面板转发。
 *
 * 只做编排，不碰键盘渲染、不碰输入引擎：
 * - 文本工具的输入只接受调用方明确给出的文本，本类与 [AddonHostClient]
 *   自己永不读编辑器、候选词、剪贴板或词典；
 * - 面板读写编辑器只走 [AddonPanelGate]（密码框与无编辑器时关门、
 *   读/写有上限）；
 * - 键盘内的调用入口（工具栏按钮、面板宿主）不在本批：本批只提供
 *   API + 管理器 + 设置页，输入法服务侧的接线是后续项（见设置页说明）。
 */
public class AddonManager(
    context: Context,
) {
    private val appContext: Context = context.applicationContext
    private val client: AddonHostClient = AddonHostClient(appContext)

    public val isConnected: Boolean get() = client.isConnected

    public val connectedHandshake: AddonHandshake? get() = client.connectedHandshake

    /** 已安装且发布了扩展服务的组件。 */
    public fun discover(): List<ComponentName> = client.discover()

    public fun isEnabled(component: ComponentName): Boolean = AddonPrefs.isEnabled(appContext, component)

    public fun setEnabled(
        component: ComponentName,
        enabled: Boolean,
    ) {
        if (!enabled) {
            // 关掉正在连的扩展：先断开，再落开关，不留已连未关的会话。
            if (client.isConnected) client.disconnect()
        }
        AddonPrefs.setEnabled(appContext, component, enabled)
    }

    /**
     * 连接一个扩展。未启用时直接拒绝、不绑定；启用后走输入法绑定标志
     * 绑定、协商、开会话。
     */
    public fun connect(
        component: ComponentName,
        listener: AddonHostClient.Listener,
    ): AddonConnectResult {
        if (!isEnabled(component)) {
            return AddonConnectResult.Unavailable("addon is disabled")
        }
        return client.connect(
            component,
            AddonHostInfo.forHost(appContext),
            listener,
            AddonBinding.IME_FLAGS,
        )
    }

    public fun disconnect() {
        client.disconnect()
    }

    public fun tools(): List<AddonToolDescriptor> = client.tools()

    public fun runTextTool(
        requestId: String,
        toolId: String,
        text: String,
    ): Boolean = client.runTextTool(requestId, toolId, text)

    public fun cancelRun(requestId: String) {
        client.cancelRun(requestId)
    }

    public fun startVoice(requestId: String): Boolean = client.startVoice(requestId)

    public fun stopVoice() {
        client.stopVoice()
    }

    /**
     * 打开扩展面板。编辑器访问由调用方提供（输入法服务侧接
     * [inputConnectionEditorAccess]）；调用方给不出时面板打不开，
     * 读/写一律以 NO_EDITOR 拒绝——不静默放行。
     */
    public fun openPanel(
        requestId: String,
        panelContext: AddonPanelContext,
        editorAccess: AddonEditorAccess?,
        onSurfaceReady: (surface: android.view.SurfaceControlViewHost.SurfacePackage, widthPx: Int, heightPx: Int) -> Unit,
        onRequestPanelSize: (widthPx: Int, heightPx: Int) -> AddonPanelContext,
        onClosePanel: () -> Unit,
    ): Boolean {
        if (editorAccess == null) return false
        val gate =
            AddonPanelGate(
                editorAccess = editorAccess,
                contextProvider = { panelContext },
                onRequestPanelSize = onRequestPanelSize,
                onClosePanel = onClosePanel,
                onSurfaceReady = onSurfaceReady,
            )
        return client.openPanel(requestId, panelContext, gate)
    }

    public fun updatePanelContext(panelContext: AddonPanelContext) {
        client.updatePanelContext(panelContext)
    }

    public fun closePanel() {
        client.closePanel()
    }

    public companion object {
        /**
         * 基于 InputConnection 的编辑器访问（供输入法服务侧调用）。
         * 读只取选区或光标前文本（上限内多读一位以判断是否截断）；
         * 写是“向前删 + 提交文本”一次编辑；调用方用
         * [com.jobeen.hime.base.util.InputFieldPolicy] 判定密码框。
         */
        public fun inputConnectionEditorAccess(
            getConnection: () -> InputConnection?,
            isSecureEntry: () -> Boolean,
        ): AddonEditorAccess =
            object : AddonEditorAccess {
                override val hasEditor: Boolean
                    get() = getConnection() != null

                override val isSecureEntry: Boolean
                    get() = isSecureEntry()

                override fun readSelection(maxUnits: Int): Pair<String?, Boolean> {
                    val selected = getConnection()?.getSelectedText(0)?.toString() ?: return null to false
                    if (selected.length <= maxUnits) return selected to false
                    return selected.substring(0, maxUnits) to true
                }

                override fun readBeforeCursor(maxUnits: Int): Pair<String?, Boolean> {
                    val text = getConnection()?.getTextBeforeCursor(maxUnits + 1, 0)?.toString()
                        ?: return null to false
                    if (text.length <= maxUnits) return text to false
                    return text.substring(text.length - maxUnits) to true
                }

                override fun applyEdit(write: AddonTextWrite): Boolean {
                    val connection = getConnection() ?: return false
                    if (write.deleteBefore > 0) {
                        if (!connection.deleteSurroundingText(write.deleteBefore, 0)) return false
                    }
                    if (write.text.isNotEmpty()) {
                        if (!connection.commitText(write.text, 1)) return false
                    }
                    return true
                }
            }
    }
}
