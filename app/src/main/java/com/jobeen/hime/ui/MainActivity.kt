package com.jobeen.hime.ui

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.activity.compose.BackHandler
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jobeen.hime.base.deeplink.DeepLinkRouter
import com.jobeen.hime.base.util.appScope
import com.jobeen.hime.data.manager.EngineDeployState
import com.jobeen.hime.engine.rime.daemon.RimeDaemon
import com.jobeen.hime.engine.rime.daemon.RimeSession
import com.jobeen.hime.ImeApplication
import com.jobeen.hime.data.manager.KeyboardManager
import com.jobeen.hime.input.ImeInputMethodService
import com.jobeen.hime.data.merge.MergeWiring
import com.jobeen.hime.ui.screen.BuiltinThemeScreen
import com.jobeen.hime.ui.screen.GlassPageRoot
import com.jobeen.hime.ui.screen.HimeTab
import com.jobeen.hime.ui.screen.MainScreen
import com.jobeen.hime.ui.theme.prism.PrismDockMemory

class MainActivity : ImeActivity() {
    private val initLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        // U-S6：初始化超时点“退出”回 RESULT_CANCELED 时，旧代码不看
        // resultCode、照常打开主页——引擎未就绪却提供部署／同步入口。
        // 未完成即关本页（重进应用会再次等初始化），不再当作已完成。
        if (result.resultCode != RESULT_OK) {
            finish()
            return@registerForActivityResult
        }
        if (!isImeConfigured()) {
            setupImeLauncher.launch(Intent(this, SetupActivity::class.java))
        }
    }

    private val setupImeLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode != RESULT_OK) finish()
    }

    // FAB 会话：按名共享，复用引擎，不随本页销毁而停引擎。
    // 运行状态不再本地持有：部署订阅 EngineDeployState.running，
    // 同步订阅 FabSyncState.running（进程级，两处 Activity 共用）。
    private var fabSession: RimeSession? = null

    /**
     * 红条状态：从系统输入法设置读当前 IME（复用 isImeConfigured，不另写
     * 第二套判断）。onResume 刷新——用户在系统选择器切走/切回后回到
     * 设置页，红条立即跟上，不用重启应用。
     */
    private var imeConfiguredState = mutableStateOf(true)

    /** deep link 待导航页键（WO52 4.2）：MainScreen 消费后清掉。 */
    private var pendingDeepLinkPageKey = mutableStateOf<String?>(null)

    /**
     * 当前页签 —— **主页页签的唯一真源**。
     *
     * 2026-12-11 修「错页」：页签原先住在 MainScreen 的 `rememberSaveable` 里，
     * 初始值恒为 HOME，靠 `jumpToTab` 这个「上一次要求跳转的旧值」在
     * `LaunchedEffect` 里纠正。组合一旦被重建（从二级页返回、recreate、
     * 进程恢复），页签先掉回 HOME，再被那个旧值拽到用户早就离开的页签上 ——
     * 表现就是「左滑返回落到别的页」。上提到 Activity 后只有一份状态，
     * 底栏高亮（[dockIndex]）与内容页签永远同源，且随 instance state 保存。
     */
    private var selectedTabState = mutableStateOf(HimeTab.HOME)

    private fun jumpTo(tab: HimeTab) {
        // 原地切页签也要给底栏动效留下「从哪一格滑过来」的起点与方向：
        // 之前只有二级页那条路径（ImeActivity.onDockSelect）会写这几个值，
        // 主页内点底栏不写，胶囊就按上一次的方向乱滑。
        val from = selectedTabState.value.ordinal
        val to = tab.ordinal
        if (from != to) {
            // 与 Jime ImeActivity.onDockSelect 同一套记忆写入（逐项对齐）：
            // 只写 lastIndex/lastDirection 不够——LiquidPrismDock 的透镜
            // 滑动只认一次性标记 slideFrom/slideFor（见其 LaunchedEffect），
            // 缺了它主页内点底栏胶囊直接瞬移、无滑动/果冻；enterFor/
            // enterProgress 是内容进场（ImeActivity 驱动）的起点，必须在
            // 切页签之前置 0，目标页第一帧即 0、不闪一帧全亮。
            val mem = PrismDockMemory
            mem.lastIndex = from
            mem.lastDirection = if (to < from) -1 else 1
            mem.slideFrom = from
            mem.slideFor = to
            mem.enterFor = to
            mem.enterProgress = 0f
        }
        selectedTabState.value = tab
    }

    private fun readTabExtra(intent: Intent?) {
        val raw = intent?.getStringExtra(EXTRA_TAB) ?: return
        HimeTab.entries.firstOrNull { it.name == raw }?.let(::jumpTo)
    }

    /**
     * 底栏选中项＝当前页签。读的是 Compose 状态，组合里读它会订阅变化。
     */
    override val dockIndex: Int
        get() = selectedTabState.value.ordinal

    /** 主页内点底栏＝原地切页签，不重启 Activity（Jime 是四个独立页，Hime 是一个）。 */
    override fun onDockSelect(index: Int) {
        HimeTab.entries.getOrNull(index)?.let(::jumpTo)
    }

    /**
     * hime:// 路由（WO52 4.2）：onCreate 与 onNewIntent 均走此处。
     * phrase 带 id 时直接起 PhraseActivity（EXTRA_PHRASE_ID）；
     * clipboard 带 id 时直接起 ClipboardActivity（EXTRA_CLIPBOARD_ID，
     * 落点到指定条目）；其余页键交 MainScreen 的 rowClicks（与点按同一回调）。
     */
    private fun handleDeepLink(intent: Intent?) {
        val target = DeepLinkRouter.resolve(intent?.action, intent?.dataString) ?: return
        if (target.pageKey == "phrase") {
            val phraseIntent = Intent(this, PhraseActivity::class.java)
            target.params["id"]?.toLongOrNull()?.let { id ->
                phraseIntent.putExtra(PhraseActivity.EXTRA_PHRASE_ID, id)
            }
            startActivity(phraseIntent)
            return
        }
        if (target.pageKey == "clipboard") {
            val clipboardIntent = Intent(this, ClipboardActivity::class.java)
            target.params["id"]?.toLongOrNull()?.let { id ->
                clipboardIntent.putExtra(ClipboardActivity.EXTRA_CLIPBOARD_ID, id)
            }
            startActivity(clipboardIntent)
            return
        }
        pendingDeepLinkPageKey.value = target.pageKey
    }

    /** 记下当前页签：重建／进程恢复后回到同一页（见 [selectedTabState] 注释）。 */
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_TAB, selectedTabState.value.name)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readTabExtra(intent)
        handleDeepLink(intent)
    }

    override fun onResumeExtra() {
        imeConfiguredState.value = isImeConfigured()
    }

    /** 系统输入法选择器（红条点按动作；系统级弹窗，非应用内页面）。 */
    private fun showImePicker() {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        imm.showInputMethodPicker()
    }

    private fun fabSession(): RimeSession =
        fabSession ?: RimeDaemon.createSession(FAB_SESSION_NAME).also { fabSession = it }

    // POST_NOTIFICATIONS 申请（WO52 13.1）：Android 13+ 运行时申请，
    // 每安装只问一次；拒绝不拦任何功能，完成通知静默（见
    // NotificationChannels 降级行为），前台服务照常跑。
    private val postNotificationsLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { /* 结果只决定通知能否发出，不影响任何功能，不再提示 */ }

    private fun requestPostNotificationsOnce() {
        if (!com.jobeen.hime.base.notify.NotificationChannels.isPermissionRequired()) return
        if (com.jobeen.hime.base.notify.NotificationChannels.isPostNotificationsGranted(this)) return
        val prefs = getSharedPreferences("notif_permission", Context.MODE_PRIVATE)
        if (prefs.getBoolean("post_notifications_requested", false)) return
        prefs.edit().putBoolean("post_notifications_requested", true).apply()
        postNotificationsLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
    }

    override fun onCreateBeforeContent(savedInstanceState: Bundle?) {
        requestPostNotificationsOnce()
        MergeWiring.syncFromPrefs(this)
        // C-L-12：只在全新创建时处理 deep link——重建（旋转等，
        // savedInstanceState 非空）时 intent 里仍是旧 deep link，
        // 再跑一次会二次跳转；新 intent 照常走 onNewIntent。
        if (savedInstanceState == null) handleDeepLink(intent)
        // 页签恢复的优先级：instance state ＞ intent 里的 EXTRA_TAB。
        // 重建时 intent 还是「上一次外部跳转」的旧快照，而 instance state 记的是
        // 用户此刻真正停着的页签——用旧快照覆盖它，就是「重建后错页」的另一个来源。
        val savedTab = savedInstanceState?.getString(STATE_TAB)
            ?.let { raw -> HimeTab.entries.firstOrNull { it.name == raw } }
        if (savedTab != null) {
            selectedTabState.value = savedTab
        } else {
            readTabExtra(intent)
        }
        // 跟随系统主题的迁移已落到共享入口
        // KeyboardManager.Theme（getMode 读即迁移）：此处在
        // setContent 之前再显式迁一次，组合副作用不再留在
        // setContent 内；直启其它页不依赖本页也已迁完。
        KeyboardManager.Theme.migrateToSystem(this)
        imeConfiguredState.value = isImeConfigured()

        val initState = ImeApplication.getInstance().state.value
        // B1：从 InitActivity 失败页“打开设置”过来的实例跳过初始化门
        // （否则新实例又会拉起 InitActivity 成环）；用户已在失败页
        // 知晓引擎未启动，进设置页查看／处理即是目的。
        val fromInitFailed = intent.getBooleanExtra(InitActivity.EXTRA_FROM_INIT_FAILED, false)
        if (initState != ImeApplication.AppState.Finished && !fromInitFailed) {
            initLauncher.launch(Intent(this, InitActivity::class.java))
        } else if (!fromInitFailed && !isImeConfigured()) {
            setupImeLauncher.launch(Intent(this, SetupActivity::class.java))
        }
    }

    @Composable
    override fun Content() {
        val deployRunning by EngineDeployState.running.collectAsStateWithLifecycle()
        val syncRunning by FabSyncState.running.collectAsStateWithLifecycle()
        // 皮肤库页是应用内子页（分类迁移层级统一）：不再各立 Activity，
        // 在此直接承托 BuiltinThemeScreen；编辑器已收进库页内。
        var skinOpen by rememberSaveable { mutableStateOf(false) }
        // 皮肤页是应用内子页：系统返回键回主页，不直接退出应用。
        // 库页内编辑器子页另有自己的 BackHandler（后注册优先），不冲突。
        BackHandler(enabled = skinOpen) { skinOpen = false }
        if (skinOpen) {
            // .11 已删 BuiltinThemeScreen 的 onOpenLayout 入口，不复活；
            // 只套玻璃根（本地模型版的 GlassPageRoot 包法）。
            GlassPageRoot {
                BuiltinThemeScreen(
                    onBack = { skinOpen = false },
                )
            }
            return
        }
        // 应用主题已删除：恒跟随系统（迁移见
        // KeyboardManager.Theme.migrateToSystem / getMode）。
        // 液态玻璃：主页包在玻璃根里（极光背景 + 背板录制 + 提供 LocalGlassBackdrop）。
        GlassPageRoot {
        MainScreen(
            selectedTab = selectedTabState.value,
            onOpenImeSetup = {
                setupImeLauncher.launch(
                    Intent(this@MainActivity, SetupActivity::class.java)
                )
            },
            onOpenSchemaSettings = {
                startActivity(
                    Intent(this@MainActivity, SchemaSettingsActivity::class.java)
                )
            },
            isImeConfigured = imeConfiguredState.value,
            onOpenImePicker = { showImePicker() },
            onOpenKeyboardSettings = {
                startActivity(
                    Intent(this@MainActivity, KeyboardSettingsActivity::class.java)
                )
            },
            onOpenKeyboardMenu = {
                startActivity(
                    Intent(this@MainActivity, KeyboardMenuSettingsActivity::class.java)
                )
            },
            onOpenLayoutEditor = {
                startActivity(
                    Intent(this@MainActivity, LayoutEditorActivity::class.java)
                )
            },
            onOpenKeyboardTheme = {
                skinOpen = true
            },
            onOpenToolbar = {
                startActivity(
                    Intent(this@MainActivity, ToolbarActivity::class.java)
                )
            },
            onOpenSymbolBar = {
                startActivity(
                    Intent(this@MainActivity, SymbolBarSettingsActivity::class.java)
                )
            },
            onOpenHardwareKeyboard = {
                startActivity(
                    Intent(this@MainActivity, HardwareKeyboardSettingsActivity::class.java)
                )
            },
            onOpenInputStats = {
                startActivity(
                    Intent(this@MainActivity, InputStatsActivity::class.java)
                )
            },
            onOpenAppearance = {
                startActivity(
                    Intent(this@MainActivity, AppearanceActivity::class.java)
                        .putExtra(AppearanceActivity.EXTRA_CATEGORY, "app")
                )
            },
            onOpenAppearanceFonts = {
                startActivity(
                    Intent(this@MainActivity, AppearanceActivity::class.java)
                        .putExtra(AppearanceActivity.EXTRA_CATEGORY, "fonts")
                )
            },
            onOpenAppearanceEditor = {
                startActivity(
                    Intent(this@MainActivity, AppearanceActivity::class.java)
                        .putExtra(AppearanceActivity.EXTRA_CATEGORY, "editor")
                )
            },
            onOpenClipboard = {
                startActivity(
                    Intent(this@MainActivity, ClipboardActivity::class.java)
                )
            },
            onOpenPhrase = {
                startActivity(
                    Intent(this@MainActivity, PhraseActivity::class.java)
                )
            },
            onOpenAi = {
                startActivity(
                    Intent(this@MainActivity, AiActivity::class.java)
                )
            },
            onOpenModelSettings = {
                startActivity(
                    Intent(this@MainActivity, PredictionSettingsActivity::class.java)
                )
            },
            onOpenKbScreenshot = {
                startActivity(
                    Intent(this@MainActivity, KbScreenshotActivity::class.java)
                )
            },
            onOpenVoiceSettings = {
                startActivity(
                    Intent(this@MainActivity, VoiceSettingsActivity::class.java)
                )
            },
            onOpenVoiceAi = {
                startActivity(
                    Intent(this@MainActivity, VoiceAiSettingsActivity::class.java)
                )
            },
            onOpenPerformance = {
                startActivity(
                    Intent(this@MainActivity, PerformanceSettingsActivity::class.java)
                )
            },
            onOpenUserDict = {
                startActivity(
                    Intent(this@MainActivity, UserDictActivity::class.java)
                )
            },
            onOpenBackup = {
                startActivity(
                    Intent(this@MainActivity, BackupActivity::class.java)
                )
            },
            onOpenFiles = {
                startActivity(
                    Intent(this@MainActivity, FilesActivity::class.java)
                )
            },
            onOpenAbout = {
                startActivity(
                    Intent(this@MainActivity, AboutActivity::class.java)
                )
            },
            // 父页内分段直达：各父页 EXTRA_SECTION 同为 "section"，
            // 故此处只按父页键选 Activity、统一带 section 直达分段。
            onOpenSection = { pageKey, section ->
                val target = when (pageKey) {
                    "schema" -> SchemaSettingsActivity::class.java
                    "candidates" -> PredictionSettingsActivity::class.java
                    "userdict" -> UserDictActivity::class.java
                    "toolbar" -> ToolbarActivity::class.java
                    "symbol_bar" -> SymbolBarSettingsActivity::class.java
                    "clipboard" -> ClipboardActivity::class.java
                    "ai" -> AiActivity::class.java
                    "files" -> FilesActivity::class.java
                    else -> null
                }
                if (target != null) {
                    startActivity(
                        Intent(this@MainActivity, target).putExtra("section", section)
                    )
                }
            },
            onDeploy = { FabActions.deploy(this@MainActivity, appScope) },
            onSync = {
                FabActions.sync(
                    this@MainActivity,
                    appScope,
                    sessionProvider = { fabSession() },
                    onNotConfigured = {
                        startActivity(
                            Intent(this@MainActivity, UserDictActivity::class.java),
                        )
                    },
                )
            },
            deployRunning = deployRunning,
            syncRunning = syncRunning,
            deepLinkPageKey = pendingDeepLinkPageKey.value,
            onDeepLinkConsumed = { pendingDeepLinkPageKey.value = null },
        )
        }
    }

    private fun isImeConfigured(): Boolean {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        val ourComponent = ComponentName(this, ImeInputMethodService::class.java)
        val isEnabled = imm.enabledInputMethodList.any {
            it.packageName == ourComponent.packageName && it.serviceName == ourComponent.className
        }
        val currentId =
            Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
        val ourId = ourComponent.flattenToShortString()
        return isEnabled && currentId == ourId
    }

    companion object {
        private const val FAB_SESSION_NAME = "home-fab"

        /** 二级页底栏点页签时带过来的目标页签名（[HimeTab.name]）。 */
        const val EXTRA_TAB = "com.jobeen.hime.extra.TAB"

        /** instance state 里记的当前页签名：重建／进程恢复后回到同一页签。 */
        private const val STATE_TAB = "com.jobeen.hime.state.TAB"
    }
}
