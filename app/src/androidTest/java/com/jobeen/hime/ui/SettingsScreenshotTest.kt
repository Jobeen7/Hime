// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.MotionEvent
import android.view.PixelCopy
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsOwner
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.jobeen.hime.R
import com.jobeen.hime.engine.rime.data.DataManager
import com.jobeen.hime.input.stats.InputStats
import com.jobeen.hime.ui.screen.InputStatsImage
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 设置页截图测试：37 页逐页渲染出 PNG（设计图施工第 3 段）。
 *
 * 做法（不新增任何依赖——无 ui-test / Robolectric / Paparazzi）：
 * - 每页起真实 Activity（ActivityScenario），PixelCopy 抓窗口位图存 PNG；
 * - 页内视图切换靠语义树点按：从 AndroidComposeView.semanticsOwner
 *   走 SemanticsNode 找目标文案/无障碍描述，sendPointerSync 点按；
 * - 首页（#1–#5＋搜索）不用 MainActivity：新鲜模拟器上它会跳
 *   Init/Setup，改用测试宿主 [ScreenshotHostActivity] 直接渲染 MainScreen。
 *   宿主在 src/debug（属目标应用包，ActivityScenario 才能启动；
 *   放 androidTest 时组件归属测试包，启动报跨进程错误）。
 * - 语义树走 getRootSemanticsNode()（合并树）：Compose 1.11.4 的
 *   SemanticsOwner 没有 getRoot()，旧反射恒失败致语义树恒为空。
 * - 空白判定阈值不动；assertNotBlank 失败时存 <name>.blank.png
 *   并记两档去重色数与非底色占比，供人工判断是否误杀。
 *
 * 产物：targetContext 外部文件目录 settings-screenshots 下的 PNG 文件，
 * CI 用 adb pull 取出后 upload-artifact。渲染不出的页不使测试失败，
 * 记入同目录 missed.txt（页名＋原因），由人工核对报告。
 */
@RunWith(AndroidJUnit4::class)
class SettingsScreenshotTest {

    private val inst = InstrumentationRegistry.getInstrumentation()
    private val targetCtx: Context get() = inst.targetContext
    private val outDir: File by lazy {
        val base = targetCtx.getExternalFilesDir(null) ?: targetCtx.filesDir
        File(base, "settings-screenshots").apply { mkdirs() }
    }

    @Before
    fun setUp() {
        outDir.mkdirs()
        // 诊断用：shots.log 里写明实际落盘目录（外存不可用时会回落到
        // 内部 filesDir，adb pull 够不着，需 run-as 取）。
        Log.i(TAG, "outDir=${outDir.absolutePath} storage=${android.os.Environment.getExternalStorageState()}")
    }

    // ---------- 基础工具 ----------

    private fun str(resId: Int): String = targetCtx.getString(resId)

    private fun settle(activity: Activity, ms: Long = 1200) {
        inst.waitForIdleSync()
        Thread.sleep(ms)
    }

    private fun recordMiss(name: String, reason: String) {
        Log.w(TAG, "MISS $name: $reason")
        try {
            File(outDir, "missed.txt").appendText("$name: $reason\n")
        } catch (_: Exception) {
        }
    }

    private fun save(bitmap: Bitmap, name: String) {
        val file = File(outDir, name)
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        assertTrue("$name 未写出", file.length() > 0)
        Log.i(TAG, "SHOT $name ${bitmap.width}x${bitmap.height} ${file.length()} bytes")
    }

    private fun distinctColors(bitmap: Bitmap, step: Int): HashSet<Int> {
        val seen = HashSet<Int>()
        for (y in 0 until bitmap.height step step) {
            for (x in 0 until bitmap.width step step) {
                seen.add(bitmap.getPixel(x, y))
            }
        }
        return seen
    }

    private fun assertNotBlank(bitmap: Bitmap, name: String) {
        val seen20 = distinctColors(bitmap, 20)
        if (seen20.size > 64) return
        // 判定阈值不动（>64 色即通过）；只留证据供人工判断是否误杀：
        // step 8 与 step 20 两档去重色数、非底色像素占比（底色取
        // step 8 采样里出现最多的颜色），并把位图存为 <name>.blank.png。
        val seen8 = distinctColors(bitmap, 8)
        val counts = HashMap<Int, Int>()
        for (y in 0 until bitmap.height step 8) {
            for (x in 0 until bitmap.width step 8) {
                val c = bitmap.getPixel(x, y)
                counts[c] = (counts[c] ?: 0) + 1
            }
        }
        var total = 0
        var bgCount = 0
        var bgColor = 0
        for ((c, n) in counts) {
            total += n
            if (n > bgCount) {
                bgCount = n
                bgColor = c
            }
        }
        val nonBgRatio = if (total > 0) (total - bgCount).toFloat() / total else 0f
        Log.w(
            TAG,
            "BLANK? $name step20=${seen20.size} step8=${seen8.size} " +
                "nonBgRatio=${"%.3f".format(nonBgRatio)} bg=#${Integer.toHexString(bgColor)}",
        )
        try {
            val blankName = name.removeSuffix(".png") + ".blank.png"
            FileOutputStream(File(outDir, blankName)).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            Log.w(TAG, "BLANK? $name 已存 $blankName 供人工核对（真纯色还是误杀）")
        } catch (e: Exception) {
            Log.w(TAG, "BLANK? $name 存 .blank.png 失败: ${e.message}")
        }
        throw AssertionError("$name 截图疑似空白（采样去重色仅 ${seen20.size} 种）")
    }

    /** settle 后轮询语义树是否出现文本节点（区分“渲染慢”还是“从不渲染”）。 */
    private fun waitForContent(activity: Activity, timeoutMs: Long = 10_000): Long {
        val start = SystemClock.uptimeMillis()
        while (SystemClock.uptimeMillis() - start < timeoutMs) {
            val texts = visibleTexts(activity)
            if (texts.isNotEmpty()) {
                val elapsed = SystemClock.uptimeMillis() - start
                Log.i(TAG, "CONTENT after ${elapsed}ms: ${texts.size} 条文案")
                return elapsed
            }
            Thread.sleep(500)
        }
        Log.w(TAG, "CONTENT 超时 ${timeoutMs}ms 仍无文本节点")
        return -1
    }

    /** 轮询语义树是否出现指定文案（06d 等短暂出现的等待页用）。 */
    private fun waitForText(activity: Activity, text: String, timeoutMs: Long = 30_000): Boolean {
        val start = SystemClock.uptimeMillis()
        while (SystemClock.uptimeMillis() - start < timeoutMs) {
            if (visibleTexts(activity).any { it == text }) {
                Log.i(TAG, "TEXT \"$text\" after ${SystemClock.uptimeMillis() - start}ms")
                return true
            }
            Thread.sleep(200)
        }
        Log.w(TAG, "TEXT \"$text\" 超时 ${timeoutMs}ms 未出现")
        return false
    }

    private fun hideKeyboard(activity: Activity) {
        activity.runOnUiThread {
            val imm = activity.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.hideSoftInputFromWindow(activity.window.decorView.windowToken, 0)
        }
        inst.waitForIdleSync()
    }

    private fun capture(activity: Activity, name: String) {
        hideKeyboard(activity)
        inst.waitForIdleSync()
        Thread.sleep(500)
        val decor = activity.window.decorView
        val w = decor.width
        val h = decor.height
        assertTrue("$name decorView 无尺寸", w > 0 && h > 0)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val latch = CountDownLatch(1)
        var copyResult = -1
        activity.runOnUiThread {
            PixelCopy.request(
                activity.window,
                bitmap,
                { r -> copyResult = r; latch.countDown() },
                Handler(Looper.getMainLooper()),
            )
        }
        val done = latch.await(15, TimeUnit.SECONDS)
        if (!done || copyResult != PixelCopy.SUCCESS) {
            Log.w(TAG, "PixelCopy 失败 $name done=$done result=$copyResult，改用 decorView.draw")
            activity.runOnUiThread { decor.draw(Canvas(bitmap)) }
            inst.waitForIdleSync()
        }
        assertNotBlank(bitmap, name)
        save(bitmap, name)
    }

    // ---------- 语义树点按 ----------

    // AndroidComposeView 在本 Compose 版本是 internal 类，测试代码不直接
    // 引用它：按类名找视图，再反射取 semanticsOwner（公开 API）。
    private fun findComposeView(view: View): View? {
        if (view.javaClass.name == "androidx.compose.ui.platform.AndroidComposeView") return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                findComposeView(view.getChildAt(i))?.let { return it }
            }
        }
        return null
    }

    private fun semanticsRoot(activity: Activity): SemanticsNode? {
        val composeView = findComposeView(activity.window.decorView)
        if (composeView == null) {
            Log.w(TAG, "semanticsRoot: 未找到 AndroidComposeView")
            return null
        }
        return try {
            val owner = composeView.javaClass.getMethod("getSemanticsOwner").invoke(composeView)
                as? SemanticsOwner
            if (owner == null) {
                Log.w(TAG, "semanticsRoot: getSemanticsOwner 返回 null")
                return null
            }
            // Compose 1.11.4 的 SemanticsOwner 没有 getRoot()：旧代码
            // 反射恒抛 NoSuchMethodException 且被静默吞掉，语义树恒为
            // 空、所有 tap 都报“可见文案=[]”。改调
            // getRootSemanticsNode()（合并树，常规测试用的那棵）。
            owner.javaClass.getMethod("getRootSemanticsNode").invoke(owner) as? SemanticsNode
        } catch (e: Exception) {
            Log.w(TAG, "semanticsRoot: 反射失败 ${e.javaClass.simpleName}: ${e.message}")
            null
        }
    }

    private fun nodeTexts(node: SemanticsNode): List<String> {
        val texts = node.config.getOrNull(SemanticsProperties.Text)
            ?.map { it.text }.orEmpty()
        val descs = node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
        return texts + descs
    }

    private fun findTextNode(activity: Activity, text: String): SemanticsNode? {
        val root = semanticsRoot(activity) ?: return null
        val stack = ArrayDeque<SemanticsNode>()
        stack.add(root)
        while (stack.isNotEmpty()) {
            val node = stack.removeFirst()
            if (nodeTexts(node).any { it == text }) return node
            stack.addAll(node.children)
        }
        return null
    }

    private fun visibleTexts(activity: Activity): List<String> {
        val root = semanticsRoot(activity) ?: return emptyList()
        val out = ArrayList<String>()
        val stack = ArrayDeque<SemanticsNode>()
        stack.add(root)
        while (stack.isNotEmpty()) {
            val node = stack.removeFirst()
            out.addAll(nodeTexts(node))
            stack.addAll(node.children)
        }
        return out.distinct()
    }

    private fun tapAt(activity: Activity, x: Float, y: Float) {
        val loc = IntArray(2)
        activity.window.decorView.getLocationOnScreen(loc)
        val sx = x + loc[0]
        val sy = y + loc[1]
        val downTime = SystemClock.uptimeMillis()
        inst.sendPointerSync(
            MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, sx, sy, 0),
        )
        inst.sendPointerSync(
            MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, sx, sy, 0),
        )
    }

    private fun swipeUp(activity: Activity) {
        val decor = activity.window.decorView
        val x = decor.width * 0.5f
        val startY = decor.height * 0.75f
        val endY = decor.height * 0.35f
        val t0 = SystemClock.uptimeMillis()
        inst.sendPointerSync(MotionEvent.obtain(t0, t0, MotionEvent.ACTION_DOWN, x, startY, 0))
        for (i in 1..10) {
            inst.sendPointerSync(
                MotionEvent.obtain(t0, t0 + i * 16L, MotionEvent.ACTION_MOVE, x, startY + (endY - startY) * i / 10, 0),
            )
        }
        inst.sendPointerSync(MotionEvent.obtain(t0, t0 + 200, MotionEvent.ACTION_UP, x, endY, 0))
        settle(activity, 600)
    }

    /** 点按文案为 [text] 的语义节点（找不到时上滑重试 3 次）。 */
    private fun tapText(activity: Activity, text: String): Boolean {
        repeat(4) { attempt ->
            val node = findTextNode(activity, text)
            if (node != null) {
                // boundsInWindow 是 Compose Rect（Float 属性，无 centerX()）。
                val r = node.boundsInWindow
                val decor = activity.window.decorView
                val center = r.center
                if (r.width > 0 && r.height > 0 &&
                    center.x >= 0 && center.y >= 0 &&
                    center.x < decor.width && center.y < decor.height
                ) {
                    tapAt(activity, center.x, center.y)
                    settle(activity, 800)
                    return true
                }
            }
            if (attempt < 3) swipeUp(activity)
        }
        Log.w(TAG, "tap 目标未找到: $text；可见文案=${visibleTexts(activity).take(40)}")
        return false
    }

    private fun <A : Activity> currentActivity(scenario: ActivityScenario<A>): A {
        var result: A? = null
        scenario.onActivity { result = it }
        return result!!
    }

    /** 起一个 Activity、静置、截图；失败只记 missed，不抛断言。 */
    private inline fun <reified A : Activity> shot(
        name: String,
        settleMs: Long = 1500,
        crossinline intent: Intent.() -> Unit = {},
        crossinline after: (A) -> Unit = {},
    ) {
        try {
            val targetIntent = Intent(targetCtx, A::class.java).apply(intent)
            val scenario = ActivityScenario.launch<A>(targetIntent)
            scenario.use {
                val activity = currentActivity(it)
                settle(activity, settleMs)
                // 内容就绪轮询（最多 10 秒）：区分渲染慢与从不渲染；
                // 超时只记日志，capture 照常跑（空白判定会再拦一道）。
                waitForContent(activity)
                after(activity)
                capture(activity, name)
            }
        } catch (t: Throwable) {
            recordMiss(name, t.javaClass.simpleName + ": " + (t.message ?: ""))
        }
    }

    // ---------- #1 首页与组页（宿主渲染 MainScreen） ----------

    @Test
    fun shot01Home() {
        try {
            val scenario = ActivityScenario.launch(ScreenshotHostActivity::class.java)
            scenario.use {
                val activity = currentActivity(it)
                settle(activity, 1500)
                waitForContent(activity)
                capture(activity, "01-home.png")
            }
        } catch (t: Throwable) {
            recordMiss("01-home.png", t.javaClass.simpleName + ": " + (t.message ?: ""))
        }
    }

    @Test
    fun shot02Groups() {
        val groups = listOf(
            R.string.main_group_input_candidate to "02-group-input.png",
            R.string.main_group_keyboard to "03-group-keyboard.png",
            R.string.main_group_convenience to "04-group-convenience.png",
            R.string.main_group_data_backup to "05-group-data.png",
        )
        for ((titleRes, file) in groups) {
            try {
                val scenario = ActivityScenario.launch(ScreenshotHostActivity::class.java)
                scenario.use {
                    val activity = currentActivity(it)
                    settle(activity, 1500)
                    waitForContent(activity)
                    if (!tapText(activity, str(titleRes))) {
                        recordMiss(file, "组卡标题未找到: ${str(titleRes)}")
                    } else {
                        capture(activity, file)
                    }
                }
            } catch (t: Throwable) {
                recordMiss(file, t.javaClass.simpleName + ": " + (t.message ?: ""))
            }
        }
    }

    @Test
    fun shot01Search() {
        try {
            val scenario = ActivityScenario.launch(ScreenshotHostActivity::class.java)
            scenario.use {
                val activity = currentActivity(it)
                settle(activity, 1500)
                waitForContent(activity)
                if (!tapText(activity, str(R.string.main_search_hint))) {
                    recordMiss("01b-home-search.png", "搜索入口未找到")
                } else {
                    capture(activity, "01b-home-search.png")
                }
            }
        } catch (t: Throwable) {
            recordMiss("01b-home-search.png", t.javaClass.simpleName + ": " + (t.message ?: ""))
        }
    }

    // ---------- #6 输入方案（4 态；导入态无页内页面） ----------

    @Test
    fun shot06Schema() {
        shot<SchemaSettingsActivity>("06-schema.png", settleMs = 2000)
        // 下载方案：顶栏 ⋮ 菜单 → 下载方案
        try {
            val scenario = ActivityScenario.launch(SchemaSettingsActivity::class.java)
            scenario.use {
                val activity = currentActivity(it)
                settle(activity, 2000)
                if (tapText(activity, str(R.string.schema_menu_more)) &&
                    tapText(activity, str(R.string.schema_download))
                ) {
                    capture(activity, "06b-schema-download.png")
                } else {
                    recordMiss("06b-schema-download.png", "下载方案菜单入口未找到")
                }
            }
        } catch (t: Throwable) {
            recordMiss("06b-schema-download.png", t.javaClass.simpleName + ": " + (t.message ?: ""))
        }
        // 方案目录切换：顶栏 ⋮ 菜单 → 方案目录切换
        try {
            val scenario = ActivityScenario.launch(SchemaSettingsActivity::class.java)
            scenario.use {
                val activity = currentActivity(it)
                settle(activity, 2000)
                if (tapText(activity, str(R.string.schema_menu_more)) &&
                    tapText(activity, str(R.string.schema_dir_switch))
                ) {
                    capture(activity, "06c-schema-dirs.png")
                } else {
                    recordMiss("06c-schema-dirs.png", "方案目录切换菜单入口未找到")
                }
            }
        } catch (t: Throwable) {
            recordMiss("06c-schema-dirs.png", t.javaClass.simpleName + ": " + (t.message ?: ""))
        }
        // 导入方案：菜单项只调 SAF 文件选择器（系统 UI），无页内导入页；
        // 测试内直接驱动——测试 zip 由测试代码生成到应用缓存目录，
        // 经 debug-only intent extra 直驱与 SAF 导入共用的 runImport，
        // 让真实等待页（importBusy）出现；见 SchemaSettingsActivity
        // EXTRA_TEST_IMPORT_ZIP（仅 debug 构建生效，不改导入功能）。
        try {
            val zipFile = File(targetCtx.cacheDir, "shot-import-test.zip")
            ZipOutputStream(FileOutputStream(zipFile)).use { zip ->
                zip.putNextEntry(ZipEntry("shot-import-test.schema.yaml"))
                zip.write(SHOT_IMPORT_SCHEMA_YAML.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            Log.i(TAG, "06d 测试 zip 已备好 ${zipFile.absolutePath} ${zipFile.length()} bytes")
            val targetIntent = Intent(targetCtx, SchemaSettingsActivity::class.java).apply {
                putExtra(
                    SchemaSettingsActivity.EXTRA_TEST_IMPORT_ZIP,
                    zipFile.absolutePath,
                )
            }
            val scenario = ActivityScenario.launch<SchemaSettingsActivity>(targetIntent)
            scenario.use {
                val activity = currentActivity(it)
                settle(activity, 2000)
                val installing = str(R.string.schema_import_installing)
                if (waitForText(activity, installing, 30_000)) {
                    capture(activity, "06d-schema-import.png")
                } else {
                    recordMiss(
                        "06d-schema-import.png",
                        "导入等待页未出现：30s 内语义树未见“$installing”" +
                            "（导入可能过快失败，或 extra 未生效）",
                    )
                }
            }
        } catch (t: Throwable) {
            recordMiss("06d-schema-import.png", t.javaClass.simpleName + ": " + (t.message ?: ""))
        }
    }

    // ---------- 一级叶子页：直接起 Activity ----------

    @Test
    fun shot07To10() {
        shot<SchemeUpdateActivity>("07-scheme-update.png", settleMs = 2000)
        shot<RimeActivity>("08-rime.png")
        shot<PredictionSettingsActivity>("09-candidates.png")
        shot<IdsReverseActivity>("10-ids-lookup.png")
    }

    @Test
    fun shot11To13() {
        shot<KeyboardThemeActivity>("11-skin-library.png", settleMs = 2500)
        shot<KeyboardSettingsActivity>("12-keyboard.png")
        shot<KeyboardMenuSettingsActivity>("13-keyboard-menu.png")
    }

    @Test
    fun shot14LayoutListAnd31Edit() {
        shot<LayoutEditorActivity>("14-layout-list.png", settleMs = 2500)
        // #31 单布局编辑：新建布局 → 填名 → 确定 → 自动进编辑页
        try {
            val scenario = ActivityScenario.launch(LayoutEditorActivity::class.java)
            scenario.use {
                val activity = currentActivity(it)
                settle(activity, 2500)
                if (!tapText(activity, str(R.string.layout_editor_new))) {
                    recordMiss("31-layout-edit.png", "新建布局按钮未找到")
                } else {
                    settle(activity, 800)
                    if (tapText(activity, str(R.string.layout_editor_name_hint))) {
                        inst.sendStringSync("shot-layout")
                        settle(activity, 500)
                    }
                    if (tapText(activity, targetCtx.getString(android.R.string.ok))) {
                        settle(activity, 2500)
                        capture(activity, "31-layout-edit.png")
                    } else {
                        recordMiss("31-layout-edit.png", "新建对话框确定按钮未找到")
                    }
                }
            }
        } catch (t: Throwable) {
            recordMiss("31-layout-edit.png", t.javaClass.simpleName + ": " + (t.message ?: ""))
        }
    }

    @Test
    fun shot15Toolbar() {
        shot<ToolbarActivity>("15-toolbar.png")
        // 编辑页：点“编辑按钮”行
        try {
            val scenario = ActivityScenario.launch(ToolbarActivity::class.java)
            scenario.use {
                val activity = currentActivity(it)
                settle(activity, 1500)
                if (tapText(activity, str(R.string.toolbar_edit_buttons))) {
                    capture(activity, "15b-toolbar-edit.png")
                } else {
                    recordMiss("15b-toolbar-edit.png", "编辑按钮行未找到")
                }
            }
        } catch (t: Throwable) {
            recordMiss("15b-toolbar-edit.png", t.javaClass.simpleName + ": " + (t.message ?: ""))
        }
        // 自定义工具栏列表：点“自定义工具栏”行
        try {
            val scenario = ActivityScenario.launch(ToolbarActivity::class.java)
            scenario.use {
                val activity = currentActivity(it)
                settle(activity, 1500)
                if (tapText(activity, str(R.string.toolbar_custom_toolbars))) {
                    capture(activity, "15c-toolbar-custom.png")
                } else {
                    recordMiss("15c-toolbar-custom.png", "自定义工具栏行未找到")
                }
            }
        } catch (t: Throwable) {
            recordMiss("15c-toolbar-custom.png", t.javaClass.simpleName + ": " + (t.message ?: ""))
        }
    }

    @Test
    fun shot16To17() {
        shot<SymbolBarSettingsActivity>("16-symbol-bar.png")
        shot<T9QuickSymbolsActivity>("17-t9-symbols.png")
    }

    @Test
    fun shot18Appearance() {
        // 默认分类：字体
        shot<AppearanceActivity>("18-appearance-fonts.png")
        // 应用外观：点分段“应用外观”
        try {
            val scenario = ActivityScenario.launch(AppearanceActivity::class.java)
            scenario.use {
                val activity = currentActivity(it)
                settle(activity, 1500)
                if (tapText(activity, str(R.string.app_appearance))) {
                    capture(activity, "18b-appearance-app.png")
                } else {
                    recordMiss("18b-appearance-app.png", "应用外观分段未找到")
                }
            }
        } catch (t: Throwable) {
            recordMiss("18b-appearance-app.png", t.javaClass.simpleName + ": " + (t.message ?: ""))
        }
        // 外观编辑：点分段“外观编辑”
        try {
            val scenario = ActivityScenario.launch(AppearanceActivity::class.java)
            scenario.use {
                val activity = currentActivity(it)
                settle(activity, 1500)
                if (tapText(activity, str(R.string.appearance_editor_title))) {
                    capture(activity, "18c-appearance-editor.png")
                } else {
                    recordMiss("18c-appearance-editor.png", "外观编辑分段未找到")
                }
            }
        } catch (t: Throwable) {
            recordMiss("18c-appearance-editor.png", t.javaClass.simpleName + ": " + (t.message ?: ""))
        }
    }

    @Test
    fun shot19Clipboard() {
        shot<ClipboardActivity>("19-clipboard.png")
    }

    @Test
    fun shot20Phrase() {
        shot<PhraseActivity>("20-phrase.png")
        // 常用语编辑页：点“新建常用语”进新建态（与编辑同一张表）
        try {
            val scenario = ActivityScenario.launch(PhraseActivity::class.java)
            scenario.use {
                val activity = currentActivity(it)
                settle(activity, 1500)
                if (tapText(activity, str(R.string.phrase_add))) {
                    capture(activity, "20b-phrase-edit.png")
                } else {
                    recordMiss("20b-phrase-edit.png", "新建常用语按钮未找到")
                }
            }
        } catch (t: Throwable) {
            recordMiss("20b-phrase-edit.png", t.javaClass.simpleName + ": " + (t.message ?: ""))
        }
    }

    @Test
    fun shot21To23() {
        shot<AiActivity>("21-ai-command.png", settleMs = 2000)
        shot<MergedActivity>("22-merged.png")
        shot<VoiceSettingsActivity>("23-voice.png", settleMs = 2000)
    }

    @Test
    fun shot24InputStats() {
        shot<InputStatsActivity>("24-input-stats.png")
        // 分享图：不经 UI，直接调 InputStatsImage.renderToFile，用示例数据渲染
        try {
            val stats = InputStats.PeriodStats(
                total = InputStats.Counters(
                    commits = 1234,
                    chars = 5678,
                    keypresses = 9012,
                    deletes = 123,
                    typingMs = 3_600_000,
                    wordLen1 = 800,
                    wordLen2 = 300,
                    wordLen3 = 90,
                    wordLen4plus = 44,
                    corrections = 56,
                ),
                schemes = mapOf(
                    "万象拼音" to InputStats.Counters(commits = 1000, chars = 4500, keypresses = 7000),
                ),
                hours = List(24) { (it * 37 % 120).toLong() },
                categories = mapOf(
                    "INPUT" to 1500L,
                    "SPACE" to 400L,
                    "DELETE" to 120L,
                    "ENTER" to 90L,
                    "CANDIDATE" to 600L,
                    "SWITCH" to 60L,
                    "FUNCTION" to 40L,
                ),
                avgSpeed = 120.0,
                accuracy = 0.97,
            )
            val rank = InputStats.Rank(
                name = "筑基期",
                level = 2,
                progress = 0.45,
                xp = 5200,
                nextThreshold = 8000,
            )
            val rendered = InputStatsImage.renderToFile(
                targetCtx,
                InputStats.Period.DAY,
                stats,
                rank,
            )
            if (rendered == null || !rendered.isFile || rendered.length() == 0L) {
                recordMiss("24b-input-stats-share.png", "InputStatsImage.renderToFile 未产出文件")
            } else {
                val dest = File(outDir, "24b-input-stats-share.png")
                rendered.copyTo(dest, overwrite = true)
                Log.i(TAG, "SHOT 24b-input-stats-share.png ${dest.length()} bytes")
            }
        } catch (t: Throwable) {
            recordMiss("24b-input-stats-share.png", t.javaClass.simpleName + ": " + (t.message ?: ""))
        }
    }

    @Test
    fun shot25UserDict() {
        shot<UserDictActivity>("25-userdict.png", settleMs = 2000)
    }

    @Test
    fun shot26DictManage() {
        // 默认页签：词库
        shot<DictionaryActivity>("26-dict-manage.png", settleMs = 2000)
        // 查词页签
        try {
            val scenario = ActivityScenario.launch(DictionaryActivity::class.java)
            scenario.use {
                val activity = currentActivity(it)
                settle(activity, 2000)
                if (tapText(activity, str(R.string.dict_manage_tab_lookup))) {
                    capture(activity, "26b-dict-lookup.png")
                } else {
                    recordMiss("26b-dict-lookup.png", "查词页签未找到")
                }
            }
        } catch (t: Throwable) {
            recordMiss("26b-dict-lookup.png", t.javaClass.simpleName + ": " + (t.message ?: ""))
        }
        // 文件页签（即 #37 Rime 配置文件目录列表）
        try {
            // 新鲜模拟器文件页为空态是已知限制：先在 Rime 用户数据
            // 目录预置一个 dummy .txt（不进方案发现，不污染 06 页），
            // 让文件行出现可点，再拍 #37 单文件详情。
            val dummyName = seedDummyRimeFile()
            val scenario = ActivityScenario.launch(DictionaryActivity::class.java)
            scenario.use {
                val activity = currentActivity(it)
                settle(activity, 2000)
                if (tapText(activity, str(R.string.dict_manage_tab_files))) {
                    capture(activity, "26c-dict-files.png")
                    // #37 单文件详情：优先点预置的 dummy 行，备选任意可见文件行。
                    val fileNode = dummyName
                        ?: visibleTexts(activity).firstOrNull {
                            it.endsWith(".yaml") || it.endsWith(".yml") || it.endsWith(".txt")
                        }
                    if (fileNode != null && tapText(activity, fileNode)) {
                        capture(activity, "37b-rime-file-detail.png")
                    } else {
                        recordMiss(
                            "37b-rime-file-detail.png",
                            "新鲜模拟器无 Rime 配置文件可点（文件页为空态），单文件详情无法渲染",
                        )
                    }
                } else {
                    recordMiss("26c-dict-files.png", "文件页签未找到")
                    recordMiss("37b-rime-file-detail.png", "文件页签未找到")
                }
            }
        } catch (t: Throwable) {
            recordMiss("26c-dict-files.png", t.javaClass.simpleName + ": " + (t.message ?: ""))
        }
    }

    /**
     * 37b 预置：在 Rime 用户数据目录（[DataManager.userDataDir]）写一个
     * dummy .txt（内容与名均标明测试用）。用 .txt 而不用 .schema.yaml：
     * 方案发现只认 .schema.yaml，.txt 不会污染 06 方案列表。
     * 返回文件名（点按用），失败返回 null（调用方走旧的空态口径）。
     */
    private fun seedDummyRimeFile(): String? {
        return try {
            val dir = DataManager.userDataDir
            val file = File(dir, "shot-dummy-note.txt")
            if (!file.exists()) {
                file.writeText("dummy rime file for screenshot test\nschema: shot-dummy\n")
            }
            Log.i(TAG, "37b 已预置 ${file.absolutePath}")
            file.name
        } catch (e: Exception) {
            Log.w(TAG, "37b 预置 dummy 文件失败: ${e.javaClass.simpleName}: ${e.message}")
            null
        }
    }

    @Test
    fun shot27Backup() {
        shot<BackupActivity>("27-backup.png")
    }

    @Test
    fun shot28AboutAnd34Licenses() {
        shot<AboutActivity>("28-about.png")
        // #34 开源许可：关于页 → 第三方组件与许可证
        try {
            val scenario = ActivityScenario.launch(AboutActivity::class.java)
            scenario.use {
                val activity = currentActivity(it)
                settle(activity, 1500)
                if (tapText(activity, str(R.string.licenses_index))) {
                    capture(activity, "34-licenses.png")
                } else {
                    recordMiss("34-licenses.png", "开源许可行未找到")
                }
            }
        } catch (t: Throwable) {
            recordMiss("34-licenses.png", t.javaClass.simpleName + ": " + (t.message ?: ""))
        }
    }

    @Test
    fun shot29IconTheme() {
        shot<IconThemeActivity>("29-icon-theme.png", settleMs = 2000)
    }

    @Test
    fun shot30ThemeEditor() {
        shot<ThemeEditorActivity>("30-theme-editor.png", settleMs = 2500)
    }

    @Test
    fun shot32WordCreation() {
        shot<WordCreationActivity>("32-word-creation.png")
    }

    @Test
    fun shot33CloudPlugins() {
        // 列表态：首次打开即种子安装内置插件
        shot<CloudVoicePluginsActivity>("33-cloud-plugins.png", settleMs = 3000)
        // 详情态：带目标插件 id 直达；缺密钥时自动弹密钥框，先点取消再拍详情
        try {
            val targetIntent = Intent(targetCtx, CloudVoicePluginsActivity::class.java).apply {
                putExtra(CloudVoicePluginsActivity.EXTRA_TARGET_PLUGIN_ID, "builtin.tencent")
            }
            val scenario = ActivityScenario.launch<CloudVoicePluginsActivity>(targetIntent)
            scenario.use {
                val activity = currentActivity(it)
                settle(activity, 3000)
                tapText(activity, str(R.string.cloud_voice_cancel))
                settle(activity, 800)
                capture(activity, "33b-cloud-plugin-detail.png")
            }
        } catch (t: Throwable) {
            recordMiss("33b-cloud-plugin-detail.png", t.javaClass.simpleName + ": " + (t.message ?: ""))
        }
    }

    @Test
    fun shot35Logs() {
        shot<LogActivity>("35-logs.png")
    }

    @Test
    fun shot36DictImport() {
        shot<DictionarySettingsActivity>("36-dict-import.png")
    }

    companion object {
        private const val TAG = "SettingsShots"

        /** 06d 测试 zip 内的最小方案文件（仅过 planInstall 的方案发现）。 */
        private const val SHOT_IMPORT_SCHEMA_YAML =
            "schema:\n  schema_id: shot-import-test\n  name: 截图导入测试\n  version: \"1.0\"\n"
    }
}
