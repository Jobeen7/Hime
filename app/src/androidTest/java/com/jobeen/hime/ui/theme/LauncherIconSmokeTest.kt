// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.ui.theme

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.jobeen.hime.R
import com.jobeen.hime.data.ai.assistant.AssistantTestHostActivity
import com.jobeen.hime.ui.screen.AppearanceScreen
import com.jobeen.hime.ui.screen.BuiltinThemeScreen
import com.jobeen.hime.ui.screen.IconPickerDialog
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

/**
 * 桌面图标冒烟测试（v0.0.1.4 回归）。
 *
 * v0.0.1.4 根因：mipmap adaptive-icon XML（API 26+ 的
 * mipmap-anydpi-v26/ 下 42 个图标）经 painterResource 必抛
 * IllegalArgumentException，点“键盘皮肤”即闪退；修法是三处调用点
 * 改走 [rememberLauncherIconPainter] 光栅化加载。本测试在真机上把
 * 三条加载路径都跑一遍：进屏、渲染、不崩溃。
 *
 * 覆盖：
 * 1. [rememberLauncherIconPainter] 本身：42 个 slug 全画一遍
 *    （三处调用点共用同一函数、同一参数域）。
 * 2. [IconPickerDialog]：全量 42 项 + “不改”项，框能弹出、首行
 *    图标名真实出现（LazyVerticalGrid 只组合可见行，首行即证
 *    明框内图标加载路径已走；其余 slug 由用例 1 覆盖）。
 * 3. [AppearanceScreen]：进页点“应用外观”子页，图标行出现
 *    （:234 的 painter 在子页组合，入口列表不经过它，故必须
 *    点进去才算覆盖）。
 * 4. [BuiltinThemeScreen]：整页进屏渲染；图标主题组只在
 *    ThemePackStore.loadIconThemes 成功时出现（5 套内置 JSON 在
 *    assets 内，CI 包里有），组内“系统默认”行走 :925 的 painter。
 *
 * 本机未跑（需真机/模拟器），走 CI 的 AndroidTest 工作流
 * （workflow_dispatch，connectedFullDebugAndroidTest）。
 * 沿用 AssistantMarkdownTableDeviceTest 的宿主 Activity 口径，
 * 不引 compose-test 依赖（仓内无此依赖）；点按与出现断言走
 * UiAutomation 无障碍树（NavRow 是 Modifier.clickable，有
 * ACTION_CLICK）。只读偏好、不改用户数据；皮肤页 LaunchedEffect
 * 的加载与真机开页一致，只写 debug 应用私有目录。
 */
class LauncherIconSmokeTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext

    private fun <T> main(block: () -> T): T =
        FutureTask(block).also(instrumentation::runOnMainSync).get(30, TimeUnit.SECONDS)

    private fun launchHost(): ComponentActivity {
        check(context.packageName.endsWith(".debug"))
        val intent = Intent(context, AssistantTestHostActivity::class.java).addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK or
                Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS,
        )
        return instrumentation.startActivitySync(intent) as ComponentActivity
    }

    /**
     * 换宿主内容：直接 setContent，初始组合在主线程同步跑——
     * painter 抛错时以 ExecutionException 回到测试线程，用例失败
     * 且不杀进程（后续用例仍能跑）；LaunchedEffect 触发的重组
     * 抛错仍会杀进程，那是组合期抛错的既有行为。
     */
    private fun show(activity: ComponentActivity, content: @Composable () -> Unit) {
        main {
            activity.setContent {
                MaterialTheme(colorScheme = lightColorScheme()) { content() }
            }
        }
        instrumentation.waitForIdleSync()
    }

    private fun drawContent(activity: Activity): Bitmap = main {
        val view = activity.findViewById<android.view.View>(android.R.id.content)
        assertTrue(view.isShown && view.width > 0 && view.height > 0)
        Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also {
            view.draw(Canvas(it))
        }
    }

    private fun countOpaque(bitmap: Bitmap): Int {
        var count = 0
        for (y in 0 until bitmap.height step 2) {
            for (x in 0 until bitmap.width step 2) {
                if ((bitmap.getPixel(x, y) ushr 24) and 0xff > 0) count++
            }
        }
        return count
    }

    /** 在当前活动窗口的无障碍树里找精确文本（轮询等窗口就绪）。 */
    private fun findTextInActiveWindow(text: String, timeoutMs: Long = 5000): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val root = instrumentation.uiAutomation.rootInActiveWindow
            if (root != null && findText(root, text)) return true
            Thread.sleep(200)
        }
        return false
    }

    private fun findText(node: AccessibilityNodeInfo, text: String): Boolean {
        if (node.text?.toString() == text) return true
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            if (findText(child, text)) return true
        }
        return false
    }

    /** 点含该文本的行：文本节点本身不可点，沿父链找可点的祖先行。 */
    private fun clickTextRow(text: String, timeoutMs: Long = 5000): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val root = instrumentation.uiAutomation.rootInActiveWindow
            if (root != null) {
                val target = findNode(root, text)
                if (target != null) {
                    var node: AccessibilityNodeInfo? = target
                    while (node != null && !node.isClickable) node = node.parent
                    if (node != null) return node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                }
            }
            Thread.sleep(200)
        }
        return false
    }

    private fun findNode(node: AccessibilityNodeInfo, text: String): AccessibilityNodeInfo? {
        if (node.text?.toString() == text) return node
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val found = findNode(child, text)
            if (found != null) return found
        }
        return null
    }

    @Test
    fun launcherIconPainter_rendersEverySlug() {
        val activity = launchHost()
        try {
            show(activity) {
                Column {
                    for (slug in LauncherIcon.SLUGS) {
                        Image(
                            painter = rememberLauncherIconPainter(slug, 56.dp),
                            contentDescription = null,
                            modifier = Modifier.size(56.dp),
                        )
                    }
                }
            }
            val bitmap = drawContent(activity)
            try {
                // 42 个图标至少首屏数张真实画出（非全透明）。
                assertTrue("no icon pixels painted", countOpaque(bitmap) > 100)
            } finally {
                bitmap.recycle()
            }
        } finally {
            main { activity.finish() }
            instrumentation.waitForIdleSync()
        }
    }

    @Test
    fun iconPickerDialog_rendersEverySlug() {
        val activity = launchHost()
        try {
            val options = LauncherIcon.SLUGS.map { it to LauncherIcon.displayName(context, it) } +
                (null to context.getString(R.string.icon_theme_launcher_icon_none))
            show(activity) {
                IconPickerDialog(
                    title = context.getString(R.string.launcher_icon_title),
                    options = options,
                    selectedIndex = 0,
                    onSelect = {},
                    onDismiss = {},
                )
            }
            // 对话框另建窗口：首行图标名在活动窗口无障碍树里出现，
            // 即证明框已弹出且首行图标加载路径已走。
            val firstLabel = LauncherIcon.displayName(context, LauncherIcon.SLUGS.first())
            assertTrue("first icon label not shown in dialog", findTextInActiveWindow(firstLabel))
        } finally {
            main { activity.finish() }
            instrumentation.waitForIdleSync()
        }
    }

    @Test
    fun appearanceScreen_iconRow_rendersAfterNavigation() {
        val activity = launchHost()
        try {
            show(activity) {
                AppearanceScreen(
                    mode = AppAppearanceMode.FOLLOW_SYSTEM,
                    onModeChange = {},
                    launcherIcon = LauncherIcon.DEFAULT_SLUG,
                    onLauncherIconChange = {},
                    onBack = {},
                )
            }
            val bitmap = drawContent(activity)
            try {
                assertTrue("appearance screen blank", countOpaque(bitmap) > 100)
            } finally {
                bitmap.recycle()
            }
            assertTrue(
                "app appearance row not found",
                clickTextRow(context.getString(R.string.app_appearance)),
            )
            instrumentation.waitForIdleSync()
            // 图标行标题出现，即 APP 子页已组合（含 :234 的 painter）。
            assertTrue(
                "launcher icon row not shown",
                findTextInActiveWindow(context.getString(R.string.launcher_icon_title)),
            )
        } finally {
            main { activity.finish() }
            instrumentation.waitForIdleSync()
        }
    }

    @Test
    fun builtinThemeScreen_rendersWithoutCrash() {
        val activity = launchHost()
        try {
            show(activity) {
                BuiltinThemeScreen(onBack = {}, onOpenLayout = {})
            }
            // LaunchedEffect 在 IO 线程加载主题包与图标主题，等它
            // 落盘重组后再断言（图标主题组只在加载成功时出现）。
            Thread.sleep(2000)
            instrumentation.waitForIdleSync()
            val bitmap = drawContent(activity)
            try {
                assertTrue("builtin theme screen blank", countOpaque(bitmap) > 100)
            } finally {
                bitmap.recycle()
            }
        } finally {
            main { activity.finish() }
            instrumentation.waitForIdleSync()
        }
    }
}
