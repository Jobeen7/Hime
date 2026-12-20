package com.jobeen.hime.input.keyboard.window

import android.content.Context
import android.text.InputType
import android.view.inputmethod.EditorInfo
import androidx.core.content.edit
import com.jobeen.hime.R
import com.jobeen.hime.base.util.InputModeResolver
import com.jobeen.hime.base.util.appContext
import com.jobeen.hime.base.util.ToastUtil
import com.jobeen.hime.data.PunctuationMode
import com.jobeen.hime.data.keyboard.theme.BoundThemeOverrides
import com.jobeen.hime.data.manager.CandidateManager
import com.jobeen.hime.data.manager.KeyboardManager
import com.jobeen.hime.data.manager.SchemaManager
import com.jobeen.hime.data.manager.EngineDeployState
import com.jobeen.hime.data.manager.discoverSchemes
import com.jobeen.hime.data.merge.MergeWiring
import com.jobeen.hime.engine.EngineFactory
import com.jobeen.hime.engine.data.EngineMessage
import com.jobeen.hime.engine.rime.data.DataManager
import com.jobeen.hime.input.keyboard.impl.IKeyboard
import com.jobeen.hime.input.keyboard.impl.NumberKeyboard
import com.jobeen.hime.input.keyboard.impl.QwertyKeyboard
import com.jobeen.hime.input.keyboard.impl.T14Keyboard
import com.jobeen.hime.input.keyboard.impl.T15Keyboard
import com.jobeen.hime.input.keyboard.impl.T17Keyboard
import com.jobeen.hime.input.keyboard.impl.T18Keyboard
import com.jobeen.hime.input.keyboard.impl.T9Keyboard
import com.jobeen.hime.input.keyboard.key.KeyActionListener
import com.jobeen.hime.skin.compat.CustomLayoutStore
import com.jobeen.hime.skin.model.KeyboardTypes
import com.jobeen.hime.skin.runtime.LayoutTypeRouting
import com.jobeen.hime.base.util.appScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

object KeyboardStateManager {
    /**
     * UI 渲染回调，由上层 View/Window 层实现。
     * 回调直接把「键盘实例」交出去，由 View 负责把它挂到窗口上；
     * 键盘实例本身由 KeyboardStateManager 维护（注册表），但具体的创建（含主题色）
     * 通过 keyboardFactory 交给 View 层，从而不在这里持有颜色/创建 View 的逻辑。
     */
    interface Callback {
        fun onShowKeyboard(keyboard: IKeyboard)
        fun onHideKeyboard(keyboard: IKeyboard)
        fun onKeyboardChanged(keyboard: IKeyboard)
        fun onReturnKeyTypeChanged(returnKeyType: String) = Unit
    }

    var callback: Callback? = null

    // 注册表持强引用：键盘收起时 View 会从布局移除，若只剩弱引用，
    // 两次打开之间发生 GC 会导致取回 null、按键区空白且无法恢复。
    // 服务 onDestroy 时统一清空，避免 service 销毁后泄漏。
    private val keyboards: MutableMap<String, IKeyboard> = hashMapOf()
    private var keyboardFactory: ((String) -> IKeyboard)? = null
    private var currentKeyboardName: String? = null
    private var keyboardAttached = false
    /**
     * 场景强制键盘名（I-S1）：startInput 的数字／电话／密码直达分支
     * 置位——当前键盘是字段强制的（不被自创布局替换，B3 §3.3），
     * 收起重挂时按名重显，不再按陈旧类型翻回主键盘。非强制切换
     * （switchToResolvedWithType 目标与之不同）与文本字段接管时
     * 清除；onDetach 不清除（重挂判定要读它）。
     */
    private var forcedKeyboardName: String? = null
    private var schemas: List<EngineMessage.Schema> = emptyList()
    private var currentSchema: EngineMessage.Schema? = null

    /**
     * 当前方案推进（2026-10-29 item-1 C）：赋值后同步给输入统计
     * 的方案分桶；全部 currentSchema 赋值点皆经此处，不直接赋值。
     */
    private fun updateCurrentSchema(schema: EngineMessage.Schema?) {
        currentSchema = schema
        com.jobeen.hime.input.stats.InputStats.setScheme(schema?.id.orEmpty())
        // 诊断“最后已知状态”（审计第 2 项）：切方案时把最后已知方案
        // id 写进 prefs；schema 为空时不写（保留上次已知值）。写盘走
        // apply() 异步（见 persistDiagLastKnownSchema），不阻塞切换。
        // appContext 在参数求值时抛错（JVM 单测无 Application 时
        // IllegalStateException），函数内的 runCatching 只盖写盘、
        // 盖不住参数求值，故整句在调用方包 runCatching。
        runCatching { persistDiagLastKnownSchema(appContext, schema?.id) }
    }
    private var defaultKeyboardName = QwertyKeyboard.NAME

    // 打字状态：由 Status 消息驱动（RimeEngine 不参与）
    private var isComposing = false

    /** 当前引擎是否处于组字中（剪贴板搜索的退格分流要据此决定归属）。 */
    val isComposingNow: Boolean get() = isComposing

    /** 当前键盘的运行时名（如 "T9"）；null = 尚未确立（首挂前）。 */
    val currentKeyboard: String? get() = currentKeyboardName
    private var lastEditorInfo: EditorInfo? = null
    private var lastInputEmpty = true
    // 上次实际应用到键盘的回车键入参，用于避免无变化时的重复刷新
    private var lastAppliedReturnKey: ReturnKeyRefreshKey? = null

    var keyActionListener: KeyActionListener = KeyActionListener.Empty
        set(value) {
            field = value
            for (kb in keyboards.values) kb.keyActionListener = value
        }

    // ---- 多主槽一期：键盘类型状态（状态支持，不含动作接线） ----
    // currentKeyboardType 是“当前键盘所属类型”，与 currentKeyboardName
    // （运行时名，如 custom:<布局 id>）并行存在：同一运行时名可被
    // 多类型共享（如两类型绑定同一布局），类型才是切换与去重的
    // 语义单位。类型切换只改本状态与键盘实例，不碰方案与引擎。
    private val typeState = KeyboardTypeState()

    /** 当前键盘类型；null = 尚未确立（首挂前）。 */
    val currentKeyboardType: String? get() = typeState.current

    /** 当前类型所归属的皮肤 id（换肤复位判定用；null = 无皮肤/未确立）。 */
    private var lastTypeSkinId: String? = null

    // ---- 按方案记忆键盘（§3.1-20）：方案 id → 键盘运行时名 ----
    // 只记偏离方案默认的主键盘（中英主类型）；回到方案默认时忘掉。
    // 恢复优先级见 resolveSchemeKeyboardTarget（主题显式选择 >
    // 按方案记忆 > 全局记忆 > 默认）。开关默认开，入口在键盘设置
    // 行为分类（KeyboardSettingsScreen）。
    private const val KEY_SCHEME_KEYBOARD_MEMORY_ENABLED = "scheme_keyboard_memory_enabled"
    private const val KEY_SCHEME_KEYBOARD_PREFIX = "scheme_keyboard."
    /**
     * 诊断“最后已知状态”键（审计第 2 项）：切方案／切键盘时写进
     * keyboard_settings（与 KeyboardManager 偏好同文件）；导出快照节
     * （工人 A）读此三键，从未写过时读不到、导出写“未知”。键名已与
     * 导出侧定死，不得擅自改名。只记 id／名，不记用户数据。
     */
    const val KEY_DIAG_LAST_SCHEMA_ID = "diag_last_schema_id"
    const val KEY_DIAG_LAST_KEYBOARD_NAME = "diag_last_keyboard_name"
    const val KEY_DIAG_LAST_KEYBOARD_TYPE = "diag_last_keyboard_type"
    /** 类型落盘键（进程重建首挂恢复；临时类型不写）。 */
    const val KEY_PERSISTED_KEYBOARD_TYPE = "persisted_keyboard_type"
    private val schemeKeyboardMemory: MutableMap<String, String> = hashMapOf()

    /** 内置主键盘名（可用性校验：内置名恒可建，见 createKeyboard 回退链）。 */
    private val builtinMainKeyboardIds: Set<String> = setOf(
        QwertyKeyboard.NAME,
        T9Keyboard.NAME,
        T14Keyboard.NAME,
        T15Keyboard.NAME,
        T17Keyboard.NAME,
        T18Keyboard.NAME,
    )

    /** 按方案记忆开关（默认开）。 */
    fun isSchemeKeyboardMemoryEnabled(): Boolean = runCatching {
        appContext.getSharedPreferences(KeyboardManager.PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_SCHEME_KEYBOARD_MEMORY_ENABLED, true)
    }.getOrDefault(true)

    fun setSchemeKeyboardMemoryEnabled(enabled: Boolean) {
        runCatching {
            appContext.getSharedPreferences(KeyboardManager.PREFS_NAME, Context.MODE_PRIVATE).edit {
                putBoolean(KEY_SCHEME_KEYBOARD_MEMORY_ENABLED, enabled)
            }
        }
    }

    /** 诊断快照读口（导出侧用；从未写过返回 null，导出写“未知”）。 */
    fun lastKnownSchemaId(): String? = readDiagLastKnownSchemaId(appContext)
    fun lastKnownKeyboardName(): String? = readDiagLastKnownKeyboardName(appContext)
    fun lastKnownKeyboardType(): String? = readDiagLastKnownKeyboardType(appContext)

    /** 本方案记过的键盘 id（内存缓存读穿 SharedPreferences）；无记忆/开关关时返回 null。 */
    fun rememberedKeyboardId(schemeId: String?): String? {
        if (schemeId.isNullOrBlank() || !isSchemeKeyboardMemoryEnabled()) return null
        schemeKeyboardMemory[schemeId]?.let { return it }
        val stored = runCatching {
            appContext.getSharedPreferences(KeyboardManager.PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_SCHEME_KEYBOARD_PREFIX + schemeId, null)
        }.getOrNull() ?: return null
        schemeKeyboardMemory[schemeId] = stored
        return stored
    }

    /** 记忆键盘的可用名集合：内置主键盘名 + 现存自创布局名（custom:<id>）。 */
    private fun availableKeyboardIds(): Set<String> =
        builtinMainKeyboardIds + runCatching {
            CustomLayoutStore.listIds(appContext)
        }.getOrDefault(emptyList()).map { LayoutTypeRouting.nameFor(it) }

    /** 本方案记过且仍可用的键盘名；无记忆/不可用时返回 null。内置名恒可用，免读盘。 */
    private fun rememberedKeyboardUsableNow(schemeId: String?): String? {
        val remembered = rememberedKeyboardId(schemeId) ?: return null
        if (remembered in builtinMainKeyboardIds) return remembered
        return remembered.takeIf { isRememberedKeyboardUsable(it, availableKeyboardIds()) }
    }

    private fun rememberKeyboardForScheme(schemeId: String, keyboardId: String) {
        schemeKeyboardMemory[schemeId] = keyboardId
        runCatching {
            appContext.getSharedPreferences(KeyboardManager.PREFS_NAME, Context.MODE_PRIVATE).edit {
                putString(KEY_SCHEME_KEYBOARD_PREFIX + schemeId, keyboardId)
            }
        }
    }

    private fun forgetKeyboardForScheme(schemeId: String) {
        schemeKeyboardMemory.remove(schemeId)
        runCatching {
            appContext.getSharedPreferences(KeyboardManager.PREFS_NAME, Context.MODE_PRIVATE).edit {
                remove(KEY_SCHEME_KEYBOARD_PREFIX + schemeId)
            }
        }
    }

    /**
     * 对当前方案应用一次记/忘决策（调用方已确认是用户切键盘动作，
     * 见 schemeKeyboardMemoryAction 的口径）。
     */
    private fun applySchemeKeyboardMemory(keyboardName: String, keyboardType: String?, isForcedField: Boolean) {
        val schemeId = currentSchema?.id ?: return
        val schemeLayout = currentSchema?.layout ?: defaultKeyboardName
        val explicitName = KeyboardManager.Keyboard.getEffectiveCustomLayoutId(appContext)
            .takeIf { it.isNotBlank() }
            ?.let { LayoutTypeRouting.nameFor(it) }
        when (val action = schemeKeyboardMemoryAction(
            keyboardName = keyboardName,
            keyboardType = keyboardType,
            schemeId = schemeId,
            schemeLayout = schemeLayout,
            explicitKeyboardId = explicitName,
            isForcedField = isForcedField,
            memoryEnabled = isSchemeKeyboardMemoryEnabled(),
        )) {
            is SchemeKeyboardMemoryAction.Remember -> rememberKeyboardForScheme(schemeId, action.keyboardId)
            SchemeKeyboardMemoryAction.Forget -> forgetKeyboardForScheme(schemeId)
            SchemeKeyboardMemoryAction.None -> Unit
        }
    }

    /**
     * 板提交后自动返回（审计 G，对端 returnLastKeyboard 口径）：
     * 优先回上一类型（进板前的主键盘通常即上一类型），上一
     * 类型缺失或与当前相同时退主类型，再缺失时退旧 resume
     * 路径（按方案布局切主键盘）。显式返回键不走本函数，
     * 仍走 resume()（旧行为：按方案布局回主键盘）。
     */
    fun returnFromBoardAfterCommit() {
        val last = typeState.last
        if (last != null && last != typeState.current) {
            switchKeyboardType(last)
            return
        }
        val primary = typeState.primary
        if (primary != null && primary != typeState.current) {
            switchKeyboardType(primary)
            return
        }
        resume()
    }

    /**
     * 按类型切换键盘（多主槽一期唯一的类型切换入口；中英键、
     * returnPrimary/returnLast 皆经此函数，不直接
     * 调 switchToResolved）。目标经类型解析（含内置回退，永不
     * 空白）；factory 未注入致建键盘失败时类型状态不动，View
     * 建好后 onAttach 首挂分支会重走本函数。
     */
    /**
     * 主题绑定布局的运行时名（绑定覆盖层有值才有）：带布局的
     * 主题包（整套包导入/外部皮肤转换）激活后，主键盘面即绑定
     * 布局。只认绑定覆盖，不认用户自创布局显式选择——后者既有
     * 口径是类型切换回出厂主键盘（见 switchTo 注释）。
     */
    private fun boundLayoutName(): String? =
        BoundThemeOverrides.layoutId(appContext)
            ?.takeIf { it.isNotBlank() }
            ?.let { LayoutTypeRouting.nameFor(it) }

    fun switchKeyboardType(type: String) {
        // 场景强制字段的判定要在切换前取：漏斗入口会清 forcedKeyboardName
        // （切走即不再是强制键盘），切换后再读恒为 null。
        val wasForcedField = forcedKeyboardName != null
        val beforeType = typeState.current
        // 主题绑定布局即拼音主键盘面：类型切换/首挂/回主键盘都
        // 落绑定布局，不再翻回出厂键盘（此前只有 switchTo(方案
        // 布局名) 一路认绑定，重挂与类型切换把皮肤布局翻掉，
        // 只剩配色生效）。英文类型仍走内置（绑定只绑主面）。
        val target = if (type == KeyboardTypes.PINYIN) {
            boundLayoutName() ?: LayoutTypeRouting.resolveTypeTarget(
                type,
                currentSchema?.layout ?: defaultKeyboardName,
            )
        } else {
            LayoutTypeRouting.resolveTypeTarget(
                type,
                currentSchema?.layout ?: defaultKeyboardName,
            )
        }
        switchToResolvedWithType(target, type)
        // 用户切类型且类型确实变了：按方案记下偏离方案默认的主键盘，
        // 回到方案默认时清掉记忆（§3.1-20）。类型没变（去重早返、
        // 首挂确立等）不记；场景强制字段不记不忘。
        if (typeState.current != beforeType && currentKeyboardName == target) {
            applySchemeKeyboardMemory(target, type, wasForcedField)
        }
    }

    /**
     * 回到主键盘（状态支持；无新动作类型，接线轮由按键调用
     * 本函数）。主类型未确立时为空操作。
     */
    fun returnPrimaryKeyboard() {
        val primary = typeState.primary ?: return
        if (primary != typeState.current) switchKeyboardType(primary)
    }

    /**
     * 回到上一键盘（状态支持；无新动作类型）。切换后 last 与
     * current 对调，故连续调用即在两者间往返。上一类型未确
     * 立时为空操作。
     */
    fun returnLastKeyboard() {
        val last = typeState.last ?: return
        if (last != typeState.current) switchKeyboardType(last)
    }

    /** 中英切换目标（状态支持；接线轮由中英键调用本函数再切类型）。 */
    fun toggleMainTypeTarget(): String = typeState.toggleMainTarget()

    /** 服务销毁时调用：释放注册表与回调，避免持有已销毁的 View/Context */
    fun onDestroy() {
        keyboards.clear()
        callback = null
        currentKeyboardName = null
        forcedKeyboardName = null
        keyboardAttached = false
        typeState.reset()
        schemeKeyboardMemory.clear()
        lastTypeSkinId = null
        // factory 闭包持有 View、lastEditorInfo 持有输入框信息、keyActionListener 链条持有 View，
        // 服务销毁后不再需要，全部释放避免小泄漏
        keyboardFactory = null
        lastEditorInfo = null
        keyActionListener = KeyActionListener.Empty
    }

    fun setKeyboardFactory(factory: (String) -> IKeyboard) {
        keyboardFactory = factory
    }

    fun getSchemas(): List<EngineMessage.Schema> = schemas
    fun getCurrentSchema(): EngineMessage.Schema? = currentSchema

    /** 当前回车键类型文本（重点候选 8-8 动态文字供给）：取最近一次
     * 编辑框信息的 imeOptions 动作；无信息时为 ENTER。 */
    fun currentReturnKeyType(): String {
        val info = lastEditorInfo ?: return "ENTER"
        return ReturnKeyTypeText.fromImeAction(info.imeOptions and EditorInfo.IME_MASK_ACTION)
    }
    fun get(name: String): IKeyboard? = keyboards[name]

    fun onAttach() {
        if (schemas.isEmpty()) refreshSchemas()
        if (currentKeyboardName == null) {
            // 首挂：先确立类型再按类型切（旧路径首挂按方案布局名
            // 切；类型路径在无表皮肤上经 pinyin 旧绑定回落到同一
            // 目标，内置行为不变）。类型来源：已确立的沿用 → 本
            // 皮肤存过的恢复 → 按输入模式初始（中文 pinyin、英文
            // alphabetic）。factory 未注入时 switchKeyboardType
            // 不提交类型，View 建好后再次 onAttach 会重走本分支。
            // 皮肤 v3 死壳删除后快照恒为 null，无存过的皮肤隔离类型。
            val stored: String? = runCatching {
                appContext.getSharedPreferences(
                    KeyboardManager.PREFS_NAME, Context.MODE_PRIVATE,
                ).getString(KEY_PERSISTED_KEYBOARD_TYPE, null)
            }.getOrNull()
            // 偏好与 Rime ascii_mode 极性相反（见 asciiModeFromPreference）：
            // 偏好 true＝中文，Rime ascii_mode true＝英文；出错默认中文。
            val asciiMode = runCatching {
                asciiModeFromPreference(CandidateManager.isAsciiModeEnabled(appContext))
            }.getOrDefault(false)
            // 按方案记忆（§3.1-20）：无存活主类型时，首挂先恢复本方案
            // 记过的键盘（名＋类型），不走初始类型；有存活主类型时
            // 沿用它（见下 resolveFirstAttachRaw）。记忆须带回类型：
            // 只按名切不改类型，下次重挂对账会把恢复的键盘翻回。
            if (typeState.current !in KeyboardTypes.MAIN) {
                val usableRemembered = rememberedKeyboardUsableNow(currentSchema?.id)
                val rememberedType = usableRemembered?.let { LayoutTypeRouting.typeForLayoutName(it) }
                if (usableRemembered != null && rememberedType != null) {
                    typeState.establish(rememberedType)
                    lastTypeSkinId = null
                    persistType(rememberedType)
                    switchToResolvedWithType(usableRemembered, rememberedType)
                    return
                }
            }
            // 首挂恢复只认主类型：进程重建时存过的工具类型
            // （如收起前停在符号/表情板上留下的 symbolic/emojis）
            // 不得成为首挂键盘，须回落按输入模式的初始主类型；
            // 同进程内 currentName 被清空后重走首挂时，存活的
            // 非主类型（如之前点 123 留下的 numeric）同口径过滤；
            // 换肤分支的存过类型恢复不受此限（见下方的换肤复位）。
            val rawType = resolveFirstAttachRaw(typeState.current, stored, asciiMode)
            // 首挂同样对账（进程重建时存过的类型也可能是上个方案留下的）；
            // 方案布局未知时 typeForLayoutName 为空，对账不动原值。
            val type = reconcileOpenType(
                currentSchema?.layout?.let {
                    LayoutTypeRouting.typeForLayoutName(it)
                },
                rawType,
                asciiMode,
            ) ?: rawType
            typeState.establish(type)
            lastTypeSkinId = null
            // 首挂确立亦写持久化：switchKeyboardType 内仅在类型
            // 实际变化时写盘，而 establish 后的切换是同值切换、
            // 不写盘；此处补写，使进程重启后仍恢复本皮肤类型。
            persistType(type)
            switchKeyboardType(type)
            return
        }
        if (keyboardAttached) return
        // 换肤复位（类型状态按皮肤隔离）：快照皮肤已变时，本皮肤
        // 存过的类型恢复、无存过类型时回初始类型；皮肤未变时
        // 不动类型，走下方的重挂决策。皮肤 id 为空（无皮肤生
        // 效）时亦不动类型（类型解析本身已按无表回退）。
        // 重挂时若当前方案布局已变（键盘收起期间切了方案），不直接
        // 复现旧键盘实例，改走切换同步布局与空格键文案。
        // round-1 空白修复的类型化推广（先解析再比较原则不变）：
        // 有类型时按类型解析目标名比较——当前键盘名可能是
        // custom:<布局 id>，而方案布局名是 T9，未解析直接比较
        // 恒不等，必走切换并撞上去重早返，视图不挂回；无类型
        // （旧路径）时沿用旧按名解析比较，内置行为不变。
        val targetLayout = currentSchema?.layout ?: defaultKeyboardName
        // 打开对账：切方案只切布局不动类型，留存主类型可能是上个
        // 方案留下的陈旧类型（打开即 26 键＋万象九键之类）；ascii
        // 开着是主动英文，保留；否则以方案为准回主类型。工具板、
        // 自定义类型与未知方案布局不动；切换后写盘，下次打开即正。
        // 偏好与 Rime ascii_mode 极性相反（见 asciiModeFromPreference）。
        val reconciledType = reconcileOpenType(
            LayoutTypeRouting.typeForLayoutName(targetLayout),
            typeState.current,
            runCatching {
                asciiModeFromPreference(CandidateManager.isAsciiModeEnabled(appContext))
            }.getOrDefault(false),
            // 按方案记忆：当前类型就是本方案记过的键盘类型时不翻回——
            // 恢复的记忆不得在重挂对账时被方案默认覆盖。
            rememberedKeyboardUsableNow(currentSchema?.id)
                ?.let { LayoutTypeRouting.typeForLayoutName(it) },
        )
        if (reconciledType != null && reconciledType != typeState.current) {
            switchKeyboardType(reconciledType)
            return
        }
        // 场景强制键盘优先重显（I-S1）：当前名仍是 startInput 记下
        // 的强制键盘时不走类型解析（密码框＋自定义 alphabetic 绑定
        // 时类型解析目标是自创布局，会把 Qwerty 切走）；其余走
        // decideReattach（非主类型重显、主类型按类型切）。
        // currentKeyboardName 在本函数上文已判空返回（:199 行），
        // 此处取局部量后判空再用；空时直接返回（无可重挂的键盘）。
        val currentName = currentKeyboardName ?: return
        val reattachAction =
            if (isForcedKeyboardReshow(forcedKeyboardName, currentName)) {
                ReattachAction.Reshow
            } else {
                decideReattach(
                    currentName, typeState.current, targetLayout,
                    rememberedKeyboardUsableNow(currentSchema?.id),
                    boundLayoutName(),
                )
            }
        when (val action = reattachAction) {
            is ReattachAction.SwitchType -> switchKeyboardType(action.type)
            is ReattachAction.SwitchName -> switchTo(action.name)
            ReattachAction.Reshow -> {
                currentKeyboardName?.let { name ->
                    keyboards[name]?.let { kb ->
                        kb.onAttach()
                        // 同布局重挂此前直接重显缓存键盘、不走 switchTo：重显时
                        // 也刷一次空格文案（皮肤文案优先，无文案时回落方案名；
                        // Emoji/Symbol 的 updateSpaceKeyText 为空实现，此调用无影响）。
                        kb.updateSpaceKeyText(spaceFallbackText())
                        callback?.onShowKeyboard(kb)
                    }
                }
                keyboardAttached = true
            }
        }
    }

    fun onDetach() {
        if (!keyboardAttached) return
        currentKeyboardName?.let { name ->
            keyboards[name]?.let { kb ->
                if (keyboardAttached) kb.onDetach()
                callback?.onHideKeyboard(kb)
            }
        }
        keyboardAttached = false
        // 临时类型收起复位：temp_pinyin 不跨收起存活，回到主类型
        // （无主类型时按输入模式初始类型）；下次附着不再回到临时板。
        // 偏好与 Rime ascii_mode 极性相反（见 asciiModeFromPreference）。
        val asciiMode = runCatching {
            asciiModeFromPreference(CandidateManager.isAsciiModeEnabled(appContext))
        }.getOrDefault(false)
        typeState.clearTemp(typeState.primary ?: typeState.initialType(asciiMode))
    }

    fun onConfigChanged(key: String) {
        if (key == SchemaManager.KEY_ENABLED_IDS) refreshSchemas()
    }

    /**
     * 方案默认面解析（补缺批：布局按方案自动选面）：方案布局为
     * 出厂面时，若有同名自创布局（方案 ID 优先、显示名次之）
     * 则选它；显式 custom: 布局与无同名时原样返回。
     */
    private fun schemaLayoutName(schema: EngineMessage.Schema?): String {
        val base = schema?.layout?.ifEmpty { QwertyKeyboard.NAME }
            ?: defaultKeyboardName
        if (schema == null || base.startsWith(LayoutTypeRouting.PREFIX)) {
            return base
        }
        val available = runCatching { CustomLayoutStore.listIds(appContext) }
            .getOrDefault(emptyList())
        val picked = com.jobeen.hime.skin.runtime.SchemaLayoutSelector
            .select(schema.id, schema.name, available)
        return picked?.let { LayoutTypeRouting.nameFor(it) } ?: base
    }

    fun rotateSchema(): String {
        // 部署进行中：只读当前方案，不推进、不切布局、不碰引擎，并
        // 提示忙碌（此前静默返回，点选后键盘无任何变化、用户无法得
        // 知切换被挡下）；部署结束后由 Depoly.Finish 刷新接管。
        if (EngineDeployState.isRunning()) {
            ToastUtil.showToast(appContext.getString(R.string.fab_deploy_busy))
            return currentSchema?.id.orEmpty()
        }
        if (schemas.size <= 1) {
            ToastUtil.showToast(appContext.getString(R.string.schema_no_other_enabled))
            return currentSchema?.id.orEmpty()
        }
        val index = schemas.indexOf(currentSchema)
        updateCurrentSchema(if (index >= 0) schemas[(index + 1) % schemas.size] else schemas.first())
        syncChineseModeOnSchemeSwitch()
        switchTo(schemaLayoutName(currentSchema), explicitSchemeSwitch = true)
        return currentSchema?.id.orEmpty()
    }

    fun selectSchema(schemaId: String): String {
        // 部署进行中：不选、不切布局、不碰引擎，返回当前方案 id，并
        // 提示忙碌（与 rotateSchema 同口径，避免静默无反应）。
        if (EngineDeployState.isRunning()) {
            ToastUtil.showToast(appContext.getString(R.string.fab_deploy_busy))
            return currentSchema?.id.orEmpty()
        }
        val schema = schemas.find { it.id == schemaId } ?: return ""
        if (currentSchema?.id == schemaId) return schemaId
        updateCurrentSchema(schema)
        EngineFactory.current()?.selectSchema(schema.id)
        syncChineseModeOnSchemeSwitch()
        switchTo(schemaLayoutName(schema), explicitSchemeSwitch = true)
        return schema.id
    }

    /**
     * 切方案同步中文模式（中英同步）：方案是中文输入方案，
     * 落方案布局面时偏好须回中文，否则引擎 ascii_mode 停英文、
     * 面与模式不一致且重挂对账翻回英文面。偏好极性见
     * asciiModeFromPreference（true=中文）。
     */
    private fun syncChineseModeOnSchemeSwitch() {
        runCatching {
            com.jobeen.hime.data.manager.CandidateManager
                .setAsciiModeEnabled(appContext, true)
        }
    }

    // 部署完成的方案刷新只剩 handleEngineMessage 一条触发通道（清点
    // Q9 已删 MessageHandler 的双通道透传），其余调用方（onAttach /
    // onConfigChanged）都是用户节奏、不突发：在飞时直接跳过即可，
    // 不再养单飞＋尾随重跑的合并装置。但“直接跳过”会吃掉两条部署期
    // 刷新：部署中早退的、部署中被单飞丢弃的（尤其 Finish 刷新撞上在
    // 飞的早退刷新时），且失败部署根本没有 Finish 可重触发。补救只记
    // 一个待补齐标志，不排队、不重试链：部署标志由真变假（成功与失败
    // 的收尾都会复位）或在飞收尾时（部署恰在早退检查后复位），补齐一次；
    // 补齐跑本身持有单飞权，不会被单飞再次吃掉；补齐撞上在飞刷新时不
    // 消费标志，留待在飞收尾重试。无标志时部署结束不刷，attach 不多跑。
    private val refreshPolicy = DeployRefreshPolicy()
    private val deployWatcherStarted = java.util.concurrent.atomic.AtomicBoolean(false)

    /**
     * 方案刷新：重读启用列表与磁盘方案表，部署结束时回第一个方案。
     * [resetType] 只在部署结束的刷新里为 true——此时与切框路径一致，
     * 方案回第一个的同时类型也复位到首个方案的布局类型（WO30 §4）；
     * attach／改启用列表的刷新不补类型，沿用已确立的类型。
     */
    fun refreshSchemas(resetType: Boolean = false) {
        ensureDeployWatcher()
        if (!refreshPolicy.tryStart(isDeploying = EngineDeployState.isRunning())) return
        appScope.launch {
            try {
                refreshSchemasOnce(resetType)
            } finally {
                refreshPolicy.release()
                tryAlignRefresh()
            }
        }
    }

    /** 有待补齐标志且部署已结束时补齐一次；无标志、部署中或撞单飞时不刷。 */
    private fun tryAlignRefresh() {
        if (!refreshPolicy.tryStartAlignment(isDeploying = EngineDeployState.isRunning())) return
        appScope.launch {
            try {
                // 补齐跑本身就是部署结束的刷新，补类型复位（WO30 §4）。
                refreshSchemasOnce(resetType = true)
            } finally {
                refreshPolicy.release()
                tryAlignRefresh()
            }
        }
    }

    /** 部署结束的唯一观察点：只在真变假时触发补齐判定，平时不刷。 */
    private fun ensureDeployWatcher() {
        if (!deployWatcherStarted.compareAndSet(false, true)) return
        appScope.launch {
            var wasRunning = EngineDeployState.isRunning()
            EngineDeployState.running.collect { running ->
                val deployEnded = wasRunning && !running
                wasRunning = running
                if (deployEnded) tryAlignRefresh()
            }
        }
    }

    private suspend fun refreshSchemasOnce(resetType: Boolean = false) {
            val prefs = appContext.getSharedPreferences(SchemaManager.PREFS_NAME, Context.MODE_PRIVATE)
            val schemaIds = prefs.getString(SchemaManager.KEY_ENABLED_IDS, "")?.split(",")
                ?.filter { it.isNotBlank() } ?: emptyList()
            // 方案表一律读盘（当前目录＋共享目录，与方案页同口径），
            // 不读引擎实时表：部署进行中引擎表不可信。读盘走 IO（本
            // 函数跑在 MainScope 上，旧引擎表读取是内存操作才可直调）。
            val disk = withContext(Dispatchers.IO) {
                discoverSchemes(DataManager.userDataDir, DataManager.sharedDataDir)
            }
            val byId = disk.associateBy { it.id }
            schemas = schemaIds.mapNotNull { id ->
                byId[id]?.let {
                    EngineMessage.Schema(it.id, it.name, it.layout, it.punctuation, it.kind)
                }
            }
            // 部署进行中：只更新方案表，不选方案、不切布局、不碰引擎，
            // 但记待补齐标志——部署结束/失败后由观察点或在飞收尾补齐一次。
            if (EngineDeployState.isRunning()) {
                refreshPolicy.markPending()
                return
            }
            // 输入启动方案落点（与 selectSchema 同一引擎落点）：仅当用户已显式
            // 设置方案偏好且 resolve 结果在已装 schemas 内才应用；未设置或
            // 未安装均回退既有首项，不盲目切换。真机 schemasList 仍需核对，
            // 此处以磁盘已装列表（schemas）为校验池，不声称设备匹配已验。
            val startupId = runCatching {
                MergeWiring.schemeStartupTarget(
                    appContext,
                    schemas.map { it.id },
                    schemas.firstOrNull()?.id,
                )
            }.getOrNull() ?: schemas.firstOrNull()?.id
            updateCurrentSchema(schemas.find { it.id == startupId } ?: schemas.firstOrNull())
            currentSchema?.id?.let { EngineFactory.current()?.selectSchema(it) }
            // 部署结束复位与切框路径一致（WO30 §4）：只在部署结束
            // 的刷新里补类型复位——resetToFirstSchema 与 startInput
            // 的切框复位走同一 decideWindowReset，方案已是第一个
            // 时只复位粘住的类型；attach／改启用列表的刷新不补。
            if (resetType) resetToFirstSchema()

            // 只有在已经挂载到窗口时才切换键盘布局，避免在 factory 尚未注入、
            if (keyboardAttached) {
                switchTo(currentSchema?.layout ?: defaultKeyboardName)
            }
            // 完整刷新跑完：UI 已按最新磁盘对齐，待补齐标志不再欠账。
            refreshPolicy.markAligned()
    }

    private fun create(name: String): IKeyboard? {
        // 已创建过的实例直接复用，不依赖 factory：factory 在服务销毁时清掉，
        // 但注册表里的实例仍可切换；此前先查 factory 再查注册表，
        // 切已存在键盘也会在 factory 清掉后崩溃。
        keyboards[name]?.let { return it }
        // factory 尚未注入（View 未构造，如引擎先报 Schema 消息）时不崩溃：
        // 本次创建顺延——View 构造时设 factory，随后 onAttach 在
        // currentKeyboardName 为空时重新 switchTo，届时再建。
        // （用户 2026-10-28 诊断包 10:51:10 启动崩溃即此竞态。）
        val factory = keyboardFactory ?: return null
        val keyboard = factory(name)
        keyboards[name] = keyboard
        return keyboard
    }

    // 去重键（多主槽一期）：（运行时名，类型，方案）——名必须
    // 留在键内，否则换肤后同类型同方案会把新目标名吞掉（名由
    // 类型解析得出，皮肤一换名即变）；类型必须在键内，否则两
    // 类型共享同一运行时名时切类型会被旧（名，方案）键早退。
    private var lastSwitchKey: Triple<String, String?, String?>? = null

    /**
     * 切换到目标键盘。目标先经自创布局的主键盘位解析（皮肤 v3
     * B3 §3.3）：生效皮肤绑定了有效自创布局时，主键盘名改指
     * `custom:<layoutId>`；场景/工具键盘名原样。startInput 的
     * 场景强制目标走 [switchToResolved] 直达，不经此解析。
     * 横屏分支（2026-10-27 矩阵扩展）：竖屏绑定不存在但横屏
     * 绑定存在且当前为横屏时，主键盘名改指横屏绑定——旋转
     * 重建经 rebuild → switchTo(当前名) 走同一分支，横竖切换
     * 自动往返（竖屏回内置布局，横屏进横屏专属布局）。
     */
    fun switchTo(name: String, explicitSchemeSwitch: Boolean = false) {
        // F06：主键盘位请求（方案布局名或默认键盘名）且用户在布局
        // 编辑器里“设为当前布局”时，改指该自创布局（`custom:<id>`），
        // 下次进键盘即生效；文件被删／损坏时 buildCustomKeyboard 走
        // 既有回退链（记 ERROR 回方案默认），不空白。类型切换
        // （switchKeyboardType）仍走内置类型解析——中／EN 键切回
        // 出厂主键盘是既有行为，全量类型路由归 F10 的皮肤绑定层。
        val main = currentSchema?.layout ?: defaultKeyboardName
        if (name != main) {
            // 布局板直切自创布局：记为本方案的键盘（类型切换记不住
            // custom: 名；显式“设为当前布局”除外，显式层已恢复它）。
            // 场景强制键盘（数字／密码）不经 switchTo，不受影响；
            // 强制字段内点布局键亦不记（非文本输入框不干预）。
            // 只在确实切过去后记：factory 未注入致建键盘失败时不记。
            val recordCustom = LayoutTypeRouting.layoutIdOf(name) != null && forcedKeyboardName == null
            switchToResolved(LayoutTypeRouting.resolveSwitchTarget(name, main))
            if (recordCustom && currentKeyboardName == name) {
                applySchemeKeyboardMemory(name, KeyboardTypes.ALPHABETIC, isForcedField = false)
            }
            return
        }
        // 主键盘位请求：恢复优先级（§3.1-20）——主题显式选择 >
        // 按方案记忆 > 全局记忆 > 默认；显式层即 F06 改指。
        val explicitName = KeyboardManager.Keyboard.getEffectiveCustomLayoutId(appContext)
            .takeIf { it.isNotBlank() }
            ?.let { LayoutTypeRouting.nameFor(it) }
        val schemeId = currentSchema?.id
        val usableRemembered = rememberedKeyboardUsableNow(schemeId)
        val target = resolveSchemeKeyboardTarget(
            schemeLayout = main,
            explicitKeyboardId = explicitName,
            rememberedKeyboardId = usableRemembered,
            rememberedUsable = usableRemembered != null,
            globalType = typeState.current,
            asciiMode = runCatching {
                asciiModeFromPreference(CandidateManager.isAsciiModeEnabled(appContext))
            }.getOrDefault(false),
            memoryEnabled = isSchemeKeyboardMemoryEnabled(),
            explicitSchemeSwitch = explicitSchemeSwitch,
        )
        // 记忆/全局层带回类型：按名直达不改类型，恢复的键盘会在下次
        // onAttach 被对账翻回；显式与默认层沿用旧行为（类型不动）。
        val targetType = if (explicitSchemeSwitch && target == main) {
            // 显式切方案落方案布局时类型同步到布局家族，避免面是
            // t9 而类型停 alphabetic、下次重挂被对账翻回。
            LayoutTypeRouting.typeForLayoutName(target)
        } else if (target == explicitName || target == main) {
            null
        } else {
            LayoutTypeRouting.typeForLayoutName(target)
        }
        if (targetType != null) {
            switchToResolvedWithType(target, targetType)
        } else {
            switchToResolved(LayoutTypeRouting.resolveSwitchTarget(target, main))
        }
    }

    private fun switchToResolved(name: String) {
        // 按名直达（场景/工具键盘）：类型不动——名到类型的反查
        // 已有（LayoutTypeRouting.typeForLayoutName），此处暂不
        // 调用，名路径只保证不破坏既有类型状态。
        switchToResolvedWithType(name, typeState.current)
    }

    /**
     * 空格回落文案：当前方案名（用户定，2026-11-02 改回）；
     * 皮肤无空格文案时用它。皮肤文案优先口径在
     * BaseKeyboard.resolveSpaceText，不变。
     * 注意：切类型不改方案（类型与方案正交），故切类型后
     * 文案仍是当前方案名——与键盘布局不一致时是类型／方案
     * 未同步，不是文案刷新滞留。
     */
    fun spaceFallbackText(): String = currentSchema?.name.orEmpty()

    private fun switchToResolvedWithType(
        name: String,
        type: String?,
        persist: Boolean = true,
    ) {
        // 场景强制标记只认当前名：切向别的键盘即不再是强制键盘
        // （用户主动切走／换字段／切方案都经此漏斗），标记失效；
        // 同名切换（重建／早返）不动标记。
        if (name != forcedKeyboardName) forcedKeyboardName = null
        // 同键盘 + 同类型 + 同方案的重复切换直接早退：旧实现每次都重设空格键文案/
        // 标点模式并回调 onKeyboardChanged（触发窗口侧重排），而调用方
        // （refreshSchemas、resume 等）经常同参数连调多次
        val key = Triple(name, type, currentSchema?.id)
        if (isDuplicateSwitch(currentKeyboardName, lastSwitchKey, name, type, currentSchema?.id)) return
        lastSwitchKey = key
        if (name != currentKeyboardName) {
            detachCurrent()
            attachNew(name)
        }
        // 类型提交点（唯一）：只有确实挂上目标键盘（新挂或已是
        // 当前）才提交；factory 未注入致 attachNew 空转时名未
        // 变，类型亦不动。类型实际变化时记 last、主类型与持久化。
        if (currentKeyboardName == name && type != null && typeState.switchTo(type)) {
            if (persist) persistType(type)
        }
        // 诊断“最后已知状态”（审计第 2 项）：键盘确已挂上
        // （currentKeyboardName == name；factory 未注入致 attach
        // 失败时名未变、不写）才记最后已知键盘名／类型；去重早返
        // 时上次已写过，不重复写。场景强制键盘（persist=false 的
        // 数字／密码分支）同样记——记的是实际最后一次显示的键盘，
        // 与恢复用 persistType 的写盘口径无关，导出只读、不恢复。
        // appContext 参数求值抛错须在调用方吞掉（同 updateCurrentSchema）。
        if (currentKeyboardName == name) {
            runCatching { persistDiagLastKnownKeyboard(appContext, name, typeState.current) }
        }
        val kb = keyboards[name]
        kb?.updateSpaceKeyText(spaceFallbackText())
        // 双拼提示（C19）：与标点模式同批刷新——切方案同名复用实例时
        // 亦在此刷新（提示随 kind 走：双拼见、全拼隐）；随后
        // updatePunctuationMode 把副标按当前全／半角再换算一次。
        kb?.updateShuangpinHints(
            MergeWiring.shuangpinHints(appContext, currentSchema?.kind),
        )
        kb?.updatePunctuationMode(PunctuationMode.from(currentSchema?.punctuation.orEmpty()))
        kb?.let { callback?.onKeyboardChanged(it) }
        // 切到的键盘实例（新切换或 rebuild 后重建的）还没被下发过 imeAction，
        // 而 updateReturnKeyIfNeeded 的去重会把重发拦下，新实例的回车键
        // 在下一次输入变化前恒为默认换行行为：重置去重缓存并立即重发一次
        // （rebuild 也走 switchTo，一并覆盖）
        lastAppliedReturnKey = null
        updateReturnKeyIfNeeded()
    }

    /** 类型持久化：非临时类型落盘，进程重建首挂恢复（只认主类型）。 */
    private fun persistType(type: String) {
        if (!shouldPersistType(type)) return
        runCatching {
            appContext.getSharedPreferences(KeyboardManager.PREFS_NAME, Context.MODE_PRIVATE)
                .edit { putString(KEY_PERSISTED_KEYBOARD_TYPE, type) }
        }
    }

    /**
     * 按名直达键盘并同步类型（布局切换板拼音五钮）：目标名不得
     * 被类型解析丢弃——T9/T14/T15/T17/T18 同属 pinyin 类型，
     * 只切类型会全塌缩到方案默认面。皮肤页命名经
     * resolveSwitchTarget 兼容（命名页优先）。
     */
    fun switchToNamedKeyboard(name: String, type: String) {
        val main = currentSchema?.layout ?: defaultKeyboardName
        val target = LayoutTypeRouting.resolveSwitchTarget(name, main)
        switchToResolvedWithType(target, type)
    }

    private fun attachNew(name: String) {
        // factory 未注入时 create 返回 null：本次不建、不改状态（顺延至 View onAttach），
        // 不再像此前那样抛错崩进程。
        val keyboard = create(name) ?: return
        keyboard.keyActionListener = keyActionListener
        currentKeyboardName = name
        keyboard.onAttach()
        keyboardAttached = true
        callback?.onShowKeyboard(keyboard)
    }

    fun detachCurrent() {
        val name = currentKeyboardName
        if (name != null) {
            keyboards[name]?.let { kb ->
                kb.keyActionListener = null
                if (keyboardAttached) kb.onDetach()
                callback?.onHideKeyboard(kb)
            }
        }
        currentKeyboardName = null
        keyboardAttached = false
        lastSwitchKey = null
    }

    fun rebuild() {
        val currentName = currentKeyboardName
        detachCurrent()
        keyboards.clear()
        if (currentName != null) {
            switchTo(currentName)
        }
    }

    fun setRippleEnabled(enabled: Boolean) {
        for (kb in keyboards.values) {
            kb.setRippleEnabled(enabled)
        }
    }

    fun startInput(info: EditorInfo, fieldChanged: Boolean = false) {
        // 布局决策已抽为纯函数（InputModeResolver，脱离框架可单测）；
        // 本函数只落盘副作用，与旧内联分支逐项一致。
        // 场景强制键盘（数字/电话/密码）不被自创布局替换（B3
        // §3.3 优先级表第一行）：走直达通道；主键盘位走 switchTo 解析
        // （I-S1：直达分支同时交代类型状态——数字／电话进 numeric
        // 类型、文本密码进 alphabetic 类型，否则类型仍留主类型、
        // 收起重挂时 decideReattach 按主类型把字段键盘翻回主键盘；
        // 强制类型不写持久化：字段属性不是用户的语言选择，写盘会
        // 把密码框的 alphabetic 留成下次进程启动的首挂类型。
        // 强制名另记 forcedKeyboardName：密码框＋自定义 alphabetic
        // 绑定时类型解析目标是自创布局、仍会切走，强制名兜底重显）。
        val resolution = InputModeResolver.resolve(info.inputType, fieldChanged)
        when (resolution.forcedLayout) {
            InputModeResolver.ForcedLayout.NUMBER -> {
                switchToResolvedWithType(
                    NumberKeyboard.NAME, KeyboardTypes.NUMERIC, persist = false,
                )
                forcedKeyboardName = NumberKeyboard.NAME
            }
            InputModeResolver.ForcedLayout.QWERTY -> {
                // 文本类密码框自动切英文键盘（Qwerty + engine 侧强制 ascii_mode 直输）。
                switchToResolvedWithType(
                    QwertyKeyboard.NAME, KeyboardTypes.ALPHABETIC, persist = false,
                )
                forcedKeyboardName = QwertyKeyboard.NAME
            }
            InputModeResolver.ForcedLayout.NONE -> {
                // 文本字段接管：不再是场景强制键盘。
                forcedKeyboardName = null
                // 新窗口复位（施工单 12）：字段身份变化时先回列表第一
                // 个方案（含类型复位），再按当前方案切布局；数字／
                // 密码框走直达分支，不复位。登录账号框（邮箱／人名／
                // 网址类）与密码框一样豁免复位（WO30 §4），停在当前键盘。
                if (resolution.resetToFirstSchema) resetToFirstSchema()
                switchTo(currentSchema?.layout ?: defaultKeyboardName)
            }
        }
    }

    /**
     * 新窗口复位到列表第一个方案（施工单 12）：方案切回启用列表
     * 第一个，并把类型复位到该方案的布局类型。只改方案不改类型
     * 落不了地（粘性类型会把方案布局名解析回旧类型的主键盘）；
     * ascii 偏好本身不动，只复位新窗口的初始类型。部署进行中
     * 不复位，记待补齐标志、部署结束补齐一次（与
     * refreshSchemasOnce 同口径）。
     */
    fun resetToFirstSchema() {
        if (EngineDeployState.isRunning()) {
            refreshPolicy.markPending()
            return
        }
        val first = schemas.firstOrNull() ?: return
        val schemeType = LayoutTypeRouting.typeForLayoutName(first.layout)
        when (val decision = decideWindowReset(currentSchema?.id, first.id, typeState.current, schemeType)) {
            WindowReset.None -> return
            is WindowReset.Apply -> {
                if (decision.resetScheme) {
                    updateCurrentSchema(first)
                    first.id?.let { EngineFactory.current()?.selectSchema(it) }
                }
                decision.targetType?.let { targetType ->
                    // 按方案记忆：首个方案记过键盘时恢复它（名＋类型），
                    // 不走类型复位——类型复位会把记忆忘掉（见
                    // switchKeyboardType 的 Forget 决策）。
                    val usableRemembered = rememberedKeyboardUsableNow(first.id)
                    val rememberedType = usableRemembered?.let { LayoutTypeRouting.typeForLayoutName(it) }
                    if (usableRemembered != null && rememberedType != null) {
                        switchToResolvedWithType(usableRemembered, rememberedType)
                    } else {
                        switchKeyboardType(targetType)
                    }
                }
            }
        }
    }

    fun resume() {
        switchTo(currentSchema?.layout ?: defaultKeyboardName)
    }

    /**
     * 显式返回键（Wave-4）：回主键盘（returnPrimary 口径）——
     * 主类型已确立时按类型切（与当前主键盘一致），未确立时
     * 退旧按方案布局返回。板提交后自动返回不走本函数（走
     * returnFromBoardAfterCommit 的上一类型口径）。
     */
    fun resumeToPrimary() {
        val primary = typeState.primary
        if (primary != null) {
            switchKeyboardType(primary)
        } else {
            resume()
        }
    }

    fun onInputChanged(info: EditorInfo?, text: String, virtualInputConnection: Boolean = false) {
        if (info != null) {
            val effectiveInfo = if (virtualInputConnection) {
                EditorInfo().apply {
                    inputType = info.inputType
                    imeOptions = EditorInfo.IME_ACTION_UNSPECIFIED
                }
            } else {
                info
            }
            lastEditorInfo = effectiveInfo
            lastInputEmpty = text.isEmpty()
            updateReturnKeyIfNeeded()
        }
    }

    fun handleEngineMessage(message: EngineMessage) {
        when (message) {
            is EngineMessage.Status -> {
                val composingChanged = message.isComposing != isComposing
                isComposing = message.isComposing
                updateReturnKeyIfNeeded()
                // m5：组字态变化时同步空格标（组字中 →「选定」，否则回方案名／皮肤文案）。
                if (composingChanged) {
                    currentKeyboardName?.let { keyboards[it]?.updateSpaceKeyComposing(isComposing) }
                }
            }

            is EngineMessage.Commit -> {
                if (isComposing) {
                    isComposing = false
                    updateReturnKeyIfNeeded()
                    // m5：上屏后组字结束，空格标回方案名／皮肤文案。
                    currentKeyboardName?.let { keyboards[it]?.updateSpaceKeyComposing(false) }
                }
            }

            is EngineMessage.Depoly -> {
                Timber.d("handleEngineMessage EngineMessage.Depoly ")
                if (message.state == EngineMessage.Depoly.State.Finish) {
                    // 部署结束的刷新：方案回第一个的同时类型也复位（WO30 §4）。
                    refreshSchemas(resetType = true)
                }
            }

            is EngineMessage.Schema -> {
                // 引擎内切方案（switcher/lua 等，不走 Action.SelectSchema）
                // 与设置页直接调引擎 selectSchema：此前落入 else 空分支，
                // currentSchema 不更新；后续 switchTo 去重键仍等于旧方案
                // 而早退，空格文案滞留。在本分支内同步推进 currentSchema
                // 再走 switchTo：引擎回声（本机 rotate/select 已先刷过）
                // 因去重键相等而早退、不重复刷；非回声必刷。
                // 与 rotate/select/onAttach 同线程（applicationScope 为
                // MainScope），本分支不另起协程、不搬移队列。
                val (resolved, target) = resolveEngineSchemaTarget(
                    schemas, message, currentKeyboardName, defaultKeyboardName,
                    runCatching { CustomLayoutStore.listIds(appContext) }.getOrDefault(emptyList()),
                )
                // 防振荡：同方案回声不切布局（见 engineSchemaSwitchAction）；
                // 引擎内真切新方案按显式切方案落布局面并同步中文模式。
                val switchAction = engineSchemaSwitchAction(currentSchema?.id, resolved.id)
                updateCurrentSchema(resolved)
                if (switchAction == EngineSchemaSwitchAction.ExplicitSwitch) {
                    syncChineseModeOnSchemeSwitch()
                }
                // 启动时序保护：键盘窗口尚未建立（factory 未注入，
                // 唯一设置点是窗口建视图时）时，switchTo 经 create
                // 取 factory 会抛错（切输入法回来进程重建、消息先到
                // 即闪退）。此时只推进 currentSchema、不切换；视图
                // 建立后 onAttach 会按 currentSchema 布局切到正确
                // 键盘，方案不丢失。未挂载时记一条元数据日志。
                if (keyboardAttached &&
                    switchAction == EngineSchemaSwitchAction.ExplicitSwitch
                ) {
                    switchTo(target, explicitSchemeSwitch = true)
                } else if (keyboardAttached) {
                    // 回声：只推进方案记录，不动键盘面。
                } else {
                    Timber.w("engine_schema_switch_deferred: keyboard not attached")
                }
            }

            else -> {}
        }
    }

    // 仅当（动作、空、组字、单行多行、不要换行标志）五者有实际变化时才刷新回车键。
    private fun updateReturnKeyIfNeeded() {
        val info = lastEditorInfo ?: return
        val keyboard = currentKeyboardName?.let { keyboards[it] } ?: return
        val next = ReturnKeyRefreshKey(
            action = info.imeOptions and EditorInfo.IME_MASK_ACTION,
            empty = lastInputEmpty,
            composing = isComposing,
            isMultiLine = (info.inputType and InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0,
            noEnterAction = (info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0,
        )
        if (!returnKeyNeedsRefresh(lastAppliedReturnKey, next)) {
            return
        }
        lastAppliedReturnKey = next
        keyboard.updateEditorInfo(info, lastInputEmpty, isComposing)
        callback?.onReturnKeyTypeChanged(currentReturnKeyType())
    }
}

/**
 * 部署期刷新补齐的纯决策状态机（无 Android / 协程依赖，可单测）。
 * 语义：单飞权仍是唯一并发门；待补齐标志最多一个，不排队、不计数、
 * 不重试链。标志只在两种丢失时记下：部署中早退的刷新、部署中被单飞
 * 丢弃的刷新。补齐尝试拿权成功后才清标志——撞单飞时标志保留，留待
 * 在飞收尾重试，因此补齐本身不会被单飞吃掉；清标志与补齐读盘之间
 * 新记的标志要么被本次全量刷新覆盖（丢弃发生在读盘前），要么补齐
 * 跑遇部署中早退时重记，不丢账。
 */

/**
 * 引擎方案消息的纯决策（无 Android / 协程依赖，可单测）：由
 * [KeyboardStateManager.handleEngineMessage] 的 Schema 分支调用。
 * - 方案解析：已知表内有同 id 项时取表内项——与 rotateSchema 的
 *   indexOf 等值语义一致，且能补回补取失败时原始消息缺失的
 *   layout/punctuation/kind（原始串只有 id/name 两段）；表内无此
 *   id 时原样用消息。
 * - 切换目标：解析后 layout 非空时，按 select/rotate 相同的方案
 *   ID/显示名优先匹配现有自创布局；显式 custom: 目标保持原样。
 *   layout 为空且当前
 *   已有键盘时以当前键盘名为目标——只刷空格文案与标点模式，不虚
 *   构一个布局（空 layout 时硬 fallback 到 Qwerty 会把键盘错切走）；
 *   当前尚无键盘时退回默认布局，与 onAttach 首挂口径一致。
 * 返回 (解析后方案, switchTo 目标)。
 */
internal fun resolveEngineSchemaTarget(
    known: List<EngineMessage.Schema>,
    message: EngineMessage.Schema,
    currentKeyboardName: String?,
    defaultKeyboardName: String,
    availableCustomLayoutIds: Collection<String> = emptyList(),
): Pair<EngineMessage.Schema, String> {
    val resolved = known.find { it.id == message.id } ?: message
    val target = if (resolved.layout.isEmpty()) {
        currentKeyboardName ?: defaultKeyboardName
    } else if (resolved.layout.startsWith(LayoutTypeRouting.PREFIX)) {
        resolved.layout
    } else {
        // Use the same schema-named layout decision as select/rotate. Otherwise
        // their engine echo can replace custom:<schemaId> with the builtin face.
        com.jobeen.hime.skin.runtime.SchemaLayoutSelector
            .select(resolved.id, resolved.name, availableCustomLayoutIds)
            ?.let { LayoutTypeRouting.nameFor(it) } ?: resolved.layout
    }
    return resolved to target
}

/** 引擎 Schema 消息决议：回声（同方案）不切布局，新方案显式切。 */
internal enum class EngineSchemaSwitchAction { EchoSkip, ExplicitSwitch }

/**
 * 引擎方案消息防振荡决议（v0.0.1.32 真机：T9↔Qwerty 横跳）：
 * 本机显式切方案落 T9 后引擎回声同方案消息，旧路径走非显式
 * switchTo，全局 alphabetic+英文偏好把方案布局否决回 Qwerty。
 * 同方案回声一律不切；引擎内真切新方案按显式切方案处理，
 * 方案布局不得被全局类型否决。
 */
internal fun engineSchemaSwitchAction(
    currentSchemaId: String?,
    messageSchemaId: String?,
): EngineSchemaSwitchAction =
    if (currentSchemaId != null && currentSchemaId == messageSchemaId) {
        EngineSchemaSwitchAction.EchoSkip
    } else {
        EngineSchemaSwitchAction.ExplicitSwitch
    }

/** 底栏系统导航区点击决议（左切换输入法/右收起/其余无动作）。 */
internal enum class BottomNavAction { Hide, SwitchIme, None }

/**
 * 底栏导航区点击（v0.0.1.32 真机：右下收起/左下切换无反应）：
 * 键盘卡高度含 bottomInset、底图铺进系统导航区，点击落进
 * IME 窗口被吞。区内左右两端点击转回系统动作；忽略 insets
 * 设置开着时该区是键盘本体，不拦截；区外不拦截。
 */
internal fun bottomNavAction(
    x: Float,
    y: Float,
    width: Int,
    height: Int,
    bottomInset: Int,
    ignoreInsets: Boolean,
): BottomNavAction {
    if (ignoreInsets || bottomInset <= 0 || width <= 0 || height <= 0) {
        return BottomNavAction.None
    }
    if (y < height - bottomInset) return BottomNavAction.None
    return when {
        x >= width * 0.75f -> BottomNavAction.Hide
        x <= width * 0.25f -> BottomNavAction.SwitchIme
        else -> BottomNavAction.None
    }
}

internal class DeployRefreshPolicy {
    private val inFlight = java.util.concurrent.atomic.AtomicBoolean(false)
    private val pending = java.util.concurrent.atomic.AtomicBoolean(false)

    val isPending: Boolean get() = pending.get()

    /** 正常刷新入口：拿到单飞权返回 true；拿不到时仅当部署中才记待补齐。 */
    fun tryStart(isDeploying: Boolean): Boolean {
        if (inFlight.compareAndSet(false, true)) return true
        if (isDeploying) pending.set(true)
        return false
    }

    /** 部署中早退的刷新：记待补齐。 */
    fun markPending() {
        pending.set(true)
    }

    /** 完整刷新跑完：UI 已按最新磁盘对齐，清待补齐。 */
    fun markAligned() {
        pending.set(false)
    }

    fun release() {
        inFlight.set(false)
    }

    /**
     * 补齐尝试：仅当有待补齐且部署已结束时拿单飞权并清标志；
     * 无标志、部署中或撞单飞时返回 false 且不消费标志。
     */
    fun tryStartAlignment(isDeploying: Boolean): Boolean {
        if (!pending.get() || isDeploying) return false
        if (!inFlight.compareAndSet(false, true)) return false
        pending.set(false)
        return true
    }
}

/**
 * 键盘类型纯状态机（无 Android / 协程依赖，可单测），由
 * [KeyboardStateManager] 持有唯一实例。
 * - current：当前类型；primary：最近一次主类型（中英切换的两
 *   端 pinyin/alphabetic 之一）；last：上一次类型。
 * - 主类型切换更新 primary，工具类型（emojis/symbolic/数字/
 *   自定义）不改 primary——returnPrimary 恒回主键盘，不回工具键盘。
 * - 切换到同一类型返回 false（调用方不记 last、不写持久化）。
 */
internal class KeyboardTypeState {
    var current: String? = null
        private set
    var primary: String? = null
        private set
    var last: String? = null
        private set

    /** 输入模式 → 初始类型：中文 → pinyin，英文（ascii）→ alphabetic。 */
    fun initialType(asciiMode: Boolean): String =
        if (asciiMode) KeyboardTypes.ALPHABETIC else KeyboardTypes.PINYIN

    fun switchTo(type: String): Boolean {
        if (type == current) return false
        // 临时类型不进 last 往返链：从临时切走时 last 保持临时前
        // 的类型（返回上一键盘不回到已失效的临时板）。
        if (!KeyboardTypes.isTemp(current)) last = current
        current = type
        if (type in KeyboardTypes.MAIN) primary = type
        return true
    }

    /**
     * 临时类型复位（收起时调用）：当前为临时类型时回到 fallback
     * （主类型），last 不动（已指向临时前类型）；非临时时不动。
     * 返回是否发生了复位。
     */
    fun clearTemp(fallback: String): Boolean {
        if (!KeyboardTypes.isTemp(current)) return false
        current = fallback
        return true
    }

    /** 首挂确立：仅当尚未确立时置 current 与 primary，last 不动。 */
    fun establish(type: String) {
        if (current == null) {
            current = type
            primary = type
        }
    }

    /** 中英切换目标：pinyin↔alphabetic；其余类型 → primary 或 pinyin。 */
    fun toggleMainTarget(): String = when (current) {
        KeyboardTypes.PINYIN -> KeyboardTypes.ALPHABETIC
        KeyboardTypes.ALPHABETIC -> KeyboardTypes.PINYIN
        else -> primary ?: KeyboardTypes.PINYIN
    }

    fun reset() {
        current = null
        primary = null
        last = null
    }
}

/**
 * 回车键刷新去重键（纯数据，可单测）：动作／空／组字＋单行多行＋不要换行标志。
 * 旧三元组漏了后两项，同动作的单行↔多行换框时不刷新，图标滞后一次输入变化
 * （2026-11-10 文件传输助手 ＞/↵ 之争的根因；诊断 233025 确认 1.1.17.2 在装，
 * 日志无 EditorInfo 字段数据，根因由代码核定）。
 */
internal data class ReturnKeyRefreshKey(
    val action: Int,
    val empty: Boolean,
    val composing: Boolean,
    val isMultiLine: Boolean,
    val noEnterAction: Boolean,
)

/** 回车键是否需要刷新（纯决策，可单测）：五元组任一变化即刷新；无上次记录时刷新。 */
internal fun returnKeyNeedsRefresh(prev: ReturnKeyRefreshKey?, next: ReturnKeyRefreshKey): Boolean {
    if (prev == null) return true
    return prev.action != next.action ||
        prev.empty != next.empty ||
        prev.composing != next.composing ||
        prev.isMultiLine != next.isMultiLine ||
        prev.noEnterAction != next.noEnterAction
}

/**
 * 偏好 → Rime ascii_mode（纯函数，可单测）：两者极性相反。
 * 偏好 true＝中文（CandidateManager 默认 true），Rime ascii_mode
 * true＝直输英文（ascii_composer.cc:129 ascii_mode=true 时直接
 * 提交 ASCII）；引擎侧映射见 OptionsApplier.kt:18
 * （ascii_mode = !isAsciiModeEnabled）。调用点一律经本函数取反，
 * 不得把偏好值直接当 ascii_mode 传给类型决策。
 */
internal fun asciiModeFromPreference(preferenceEnabled: Boolean): Boolean =
    !preferenceEnabled

/**
 * 中英模式 ↔ 主键盘类型映射（纯函数，可单测）：偏好 true＝中文
 * → pinyin 面；false＝英文 → alphabetic 面。中/英键、菜单开关、
 * 皮肤 keyboardType 中/英键三条入口共用本映射同步偏好与类型，
 * 不得只动其一（2026-12-20 真机：只翻偏好面停 26 键英文面、
 * 只切类型引擎模式停旧值，方案与键盘面不一致）。
 */
internal fun mainTypeForChineseMode(chineseMode: Boolean): String =
    if (chineseMode) KeyboardTypes.PINYIN else KeyboardTypes.ALPHABETIC

/** 主类型 → 中文模式；非主类型返回 null（不动偏好）。 */
internal fun chineseModeForMainType(type: String?): Boolean? = when (type) {
    KeyboardTypes.PINYIN -> true
    KeyboardTypes.ALPHABETIC -> false
    else -> null
}

/** 类型是否写持久化（纯决策，可单测）：临时类型永不写盘。 */
internal fun shouldPersistType(type: String): Boolean = !KeyboardTypes.isTemp(type)

/**
 * 首挂类型恢复（纯决策，可单测）：存过的类型只有主类型
 * （pinyin/alphabetic）才恢复；工具类型、自定义类型、临时类型、空值
 * 一律回落按输入模式的初始主类型（中文 → pinyin，英文 →
 * alphabetic）。理由：工具板是 transient 的——进程重建的首挂
 * 键盘必须是主键盘，收起前停在符号/表情板上留下的存过类型
 * 不能把首挂定在板上；已确立的内存类型（typeState.current）
 * 不走本函数（调用方优先沿用，见 onAttach 首挂分支）。
 */
internal fun resolveFirstAttachType(stored: String?, asciiMode: Boolean): String {
    if (stored != null && stored in KeyboardTypes.MAIN) return stored
    return if (asciiMode) KeyboardTypes.ALPHABETIC else KeyboardTypes.PINYIN
}

/**
 * 首挂类型来源（纯决策，可单测）：存活的当前类型亦只认主类型——
 * 同进程内 currentName 被清空（如挂接失败）后重走首挂时，之前
 * 留在数字／符号板上的非主类型不得直接成为首挂键盘，与进程
 * 重建的存过类型同口径；存活主类型沿用，存活非主／空时走存过
 * 类型／初始主类型。
 */
internal fun resolveFirstAttachRaw(current: String?, stored: String?, asciiMode: Boolean): String {
    if (current != null && current in KeyboardTypes.MAIN) return current
    return resolveFirstAttachType(stored, asciiMode)
}

/**
 * 打开时方案与留存类型对账（纯决策，可单测）：切方案只切布局不动类型，
 * 留存主类型可能是上个方案留下的陈旧类型（打开即布局与方案名对不上）；
 * ascii 开着是主动英文，保留；否则以方案的主类型为准。工具板、自定义
 * 类型、未知方案布局与空类型一律不动，返回原值。
 */
internal fun reconcileOpenType(
    schemeType: String?,
    current: String?,
    asciiMode: Boolean,
    rememberedType: String? = null,
): String? {
    if (asciiMode) return current
    // 按方案记忆（§3.1-20）：当前类型就是本方案记过的键盘类型时
    // 不翻回——恢复的记忆不得在重挂对账时被方案默认覆盖。
    if (rememberedType != null && rememberedType == current) return current
    if (schemeType in KeyboardTypes.MAIN && current in KeyboardTypes.MAIN && schemeType != current) {
        return schemeType
    }
    return current
}

/**
 * 按方案记忆的可用性校验（纯函数，可单测）：记忆的键盘 id 只有仍
 * 在可用名集合（内置主键盘名 + 现存自创布局名）内才可恢复；空/
 * 空白/已删自创布局/未知名一律不可用，恢复时回落下一层。
 */
internal fun isRememberedKeyboardUsable(
    keyboardId: String?,
    availableKeyboardIds: Set<String>,
): Boolean {
    if (keyboardId.isNullOrBlank()) return false
    return keyboardId in availableKeyboardIds
}

/**
 * 按方案切键盘的恢复优先级（纯函数，可单测），来源仓-G a0376ae
 * 口径的 Hime 映射：主题显式选择 > 按方案记忆 > 全局记忆 > 默认。
 * - 主题显式选择：用户在布局编辑器“设为当前布局”的自创布局
 *   （custom:<id>），Hime 既有 switchTo 改指行为，本函数只复述
 *   该层，不新定语义。
 * - 按方案记忆：本方案记过的键盘 id，开关关/无记忆/不可用时跳过。
 * - 全局记忆：当前主类型；中文（pinyin）解析即方案默认，故只在
 *   主动英文（asciiMode）下把 alphabetic 解析为 Qwerty——与
 *   reconcileOpenType“ascii 开着保留、否则以方案为准”同口径。
 * - 默认：方案默认布局名。
 */
internal fun resolveSchemeKeyboardTarget(
    schemeLayout: String,
    explicitKeyboardId: String?,
    rememberedKeyboardId: String?,
    rememberedUsable: Boolean,
    globalType: String?,
    asciiMode: Boolean,
    memoryEnabled: Boolean,
    explicitSchemeSwitch: Boolean = false,
): String {
    // 显式切方案（rotate/select）是用户当场选择：显式自创布局层、
    // 按方案记忆层与全局类型层都不得否决方案布局（来源仓切方案
    // 直接 switchTo(方案布局)）。此前只跳全局层，t9 方案下记过
    // Qwerty 后显式切回 t9 仍落 Qwerty，方案与键盘面不一致、
    // 一直 26 键。重开/恢复非显式路径保持原优先级（显式布局 >
    // 按方案记忆 > 全局主动英文保留）。
    if (explicitSchemeSwitch) return schemeLayout
    if (!explicitKeyboardId.isNullOrBlank()) return explicitKeyboardId
    if (memoryEnabled && !rememberedKeyboardId.isNullOrBlank() && rememberedUsable) {
        return rememberedKeyboardId
    }
    if (globalType != null && globalType in KeyboardTypes.MAIN && (globalType == KeyboardTypes.PINYIN || asciiMode)) {
        return LayoutTypeRouting.resolveTypeTarget(globalType, schemeLayout)
    }
    return schemeLayout
}

/** 按方案记忆的记/忘决策（纯决策，可单测）。 */
internal sealed interface SchemeKeyboardMemoryAction {
    data object None : SchemeKeyboardMemoryAction
    data class Remember(val keyboardId: String) : SchemeKeyboardMemoryAction
    data object Forget : SchemeKeyboardMemoryAction
}

/**
 * 记/忘决策（纯函数，可单测）：只记偏离方案默认的主键盘；回到方案
 * 默认时忘掉旧记忆；其余一律不动。显式自创布局不记（显式层已恢复
 * 它）；工具/数字板等非主类型不记（跨收起不得把板子当成主键盘）；
 * 场景强制字段（数字/密码框）不记不忘（非文本输入框不干预）；无
 * 方案或开关关时不动。
 */
internal fun schemeKeyboardMemoryAction(
    keyboardName: String,
    keyboardType: String?,
    schemeId: String?,
    schemeLayout: String,
    explicitKeyboardId: String?,
    isForcedField: Boolean,
    memoryEnabled: Boolean,
): SchemeKeyboardMemoryAction {
    if (!memoryEnabled || isForcedField) return SchemeKeyboardMemoryAction.None
    if (schemeId.isNullOrBlank()) return SchemeKeyboardMemoryAction.None
    if (keyboardType !in KeyboardTypes.MAIN) return SchemeKeyboardMemoryAction.None
    if (!explicitKeyboardId.isNullOrBlank() && keyboardName == explicitKeyboardId) {
        return SchemeKeyboardMemoryAction.None
    }
    if (keyboardName == schemeLayout) return SchemeKeyboardMemoryAction.Forget
    return SchemeKeyboardMemoryAction.Remember(keyboardName)
}

/**
 * 诊断“最后已知状态”写侧（审计第 2 项，可单测）：切方案时把最后
 * 已知方案 id 写进 keyboard_settings（与 KeyboardManager 偏好同
 * 文件）。只记 id，不记用户数据。id 为空时不写（保留上次已知值，
 * 方案表空时无已知方案可记）。androidx edit 默认 apply() 异步写
 * 盘，不阻塞调用方；写盘失败内部吞掉（真机偏好异常不得影响切换）。
 * 注意：调用方须另包 runCatching——appContext 在参数求值时抛错
 * （JVM 单测无 Application），函数内的 runCatching 盖不住参数求值。
 */
internal fun persistDiagLastKnownSchema(context: Context, schemaId: String?) {
    if (schemaId.isNullOrBlank()) return
    runCatching {
        context.getSharedPreferences(KeyboardManager.PREFS_NAME, Context.MODE_PRIVATE).edit {
            putString(KeyboardStateManager.KEY_DIAG_LAST_SCHEMA_ID, schemaId)
        }
    }
}

/**
 * 诊断“最后已知状态”写侧（审计第 2 项，可单测）：键盘确已挂上时
 * 把最后已知键盘名／类型写进同一偏好文件。只记名，不记用户数据。
 * 名为空时整条不写（无已知键盘可记）；类型为空时只写名、不动
 * 类型键（保留上次已知类型）。与 persistDiagLastKnownSchema 同
 * 口径：apply() 异步写盘，失败内部吞掉。
 */
internal fun persistDiagLastKnownKeyboard(
    context: Context,
    keyboardName: String?,
    keyboardType: String?,
) {
    if (keyboardName.isNullOrBlank()) return
    runCatching {
        context.getSharedPreferences(KeyboardManager.PREFS_NAME, Context.MODE_PRIVATE).edit {
            putString(KeyboardStateManager.KEY_DIAG_LAST_KEYBOARD_NAME, keyboardName)
            if (!keyboardType.isNullOrBlank()) {
                putString(KeyboardStateManager.KEY_DIAG_LAST_KEYBOARD_TYPE, keyboardType)
            }
        }
    }
}

/** 诊断“最后已知状态”读侧（导出侧用；从未写过返回 null，导出写“未知”）。 */
internal fun readDiagLastKnownSchemaId(context: Context): String? = runCatching {
    context.getSharedPreferences(KeyboardManager.PREFS_NAME, Context.MODE_PRIVATE)
        .getString(KeyboardStateManager.KEY_DIAG_LAST_SCHEMA_ID, null)
}.getOrNull()

/** 诊断“最后已知状态”读侧（导出侧用；从未写过返回 null，导出写“未知”）。 */
internal fun readDiagLastKnownKeyboardName(context: Context): String? = runCatching {
    context.getSharedPreferences(KeyboardManager.PREFS_NAME, Context.MODE_PRIVATE)
        .getString(KeyboardStateManager.KEY_DIAG_LAST_KEYBOARD_NAME, null)
}.getOrNull()

/** 诊断“最后已知状态”读侧（导出侧用；从未写过返回 null，导出写“未知”）。 */
internal fun readDiagLastKnownKeyboardType(context: Context): String? = runCatching {
    context.getSharedPreferences(KeyboardManager.PREFS_NAME, Context.MODE_PRIVATE)
        .getString(KeyboardStateManager.KEY_DIAG_LAST_KEYBOARD_TYPE, null)
}.getOrNull()

/** 新窗口复位决策（纯决策，可单测）。 */
internal sealed interface WindowReset {
    data object None : WindowReset
    data class Apply(val resetScheme: Boolean, val targetType: String?) : WindowReset
}

/**
 * 新窗口复位决策（纯决策，可单测）：首个方案不存在时不复位；
 * 当前方案不是首个则切方案；当前类型不是首个方案的布局类型
 * 则切类型（方案布局未知时类型不动）；两项都不用动时不复位。
 */
internal fun decideWindowReset(
    currentSchemaId: String?,
    firstSchemaId: String?,
    currentType: String?,
    schemeType: String?,
): WindowReset {
    if (firstSchemaId == null) return WindowReset.None
    val resetScheme = currentSchemaId != firstSchemaId
    val targetType = if (schemeType != null && schemeType != currentType) schemeType else null
    if (!resetScheme && targetType == null) return WindowReset.None
    return WindowReset.Apply(resetScheme, targetType)
}

/** 场景强制键盘是否应按名重显（纯决策，可单测）：强制名非空且等于当前名时重显。 */
internal fun isForcedKeyboardReshow(forcedName: String?, currentName: String?): Boolean =
    forcedName != null && forcedName == currentName

/**
 * 模式切换去重判定（纯决策，可单测）：同名＋同类型＋同方案时
 * 早退。名必须与当前名相等——attachNew 失败（factory 未注入）
 * 时 lastSwitchKey 已记新键而当前名仍是旧名，下一次同参调用
 * 必须重试而非早退；Triple 本身含名，仅比 Triple 会把这次重
 * 试吞掉。去重 2026-10-06 提交 29178189 引入（Pair 名＋方案），
 * 多主槽一期扩展为 Triple（名＋类型＋方案，2026-11-01 提交
 * 4e59b858）。全部切换入口（switchTo／switchKeyboardType／
 * startInput／refreshSchemas 的异步跑）皆汇入
 * switchToResolvedWithType 这一条漏斗，去重覆盖同步与异步两路。
 */
internal fun isDuplicateSwitch(
    currentName: String?,
    lastKey: Triple<String, String?, String?>?,
    name: String,
    type: String?,
    schemaId: String?,
): Boolean = name == currentName && Triple(name, type, schemaId) == lastKey

/** 重挂决策（[KeyboardStateManager.onAttach] 的纯决策部分，可单测）。 */
internal sealed interface ReattachAction {
    /** 目标名与当前名相等：重显缓存键盘实例，不切换。 */
    data object Reshow : ReattachAction

    /** 目标名不等：按类型重新切换（类型解析路径）。 */
    data class SwitchType(val type: String) : ReattachAction

    /** 目标名不等：按名重新切换（旧路径，类型未确立时）。 */
    data class SwitchName(val name: String) : ReattachAction
}

/**
 * 重挂决策（round-1 空白修复 b3458e5a 的类型化推广）：先经与
 * 切换路径相同的解析算出目标名再比较，绝不拿未解析的方案
 * 布局名直接比当前键盘名。
 * - 有类型：类型解析目标 == 当前名 → 重显；否则按类型切。
 * - 无类型：旧按名解析目标 == 当前名 → 重显；否则按名切。
 * - 非主类型（数字／符号／表情／自定义板）：一律重显当前名，
 *   绝不按类型切（首挂只认主类型同原则；陈旧板类型不得在重挂
 *   时覆盖字段键盘）。
 * 两种路径的目标计算与 switchKeyboardType/switchTo 的目标计算
 * 同源（同一解析函数、同一 schemaDefault），决策与切换不可能
 * 因解析口径不同而相撞（旧 bug 正是口径不同所致）。
 */
internal fun decideReattach(
    currentName: String,
    currentType: String?,
    schemaLayout: String,
    rememberedKeyboardId: String? = null,
    boundLayoutName: String? = null,
): ReattachAction {
    // 主题绑定布局即拼音主键盘面：当前就是绑定布局直接重显；
    // 当前是出厂主键盘而绑定在位时切类型落绑定布局（换肤后
    // 首次升起即皮肤布局，不等下一次 switchTo）。
    if (boundLayoutName != null && currentName == boundLayoutName &&
        (currentType == null || currentType == KeyboardTypes.PINYIN)
    ) {
        return ReattachAction.Reshow
    }
    // 按方案记忆（§3.1-20）：当前键盘就是本方案记过的键盘时直接
    // 重显——恢复的 custom: 键盘名无类型可查，类型解析会把它翻回
    // 方案默认（既有 customSkinCollapse 行为只认无记忆的情形）。
    if (rememberedKeyboardId != null && rememberedKeyboardId == currentName) {
        return ReattachAction.Reshow
    }
    return if (currentType != null) {
        // 非主类型不得在重挂时翻回（与首挂只认主类型同原则）：
        // 按名切换不改类型，文本字段的 startInput 先把名切回主键盘、
        // 类型却留在板上；重挂时当前名已是字段键盘（startInput 先行），
        // 若仍信这个陈旧板类型，就会把字段键盘翻回板上（重启／换框
        // 后首键盘变数字／符号／表情板即此路径）。主类型（中英语言
        // 选择）不受此限，照常按类型切、跨收起保留。
        if (currentType !in KeyboardTypes.MAIN) {
            return ReattachAction.Reshow
        }
        val target = if (currentType == KeyboardTypes.PINYIN &&
            boundLayoutName != null
        ) {
            boundLayoutName
        } else {
            LayoutTypeRouting.resolveTypeTarget(currentType, schemaLayout)
        }
        if (target == currentName) ReattachAction.Reshow else ReattachAction.SwitchType(currentType)
    } else {
        val target = LayoutTypeRouting.resolveSwitchTarget(
            schemaLayout, schemaLayout,
        )
        if (target == currentName) ReattachAction.Reshow else ReattachAction.SwitchName(schemaLayout)
    }
}
