package com.jobeen.hime.input

import android.content.Intent
import androidx.core.view.inputmethod.EditorInfoCompat
import com.jobeen.hime.data.clipboard.sync.ClipAttachmentTransfer
import com.jobeen.hime.data.manager.CandidateManager
import com.jobeen.hime.data.manager.ClipboardManager
import com.jobeen.hime.data.manager.DeletedWordsStore
import com.jobeen.hime.data.manager.PhraseManager
import com.jobeen.hime.data.manager.takeCodePoints
import com.jobeen.hime.R
import com.jobeen.hime.engine.data.EngineMessage
import com.jobeen.hime.input.keyboard.impl.EmojiKeyboard
import com.jobeen.hime.input.keyboard.impl.SymbolKeyboard
import com.jobeen.hime.input.keyboard.key.KeyboardAction
import com.jobeen.hime.input.panel.PanelAction
import com.jobeen.hime.input.panel.PanelListener
import com.jobeen.hime.input.panel.component.TextEditView
import com.jobeen.hime.ui.AboutActivity
import com.jobeen.hime.ui.MainActivity
import com.jobeen.hime.ui.SchemaSettingsActivity
import com.jobeen.hime.base.speech.SherpaSpeechClient
import com.jobeen.hime.base.speech.cloud.BuiltinPlugins
import com.jobeen.hime.base.speech.cloud.KeystoreSecretStore
import com.jobeen.hime.base.speech.cloud.PluginMeta
import com.jobeen.hime.base.speech.cloud.PluginStore
import com.jobeen.hime.base.speech.cloud.SharedPrefsStore
import com.jobeen.hime.base.util.appScope
import com.jobeen.hime.data.merge.JsPluginMeta
import com.jobeen.hime.data.merge.JsPluginStore
import com.jobeen.hime.data.merge.JsPluginValues
import com.jobeen.hime.data.merge.JsToolbarRuntime
import com.jobeen.hime.data.merge.JsToolbarSecretStore
import com.jobeen.hime.data.merge.KbScreenshot
import com.jobeen.hime.data.merge.KbScreenshotPrefs
import com.jobeen.hime.data.merge.MergeFeatureGate
import com.jobeen.hime.data.merge.MergeWiring
import com.jobeen.hime.base.log.DiagLog
import com.jobeen.hime.input.accessibility.ScreenshotCoordinator
import com.jobeen.hime.input.accessibility.ScreenshotHolder
import com.jobeen.hime.ui.KbScreenshotActivity
import com.jobeen.hime.ui.screen.PreferredProviderDisplay
import com.jobeen.hime.ui.screen.VoiceRotateResult
import com.jobeen.hime.ui.screen.nextVoiceProvider
import com.jobeen.hime.ui.screen.pluginSecretsMissingIds
import com.jobeen.hime.ui.screen.preferredProviderDisplay
import com.jobeen.hime.ui.screen.voiceProviderRows
import com.jobeen.hime.skin.library.SkinLibraryPrefs
import com.jobeen.hime.skin.pack.ThemePackStore
import com.jobeen.hime.skin.random.RandomThemeGenerator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class PanelActionListener(
    private val service: ImeInputMethodService,
) : PanelListener {

    /**
     * 部署／同步菜单入口回调（重点候选 8-10）：由服务层挂接
     * KeyboardDeployController 的请求＋确认＋进度提示；未挂接时
     * 点按无动作（绝不静默部署）。
     */
    var onDeploySyncRequest: (() -> Unit)? = null

    override fun onCandidateSelected(candidate: EngineMessage.Candidate) {
        service.engine?.selectCandidate(candidate)
    }

    override fun onToolbarAction(action: PanelAction) {
        when (action) {
            PanelAction.CloseKeyboard -> service.requestHideSelf(0)
            PanelAction.SwitchKeyboard -> service.keyboardWindow?.view?.toggleMenu()
            PanelAction.ShortcutPanel -> service.keyboardWindow?.view?.toggleShortcutPanel()
            PanelAction.EmojiKeyboard -> service.keyboardWindow?.view?.switchKeyboard(
                EmojiKeyboard.NAME
            )

            PanelAction.SymbolKeyboard -> service.keyboardWindow?.view?.switchKeyboard(
                SymbolKeyboard.NAME
            )

            PanelAction.ReloadEngine -> service.engine?.reload()
            PanelAction.DeploySync -> onDeploySyncRequest?.invoke()
            PanelAction.Undo -> service.engine?.undo(service)
            PanelAction.Redo -> service.engine?.redo(service)
            PanelAction.SelectAll ->
                service.activeInputConnection()?.performContextMenuAction(android.R.id.selectAll)
            PanelAction.Copy ->
                service.activeInputConnection()?.performContextMenuAction(android.R.id.copy)
            PanelAction.Paste ->
                service.activeInputConnection()?.performContextMenuAction(android.R.id.paste)
            PanelAction.Cut ->
                service.activeInputConnection()?.performContextMenuAction(android.R.id.cut)
            PanelAction.ToggleSplit -> service.keyActionListener?.onKeyAction(
                com.jobeen.hime.input.keyboard.key.KeyboardAction.ToggleSplitAction,
            )
            PanelAction.ToggleFloating -> service.keyActionListener?.onKeyAction(
                com.jobeen.hime.input.keyboard.key.KeyboardAction.ToggleFloatingAction,
            )

            // 调色板（皮肤库已删）：改跳外观设置页，内置主题在该页切换。
            PanelAction.Palette -> service.startActivity(
                Intent(service, com.jobeen.hime.ui.AboutActivity::class.java).apply {
                    putExtra(com.jobeen.hime.ui.AboutActivity.EXTRA_SECTION, "theme")
                    addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP
                    )
                })

            PanelAction.RandomTheme -> activateRandomTheme()

            PanelAction.ToggleVoice -> service.keyboardWindow?.toggleVoiceLocked()

            PanelAction.VoicePlugin -> rotateVoiceProvider()

            PanelAction.KbScreenshot -> captureFromKeyboard()

            // 简繁（工具栏路径）：与菜单同款切换逻辑；工具栏按钮无
            // 开关态着色（着色逻辑只在菜单网格），故不刷新任何开关显示，
            // 切换对后续候选批次生效（与菜单路径一致）。
            PanelAction.ToggleTraditionalChinese -> CandidateManager.setTraditionalChineseEnabled(
                service,
                !CandidateManager.isTraditionalChineseEnabled(service),
            )

            PanelAction.Settings -> service.startActivity(
                Intent(service, MainActivity::class.java).apply {
                    addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP
                    )
                })

            PanelAction.SchemaSettings -> service.startActivity(
                Intent(service, SchemaSettingsActivity::class.java).apply {
                    addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP
                    )
                })

            PanelAction.About -> service.startActivity(
                Intent(service, AboutActivity::class.java).apply {
                    addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP
                    )
                })

            else -> {}
        }
    }

    override fun onSidePanelAction(action: KeyboardAction) {
        service.keyActionListener?.onKeyAction(action)
    }

    override fun onTextEditingAction(action: TextEditView.Action) {
        service.handleTextEditingAction(action)
    }

    override fun onClipboardItemClick(entry: ClipboardManager.Entry) {
        // B5(a)：远端图片/文件行点按时经 FileProvider 重发 ClipData.newUri
        // 到系统剪贴板（目标应用粘贴得本体）；本地文件不在或非附件
        // 目录时按旧行为提交文本。
        if (ClipAttachmentTransfer.tryResendAttachment(service, entry)) {
            service.keyboardWindow?.showToast(
                service.getString(R.string.clipboard_sync_attachment_copied),
            )
            return
        }
        // §3.2-13：图片／文件条目先试真实连接 commitContent（面板条目
        // 落点，见 RichMediaCommitter 文件头）；门禁未过或无可用源时
        // 返回 false，继续按旧行为提交文本。
        if (tryRichMediaCommit(entry)) return
        service.keyActionListener?.onKeyAction(KeyboardAction.LiteralCommitAction(entry.text))
        // 粘贴后返回：收起剪贴板面板回键盘（默认关，不动旧行为）
        if (ClipboardManager.isReturnAfterPasteEnabled(service)) {
            service.keyboardWindow?.panel?.returnToKeyboard()
        }
    }

    /** §3.2-13 提交器：只绑真实连接（绝不绑 activeInputConnection）。 */
    private val richMediaCommitter by lazy {
        RichMediaCommitter(
            service,
            service.scope ?: appScope,
            { service.currentInputConnection },
            { service.currentInputEditorInfo },
            { service.phraseAddBridgeActive },
        )
    }

    /**
     * §3.2-13：图片／文件条目走富媒体提交。返回 true＝已启动异步提交
     * （面板按已粘贴收起）；false＝门禁未过，调用方继续旧行为。
     * 桥接态、密码／数字／账号类字段、编辑器未声明匹配 MIME 时一律不启动。
     */
    private fun tryRichMediaCommit(entry: ClipboardManager.Entry): Boolean {
        val info = service.currentInputEditorInfo ?: return false
        if (service.phraseAddBridgeActive) return false
        // MIME 须能从条目扩展名同步推断；推不出时不启动（不做异步查询）。
        val entryMime = ClipMediaMime.mimeForEntry(entry.kind, entry.localUri) ?: return false
        if (!RichMediaGate.allowsRichCommit(
                info.inputType,
                info.imeOptions,
                false,
                entry.kind,
                EditorInfoCompat.getContentMimeTypes(info),
                entryMime,
            )
        ) return false
        if (!richMediaCommitter.commit(entry)) return false
        if (ClipboardManager.isReturnAfterPasteEnabled(service)) {
            service.keyboardWindow?.panel?.returnToKeyboard()
        }
        return true
    }

    override fun onPhraseClick(phrase: PhraseManager.Phrase) {
        service.keyActionListener?.onKeyAction(KeyboardAction.LiteralCommitAction(phrase.text))
    }

    override fun onClipboardClear() {
        appScope.launch { ClipboardManager.clearAll(service) }
    }

    override fun onClipboardItemDelete(entry: ClipboardManager.Entry) {
        appScope.launch { ClipboardManager.removeEntry(service, entry.text) }
    }

    override fun onCopyTextCommit(text: String) {
        service.keyActionListener?.onKeyAction(KeyboardAction.LiteralCommitAction(text))
    }

    /**
     * 键盘内截图（E02）：工具栏按钮触发。
     *
     * 两道门：功能开关未开 → 诚实提示；无障碍未授权／版本不支持 →
     * 诚实提示并打开截图设置页（页内有“去开启无障碍”入口），不静默失败。
     * 截屏成功 → 位图经 ScreenshotHolder 交给截图设置页预览／框选／保存／复制；
     * 失败 → 按原因诚实提示（受保护画面／超时／服务未连）。
     */
    private fun captureFromKeyboard() {
        val toast = { text: String -> service.keyboardWindow?.showToast(text) }
        if (!KbScreenshotPrefs.isEnabled(service)) {
            toast(service.getString(R.string.kb_screenshot_disabled))
            return
        }
        when (ScreenshotCoordinator.authStatus(service)) {
            KbScreenshot.AuthStatus.UNSUPPORTED_API -> {
                toast(service.getString(R.string.kb_screenshot_unsupported))
                return
            }
            KbScreenshot.AuthStatus.NOT_AUTHORIZED -> {
                toast(service.getString(R.string.kb_screenshot_not_authorized))
                openScreenshotSettings()
                return
            }
            KbScreenshot.AuthStatus.AUTHORIZED -> Unit
        }
        ScreenshotCoordinator.requestScreenshot(service) { outcome ->
            when (outcome) {
                is ScreenshotCoordinator.Outcome.Captured -> {
                    ScreenshotHolder.put(outcome.bitmap)
                    openScreenshotSettings()
                }
                ScreenshotCoordinator.Outcome.NotAuthorized -> {
                    toast(service.getString(R.string.kb_screenshot_not_authorized))
                    openScreenshotSettings()
                }
                ScreenshotCoordinator.Outcome.UnsupportedApi -> {
                    toast(service.getString(R.string.kb_screenshot_unsupported))
                }
                ScreenshotCoordinator.Outcome.ServiceUnavailable -> {
                    toast(service.getString(R.string.kb_screenshot_service_unavailable))
                }
                is ScreenshotCoordinator.Outcome.Failed -> {
                    toast(
                        when (outcome.reason) {
                            "secure_window" ->
                                service.getString(R.string.kb_screenshot_secure_window)
                            "timeout" ->
                                service.getString(R.string.kb_screenshot_timeout)
                            else ->
                                service.getString(
                                    R.string.kb_screenshot_failed, outcome.reason
                                )
                        },
                    )
                }
            }
        }
    }

    private fun openScreenshotSettings() {
        service.startActivity(
            Intent(service, KbScreenshotActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP
                )
            },
        )
    }

    /**
     * JS 工具栏插件按钮（F16）：点按运行该插件的工具栏入口。
     *
     * 输入取当前选区文本（无选区为空串，上限 64 KiB）；运行在工作线程，
     * 提交回主线程走输入连接（有选区时 commitText 替换选区，无选区时
     * 在光标处插入）。结果变化才提交；白名单外域名与插件崩溃只 toast
     * 诚实原因，绝不影响键盘。
     */
    private fun runJsPluginApp(action: PanelAction.JsPluginApp) {
        if (!MergeFeatureGate.isEnabled(MergeFeatureGate.Feature.SCRIPT_EXT)) return
        val startInfo = service.currentInputEditorInfo
        if (startInfo != null && isSensitiveInputType(startInfo.inputType)) {
            service.keyboardWindow?.showToast("敏感输入框中不运行插件")
            return
        }
        val startField = InputFieldKey.of(startInfo)
        val startEpoch = SherpaSpeechClient.currentEditorEpoch()
        appScope.launch {
            val context = service
            val prefs = SharedPrefsStore(context, JsPluginStore.DIR_NAME)
            val secrets = JsToolbarSecretStore(prefs)
            val store = JsPluginStore(context.filesDir)
            val pluginId = action.pluginId.removePrefix(JsPluginMeta.PROVIDER_ID_PREFIX)
            val record = store.get(pluginId) ?: run {
                // S8：失败只 Toast 不留痕，导出诊断日志查不到原因——
                // 失败路径同步写 DiagLog（ERROR 级进导出缓冲），只记
                // 元数据（操作／阶段／插件 id／入口 id／失败类名），
                // 绝不记输入文本、脚本与设置值。
                DiagLog.e(
                    "js-plugin", "run_failed",
                    mapOf(
                        "op" to "js_plugin_run",
                        "stage" to "load-record",
                        "pluginId" to pluginId,
                        "appId" to action.appId,
                    ),
                )
                withContext(Dispatchers.Main) {
                    service.keyboardWindow?.showToast("插件不存在或已卸载")
                }
                return@launch
            }
            if (record.meta.apps.none { it.id == action.appId }) {
                DiagLog.e(
                    "js-plugin", "run_failed",
                    mapOf(
                        "op" to "js_plugin_run",
                        "stage" to "load-app",
                        "pluginId" to pluginId,
                        "appId" to action.appId,
                    ),
                )
                withContext(Dispatchers.Main) {
                    service.keyboardWindow?.showToast("插件没有这个工具栏入口")
                }
                return@launch
            }
            val script = store.readScript(pluginId) ?: run {
                DiagLog.e(
                    "js-plugin", "run_failed",
                    mapOf(
                        "op" to "js_plugin_run",
                        "stage" to "load-script",
                        "pluginId" to pluginId,
                        "appId" to action.appId,
                    ),
                )
                withContext(Dispatchers.Main) {
                    service.keyboardWindow?.showToast("插件脚本丢失，请重新导入")
                }
                return@launch
            }
            val ic = service.activeInputConnection()
            val input = if (service.currentInputEditorInfo?.let { isSensitiveInputType(it.inputType) } == true) {
                ""
            } else {
                runCatching { ic?.getSelectedText(0)?.toString() }.getOrNull()
            }
                .orEmpty().take(JsToolbarRuntime.MAX_INPUT_CHARS)
            val values = JsPluginValues.values(prefs, action.pluginId)
            val runtime = JsToolbarRuntime(secretLookup = { pid, field -> secrets.get(pid, field) })
            var toCommit: String? = null
            val outcome = runCatching {
                runtime.run(record.meta, script, input, values) { output -> toCommit = output }
            }.getOrElse { JsToolbarRuntime.RunOutcome.Failed(it.javaClass.simpleName, -1) }
            // S8：运行失败／被拒只 Toast 不留痕——同上写 DiagLog；
            // kind 只含异常类名与行号（运行时已保证不含源码与输入文本）。
            when (outcome) {
                is JsToolbarRuntime.RunOutcome.Denied -> DiagLog.w(
                    "js-plugin", "run_failed",
                    mapOf(
                        "op" to "js_plugin_run",
                        "stage" to "denied",
                        "pluginId" to pluginId,
                        "appId" to action.appId,
                        "kind" to "denied",
                    ),
                )
                is JsToolbarRuntime.RunOutcome.Failed -> DiagLog.e(
                    "js-plugin", "run_failed",
                    mapOf(
                        "op" to "js_plugin_run",
                        "stage" to "run",
                        "pluginId" to pluginId,
                        "appId" to action.appId,
                        "kind" to outcome.kind,
                        "line" to outcome.line,
                    ),
                )
                else -> Unit
            }
            withContext(Dispatchers.Main) {
                when (outcome) {
                    is JsToolbarRuntime.RunOutcome.Success -> {
                        toCommit?.let { output ->
                            toCommit = null
                            val fresh = service.currentInputEditorInfo
                            if (InputFieldKey.of(fresh) == startField &&
                                SherpaSpeechClient.currentEditorEpoch() == startEpoch &&
                                fresh?.let { isSensitiveInputType(it.inputType) } != true
                            ) {
                                service.activeInputConnection()?.commitText(output, 1)
                            }
                        }
                    }
                    is JsToolbarRuntime.RunOutcome.Denied ->
                        service.keyboardWindow?.showToast("插件请求被拒：${outcome.reason}")
                    is JsToolbarRuntime.RunOutcome.Failed ->
                        service.keyboardWindow?.showToast("插件执行失败（${outcome.kind}）")
                }
            }
        }
    }

    /**
     * 工具栏“语音插件”：轮换首选语音服务商（本地／已装云插件），与设置页
     * 同款来源与可用性判断（voiceProviderRows），结果写同一份偏好
     * （PluginStore cloud_voice，preferred_plugin 键）。下次启动语音
     * 即走新首选（tryStartCloudVoice 每次现读）；云端未开启时不切云端
     * 插件（键盘上无隐私确认框，不静默改 consent）；切换结果 toast
     * 服务商名（与设置页首选副标题同口径）。
     */
    /**
     * 随机主题（toolbar.random_theme 槽位动作）：排除当前生效家族，
     * 从已装主题家族等概率挑一套激活（与皮肤页「随机选一套」同一
     * pickFromLibrary 口径）；切家族前先停用导入皮肤，不留双生效；
     * 不足两套只提示不切换。激活经偏好监听刷新已建键盘。
     */
    private fun activateRandomTheme() {
        val families = ThemePackStore.families()
        val current = SkinLibraryPrefs.getActivePackFamily(service)
        val picked = RandomThemeGenerator.pickFromLibrary(
            families.map { it.familyId }, current,
        )
        val family = families.firstOrNull { it.familyId == picked }
        if (family == null) {
            service.keyboardWindow?.showToast(
                service.getString(R.string.skin_random_pick_none),
            )
            return
        }
        if (!MergeWiring.deactivateSkin(service)) return
        SkinLibraryPrefs.setActivePackFamily(service, family.familyId)
        DiagLog.i("library", "random_theme_toolbar", mapOf("id" to family.familyId))
        service.keyboardWindow?.showToast(family.displayName)
    }

    private fun rotateVoiceProvider() {
        val context = service
        val prefs = SharedPrefsStore(context, PluginStore.PREFS_NAME)
        val store = PluginStore(context.filesDir, prefs)
        val secrets = KeystoreSecretStore(prefs)
        // 内置插件路由前种子安装（与 tryStartCloudVoice 同口径）：
        // 否则没开过语音设置也没启动过语音时，已装列表里没有豆包／阿里云。
        runCatching {
            BuiltinPlugins.ensure(store, { name ->
                context.assets.open(name).use { it.readBytes() }
            }, secrets)
        }
        val plugins = store.list()
        val preferred = store.getPreferred()
        val rows = voiceProviderRows(
            modelReady = SherpaSpeechClient.isModelReady(context),
            plugins = plugins,
            preferredId = preferred,
            secretsMissingIds = pluginSecretsMissingIds(plugins) { id, field ->
                secrets.has(id, field)
            },
        )
        val window = service.keyboardWindow
        when (val result = nextVoiceProvider(rows, preferred, store.isOptIn())) {
            is VoiceRotateResult.Rotated -> {
                store.setPreferred(result.targetPluginId)
                val meta = result.targetPluginId?.let { id ->
                    plugins.singleOrNull { it.id == id }
                }
                window?.showToast(
                    context.getString(
                        R.string.voice_provider_rotated,
                        providerDisplayName(result.targetPluginId, meta),
                    ),
                )
            }
            VoiceRotateResult.Unchanged -> {
                val meta = preferred?.let { id -> plugins.singleOrNull { it.id == id } }
                window?.showToast(
                    context.getString(
                        R.string.voice_provider_rotated,
                        providerDisplayName(preferred, meta),
                    ),
                )
            }
            VoiceRotateResult.NoUsable -> {
                window?.showToast(context.getString(R.string.voice_provider_hint_no_engine))
            }
        }
    }

    /** 首选服务商显示名（与设置页首选副标题同源：本地／内置展示名／原始 id）。 */
    private fun providerDisplayName(preferredId: String?, preferredMeta: PluginMeta?): String =
        when (val display = preferredProviderDisplay(preferredId, preferredMeta)) {
            PreferredProviderDisplay.Local -> service.getString(R.string.voice_provider_local)
            is PreferredProviderDisplay.BuiltinName -> service.getString(display.resId)
            is PreferredProviderDisplay.RawId -> display.id
        }

    override fun onCommandResultCommit(text: String) {
        // AI 结果字面上屏：不经 Qwerty 标点全半角转换、不成对，
        // 选中文字时替换选区、无选区时在光标处插入。
        service.keyActionListener?.onKeyAction(KeyboardAction.LiteralCommitAction(text))
    }

    override fun onCandidateGridDragComplete(candidates: List<EngineMessage.Candidate>) {
        service.engine?.resortCandidates(candidates)
    }

    override fun onRequestMoreCandidates() {
        service.engine?.loadMoreCandidates()
    }

    override fun onPageCandidates(backward: Boolean) {
        service.engine?.pageCandidates(backward)
    }

    override fun onDismissPredictions() {
        service.engine?.dismissPredictions()
    }

    override fun onCandidateForget(candidate: EngineMessage.Candidate) {
        DeletedWordsStore.add(candidate.text)
        // 预测候选、生僻字补字候选、邮箱后缀候选与常用语输入码候选的 index 不是 Rime 组字序号，
        // 给它写墓碑会误伤同序号的真实候选；这类词只靠上面的 App 层过滤隐藏即可
        if (candidate.type != EngineMessage.Candidate.TYPE_IME_PREDICTION &&
            candidate.type != EngineMessage.Candidate.TYPE_RARE_CHAR &&
            candidate.type != EngineMessage.Candidate.TYPE_EMAIL_SUFFIX &&
            candidate.type != EngineMessage.Candidate.TYPE_PHRASE_SHORTCUT
        ) {
            service.engine?.deleteCandidate(candidate.index)
        }
    }

    override fun onEnterAddPhraseMode() {
        service.virtualInputConnection.clear()
        service.phraseAddBridgeActive = true
        service.keyboardWindow?.view?.enterAddPhraseMode(service.virtualInputConnection)
        service.syncActiveInputState()
    }

    override fun onAddPhraseSave(text: String) {
        appScope.launch {
            val id = PhraseManager.insert(service, text, text.takeCodePoints(12))
            if (id > 0) {
                service.keyboardWindow?.showToast(service.getString(R.string.phrase_add_success))
            }
            service.phraseAddBridgeActive = false
            service.keyboardWindow?.view?.exitAddPhraseMode()
            service.keyboardWindow?.panel?.exitAddPhraseMode()
            service.engine?.onInputCleared()
        }
    }

    override fun onAddPhraseCancel() {
        service.phraseAddBridgeActive = false
        service.keyboardWindow?.view?.exitAddPhraseMode()
        service.keyboardWindow?.panel?.exitAddPhraseMode()
        service.engine?.onInputCleared()
    }
}
