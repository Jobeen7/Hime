// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import com.jobeen.hime.data.merge.KbScreenshot
import com.jobeen.hime.skin.diag.DiagLog
import java.util.concurrent.Executor

/**
 * 键盘内截图（E02）无障碍服务：只为截屏存在，不读屏幕内容、不监听输入。
 *
 * 系统侧须用户在无障碍设置里手动开启本服务（服务说明见
 * res/xml/accessibility_screenshot.xml）；未开启时截屏入口诚实提示，
 * 不静默失败、不绕过授权。
 * takeScreenshot 为 API 30+ 异步回调；FLAG_SECURE 保护的窗口
 * 系统会拒（回调 ERROR_TAKE_SCREENSHOT_SECURE_WINDOW），不绕过。
 */
class ScreenshotAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        ScreenshotCoordinator.bind(this)
    }

    override fun onDestroy() {
        ScreenshotCoordinator.unbind(this)
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // 截屏服务不消费事件：只借无障碍截屏接口，不读屏幕内容。
    }

    override fun onInterrupt() {
        // 无持续任务可中断。
    }
}

/** 进程内最近一次截取的位图暂存（键盘服务 → 预览页的交接，不落盘）。 */
object ScreenshotHolder {
    private const val EXPIRY_MS = 120_000L
    @Volatile
    private var bitmap: Bitmap? = null
    @Volatile
    private var putAtMs: Long = 0L
    private val handler = Handler(Looper.getMainLooper())
    private val expire = Runnable { clear() }

    fun put(next: Bitmap) {
        val old = bitmap
        bitmap = next
        putAtMs = System.currentTimeMillis()
        if (old != null && old !== next && !old.isRecycled) old.recycle()
        handler.removeCallbacks(expire)
        handler.postDelayed(expire, EXPIRY_MS)
    }

    fun clear() {
        handler.removeCallbacks(expire)
        val old = bitmap
        bitmap = null
        if (old != null && !old.isRecycled) old.recycle()
    }

    internal fun isExpired(nowMs: Long, putAt: Long): Boolean = nowMs - putAt > EXPIRY_MS

    /** 取走（预览页消费后即清空，不留存；过期即回收不展示）。 */
    fun take(): Bitmap? {
        val current = bitmap
        bitmap = null
        handler.removeCallbacks(expire)
        if (current != null && isExpired(System.currentTimeMillis(), putAtMs)) {
            if (!current.isRecycled) current.recycle()
            return null
        }
        return current?.takeIf { !it.isRecycled }
    }
}

/**
 * 截屏协调器：授权判定 + 服务绑定 + 一次截屏请求。
 *
 * 回调一律回主线程；超时（[KbScreenshot.CAPTURE_TIMEOUT_MS]）按失败回，
 * 不无限等。截屏结果只记成功／失败与错误码，不记位图内容。
 */
object ScreenshotCoordinator {

    sealed interface Outcome {
        /** 无障碍未授权。 */
        data object NotAuthorized : Outcome

        /** 系统版本低于 API 30，无 takeScreenshot 接口。 */
        data object UnsupportedApi : Outcome

        /** 已授权但服务实例尚未连上（刚开启、进程未起），稍后再试。 */
        data object ServiceUnavailable : Outcome

        /** 截屏成功。 */
        data class Captured(val bitmap: Bitmap) : Outcome

        /** 失败：reason 为调用方可展示的原因键（secure_window／timeout／error_<码>）。 */
        data class Failed(val reason: String) : Outcome
    }

    @Volatile
    private var boundService: ScreenshotAccessibilityService? = null

    internal fun bind(service: ScreenshotAccessibilityService) {
        boundService = service
    }

    internal fun unbind(service: ScreenshotAccessibilityService) {
        if (boundService === service) boundService = null
    }

    /** 本应用无障碍服务是否在系统已启用服务列表里。 */
    fun isServiceEnabled(context: Context): Boolean {
        val manager =
            context.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
        val target = ScreenshotAccessibilityService::class.java.name
        return manager.getEnabledAccessibilityServiceList(
            AccessibilityServiceInfo.FEEDBACK_GENERIC,
        ).any { info ->
            val serviceInfo = info.resolveInfo.serviceInfo
            serviceInfo.packageName == context.packageName && serviceInfo.name == target
        }
    }

    /** 授权判定（纯口径见 [KbScreenshot.authStatus]）。 */
    fun authStatus(context: Context): KbScreenshot.AuthStatus =
        KbScreenshot.authStatus(Build.VERSION.SDK_INT, isServiceEnabled(context))

    /**
     * 发起一次截屏。回调在主线程恰好调用一次：
     * 未授权／版本不支持／服务未连直接回对应结果，不调系统接口。
     */
    fun requestScreenshot(context: Context, onResult: (Outcome) -> Unit) {
        val mainHandler = Handler(Looper.getMainLooper())
        fun replyOnce(outcome: Outcome) = mainHandler.post { onResult(outcome) }
        if (Build.VERSION.SDK_INT < KbScreenshot.MIN_API) {
            replyOnce(Outcome.UnsupportedApi)
            return
        }
        val service = boundService
        if (service == null) {
            replyOnce(
                if (isServiceEnabled(context)) Outcome.ServiceUnavailable
                else Outcome.NotAuthorized,
            )
            return
        }
        val delivered = java.util.concurrent.atomic.AtomicBoolean(false)
        lateinit var timeoutRunnable: Runnable
        fun deliver(outcome: Outcome) {
            if (delivered.compareAndSet(false, true)) {
                mainHandler.removeCallbacks(timeoutRunnable)
                mainHandler.post { onResult(outcome) }
            }
        }
        timeoutRunnable = Runnable {
            deliver(Outcome.Failed("timeout"))
        }
        mainHandler.postDelayed(timeoutRunnable, KbScreenshot.CAPTURE_TIMEOUT_MS)
        val executor = Executor { command -> mainHandler.post(command) }
        try {
            service.takeScreenshot(
                android.view.Display.DEFAULT_DISPLAY,
                executor,
                object : AccessibilityService.TakeScreenshotCallback {
                    override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                        // ScreenshotResult 不直接给 Bitmap，只给 HardwareBuffer：
                        // 包成硬件位图（用后由调用方关 buffer）；裁剪／保存时
                        // ScreenshotStore 会先拷成软件位图。
                        val buffer = result.hardwareBuffer
                        val bitmap = try {
                            Bitmap.wrapHardwareBuffer(buffer, result.colorSpace)
                        } catch (_: Exception) {
                            null
                        } finally {
                            try {
                                buffer.close()
                            } catch (closeError: Exception) {
                                // P1-6：buffer 关闭失败也落盘（不再空 catch）。
                                DiagLog.w("screenshot", "buffer_close_failed", mapOf("error" to closeError.javaClass.simpleName), closeError)
                            }
                        }
                        if (bitmap == null || bitmap.isRecycled) {
                            deliver(Outcome.Failed("error_empty"))
                        } else {
                            deliver(Outcome.Captured(bitmap))
                        }
                    }

                    override fun onFailure(errorCode: Int) {
                        // 公开错误码（见 android.jar 的 AccessibilityService，
                        // 无 TakeScreenshotErrorCode 注解在公开 SDK 里）：
                        // 受保护画面／无效显示／内部错误／间隔太短／无效窗口／无权访问。
                        val reason = when (errorCode) {
                            AccessibilityService.ERROR_TAKE_SCREENSHOT_SECURE_WINDOW ->
                                "secure_window"
                            AccessibilityService.ERROR_TAKE_SCREENSHOT_INVALID_DISPLAY ->
                                "invalid_display"
                            AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERNAL_ERROR ->
                                "internal_error"
                            AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT ->
                                "too_short_interval"
                            AccessibilityService.ERROR_TAKE_SCREENSHOT_INVALID_WINDOW ->
                                "invalid_window"
                            AccessibilityService.ERROR_TAKE_SCREENSHOT_NO_ACCESSIBILITY_ACCESS ->
                                "no_access"
                            else -> "error_$errorCode"
                        }
                        deliver(Outcome.Failed(reason))
                    }
                },
            )
        } catch (_: SecurityException) {
            deliver(Outcome.Failed("security"))
        } catch (_: Exception) {
            deliver(Outcome.Failed("error_call"))
        }
    }
}
