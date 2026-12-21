package com.jobeen.hime.input

import android.annotation.SuppressLint
import android.content.Intent
import android.inputmethodservice.InputMethodService
import android.os.SystemClock
import android.view.inputmethod.EditorInfo
import com.jobeen.hime.data.EmojiSearchSession
import com.jobeen.hime.data.manager.CandidateManager
import com.jobeen.hime.data.merge.MergeKeyBridge
import com.jobeen.hime.data.merge.InputPathRouter
import com.jobeen.hime.data.merge.ScriptExecutor
import com.jobeen.hime.data.merge.MergeFeatureGate
import com.jobeen.hime.data.merge.MergeWiring
import com.jobeen.hime.engine.EngineFactory
import com.jobeen.hime.engine.IEngine
import com.jobeen.hime.engine.KeySpeculationGate
import com.jobeen.hime.engine.event.KeyEvent
import com.jobeen.hime.engine.event.KeyModifiers
import com.jobeen.hime.input.keyboard.key.KeyboardAction
import com.jobeen.hime.input.keyboard.key.KeyActionListener
import com.jobeen.hime.input.keyboard.window.KeyboardStateManager
import com.jobeen.hime.input.keyboard.window.chineseModeForMainType
import com.jobeen.hime.input.keyboard.window.mainTypeForChineseMode
import com.jobeen.hime.input.ImeInputMethodService
import com.jobeen.hime.R
import com.jobeen.hime.base.speech.SherpaSpeechClient
import com.jobeen.hime.base.util.appScope
import com.jobeen.hime.base.log.DiagLog
import com.jobeen.hime.skin.model.SnippetExpander
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** SCRIPT 动作分隔（空白或逗号）：每次 SCRIPT 动作复用，不再每次构造（P2-21）。 */
private val SCRIPT_SPLIT_REGEX = Regex("\\s+|,")

class KeyActionHandler(
    private val service: InputMethodService,
) : KeyActionListener {

    private val engine: IEngine? get() = EngineFactory.current()

    /**
     * B1：引擎未启动时按键是静默死键——拦截需引擎的动作，
     * 记 DiagLog.e（10 秒窗口内只提示一次，免连打刷屏），
     * 键盘内 Toast 明示失败；设置／系统设置／隐藏键盘／切
     * 换输入法等不依赖引擎的动作照常放行——键盘上的设置键
     * 即去设置页的入口，死键时仍可用。
     */
    @Volatile
    private var lastEngineNullNoticeMs = 0L

    private fun noteEngineNullKey() {
        val now = SystemClock.uptimeMillis()
        if (now - lastEngineNullNoticeMs < ENGINE_NULL_NOTICE_WINDOW_MS) return
        lastEngineNullNoticeMs = now
        // 只记原因与门状态，绝不记按键与任何文本。
        DiagLog.e("input", "engine_null_key_dropped", mapOf("reason" to "engine_null"))
        runCatching {
            val text = service.getString(R.string.engine_not_started_toast)
            val imeService = service as? ImeInputMethodService
            if (imeService?.keyboardWindow != null) {
                imeService.keyboardWindow?.showToast(text)
            } else {
                com.jobeen.hime.base.util.ToastUtil.showToast(service, text)
            }
        }
    }

    private companion object {
        const val ENGINE_NULL_NOTICE_WINDOW_MS = 10_000L
    }
    /**
     * 统一会话门控（WO38 E1-9）：延迟分发的纪元复检走本门。同步按键
     * 按下即分发、恒为当前会话，不经门控；门控只拦跨会话延迟分发
     * （本文件内即 CombineAction 的延迟分发）。长按连发的按下戳
     * 不在本文件内，见 [InputKeyGate] 的已知缺口。
     */
    private val inputKeyGate = InputKeyGate()

    // F02 删后重打学习观测（生产学习信号）：退格删错键后紧接着重打
    // 邻键时记一次纠错学习（计数持久化，见 MergeWiring.neighborRecord）。
    // 只认“组字中删键 → 下一键即重打邻键”这一紧邻序列；其余动作
    // （选词／提交／切框等）都清掉待学习态，不猜测、不补记。
    private var lastTypedLetter: Char? = null
    private var pendingDeletedLetter: Char? = null

    private fun noteTypingForCorrection(action: KeyboardAction) {
        when (action) {
            is KeyboardAction.KeySequenceAction -> {
                val raw = action.sequence
                val pending = pendingDeletedLetter
                pendingDeletedLetter = null
                if (pending != null && raw.length == 1) {
                    val typed = raw[0]
                    if (typed in 'a'..'z' && typed != pending &&
                        com.jobeen.hime.data.merge.NeighborCorrection.distance(pending, typed) == 1
                    ) {
                        runCatching {
                            MergeWiring.neighborRecord(service, pending, typed)
                        }
                    }
                }
                lastTypedLetter =
                    if (raw.isNotEmpty() && raw.all { it in 'a'..'z' }) raw.last() else null
            }
            is KeyboardAction.BackspaceAction -> {
                // 只学组字中的删键：删的是已上屏正文时不学。
                pendingDeletedLetter =
                    if (KeyboardStateManager.isComposingNow) lastTypedLetter else null
                lastTypedLetter = null
            }
            else -> {
                lastTypedLetter = null
                pendingDeletedLetter = null
            }
        }
    }

    // 四域委托（核验确认项 2 拆分）：候选还原 / 助手 / 符号成对 /
    // 外部 IPC 各自成域，热路径只留分发。纪元门仍由本类持有，
    // 助手与外部域构造时传入同一实例；提交回调统一为符号成对域
    // 的 commitOrPair（回填与各分支统一成对口径）。四域实例在
    // 构造时一次建成，分发时只做直接方法调用，热路径不新增分配。
    private val pairing = KeyActionPairing(service)
    private val restore = KeyActionRestore(service)
    private val assistant = KeyActionAssistant(service, inputKeyGate, pairing::commitOrPair)

    // §3.1-12 按键推测：按下只排队、不算；多指空闲在按下时点由调用方
    // 随 boardIdle 传入（见 KeyPressOrder.pressDown），不在此处重判；
    // 方案、ASCII 等准入仍在引擎侧 job 内复核。判错只少一次先算，
    // 不影响正确性。
    override fun onKeyDown(action: KeyboardAction, boardIdle: Boolean) {
        if (!KeySpeculationGate.enabled) return
        if (!boardIdle) return
        val sequence = (action as? KeyboardAction.KeySequenceAction)?.sequence ?: return
        if (sequence.length != 1 || sequence[0] !in 'a'..'z') return
        engine?.speculateKeyDown(sequence[0].code)
    }

    override fun onKeyDown(action: KeyboardAction) {
        // 1 参入口无 hold 状态（未知），按不空闲处理：不先算，只走正常路径。
        onKeyDown(action, boardIdle = false)
    }

    override fun onKeyAction(action: KeyboardAction) {
        // B1：引擎为空时需引擎的动作直接拦截（见 noteEngineNullKey），
        // 不再静默丢键；不依赖引擎的动作放行。
        if (engine == null && action !is KeyboardAction.SettingsAction &&
            action !is KeyboardAction.SystemSettingsAction &&
            action !is KeyboardAction.HideKeyboardAction &&
            action !is KeyboardAction.NoOpAction &&
            action !is KeyboardAction.MomentaryShiftAction &&
            action !is KeyboardAction.ReturnPrimaryAction &&
            action !is KeyboardAction.ReturnLastAction &&
            action !is KeyboardAction.ShowInputMethodPickerAction &&
            action !is KeyboardAction.OpenSystemImePickerAction
        ) {
            noteEngineNullKey()
            return
        }
        // F02：先做删后重打学习观测（用原始键序，纠错归一化之前）。
        noteTypingForCorrection(action)
        // 键盘日志：本项开即落盘。走 INFO 不受诊断模式 DEBUG
        // 门控二次拦截——单开关名实相符，不联动改用户诊断状态；
        // 只记动作类型不记文本，无隐私面。量级为每键一行短日志，
        // DiagLog 队列有界丢弃。
        if (KeyboardPagePrefs.isKeyboardLogEnabled(service)) {
            DiagLog.i("keylog", "key_action", mapOf("type" to action.javaClass.simpleName))
        }
        // P4 分段探针（分发段）：起点标记；门控关时 stageStart 返回 -1，
        // 末尾 noteStage 即 no-op。早返回路径（MultiReturnAction 取不到
        // 输入连接）不产生样本——该路径本就不走到引擎分发。
        val dispatchStart = com.jobeen.hime.skin.perf.PerfMonitor.stageStart()
        when (action) {
            is KeyboardAction.KeySequenceAction -> {
                // 合并接线：键序先经邻近纠错+模糊音归一化再进引擎（纯函数，异常回原串）。
                // 句号键同此路：点按进引擎键序，长按进符号板（键定义侧）。
                val normalized = MergeKeyBridge.normalizeSequence(service, action.sequence)
                engine?.processKey(service, KeyEvent.SequenceEvent(normalized))
            }

            is KeyboardAction.KeyCodeAction -> {
                engine?.processKey(service, action.asKeyEvent())
            }

            is KeyboardAction.ClearAction -> {
                // 上滑清空组字：藏态随组字清空而失效（Reset 同步清
                // 编辑器组字区），复位藏态，免 stale 藏态让下一次
                // 组字中下滑跳过藏步直走账本。
                TypedUndoLedger.clearComposingSpanHidden()
                engine?.clear(service)
            }

            is KeyboardAction.CommitAction -> {
                handleMergedCommit(action.text)
            }

            is KeyboardAction.BackspaceAction -> {
                // 剪贴板搜索态：退格先问面板（删查询/吞掉），不归引擎才删拼音或文档
                // §3.1-2：表情搜索捕获态同样截获退格（删查询；查询已空时
                // 退出捕获并放行，F5）；两者不共存。
                val intercepted = (service as? ImeInputMethodService)?.keyboardWindow
                    ?.panel?.handleClipSearchBackspace(
                        com.jobeen.hime.input.keyboard.window.KeyboardStateManager.isComposingNow
                    ) == true ||
                    EmojiSearchSession.handleBackspace(
                        com.jobeen.hime.input.keyboard.window.KeyboardStateManager.isComposingNow
                    )
                if (!intercepted) {
                    engine?.processKey(
                        service, KeyEvent.CodeEvent(
                            KeyEvent.CodeEvent.keyCode("DEL"), KeyModifiers.Empty
                        )
                    )
                    // E01：非组字退格删的是已上屏文字，按实删量扣回退账
                    // （组字中退格只删组字码，不扣账；被面板拦截时不删字，
                    // 也不扣账）。引擎异步删字与此处扣账的顺序不影响总量。
                    restore.noteManualBackspaceForRollback()
                }
            }

            // 上屏回退（E01）：退格右滑删最近一笔上屏（见
            // handleCommitRollback）。
            is KeyboardAction.CommitRollbackAction -> {
                restore.handleCommitRollback()
            }

            // 向前删除（deleteForward，Wave-4 遗留缺口补齐）：
            // 引擎侧 ForwardDelete 全语义（组字删编码右侧、选区／
            // 光标右侧整体删、右侧无物空操作），本分支只做接应。
            is KeyboardAction.DeleteForwardAction -> {
                engine?.deleteForward(service)
            }

            // 删除选中文本（#deleteText）：仅删当前选区；无选区
            // 空操作，绝不回退为退格；组字中禁行（选区与组字
            // 重叠，连接侧删除会损坏组字态，见 DeleteTextPolicy）。
            // 读选区与提交皆经当前输入连接（与剪贴板动作同口径，
            // 不走短语桥虚拟连接）；连接异常只记元数据，不崩溃。
            //
            // 清字入账：删除成功即把「被清掉的这段」连同删除点前的
            // 锚点记进 ClearedTextLedger，下滑撤销据此原样送回，不再
            // 依赖 Ctrl+Z——污染会话内 Ctrl+Z 已被拦（防清掉的组字
            // 复活），不记账的话清掉的已上屏文字就没有任何地方可回。
            // 锚点必须在删除**之前**现读：删完光标已落在删除点，
            // 那时读到的前文才是恢复时要核对的位置。
            is KeyboardAction.DeleteTextAction -> {
                try {
                    val ic = service.currentInputConnection
                    val selected = runCatching { ic?.getSelectedText(0) }.getOrNull()
                    if (ic != null && DeleteTextPolicy.shouldDelete(
                            KeyboardStateManager.isComposingNow, selected,
                        )
                    ) {
                        // 有选区时 getTextBeforeCursor 取的是选区之前的
                        // 文本（与 VoiceUndoLedger 同口径），正是删除点
                        // 紧邻的前文；取失败按空锚点记（恢复走严判）。
                        val anchor = runCatching {
                            ic.getTextBeforeCursor(ClearedTextLedger.ANCHOR_CHARS, 0)?.toString()
                        }.getOrNull().orEmpty()
                        if (ic.commitText("", 1)) {
                            if (!pairing.isPasswordField() && !pairing.isNumberPasswordField()) {
                                ClearedTextLedger.record(selected?.toString().orEmpty(), anchor, ic)
                            }
                            // E01：选区删掉了已上屏文字时按实删量扣回退账，
                            // 否则账本会把已删的文字再算作可回退。
                            val deleted = selected?.toString().orEmpty()
                            if (deleted.isNotEmpty()) {
                                CommitRollbackLedger.consume(
                                    deleted.codePointCount(0, deleted.length),
                                )
                            }
                        }
                    }
                } catch (ex: Exception) {
                    DiagLog.w(
                        "keymap", "delete_text_failed",
                        mapOf("error" to ex.javaClass.simpleName),
                    )
                }
            }

            // RIME 选项翻转（rimeOption）：引擎侧异步读现值取反；
            // 三态以上选项不适用，不持久化（见 SkinAction 文档）。
            is KeyboardAction.ToggleRimeOptionAction -> {
                engine?.toggleRuntimeOption(action.option)
            }

            // 模板文本上屏（snippet）：日期展开后字面提交；光标位
            // 在全文上屏后按标记后单元数向左移（DPAD 步进）。
            // 顺序残余：上屏与移光标走引擎两条通道（actions/jobs），
            // 正常路径上屏先行；极端交错下光标位需真机复核。
            is KeyboardAction.SnippetAction -> {
                val expanded = SnippetExpander.expand(action.template)
                engine?.commit(expanded.text)
                repeat(expanded.cursorUnitsFromEnd) {
                    engine?.moveCursor(service, -1)
                }
            }

            // 子动作间停顿（delay，combine 专用）：分发线程有界
            // 阻塞；毫秒上限解析期已钳（≤1000ms），此处不二次钳制。
            // 2026-11-16 N8：单发 DelayAction 不再睡分发线程——
            // combine 之外的裸 delay 后面没有待分发的动作，睡
            // 眠只会白白阻塞主线程；combine 内的 delay 由
            // dispatchCombine 改走 appScope 非阻塞延时（见下）。
            is KeyboardAction.DelayAction -> {
                // No-op：combine 专用，见 dispatchCombine。
            }

            // 回车精简决策：软回车键不再经 processKey 的状态键
            // 旧路径（图标变换、force 旁路、空探针均已删）。字段
            // 属性在分发时点由当前编辑框信息映射（框架属性，
            // 无信息时按单行＋未声明动作计）；组字中由引擎串行
            // job 执行时点现读原始输入判定，不在此处预判。
            // 显式绑定的 MultiReturnAction 不走本分支，原样不动。
            is KeyboardAction.ReturnAction -> {
                engine?.processEnter(
                    service,
                    EnterFieldBoundary.fromEditorInfo(service.currentInputEditorInfo),
                    isLongPress = action.force,
                    hasDedicatedNewlineKey = action.hasDedicatedNewlineKey,
                )
            }

            is KeyboardAction.SpaceAction -> {
                engine?.processKey(
                    service, KeyEvent.CodeEvent(
                        KeyEvent.CodeEvent.keyCode("SPACE"), KeyModifiers.Empty
                    )
                )
            }

            is KeyboardAction.CursorMoveAction -> {
                engine?.moveCursor(service, action.direction)
            }

            is KeyboardAction.LangSwitchAction -> {
                @SuppressLint("NewApi") service.switchToNextInputMethod(false)
            }

            // 中英切换：翻偏好（引擎 ascii_mode 经偏好应用跟随）
            // 并同步切主键盘类型——只翻偏好时面停在 alphabetic
            // 26 键、方案与键盘面不一致（2026-12-20 真机录屏+
            // 诊断包），纠正 2 的「绝不切类型」口径就此撤销。
            is KeyboardAction.ToggleAsciiModeAction -> {
                val chinese = !CandidateManager.isAsciiModeEnabled(service)
                CandidateManager.setAsciiModeEnabled(service, chinese)
                KeyboardStateManager.switchKeyboardType(mainTypeForChineseMode(chinese))
            }

            // 键盘类型切换：皮肤 keyboardType 中/英键切主类型时
            // 同步翻偏好，引擎模式与面一致；工具/自定义类型不动
            // 偏好。经类型状态入口（含内置回退，永不空白）。
            is KeyboardAction.SwitchKeyboardTypeAction -> {
                chineseModeForMainType(action.type)?.let { chinese ->
                    CandidateManager.setAsciiModeEnabled(service, chinese)
                }
                KeyboardStateManager.switchKeyboardType(action.type)
            }

            is KeyboardAction.SelectSchema -> {
                engine?.selectSchema(action.schemaId)
            }

            // ShowInputMethodPickerAction 不在此处理：它在
            // KeyboardWindowView.transformed 里被拦截（弹方案选择框）
            // 并返回 null，永远到不了本监听——原先这里的分支不可达，
            // 已删除，避免误以为请求系统输入法选择器是生效路径

            is KeyboardAction.SelectCandidatePinYin -> {
                engine?.selectCandidatePinYin(action.pinYin)
            }

            is KeyboardAction.PageCandidatesAction -> {
                engine?.pageCandidates(action.backward)
            }

            is KeyboardAction.UndoAction -> {
                // 组字中下滑藏 span（2026-11-05 藏 span 解）：组字中＋
                // 内嵌开那一格 .17 是空操作——先藏起编辑器侧组字
                // span（组字串移出编辑器显示，Rime 组字状态不动，
                // 不提交），再下滑走账本撤销已上屏文字；其余一律
                // 原样移交引擎 Undo 分支。RimeEngine Undo 分支不动。
                restore.handleUndoAction()
            }

            is KeyboardAction.RedoAction -> {
                engine?.redo(service)
            }

            // 宿主文本撤销（#undo）：改道为与下滑 UndoAction 同一
            // 账本路径——先查上滑清字账本（原样写回），再查语音
            // 账本、打字账本（污染会话内才查打字账本，与下滑
            // 一致）；三账本都不命中且会话被污染时空操作，绝不
            // 回退宿主撤销（宿主撤销栈同样可能把清掉的组字复活）；
            // 未污染且三账本都不命中时保持原有行为：经当前输入
            // 连接的上下文菜单动作，尽力而为（返回值不作成功判
            // 定）；宿主不支持时无效果，不回退删字；连接为空不崩溃。
            // 组字中三账本一律不查（与下滑 .17 门一致），污染门
            // 仍按 decideHostUndoFallback 执行。
            // 生产方核查：HostUndoAction 的唯一生产方是皮肤
            // #undo 映射（KeyOverrideApplier.HASH_UNDO），无非皮肤
            // 调用方（工具栏仅作 #undo 文案映射，KeyPreset 下滑用
            // 的是 UndoAction），故改本分支即只改皮肤 #undo 路径，
            // 不存在需要保留的另一条非皮肤宿主撤销路径。
            is KeyboardAction.HostUndoAction -> {
                restore.handleHostUndo()
            }

            // 宿主文本全选（P0-2：#selectText）：经当前输入连接
            // 的上下文菜单动作，尽力而为（返回值不作成功判定）；
            // 宿主不支持时无效果，不回退删字；连接为空不崩溃。
            is KeyboardAction.SelectAllAction -> {
                try {
                    service.currentInputConnection?.performContextMenuAction(
                        android.R.id.selectAll,
                    )
                } catch (ex: Exception) {
                    DiagLog.w(
                        "keymap", "select_all_failed",
                        mapOf("error" to ex.javaClass.simpleName),
                    )
                }
            }

            // 宿主文本重做（#redo）：与 #undo 同口径，见上。
            is KeyboardAction.HostRedoAction -> {
                try {
                    service.currentInputConnection?.performContextMenuAction(
                        android.R.id.redo,
                    )
                } catch (ex: Exception) {
                    DiagLog.w(
                        "keymap", "host_redo_failed",
                        mapOf("error" to ex.javaClass.simpleName),
                    )
                }
            }

            is KeyboardAction.MultiReturnAction -> {
                engine?.resetComposition()
                // 顺序保证（I-S5）：清组字走引擎异步通道，直发按键是
                // 同步调用——performEditorAction 若抢在清组字 job 前
                // 到达编辑器，编辑器侧组字 span 仍在，动作偶发失效。
                // 先在同一连接上同步清掉编辑器侧组字 span（与引擎
                // Reset job 随后做的事相同、幂等），再直发动作；
                // 未组字时不碰编辑器（不干扰语音等其他组字态）。
                val ic = (service as ImeInputMethodService).activeInputConnection() ?: return
                restore.clearEditorComposingSpanSync(ic)
                ic.performEditorAction(
                    when (action.text) {
                        "GO" -> EditorInfo.IME_ACTION_GO
                        "SEND" -> EditorInfo.IME_ACTION_SEND
                        "SEARCH" -> EditorInfo.IME_ACTION_SEARCH
                        "NEXT" -> EditorInfo.IME_ACTION_NEXT
                        "PREVIOUS" -> EditorInfo.IME_ACTION_PREVIOUS
                        "DONE" -> EditorInfo.IME_ACTION_DONE
                        else -> EditorInfo.IME_ACTION_NONE
                    }
                )
            }

            // 字面提交（审计 E：symbol 通道与 commit_direct）：经
            // 引擎直接上屏，不经组字、不经标点转换、不成对。
            // 注意：此前本分支缺失，LiteralCommitAction 落入 else
            // 被静默吞掉（Qwerty 变换层只保证了“原样下发”，分发
            // 层并无接应）；本分支补齐该通道，commit_direct 键与
            // 符号键自此才真正上屏。
            is KeyboardAction.LiteralCommitAction -> {
                engine?.commit(action.text)
            }

            // 组合按键序列（审计 E：sendKeys）：逐个经引擎按键通道。
            is KeyboardAction.SendKeysAction -> {
                for (combo in action.keys) {
                    engine?.processKey(
                        service,
                        KeyEvent.CodeEvent(combo.keyCode, combo.modifiers, isVirtual = true),
                    )
                }
            }

            // 直送应用的按键（审计 E：sendKeyEvent / tab / escape /
            // 行首行尾）：绕过引擎，经输入连接直发应用；对端全
            // 语义前置：先清组字（不提交）、先关联想；焦点在
            // 本键盘自有输入框（当前字段属本包）时空操作；坏键名
            // 解析期已剔除（VALUE_INVALID），到此恒为合法键码。
            // 顺序保证（I-S5）：与 MultiReturnAction 同理——先同步清
            // 编辑器侧组字 span，再直发按键，不让按键抢在异步清组字
            // job 前到达编辑器。清 span 的连接与直发目标未必同一：
            // 桥接激活时组字 span 在虚拟连接上（见下，I-L4），按键
            // 目标仍是真实连接；顺序保证只认先后，不认同连接。
            is KeyboardAction.AppKeyEventAction -> {
                val ownField =
                    service.currentInputEditorInfo?.packageName == service.packageName
                if (ownField) {
                    DiagLog.w("keymap", "send_key_event_own_field", emptyMap())
                } else {
                    engine?.resetComposition()
                    engine?.dismissPredictions()
                    // 清组字 span 走 activeInputConnection()（I-L4）：
                    // 桥接激活时组字 span 位于虚拟连接上，
                    // currentInputConnection 指向真实连接、清错对象；
                    // 与 MultiReturnAction／hideComposingSpan／
                    // undoHiddenComposing 同口径。键直发
                    // （sendCombinationKeyEvent）仍走真实连接——那是
                    // 按键目标，有意不动；无连接时不清 span、按键照发。
                    val ic = resolveSpanClearConnection(
                        (service as? ImeInputMethodService)?.activeInputConnection(),
                        service.currentInputConnection,
                    )
                    ic?.let { restore.clearEditorComposingSpanSync(it) }
                    com.jobeen.hime.base.util.InputConnectionUtil.sendCombinationKeyEvent(
                        service, action.keyCode,
                        ctrl = action.ctrl, shift = action.shift,
                        alt = action.alt, meta = action.meta,
                    )
                }
            }

            // 组合动作（审计 E：combine）：直接分发路径按序递归；
            // 窗口路径由窗口包装先展开（子动作各经 transformed），
            // 不会到达此处。delay 子动作改走 appScope 非阻塞延时
            // （2026-11-16 N8）：旧实现在分发线程 Thread.sleep，
            // 最长 1s 冻住主线程；现只同步分发 delay 之前的子动作，
            // 余部延时后在主线程续分发（appScope 即 MainScope，
            // 执行线程不变），延时中换输入框则门控丢弃余部。
            is KeyboardAction.CombineAction -> {
                dispatchCombine(action.actions)
            }

            // 打开链接（审计 E：openURL）：白名单外一律丢弃记日志。
            // 白名单内先弹确认（与部署确认同款 IMS showDialog 范
            // 式：挂键盘窗口 token 的确认框，用户看清链接再决定）；
            // 确认才起意图，取消只记 scheme 元数据。无安全确认面
            // 时（服务非 IMS、或键盘窗口未挂上无 token）不硬造假
            // 确认：退回改前直开行为（长度上限仍由白名单守），并
            // 记一条元数据日志——该路径的确认缺口如实列入残余。
            // 日志恒只记 scheme，不记完整链接。
            is KeyboardAction.OpenUrlAction -> {
                if (!OpenUrlPolicy.isAllowed(action.url)) {
                    DiagLog.w(
                        "keymap", "open_url_blocked",
                        mapOf("scheme" to action.url.substringBefore(":", "")),
                    )
                } else {
                    val imeService = service as? ImeInputMethodService
                    val hasToken = imeService?.keyboardWindow?.view?.windowToken != null
                    if (imeService != null && hasToken) {
                        val dialog = android.app.AlertDialog.Builder(imeService)
                            .setTitle(R.string.open_url_confirm_title)
                            .setMessage(
                                imeService.getString(
                                    R.string.open_url_confirm_message, action.url,
                                ),
                            )
                            .setPositiveButton(R.string.open_url_confirm_open) { _, _ ->
                                openUrl(action.url)
                            }
                            .setNegativeButton(R.string.open_url_confirm_cancel) { _, _ ->
                                DiagLog.w(
                                    "keymap", "open_url_cancelled",
                                    mapOf(
                                        "scheme" to action.url.substringBefore(":", ""),
                                    ),
                                )
                            }
                            .create()
                        imeService.showDialog(dialog)
                    } else {
                        // 无确认面即丢弃（fail-closed），不直开皮肤绑定的链接。
                        DiagLog.w(
                            "keymap", "open_url_no_confirm_surface",
                            mapOf("scheme" to action.url.substringBefore(":", "")),
                        )
                    }
                }
            }

            // 刻意空操作（审计 E：none）：显式吞掉，不回退出厂行为。
            is KeyboardAction.ToggleFloatingAction -> {
                val on = !com.jobeen.hime.data.merge.MergeWiring.isFloatingOn(service)
                com.jobeen.hime.data.merge.MergeWiring.setFloatingOn(service, on)
                (service as? ImeInputMethodService)?.keyboardWindow?.view?.onFloatingToggled()
            }

            is KeyboardAction.ToggleSplitAction -> {
                val current = com.jobeen.hime.data.merge.MergeWiring.splitConfiguration(service).activation
                val next = if (current == com.jobeen.hime.skin.layout.SplitConfiguration.Activation.OFF) {
                    com.jobeen.hime.skin.layout.SplitConfiguration.Activation.ALWAYS
                } else {
                    com.jobeen.hime.skin.layout.SplitConfiguration.Activation.OFF
                }
                com.jobeen.hime.data.merge.MergeWiring.setSplitActivation(service, next)
                (service as? ImeInputMethodService)?.keyboardWindow?.view?.refreshColors()
            }

            is KeyboardAction.SetSkinStateAction -> {
                com.jobeen.hime.skin.runtime.SkinStateStore.apply(action.value)
                (service as? ImeInputMethodService)?.keyboardWindow?.view?.refreshColors()
            }

            is KeyboardAction.NoOpAction -> Unit

            // 瞬时上档（审计 E：shift）：直接分发无按下/抬起上下文，
            // 恒为空操作；真正语义只在按键面按下/抬起钩子实现。
            is KeyboardAction.MomentaryShiftAction -> Unit

            // 打开本应用设置（审计 E：settings）：与面板设置同款意图。
            is KeyboardAction.SettingsAction -> {
                service.startActivity(
                    android.content.Intent(
                        service, com.jobeen.hime.ui.MainActivity::class.java,
                    ).apply {
                        addFlags(
                            android.content.Intent.FLAG_ACTIVITY_NEW_TASK or
                                android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP or
                                android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP
                        )
                    },
                )
            }

            // 打开系统设置（审计 E：systemSettings）。
            is KeyboardAction.SystemSettingsAction -> {
                service.startActivity(
                    android.content.Intent(
                        android.provider.Settings.ACTION_SETTINGS,
                    ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }

            // 面板快捷入口（W19-6 panel 板 8 钮）：目标见 handlePanelShortcut。
            is KeyboardAction.PanelShortcutAction -> handlePanelShortcut(action.target)

            // 隐藏键盘（审计 E：dismissKeyboard）：窗口路径由
            // transformed 拦截；此处接应无窗口的直接分发路径。
            is KeyboardAction.HideKeyboardAction -> {
                service.requestHideSelf(0)
            }

            // 回主键盘／回上一键盘（审计 E：returnPrimary/Last）：
            // 经类型状态切换，窗口路径直通至此（transformed 不拦截）。
            is KeyboardAction.ReturnPrimaryAction -> {
                KeyboardStateManager.returnPrimaryKeyboard()
            }

            is KeyboardAction.ReturnLastAction -> {
                KeyboardStateManager.returnLastKeyboard()
            }

            // 剪贴板（审计 E：#cut/copy/paste/clearSystemPasteboard）：
            // 经输入连接（cut/copy/paste）或系统剪贴板（clear）。
            is KeyboardAction.ClipboardAction -> {
                if (action.kind == KeyboardAction.ClipboardAction.Kind.PASTE ||
                    action.kind == KeyboardAction.ClipboardAction.Kind.CLEAR
                ) {
                    val label = if (action.kind == KeyboardAction.ClipboardAction.Kind.PASTE) {
                        "将剪贴板内容粘贴到当前输入框？"
                    } else {
                        "清空系统剪贴板？"
                    }
                    confirmSkinAction(label) { performClipboardAction(action.kind) }
                } else {
                    performClipboardAction(action.kind)
                }
            }


            // 简繁切换（审计 E：#简繁切换）：翻转繁体偏好。
            is KeyboardAction.ToggleTraditionalAction -> {
                CandidateManager.setTraditionalChineseEnabled(
                    service,
                    !CandidateManager.isTraditionalChineseEnabled(service),
                )
            }

            // 内嵌输入切换（审计 E：#toggleEmbeddedInputMode）。
            is KeyboardAction.ToggleEmbeddedInputAction -> {
                CandidateManager.setInlineInputModeEnabled(
                    service,
                    !CandidateManager.isInlineInputModeEnabled(service),
                )
            }

            // RIME 部署／同步（WO52 3.1a 挂白名单，3.1b/3.1c 改走
            // :ime Service 跨进程链）：部署走 FabActions.deploy
            // （内经 RimeMaintenanceClient），同步走 librime
            // syncUserData（FabActions.syncUserData）；WebDAV 同步
            // 仍在 FAB 同步按钮上（FabActions.sync），不动。
            is KeyboardAction.RimeDeployAction -> {
                confirmSkinAction("开始部署？") {
                    com.jobeen.hime.ui.FabActions.deploy(service, appScope)
                }
            }
            is KeyboardAction.RimeSyncAction -> {
                confirmSkinAction("开始同步用户数据？") {
                    com.jobeen.hime.ui.FabActions.syncUserData(service, appScope)
                }
            }

            // 候选序号选择（审计 E：#次选/#三选）：窗口路径凭上一帧
            // 候选表解析；直接分发无候选表，丢弃（transformed 已拦截）。
            is KeyboardAction.SelectCandidateIndexAction -> Unit

            // 常用语／候选栏切换（审计 E：#showPhraseView /
            // #candidatesBarStateToggle）：窗口路径拦截；直接分发
            // 无窗口/面板句柄，丢弃。
            is KeyboardAction.ShowPhraseViewAction,
            is KeyboardAction.CandidatesBarToggleAction -> Unit

            else -> {}
        }
        com.jobeen.hime.skin.perf.PerfMonitor.noteStage(
            com.jobeen.hime.skin.perf.PerfMonitor.Event.KEY_DISPATCH, dispatchStart,
        )
    }

    /**
     * 组合动作分发（2026-11-16 N8）：与窗口路径共用
     * [CombineActionDispatcher]；延时续发走 appScope 挂起延时
     * （不睡线程），到期在主线程续分发。延时中换输入框（纪元
     * 推进）时门控丢弃余部，不向旧框分发。
     */
    private val combineDispatcher = CombineActionDispatcher(
        dispatch = { sub -> onKeyAction(sub) },
        schedule = { delayMs, block ->
            val capturedEpoch = inputKeyGate.capture()
            appScope.launch {
                delay(delayMs)
                if (inputKeyGate.check(capturedEpoch, "combine_delayed")
                    !is InputKeyGateResult.Allow
                ) {
                    return@launch
                }
                block()
            }
        },
    )

    private fun dispatchCombine(actions: List<KeyboardAction>) =
        combineDispatcher.dispatchCombine(actions)

    /**
     * 面板快捷入口（W19-6 panel 板）：各目标只接已有等价操作，
     * 不另发明机制。同步与检查更新走 appScope 后台跑、完成时
     * Toast 报结果；面板本身由按键的 CombineAction 收尾回主键盘。
     */
    private fun handlePanelShortcut(target: KeyboardAction.PanelShortcutTarget) {
        when (target) {
            KeyboardAction.PanelShortcutTarget.VIBRATION_SETTINGS -> {
                service.startActivity(
                    android.content.Intent(
                        service, com.jobeen.hime.ui.KeyboardSettingsActivity::class.java,
                    ).apply {
                        addFlags(
                            android.content.Intent.FLAG_ACTIVITY_NEW_TASK or
                                android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP or
                                android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP,
                        )
                    },
                )
            }
            KeyboardAction.PanelShortcutTarget.SYNC_DICTS -> {
                confirmSkinAction("开始同步词典？") {
                com.jobeen.hime.ui.FabActions.sync(
                    service,
                    appScope,
                    sessionProvider = {
                        com.jobeen.hime.engine.rime.daemon.RimeDaemon.createSession("panel-sync")
                    },
                    onNotConfigured = {
                        service.startActivity(
                            android.content.Intent(
                                service,
                                com.jobeen.hime.ui.UserDictActivity::class.java,
                            ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    },
                )
                }
            }
            KeyboardAction.PanelShortcutTarget.CHECK_UPDATE -> {
                // 与 AboutScreen 检查更新同口径：DEBUG 包不查（非 GitHub 渠道）。
                if (com.jobeen.hime.BuildConfig.DEBUG) {
                    com.jobeen.hime.base.util.ToastUtil.showToast(
                        service, service.getString(R.string.debug_update_unsupported),
                    )
                    return
                }
                appScope.launch {
                    when (val result = com.jobeen.hime.base.net.VersionChecker.check(
                        com.jobeen.hime.BuildConfig.VERSION_NAME,
                    )) {
                        is com.jobeen.hime.base.net.UpdateCheckResult.Available -> {
                            com.jobeen.hime.base.util.ToastUtil.showToast(
                                service, service.getString(R.string.update_available),
                            )
                            // D07：有 APK 直链时进关于页走应用内下载，不再跳浏览器；
                            // 发行版无 APK 资产时才退回打开 Release 页。
                            runCatching {
                                service.startActivity(
                                    if (result.apkUrl.isNotBlank() || result.pageUrl.isBlank()) { // pageUrl 为空不交给 ACTION_VIEW，落关于页
                                        android.content.Intent(
                                            service,
                                            com.jobeen.hime.ui.AboutActivity::class.java,
                                        )
                                    } else {
                                        android.content.Intent(
                                            android.content.Intent.ACTION_VIEW,
                                            android.net.Uri.parse(result.pageUrl),
                                        )
                                    }.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                                )
                            }
                        }
                        com.jobeen.hime.base.net.UpdateCheckResult.Latest -> {
                            com.jobeen.hime.base.util.ToastUtil.showToast(
                                service, service.getString(R.string.update_latest),
                            )
                        }
                        com.jobeen.hime.base.net.UpdateCheckResult.Failed -> {
                            com.jobeen.hime.base.util.ToastUtil.showToast(
                                service, service.getString(R.string.update_check_failed),
                            )
                        }
                    }
                }
            }
        }
    }

    /**
     * 起浏览器意图打开链接（open_url 确认后的唯一出口与无确认
     * 面时的回退出口共用）：失败只记异常类名，不记链接。
     */
    /** 皮肤绑定的敏感动作确认：无确认面即丢弃（fail-closed）。 */
    private fun confirmSkinAction(message: String, action: () -> Unit) {
        val imeService = service as? ImeInputMethodService
        if (imeService == null || imeService.keyboardWindow?.view?.windowToken == null) {
            DiagLog.w("keymap", "skin_action_no_confirm_surface", emptyMap())
            return
        }
        val dialog = android.app.AlertDialog.Builder(imeService)
            .setMessage(message)
            .setPositiveButton(R.string.open_url_confirm_open) { _, _ -> action() }
            .setNegativeButton(R.string.open_url_confirm_cancel, null)
            .create()
        imeService.showDialog(dialog)
    }

    private fun performClipboardAction(kind: KeyboardAction.ClipboardAction.Kind) {
        when (kind) {
            KeyboardAction.ClipboardAction.Kind.CUT ->
                service.currentInputConnection?.performContextMenuAction(android.R.id.cut)
            KeyboardAction.ClipboardAction.Kind.COPY ->
                service.currentInputConnection?.performContextMenuAction(android.R.id.copy)
            KeyboardAction.ClipboardAction.Kind.PASTE ->
                service.currentInputConnection?.performContextMenuAction(android.R.id.paste)
            KeyboardAction.ClipboardAction.Kind.CLEAR -> {
                val clipboard = service.getSystemService(
                    android.content.Context.CLIPBOARD_SERVICE,
                ) as? android.content.ClipboardManager
                if (clipboard != null) {
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                        clipboard.clearPrimaryClip()
                    } else {
                        clipboard.setPrimaryClip(
                            android.content.ClipData.newPlainText("", ""),
                        )
                    }
                }
            }
        }
    }

    private fun openUrl(url: String) {
        try {
            service.startActivity(
                android.content.Intent(
                    android.content.Intent.ACTION_VIEW,
                    android.net.Uri.parse(url),
                ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        } catch (ex: Exception) {
            DiagLog.w(
                "keymap", "open_url_failed",
                mapOf("error" to ex.javaClass.simpleName),
            )
        }
    }

    /**
     * 合并功能输入路径接线（CommitAction 专用，窄拦截）：
     * 门控关闭／密码字段／未命中触发一律回 commitOrPair 原样透传；
     * 助手命中才走异步网络（IO 线程）再经 commitOrPair 回填，
     * 网络失败或未配置回退原样提交，不吞输入、不编造结果。
         * 全程异常隔离，绝不拖垮输入进程。
     */
    private fun handleMergedCommit(text: String) {
        try {
            if (pairing.isPasswordField() || pairing.isNumberPasswordField()) {
                pairing.commitOrPair(text)
                return
            }
            // 门控长居过期补同步（D S4）：节流复检偏好，避免设置后键盘侧过期。
            runCatching { MergeWiring.refreshIfStale(service) }
            val decision = MergeWiring.inputPathDecision(
                text,
                aiEnabled = MergeFeatureGate.isEnabled(
                    MergeFeatureGate.Feature.AI_ASSISTANT,
                ),
                scriptEnabled = MergeFeatureGate.isEnabled(
                    MergeFeatureGate.Feature.SCRIPT_EXT,
                ),
            )
            when (decision.action) {
                InputPathRouter.RouteAction.ASSISTANT ->
                    assistant.runAssistantAsync(decision, text)
                InputPathRouter.RouteAction.SCRIPT -> {
                    val cmds = decision.payloadText.trim().split(SCRIPT_SPLIT_REGEX).map { it.trim() }.filter { it.isNotEmpty() }
                    val arg = cmds.getOrNull(1).orEmpty()
                    val outcome = runCatching { ScriptExecutor.runBuiltin(cmds, arg) }.getOrNull()
                    val out = outcome?.let { it.value?.takeIf { v -> it.code == com.jobeen.hime.data.merge.ScriptSandbox.Code.OK && v.isNotBlank() } }
                    pairing.commitOrPair(out ?: text)
                }
                InputPathRouter.RouteAction.PASS_THROUGH -> pairing.commitOrPair(text)
            }
        } catch (ex: Exception) {
            DiagLog.w(
                "keymap", "merged_commit_fallback",
                mapOf("error" to ex.javaClass.simpleName),
            )
            runCatching { pairing.commitOrPair(text) }
        }
    }

    /**
     * 符号成对提交（E09）：三开关（总／半角／全角）+ 右半边跳过。
     * 决策是纯函数（PairingPolicy.decide），本函数只负责读光标
     * 上下文与执行动作。密码框（含数字密码）一律原样提交。光标
     * 上下文只在成对可能生效时才读（密码框内不读光标前文本）。
     */
}

/**
 * 按键脚本启动会话快照（纯数据，可单测）：输入目标身份
 * [InputFieldKey]（包名／字段 id／输入类型／imeOptions，IMS 与
 * 引擎联想共用的字段口径）＋输入框纪元（SherpaSpeechClient 的
 * EditorEpoch 现值，换框／输入结束时推进）。两者任一变化即判
 * 会话已变：同框收起再打开身份与纪元皆不变，复检放行；换框
 * 或输入结束必推进纪元，过期分发被拦。无输入框时身份为空、
 * 纪元照常比对（纪元推进仍能拦住旧框结果）。
 */
internal data class ScriptRunSession(
    val field: InputFieldKey?,
    val epoch: Long,
) {
    companion object {
        fun capture(editorInfo: EditorInfo?, epoch: Long): ScriptRunSession =
            ScriptRunSession(InputFieldKey.of(editorInfo), epoch)

        /** 字段口径复检（纯逻辑，可单测）。 */
        fun isCurrent(
            captured: ScriptRunSession,
            field: InputFieldKey?,
            epoch: Long,
        ): Boolean = captured.field == field && captured.epoch == epoch

        /** 编辑器口径复检：先取字段身份，再走字段口径。 */
        fun isCurrent(
            captured: ScriptRunSession,
            editorInfo: EditorInfo?,
            epoch: Long,
        ): Boolean = isCurrent(captured, InputFieldKey.of(editorInfo), epoch)
    }
}

/** combine 在首个 delay 处的切分（纯函数，可单测）。 */
internal data class CombineSplit(
    /** delay 之前的子动作（同步分发）。 */
    val prefix: List<KeyboardAction>,
    /** 首个 delay 的毫秒数；无 delay 时为 null。 */
    val delayMs: Int?,
    /** delay 之后的子动作（延时后续分发）。 */
    val rest: List<KeyboardAction>,
)

/**
 * 组合动作分发器（G3-M1）：窗口路径与分发层共用同一实现，避免
 * 窗口层先展开 Combine 把 delay 语义丢掉。同步分发首个 delay
 * 之前的子动作；遇 delay 时余部经 [schedule] 延时续发（多 delay
 * 递归同理）；delay ≤ 0 或余部为空时不调度、直接续分发／返回。
 * 嵌套 Combine 递归展开，子动作逐个经 [dispatch]，窗口层拦截
 * （布局切换／返回／语音等）不被绕过（G3-m1）。
 */
internal class CombineActionDispatcher(
    private val dispatch: (KeyboardAction) -> Unit,
    private val schedule: (delayMs: Long, block: () -> Unit) -> Unit,
) {
    fun dispatchCombine(actions: List<KeyboardAction>) {
        val split = splitCombineAtDelay(actions)
        for (sub in split.prefix) {
            if (sub is KeyboardAction.CombineAction) {
                dispatchCombine(sub.actions)
            } else {
                dispatch(sub)
            }
        }
        val delayMs = split.delayMs ?: return
        if (split.rest.isEmpty()) return
        if (delayMs <= 0) {
            dispatchCombine(split.rest)
            return
        }
        schedule(delayMs.toLong()) { dispatchCombine(split.rest) }
    }
}

internal fun splitCombineAtDelay(actions: List<KeyboardAction>): CombineSplit {
    val index = actions.indexOfFirst { it is KeyboardAction.DelayAction }
    if (index < 0) return CombineSplit(actions, null, emptyList())
    val delayMs = (actions[index] as KeyboardAction.DelayAction).ms
    return CombineSplit(
        prefix = actions.subList(0, index),
        delayMs = delayMs,
        rest = actions.subList(index + 1, actions.size),
    )
}

