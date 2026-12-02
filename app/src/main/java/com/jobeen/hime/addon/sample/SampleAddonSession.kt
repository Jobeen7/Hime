// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.addon.sample

import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Display
import androidx.annotation.RequiresApi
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
 *
 * [context] 只在面板需要（创建 SurfaceControlViewHost）；工具/语音
 * 不需要，可空。主线程调度经 [postDelayed]/[postNow] 注入：生产走
 * 主线程 Handler，单测传立即执行——JVM 单测里没有 Looper。
 */
public class SampleAddonSession(
    private val context: Context?,
    private val host: AddonHost,
    private val tools: List<AddonToolDescriptor>,
    private val voicePartial: String = "示例语音",
    private val voiceFinal: String = "示例语音识别结果",
    private val postDelayed: (delayMillis: Long, block: () -> Unit) -> Unit = ::mainPostDelayed,
    private val postNow: (() -> Unit) -> Unit = ::mainPost,
) : HimeAddonSession {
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
        postDelayed(120) {
            if (!closed.get()) {
                host.onVoiceText(voicePartial, false)
                host.onVoiceState(AddonVoiceState.PROCESSING)
            }
        }
        postDelayed(350) {
            if (!closed.get()) {
                host.onVoiceText(voiceFinal, true)
                host.onVoiceState(AddonVoiceState.FINISHED)
            }
        }
    }

    override fun stopVoice() {
        postNow {
            if (!closed.get()) {
                host.onVoiceText(voiceFinal, true)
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
        postNow {
            // 入参校验先于 SDK 门：无 host token 本来就是 INVALID_REQUEST，
            // 与 API 级别无关（单测里 SDK_INT 为 0，也须先报入参错）。
            if (context.hostWindowToken == null) {
                host.onToolFailed(
                    requestId,
                    AddonFailure(AddonFailureCode.INVALID_REQUEST, "no host window token"),
                )
                return@postNow
            }
            // SurfaceControlViewHost 只要 API 30；30 以下本来也建不出面板，
            // 这里诚实失败，不静默吞掉。
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                showPanel(requestId, context, panelHost)
            } else {
                host.onToolFailed(
                    requestId,
                    AddonFailure(AddonFailureCode.NOT_SUPPORTED, "addon panel requires API 30"),
                )
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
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
        val appContext = context
        if (appContext == null) {
            host.onToolFailed(requestId, AddonFailure(AddonFailureCode.INVALID_REQUEST, "no context for panel"))
            return
        }
        val displayManager = appContext.getSystemService(DisplayManager::class.java)
        val display =
            displayManager.getDisplay(panelContext.displayId) ?: displayManager.getDisplay(Display.DEFAULT_DISPLAY)
        if (display == null) {
            host.onToolFailed(requestId, AddonFailure(AddonFailureCode.INVALID_REQUEST, "no display"))
            return
        }
        val width = panelContext.widthPx.coerceAtLeast(1)
        val height = panelContext.heightPx.coerceAtLeast(1)
        runCatching {
            val surfaceHost = android.view.SurfaceControlViewHost(appContext, display, token)
            val view = SamplePanelView(appContext, panelHost, panelContext)
            surfaceHost.setView(view, width, height)
            panel = SamplePanel(surfaceHost, view)
            panelHost.onSurfaceReady(surfaceHost.surfacePackage ?: error("no surface package"), width, height)
        }.onFailure { failure ->
            Log.w(TAG, "panel failed", failure)
            host.onToolFailed(requestId, AddonFailure(AddonFailureCode.TOOL_ERROR, failure.message))
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    override fun updatePanelContext(context: AddonPanelContext) {
        panelContext = context
        val width = context.widthPx.coerceAtLeast(1)
        val height = context.heightPx.coerceAtLeast(1)
        panel?.surfaceHost?.relayout(width, height)
    }

    override fun closePanel() {
        postNow {
            // 面板只在 API 30+ 建得出；30 以下 panel 恒为 null，
            // 这里仍判 SDK，免得直接碰 API 30 的 release。
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                panel?.release()
            }
            panel = null
        }
    }

    override fun close() {
        closed.set(true)
        worker.shutdownNow()
        postNow {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                panel?.release()
            }
            panel = null
        }
        panelHost = null
    }

    public companion object {
        public const val TAG = "SampleAddon"

        /** 生产侧的主线程 Handler；只在默认调度里用，单测不碰它。 */
        private val mainHandler: Handler by lazy { Handler(Looper.getMainLooper()) }

        /** 生产侧的延迟调度（主线程 Handler）。 */
        public fun mainPostDelayed(
            delayMillis: Long,
            block: () -> Unit,
        ) {
            mainHandler.postDelayed(block, delayMillis)
        }

        /** 生产侧的立即调度（主线程 Handler）。 */
        public fun mainPost(block: () -> Unit) {
            mainHandler.post(block)
        }
    }
}

/** 把 surface 宿主与面板视图放一起，关闭时一起释放。 */
@RequiresApi(Build.VERSION_CODES.R)
internal class SamplePanel(
    val surfaceHost: android.view.SurfaceControlViewHost,
    val view: SamplePanelView,
) {
    fun release() {
        runCatching { surfaceHost.release() }
    }
}
