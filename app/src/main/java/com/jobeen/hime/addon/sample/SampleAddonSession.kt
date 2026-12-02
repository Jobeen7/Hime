// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.addon.sample

import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Display
import com.jobeen.hime.R
import com.jobeen.hime.addon.AddonFailure
import com.jobeen.hime.addon.AddonFailureCode
import com.jobeen.hime.addon.AddonHost
import com.jobeen.hime.addon.AddonPanelContext
import com.jobeen.hime.addon.AddonPanelHost
import com.jobeen.hime.addon.AddonToolDescriptor
import com.jobeen.hime.addon.AddonVoiceState
import com.jobeen.hime.addon.HimeAddonSession
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 一个键盘会话。调用到 Binder 线程上，面板工作 post 到扩展主线程；
 * 文本工具在原地跑（够快），延迟工具走自己的 worker，永不堵 Binder 线程。
 */
public class SampleAddonSession(
    private val context: Context,
    private val host: AddonHost,
    private val tools: List<AddonToolDescriptor>,
) : HimeAddonSession {
    private val mainHandler: Handler = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val closed = AtomicBoolean(false)
    private val cancelled = ConcurrentHashMap.newKeySet<String>()

    private var panel: SamplePanel? = null
    private var panelHost: AddonPanelHost? = null
    private var panelContext: AddonPanelContext? = null

    override fun tools(): List<AddonToolDescriptor> = tools

    override fun runTextTool(
        requestId: String,
        tool: AddonToolDescriptor,
        text: String,
    ) {
        when (tool.id) {
            SampleAddon.TOOL_UPPERCASE -> finish(requestId, listOf(text.uppercase(Locale.ROOT)))
            SampleAddon.TOOL_BOOK_TITLE -> finish(requestId, listOf("《" + text + "》"))
            else ->
                host.onToolFailed(
                    requestId,
                    AddonFailure(AddonFailureCode.NOT_SUPPORTED, "unknown tool: " + tool.id),
                )
        }
    }

    private fun finish(
        requestId: String,
        results: List<String>,
    ) {
        if (cancelled.remove(requestId)) return
        if (closed.get()) return
        host.onToolResults(requestId, results)
    }

    override fun cancelRun(requestId: String) {
        cancelled.add(requestId)
    }

    /**
     * 真实语音扩展在这里用 AudioRecord 录音（RECORD_AUDIO 权限，键盘的
     * 前台能力随绑定带到扩展进程）。示例发一段固定转写，让宿主流程不
     * 用麦克风也能跑通。
     */
    override fun startVoice(requestId: String) {
        host.onVoiceState(AddonVoiceState.LISTENING)
        mainHandler.postDelayed(
            {
                if (!closed.get()) {
                    host.onVoiceText(context.getString(R.string.addon_voice_partial), false)
                    host.onVoiceState(AddonVoiceState.PROCESSING)
                }
            },
            120,
        )
        mainHandler.postDelayed(
            {
                if (!closed.get()) {
                    host.onVoiceText(context.getString(R.string.addon_voice_final), true)
                    host.onVoiceState(AddonVoiceState.FINISHED)
                }
            },
            350,
        )
    }

    override fun stopVoice() {
        mainHandler.post {
            if (!closed.get()) {
                host.onVoiceText(context.getString(R.string.addon_voice_final), true)
                host.onVoiceState(AddonVoiceState.FINISHED)
            }
        }
    }

    override fun openPanel(
        requestId: String,
        context: AddonPanelContext,
        panelHost: AddonPanelHost,
    ) {
        this.panelContext = context
        this.panelHost = panelHost
        mainHandler.post { showPanel(requestId, context, panelHost) }
    }

    private fun showPanel(
        requestId: String,
        panelContext: AddonPanelContext,
        panelHost: AddonPanelHost,
    ) {
        val token = panelContext.hostWindowToken
        if (token == null) {
            host.onToolFailed(requestId, AddonFailure(AddonFailureCode.INVALID_REQUEST, "no host window token"))
            return
        }
        val displayManager = context.getSystemService(DisplayManager::class.java)
        val display =
            displayManager.getDisplay(panelContext.displayId) ?: displayManager.getDisplay(Display.DEFAULT_DISPLAY)
        if (display == null) {
            host.onToolFailed(requestId, AddonFailure(AddonFailureCode.INVALID_REQUEST, "no display"))
            return
        }
        val width = panelContext.widthPx.coerceAtLeast(1)
        val height = panelContext.heightPx.coerceAtLeast(1)
        runCatching {
            val surfaceHost = android.view.SurfaceControlViewHost(context, display, token)
            val view = SamplePanelView(context, panelHost, panelContext)
            surfaceHost.setView(view, width, height)
            panel = SamplePanel(surfaceHost, view)
            panelHost.onSurfaceReady(surfaceHost.surfacePackage ?: error("no surface package"), width, height)
        }.onFailure { failure ->
            Log.w(TAG, "panel failed", failure)
            host.onToolFailed(requestId, AddonFailure(AddonFailureCode.TOOL_ERROR, failure.message))
        }
    }

    override fun updatePanelContext(context: AddonPanelContext) {
        panelContext = context
        val width = context.widthPx.coerceAtLeast(1)
        val height = context.heightPx.coerceAtLeast(1)
        panel?.surfaceHost?.relayout(width, height)
    }

    override fun closePanel() {
        mainHandler.post {
            panel?.release()
            panel = null
        }
    }

    override fun close() {
        closed.set(true)
        worker.shutdownNow()
        mainHandler.post {
            panel?.release()
            panel = null
        }
        panelHost = null
    }

    private companion object {
        const val TAG = "SampleAddon"
    }
}

/** 把 surface 宿主与面板视图放一起，关闭时一起释放。 */
internal class SamplePanel(
    val surfaceHost: android.view.SurfaceControlViewHost,
    val view: SamplePanelView,
) {
    fun release() {
        runCatching { surfaceHost.release() }
    }
}
