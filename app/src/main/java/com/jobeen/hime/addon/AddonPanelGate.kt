// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.addon

import android.view.SurfaceControlViewHost

/**
 * 面板能碰的编辑器操作（ dumb 层）：只做“读/写当前编辑器”，不做
 * 任何策略判定。策略（密码框、無编辑器、上限）全在 [AddonPanelGate]。
 *
 * 生产实现接 InputConnection（见 [AddonManager.inputConnectionEditorAccess]）；
 * 单测用假实现。
 */
public interface AddonEditorAccess {
    /** 当前是否有编辑器（输入连接）。 */
    public val hasEditor: Boolean

    /** 当前编辑器是不是密码框。 */
    public val isSecureEntry: Boolean

    /**
     * 读选区：最多 [maxUnits] 个单位。返回 Pair（文本，是否因上限截断）；
     * 无文本时文本为 null。
     */
    public fun readSelection(maxUnits: Int): Pair<String?, Boolean>

    /** 读光标前文本：最多 [maxUnits] 个单位，返回值同 [readSelection]。 */
    public fun readBeforeCursor(maxUnits: Int): Pair<String?, Boolean>

    /** 应用一次编辑；编辑器拒绝时返回 false。 */
    public fun applyEdit(write: AddonTextWrite): Boolean
}

/**
 * 宿主侧的面板宿主实现：扩展面板唯一能碰到的编辑器操作。
 *
 * 防泄漏门（fail-closed，写死在这里、不由调用方决定）：
 * - 只读选区与光标前文本，且只在用户打开面板后、面板主动要求时读；
 *   候选词、按键事件、剪贴板历史、学习数据、词典、宿主应用包名与
 *   输入方案切换不在接口里，结构上就拿不到；
 * - 密码框：读与写一律以 SECURE_ENTRY 拒绝，不读、不写、不报错文；
 * - 无编辑器：读与写一律以 NO_EDITOR 拒绝；
 * - 读/写一律有上限（读 2000 单位、单次写文本 2000 字符、向前删 2000
 *   单位），超限以 INVALID_REQUEST 拒绝，不截断、不静默执行一半。
 */
public class AddonPanelGate(
    private val editorAccess: AddonEditorAccess,
    private val contextProvider: () -> AddonPanelContext,
    private val onRequestPanelSize: (widthPx: Int, heightPx: Int) -> AddonPanelContext,
    private val onClosePanel: () -> Unit,
    private val onSurfaceReady: (surface: SurfaceControlViewHost.SurfacePackage, widthPx: Int, heightPx: Int) -> Unit,
) : AddonPanelHost {
    public companion object {
        /** 面板一次能读/写的文本上限（单位：字符/码元，与线上的 maxUnits 同口径）。 */
        public const val MAX_READ_UNITS: Int = 2000
        public const val MAX_WRITE_CHARS: Int = 2000
        public const val MAX_DELETE_BEFORE: Int = 2000

        /** 面板尺寸的硬上限（像素），防扩展要求一张巨型 surface。 */
        public const val MAX_PANEL_WIDTH_PX: Int = 4096
        public const val MAX_PANEL_HEIGHT_PX: Int = 4096
    }

    override fun onSurfaceReady(
        surface: SurfaceControlViewHost.SurfacePackage,
        widthPx: Int,
        heightPx: Int,
    ) {
        onSurfaceReady(surface, widthPx, heightPx)
    }

    override fun insertText(write: AddonTextWrite): AddonWriteResult {
        if (!editorAccess.hasEditor) {
            return AddonWriteResult(applied = false, blockReason = AddonWriteBlockReason.NO_EDITOR)
        }
        if (editorAccess.isSecureEntry) {
            return AddonWriteResult(applied = false, blockReason = AddonWriteBlockReason.SECURE_ENTRY)
        }
        if (write.text.length > MAX_WRITE_CHARS || write.deleteBefore > MAX_DELETE_BEFORE) {
            return AddonWriteResult(applied = false, blockReason = AddonWriteBlockReason.INVALID_REQUEST)
        }
        val applied = runCatching { editorAccess.applyEdit(write) }.getOrDefault(false)
        return if (applied) {
            AddonWriteResult.APPLIED
        } else {
            AddonWriteResult(applied = false, blockReason = AddonWriteBlockReason.NOT_APPLIED)
        }
    }

    override fun readText(query: AddonTextQuery): AddonTextResult {
        if (!editorAccess.hasEditor) {
            return AddonTextResult(blockReason = AddonReadBlockReason.NO_EDITOR)
        }
        if (editorAccess.isSecureEntry) {
            return AddonTextResult(blockReason = AddonReadBlockReason.SECURE_ENTRY)
        }
        val maxUnits = query.maxUnits.coerceAtMost(MAX_READ_UNITS)
        if (maxUnits <= 0) {
            return AddonTextResult(blockReason = AddonReadBlockReason.INVALID_QUERY)
        }
        val (text, truncated) =
            runCatching {
                when (query.mode) {
                    AddonTextScope.SELECTION -> editorAccess.readSelection(maxUnits)
                    AddonTextScope.BEFORE_CURSOR -> editorAccess.readBeforeCursor(maxUnits)
                }
            }.getOrNull() ?: return AddonTextResult(blockReason = AddonReadBlockReason.NO_EDITOR)
        if (text.isNullOrEmpty()) {
            return AddonTextResult(blockReason = AddonReadBlockReason.NO_TEXT)
        }
        return AddonTextResult(text = text, scope = query.mode, isTruncated = truncated)
    }

    override fun panelContext(): AddonPanelContext = contextProvider()

    override fun requestPanelSize(
        widthPx: Int,
        heightPx: Int,
    ): AddonPanelContext {
        val width = widthPx.coerceIn(1, MAX_PANEL_WIDTH_PX)
        val height = heightPx.coerceIn(1, MAX_PANEL_HEIGHT_PX)
        return onRequestPanelSize(width, height)
    }

    override fun closePanel() {
        onClosePanel()
    }
}
