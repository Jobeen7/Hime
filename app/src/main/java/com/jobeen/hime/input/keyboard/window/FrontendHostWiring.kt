package com.jobeen.hime.input.keyboard.window

import android.content.ClipboardManager
import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.core.view.isGone
import com.jobeen.hime.data.ai.AiChatMessage
import com.jobeen.hime.data.ai.AiRepository
import com.jobeen.hime.data.ai.AiStreamEvent
import com.jobeen.hime.data.ai.OkHttpAiChatClient
import com.jobeen.hime.data.manager.KeyboardManager
import com.jobeen.hime.input.keyboard.impl.FrontendBarView
import com.jobeen.hime.input.keyboard.impl.FrontendCandidate
import com.jobeen.hime.input.keyboard.impl.FrontendInputState
import com.jobeen.hime.input.keyboard.impl.FrontendLayoutKeyboard
import com.jobeen.hime.input.keyboard.impl.FrontendOverlayView
import com.jobeen.hime.input.keyboard.key.KeyboardAction
import com.jobeen.hime.skin.frontend.AdjustState
import com.jobeen.hime.skin.frontend.AiEditProtocol
import com.jobeen.hime.skin.frontend.ClipboardTokenizer
import com.jobeen.hime.skin.frontend.FrontendLayoutStore
import com.jobeen.hime.skin.frontend.LayoutEditing
import com.jobeen.hime.skin.frontend.PluginAuthorization
import com.jobeen.hime.skin.frontend.PluginServiceRegistry
import com.jobeen.hime.skin.frontend.ThemeOverrides
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File

/**
 * 前端布局宿主：JSON 布局键盘 + 前端工具栏/候选栏 + 前端
 * 覆盖层（符号/表情/候选网格/剪贴板/菜单/文本编辑/选择器/
 * 调节/AI 编辑）。命令落前端自有存储，不进设置页。
 */
class FrontendHostViews(
    private val context: Context,
    private val onAction: (KeyboardAction) -> Unit,
    private val onSwitchType: (String) -> Unit,
    private val onAppCommand: (String, String) -> Unit = { _, _ -> },
    private val onCandidateIndex: (Int) -> Unit = {},
    private val onExpandCandidates: () -> Unit = {},
    private val onToolbarButton: (String) -> Unit = {},
) {
    private var keyboardView: FrontendLayoutKeyboard? = null
    var barView: FrontendBarView? = null
        private set
    private var overlay: FrontendOverlayView? = null
    private var hostRef: FrameLayout? = null
    private var hiddenView: View? = null
    private var hiddenPanel: View? = null
    private var darkMode = false
    private var lastState = FrontendInputState()
    private var candidates: List<FrontendCandidate> = emptyList()
    private var candidatesHasMore = false
    val isMounted: Boolean get() = keyboardView != null

    /** 插件授权/服务注册表（宿主级，js.* 执行前查授权）。 */
    val pluginAuthorization = PluginAuthorization()
    val pluginServices = PluginServiceRegistry()

    private val prefs get() =
        context.getSharedPreferences("frontend_host", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    fun sync(
        kbHost: FrameLayout,
        currentKeyboard: View?,
        type: String,
        dark: Boolean,
        state: FrontendInputState,
        panelView: View? = null,
    ): Boolean {
        hostRef = kbHost
        darkMode = when (prefs.getString("theme_mode", "system")) {
            "light" -> false
            "dark" -> true
            else -> dark
        }
        lastState = state
        val layoutForType = when (type) {
            "alphabetic", "pinyin", "pinyin9", "pinyin14" -> "default"
            "numeric", "numberPad" -> "numpad"
            else -> null
        }
        if (layoutForType == null) { unmount(kbHost); return false }
        val doc = FrontendLayoutStore.activeDocument(context) ?: run {
            unmount(kbHost); return false
        }
        val existing = keyboardView
        if (existing == null) {
            val theme = ThemeOverrides.fromDocument(doc, darkMode)
            val bar = FrontendBarView(
                context,
                FrontendLayoutStore.activeToolbar(context),
                theme,
                darkMode,
                onToolbarButton = { id -> handleToolbarButton(id) },
                onCandidate = onCandidateIndex,
                onExpandCandidates = { showCandidateGrid() },
                onPageCandidates = { backward ->
                    onAction(KeyboardAction.PageCandidatesAction(backward))
                },
            )
            kbHost.addView(
                bar,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
            barView = bar
            val view = FrontendLayoutKeyboard(
                context, doc, FrontendLayoutStore.activePopup(context), darkMode,
                onAction, onSwitchType,
                onAppCommand = { command, argument ->
                    handleAppCommand(command, argument)
                },
            )
            val preferred = prefs.getString("layout_id", null)
            view.showLayout(preferred?.takeIf { doc.layouts.containsKey(it) } ?: layoutForType)
            view.selectForSchema(state.schemaId, state.schemaName)
            view.setState(state)
            kbHost.addView(
                view,
                2.coerceAtMost(kbHost.childCount),
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ),
            )
            keyboardView = view
            val ov = FrontendOverlayView(context, theme, darkMode) { hideOverlay() }
            ov.visibility = View.GONE
            kbHost.addView(
                ov,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ),
            )
            overlay = ov
        } else {
            if (existing.currentLayoutId() != layoutForType &&
                doc.layouts.containsKey(layoutForType) &&
                prefs.getString("layout_id", null) == null
            ) existing.showLayout(layoutForType)
            existing.setState(state)
        }
        if (currentKeyboard != null && currentKeyboard !== keyboardView) {
            currentKeyboard.isGone = true
            hiddenView = currentKeyboard
        }
        if (panelView != null && panelView !== barView) {
            panelView.isGone = true
            hiddenPanel = panelView
        }
        return true
    }

    private fun remount() {
        val host = hostRef ?: return
        val kb = keyboardView; val bar = barView; val ov = overlay
        keyboardView = null; barView = null; overlay = null
        kb?.let { host.removeView(it) }
        bar?.let { host.removeView(it) }
        ov?.let { host.removeView(it) }
        hiddenView?.isGone = false; hiddenView = null
        hiddenPanel?.isGone = false; hiddenPanel = null
        onAppCommand("frontend_remount", "")
    }

    private fun showOverlay(block: (FrontendOverlayView) -> Unit) {
        val ov = overlay ?: return
        block(ov)
        ov.visibility = View.VISIBLE
        ov.bringToFront()
    }

    fun hideOverlay() { overlay?.visibility = View.GONE }
    fun isOverlayVisible(): Boolean = overlay?.visibility == View.VISIBLE

    private fun commit(text: String) {
        onAction(KeyboardAction.CommitAction(text))
    }

    /** 符号/表情/颜文字板本体（内置目录资产）。 */
    fun showSymbolsBoard(kind: String) {
        val catalog = FrontendLayoutStore.symbolsCatalog(context, kind) ?: return
        val title = when (kind) {
            "emoji" -> "表情"; "kaomoji" -> "颜文字"; else -> "符号"
        }
        val cols = if (kind == "kaomoji") 4 else 8
        showOverlay { ov ->
            ov.showBoard(title, catalog.groups.map { it.name("zh") to it.symbols }, cols) {
                commit(it)
            }
        }
    }

    /** 候选展开网格（CandidateStyle expanded 口径）。 */
    fun showCandidateGrid() {
        if (candidates.isEmpty()) { onExpandCandidates(); return }
        val items = candidates.mapIndexed { i, c ->
            if (c.comment.isNotEmpty()) "${c.text} ${c.comment}" else c.text
        } + if (candidatesHasMore) listOf("更多…") else emptyList()
        showOverlay { ov ->
            ov.showBoard("候选", listOf("全部" to items), 5) { picked ->
                if (picked == "更多…") {
                    onAction(KeyboardAction.PageCandidatesAction(false))
                } else {
                    val idx = items.indexOf(picked)
                    if (idx >= 0) { onCandidateIndex(idx); hideOverlay() }
                }
            }
        }
    }

    /** 剪贴板覆盖层：系统剪贴板文本行 + 分词入口。 */
    fun showClipboardOverlay(category: String = "") {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val text = cm?.primaryClip?.takeIf { it.itemCount > 0 }
            ?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
        val lines = text.lines().filter { it.isNotBlank() }
        val items = if (lines.isEmpty()) listOf("（剪贴板为空）") else lines
        showOverlay { ov ->
            ov.showBoard("剪贴板", listOf(category.ifEmpty { "全部" } to items), 2) {
                if (lines.isNotEmpty()) { commit(it); hideOverlay() }
            }
        }
    }

    /** 菜单覆盖层：方案开关 + 工具命令。 */
    fun showMenuOverlay() {
        val switches = lastState.options.entries.sortedBy { it.key }
            .map { "${it.key}：${if (it.value) "开" else "关"}" }
        val tools = listOf("主题", "布局", "数据目录", "语音引擎", "键盘调节",
            "分体调节", "AI 编辑", "插件", "按键音", "按键振动")
        showOverlay { ov ->
            ov.showBoard("菜单", listOf("开关" to switches, "工具" to tools), 3) { picked ->
                when {
                    picked.contains("：") -> onAction(
                        KeyboardAction.ToggleRimeOptionAction(picked.substringBefore("：")))
                    picked == "主题" -> showThemePicker()
                    picked == "布局" -> showLayoutPicker()
                    picked == "数据目录" -> showDataDirectoryPicker()
                    picked == "语音引擎" -> showVoiceEnginePicker()
                    picked == "键盘调节" || picked == "分体调节" -> showAdjust()
                    picked == "AI 编辑" -> showAiEditor()
                    picked == "插件" -> showPluginPicker()
                    picked == "按键音" -> toggleKeySound()
                    picked == "按键振动" -> toggleKeyVibration()
                }
            }
        }
    }

    /** 文本编辑覆盖层（光标/选区触控板按钮面）。 */
    fun showTextEditorOverlay() {
        val actions = listOf("←", "→", "↑", "↓", "全选", "复制", "剪切", "粘贴",
            "撤销", "重做", "删除", "行首", "行尾")
        showOverlay { ov ->
            ov.showBoard("文本编辑", listOf("编辑" to actions), 4) { picked ->
                when (picked) {
                    "←" -> onAction(KeyboardAction.CursorMoveAction(-1))
                    "→" -> onAction(KeyboardAction.CursorMoveAction(1))
                    "↑" -> onAction(KeyboardAction.AppKeyEventAction(
                        android.view.KeyEvent.KEYCODE_DPAD_UP))
                    "↓" -> onAction(KeyboardAction.AppKeyEventAction(
                        android.view.KeyEvent.KEYCODE_DPAD_DOWN))
                    "全选" -> onAction(KeyboardAction.SelectAllAction)
                    "复制" -> onAction(KeyboardAction.ClipboardAction(
                        KeyboardAction.ClipboardAction.Kind.COPY))
                    "剪切" -> onAction(KeyboardAction.ClipboardAction(
                        KeyboardAction.ClipboardAction.Kind.CUT))
                    "粘贴" -> onAction(KeyboardAction.ClipboardAction(
                        KeyboardAction.ClipboardAction.Kind.PASTE))
                    "撤销" -> onAction(KeyboardAction.HostUndoAction)
                    "重做" -> onAction(KeyboardAction.HostRedoAction)
                    "删除" -> onAction(KeyboardAction.DeleteForwardAction)
                    "行首" -> onAction(KeyboardAction.AppKeyEventAction(
                        android.view.KeyEvent.KEYCODE_MOVE_HOME))
                    "行尾" -> onAction(KeyboardAction.AppKeyEventAction(
                        android.view.KeyEvent.KEYCODE_MOVE_END))
                }
            }
        }
    }

    fun showThemePicker() {
        val options = listOf("跟随系统", "浅色", "深色")
        val current = when (prefs.getString("theme_mode", "system")) {
            "light" -> "浅色"; "dark" -> "深色"; else -> "跟随系统"
        }
        showOverlay { ov ->
            ov.showPicker("主题", options, current) { picked ->
                prefs.edit().putString("theme_mode", when (picked) {
                    "浅色" -> "light"; "深色" -> "dark"; else -> "system"
                }).apply()
                hideOverlay(); remount()
            }
        }
    }

    fun showLayoutPicker() {
        val doc = FrontendLayoutStore.activeDocument(context) ?: return
        val options = doc.layoutIds()
        val current = prefs.getString("layout_id", null) ?: keyboardView?.currentLayoutId()
        showOverlay { ov ->
            ov.showPicker("键盘布局", options, current) { picked ->
                prefs.edit().putString("layout_id", picked).apply()
                keyboardView?.showLayout(picked)
                hideOverlay()
            }
        }
    }

    fun showDataDirectoryPicker() {
        val dirs = context.filesDir.listFiles()
            ?.filter { it.isDirectory }
            ?.map { it.name }?.sorted()
            ?: listOf("rime")
        val options = dirs.ifEmpty { listOf("rime") }
        val current = prefs.getString("data_directory", options.first())
        showOverlay { ov ->
            ov.showPicker("数据目录", options, current) { picked ->
                prefs.edit().putString("data_directory", picked).apply()
                onAppCommand("data_directory_selected", picked)
                hideOverlay()
            }
        }
    }

    fun showVoiceEnginePicker() {
        val options = listOf("本地语音", "云端插件", "系统语音")
        val current = prefs.getString("voice_engine", "本地语音")
        showOverlay { ov ->
            ov.showPicker("语音引擎", options, current) { picked ->
                prefs.edit().putString("voice_engine", picked).apply()
                onAppCommand("voice_engine_selected", picked)
                hideOverlay()
            }
        }
    }

    fun showPluginPicker() {
        val services = pluginServices.registered()
        val options = if (services.isEmpty()) listOf("（无已注册插件服务）") else services
        showOverlay { ov ->
            ov.showPicker("插件服务", options, null) { hideOverlay() }
        }
    }

    fun showAdjust() {
        val h = AdjustState.clampHeightPercent(prefs.getFloat("height_percent", 0.35f))
        val s = AdjustState.clampSplitRatio(prefs.getFloat("split_ratio", 0.5f))
        showOverlay { ov ->
            ov.showAdjust(h, s) { nh, ns ->
                prefs.edit().putFloat("height_percent", nh)
                    .putFloat("split_ratio", ns).apply()
                KeyboardManager.Keyboard.setHeightPercent(context, (nh * 100).toInt())
                onAppCommand("keyboard_adjust_changed", "$nh,$ns")
            }
        }
    }

    fun toggleKeySound() {
        val next = !KeyboardManager.Keyboard.Feedback.getSoundEnabled(context)
        KeyboardManager.Keyboard.Feedback.setSoundEnabled(context, next)
        onAppCommand("key_sound_toggled", next.toString())
    }

    fun toggleKeyVibration() {
        val next = !KeyboardManager.Keyboard.Feedback.getVibrationEnabled(context)
        KeyboardManager.Keyboard.Feedback.setVibrationEnabled(context, next)
        onAppCommand("key_vibration_toggled", next.toString())
    }

    /** tokenize_clipboard：当前剪贴板文本分词上屏。 */
    fun tokenizeClipboard() {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val text = cm?.primaryClip?.takeIf { it.itemCount > 0 }
            ?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
        val tokens = ClipboardTokenizer.tokenize(text)
        if (tokens.isEmpty()) return
        showOverlay { ov ->
            ov.showBoard("分词", listOf("词" to tokens), 5) { commit(it) }
        }
    }

    /** AI 布局编辑对话（覆盖层内，协议见 AiEditProtocol）。 */
    fun showAiEditor() {
        showOverlay { ov ->
            ov.showAiEditor { question, reply -> runAiEdit(question, reply) }
        }
    }

    private fun runAiEdit(question: String, reply: (String) -> Unit) {
        scope.launch(Dispatchers.IO) {
            val result = runCatching {
                val repo = AiRepository.get(context)
                val provider = repo.getDefaultProvider()
                    ?: return@runCatching "未配置 AI 服务商，请先在 AI 设置中添加。"
                val models = repo.getModelsByProviderId(provider.id)
                val modelId = models.firstOrNull()?.modelID
                    ?: return@runCatching "AI 服务商未配置模型。"
                val doc = FrontendLayoutStore.activeDocument(context)
                    ?: return@runCatching "当前无布局文档。"
                val draftText = doc.raw.toString()
                val session = AiEditProtocol.Session()
                val messages = mutableListOf(
                    AiChatMessage("system",
                        "You are a layout editor. Reply JSON only: " +
                            "{\"message\":\"...\",\"operations\":[...]}. " +
                            "Operations 1-40: update_key/insert_key/delete_key/move_key/" +
                            "replace_row/insert_row/delete_row/insert_section/" +
                            "delete_section/set_definition/delete_definition/" +
                            "update_layout_settings. Or read:{\"keys\":[...]," +
                            "\"capabilityNames\":[...]} (max 6 rounds)."),
                    AiChatMessage("user",
                        "Current layout JSON:\n$draftText\n\nRequest: $question"),
                )
                var answer = ""
                while (true) {
                    val sb = StringBuilder()
                    var error: String? = null
                    OkHttpAiChatClient().stream(provider, modelId, messages)
                        .collect { event ->
                            when (event) {
                                is AiStreamEvent.Delta -> sb.append(event.text)
                                is AiStreamEvent.Error -> error = event.code
                                else -> Unit
                            }
                        }
                    if (error != null) return@runCatching "AI 请求失败（$error）。"
                    val parsed = AiEditProtocol.parseResponse(sb.toString())
                        ?: return@runCatching "AI 回复不是合法协议 JSON。"
                    val read = parsed.read
                    if (read != null && (parsed.operations == null ||
                            parsed.operations.length() == 0)) {
                        if (!session.nextReadRound()) {
                            return@runCatching "AI read 轮次超限（6）。"
                        }
                        val info = AiEditProtocol.answerRead(doc, read)
                        messages += AiChatMessage("assistant", sb.toString())
                        messages += AiChatMessage("user",
                            "Read result:\n$info\nContinue; return operations JSON.")
                        continue
                    }
                    val ops = parsed.operations
                    answer = parsed.message
                    if (ops != null && ops.length() > 0) {
                        val edited = LayoutEditing.applyOperations(draftText, ops)
                            ?: return@runCatching "operations 执行被拒（非法或超限），未改布局。"
                        if (!FrontendLayoutStore.importLayout(
                                context, edited.toByteArray(Charsets.UTF_8))) {
                            return@runCatching "编辑后布局校验失败，未落盘。"
                        }
                        answer += "\n已应用 ${ops.length()} 条 operations 并落盘。"
                        scope.launch(Dispatchers.Main) { remount() }
                    }
                    break
                }
                answer.ifEmpty { "完成。" }
            }.getOrElse { "AI 编辑失败（${it.javaClass.simpleName}）。" }
            scope.launch(Dispatchers.Main) { reply(result) }
        }
    }

    private fun handleToolbarButton(id: String) {
        when (id) {
            "keyboard_tools" -> barView?.setExpanded(true, "keyboard_tools")
            "rime_switches" -> showMenuOverlay()
            "schema" -> onAppCommand("schema_list", "")
            "deploy" -> onAction(KeyboardAction.RimeDeployAction)
            "settings" -> onAction(KeyboardAction.SettingsAction)
            "clipboard" -> showClipboardOverlay()
            "text_services" -> showTextEditorOverlay()
            "hide_keyboard" -> onAction(KeyboardAction.HideKeyboardAction)
            "theme" -> showThemePicker()
            "size" -> showAdjust()
            "one_hand" -> onAppCommand("one_handed", "")
            "split_keyboard" -> onAction(KeyboardAction.ToggleSplitAction)
            "ai_editor" -> showAiEditor()
            "symbols" -> showSymbolsBoard("symbols")
            "emoji" -> showSymbolsBoard("emoji")
            "kaomoji" -> showSymbolsBoard("kaomoji")
            else -> onToolbarButton(id)
        }
    }

    fun handleAppCommand(command: String, argument: String) {
        when {
            command.startsWith("js.") -> onAppCommand(command, argument)
            command == "expand_toolbar" -> barView?.setExpanded(
                true, argument.takeIf { it.isNotEmpty() })
            command == "collapse_toolbar" -> barView?.setExpanded(false)
            command == "toggle_toolbar_container" -> {
                val bar = barView
                if (bar != null && bar.isExpanded()) bar.setExpanded(false)
                else bar?.setExpanded(true, argument.takeIf { it.isNotEmpty() })
            }
            command == "theme" -> showThemePicker()
            command == "keyboard_layout" -> showLayoutPicker()
            command == "data_directory_list" -> showDataDirectoryPicker()
            command == "voice_engine" -> showVoiceEnginePicker()
            command == "keyboard_adjust_start" || command == "split_adjust_start" ->
                showAdjust()
            command == "keyboard_adjust_end" -> hideOverlay()
            command == "tokenize_clipboard" -> tokenizeClipboard()
            command == "toggle_key_sound" -> toggleKeySound()
            command == "toggle_key_vibration" -> toggleKeyVibration()
            command == "symbols" -> showSymbolsBoard("symbols")
            command == "emoji" -> showSymbolsBoard("emoji")
            command == "kaomoji" -> showSymbolsBoard("kaomoji")
            command == "clipboard" -> showClipboardOverlay()
            command == "clipboard_category" -> showClipboardOverlay(argument)
            command == "text_editor" -> showTextEditorOverlay()
            command == "expand_switches" -> showMenuOverlay()
            command == "layout_ai" || command == "ai_editor" -> showAiEditor()
            else -> onAppCommand(command, argument)
        }
    }

    fun setCandidates(
        list: List<FrontendCandidate>,
        highlightedIndex: Int,
        hasMore: Boolean,
        preedit: String,
    ) {
        candidates = list; candidatesHasMore = hasMore
        barView?.setCandidates(list, highlightedIndex, hasMore, preedit)
    }

    fun updateState(state: FrontendInputState) {
        lastState = state
        keyboardView?.setState(state)
    }

    fun layoutBar(left: Int, top: Int, right: Int, bottom: Int) {
        barView?.layout(left, top, right, bottom)
    }

    fun measureBar(widthPx: Int, heightPx: Int) {
        barView?.measure(
            View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(heightPx, View.MeasureSpec.EXACTLY),
        )
    }

    fun unmount(kbHost: FrameLayout) {
        keyboardView?.let { kbHost.removeView(it) }
        keyboardView = null
        barView?.let { kbHost.removeView(it) }
        barView = null
        overlay?.let { kbHost.removeView(it) }
        overlay = null
        hiddenView?.isGone = false
        hiddenView = null
        hiddenPanel?.isGone = false
        hiddenPanel = null
    }
}
