// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

import android.content.Context
import com.jobeen.hime.base.speech.cloud.AndroidBase64Codec
import com.jobeen.hime.base.speech.cloud.Base64Codec
import com.jobeen.hime.data.App
import com.jobeen.hime.data.backup.BackupManager
import com.jobeen.hime.data.manager.SchemaManager
import com.jobeen.hime.data.manager.discoverSchemes
import com.jobeen.hime.engine.rime.data.DataManager
import com.jobeen.hime.input.calculator.CalculatorExpression
import com.jobeen.hime.input.CommitRollback
import com.jobeen.hime.input.hardware.HardwareKeyboardCandidateFollow
import com.jobeen.hime.input.hardware.HardwareKeyboardOptions
import com.jobeen.hime.input.hardware.HardwareKeyboardShortcuts
import com.jobeen.hime.input.hardware.HardwareKeyboardStatus
import com.jobeen.hime.input.keyboard.window.FloatingGeometry
import com.jobeen.hime.input.keyboard.window.OneHandMode
import com.jobeen.hime.skin.layout.SplitConfiguration
import com.jobeen.hime.skin.perf.PerfMonitor
import com.jobeen.hime.skin.layout.ShuangpinHintException
import com.jobeen.hime.skin.layout.ShuangpinHintSnapshot
import com.jobeen.hime.skin.layout.ShuangpinHints
import com.jobeen.hime.skin.compat.CompatLayout
import com.jobeen.hime.skin.compat.CompatKey
import com.jobeen.hime.skin.compat.CompatStyleSnapshot
import com.jobeen.hime.skin.compat.CustomLayoutStore
import com.jobeen.hime.skin.diag.DiagLog
import com.jobeen.hime.skin.image.SkinImageStore
import com.jobeen.hime.skin.library.SkinLibraryPrefs
import com.jobeen.hime.skin.model.SkinIssue
import com.jobeen.hime.skin.model.skinReadIssue
import com.jobeen.hime.skin.model.SkinSnapshot
import com.jobeen.hime.skin.store.AtomicFiles
import com.jobeen.hime.skin.store.SkinCatalog
import com.jobeen.hime.skin.store.SkinImporter
import com.jobeen.hime.skin.store.SkinSnapshotFactory
import com.jobeen.hime.skin.store.SkinSnapshotStore
import com.jobeen.hime.data.manager.SchemeEnabled
import com.jobeen.hime.engine.EngineFactory
import com.jobeen.hime.engine.RimeEngine
import java.io.File

/**
 * 合并功能接线桥：Android 侧唯一入口。
 * 负责把 SharedPreferences（"merge_prefs"，键见 [MergePrefs]）同步到
 * [MergeFeatureGate]，并把各纯函数模块按门控暴露给设置页与输入法进程。
 * 本类不做重初始化：重功能未开启时直接返回默认值且不碰模型/连接，
 * 输入法热路径零负担；异常一律隔离，绝不拖垮输入进程。
 */
object MergeWiring {

    const val PREFS_NAME = "merge_prefs"

    /** 词库导入输入上限（字符）；正常 5000 条词库的量级以上已足。 */
    private const val MAX_DICT_INPUT_CHARS = 500_000
    /** 既有磁盘词库文件上限（字节）；写盘产物恒为 5000 条以内有序文本。 */
    private const val MAX_EXISTING_DICT_BYTES = 2L * 1024 * 1024
    private val USER_DICT_NAME_REGEX = Regex("[^a-zA-Z0-9_-]")

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @Volatile
    private var lastSyncMs: Long = 0L

    /**
     * 从偏好同步全部 14 个重功能门控；进程启动与设置页打开时调用。
     * 冷启兜底：任一偏好异型（如旧版把布尔键存为字符串）抛异常时，
     * 记日志并回全关默认，绝不因偏好脏数据拖垮输入进程（A 审计修-1）。
     * 设置与键盘同进程，[setFeature] 已即时落门；长居过期由
     * [refreshIfStale] 在输入热路径上节流补同步（D S4）。
     */
    fun syncFromPrefs(context: Context) {
        try {
            val p = prefs(context)
            MergeFeatureGate.setEnabled(
                MergeFeatureGate.Feature.FLOATING,
                p.getBoolean(MergePrefs.KEY_FLOATING_ON, false),
            )
            MergeFeatureGate.setEnabled(
                MergeFeatureGate.Feature.CLIPBOARD_SYNC,
                p.getBoolean(MergePrefs.KEY_CLIPBOARD_SYNC, false),
            )
            MergeFeatureGate.setEnabled(
                MergeFeatureGate.Feature.AI_ASSISTANT,
                p.getBoolean(MergePrefs.KEY_AI, false),
            )
            MergeFeatureGate.setEnabled(
                MergeFeatureGate.Feature.MULTILANG_ENGINE,
                p.getBoolean(MergePrefs.KEY_MULTILANG, false),
            )
            MergeFeatureGate.setEnabled(
                MergeFeatureGate.Feature.EXTERNAL_ENGINE,
                p.getBoolean(MergePrefs.KEY_EXTERNAL, false),
            )
            MergeFeatureGate.setEnabled(
                MergeFeatureGate.Feature.SCRIPT_EXT,
                p.getBoolean(MergePrefs.KEY_SCRIPT_ALLOW, false),
            )
            MergeFeatureGate.setEnabled(
                MergeFeatureGate.Feature.BACKUP,
                p.getBoolean(MergePrefs.KEY_BACKUP_ON, false),
            )
            MergeFeatureGate.setEnabled(
                MergeFeatureGate.Feature.LAYOUT_CONVERT,
                p.getBoolean(MergePrefs.KEY_LAYOUT, false),
            )
            MergeFeatureGate.setEnabled(
                MergeFeatureGate.Feature.IDS_LOOKUP,
                p.getBoolean(MergePrefs.KEY_IDS_LOOKUP, IdsPrefs.DEFAULT_ENABLED),
            )
            MergeFeatureGate.setEnabled(
                MergeFeatureGate.Feature.LANGUAGE_LEARNING,
                p.getBoolean(MergePrefs.KEY_LANGUAGE_LEARNING, LanguageLearningPrefs.DEFAULT_ENABLED),
            )
            MergeFeatureGate.setEnabled(
                MergeFeatureGate.Feature.POETRY_PROMPTS,
                p.getBoolean(MergePrefs.KEY_POETRY, PoetryPrefs.DEFAULT_ENABLED),
            )
            MergeFeatureGate.setEnabled(
                MergeFeatureGate.Feature.KB_SCREENSHOT,
                p.getBoolean(MergePrefs.KEY_KB_SCREENSHOT, KbScreenshotPrefs.DEFAULT_ENABLED),
            )
            MergeFeatureGate.setEnabled(
                MergeFeatureGate.Feature.CONTACTS_SUGGEST,
                p.getBoolean(MergePrefs.KEY_CONTACTS_SUGGEST, ContactsPrefs.DEFAULT_ENABLED),
            )
            MergeFeatureGate.setEnabled(
                MergeFeatureGate.Feature.CALCULATOR,
                p.getBoolean(MergePrefs.KEY_CALCULATOR, CalculatorPrefs.DEFAULT_ENABLED),
            )
            lastSyncMs = System.currentTimeMillis()
        } catch (ex: Exception) {
            DiagLog.w(
                "merge", "gate_sync_failed",
                mapOf("error" to ex.javaClass.simpleName),
                ex,
            )
            MergeFeatureGate.clearAll()
            lastSyncMs = System.currentTimeMillis()
        }
    }

    /** 设置页切换后输入侧显式同步：节流补同步，避免每键都读偏好。 */
    fun refreshIfStale(context: Context, maxAgeMs: Long = 2000L) {
        val now = System.currentTimeMillis()
        if (now - lastSyncMs >= maxAgeMs) {
            syncFromPrefs(context)
        }
    }

    /**
     * 门控同步广播名（设置页与键盘同进程时不依赖广播即时生效；
     * 跨进程或后续启用时由调用方发本广播，接收方复检后调用 [syncFromPrefs]）。
     */
    const val ACTION_GATE_SYNC = "com.jobeen.hime.action.MERGE_GATE_SYNC"

    /** 设置页开关：写偏好并立即同步门控。 */
    fun setFeature(context: Context, feature: MergeFeatureGate.Feature, on: Boolean) {
        prefs(context).edit().putBoolean(prefKeyFor(feature), on).apply()
        MergeFeatureGate.setEnabled(feature, on)
    }

    private fun prefKeyFor(feature: MergeFeatureGate.Feature): String = when (feature) {
        MergeFeatureGate.Feature.FLOATING -> MergePrefs.KEY_FLOATING_ON
        MergeFeatureGate.Feature.CLIPBOARD_SYNC -> MergePrefs.KEY_CLIPBOARD_SYNC
        MergeFeatureGate.Feature.AI_ASSISTANT -> MergePrefs.KEY_AI
        MergeFeatureGate.Feature.MULTILANG_ENGINE -> MergePrefs.KEY_MULTILANG
        MergeFeatureGate.Feature.EXTERNAL_ENGINE -> MergePrefs.KEY_EXTERNAL
        MergeFeatureGate.Feature.SCRIPT_EXT -> MergePrefs.KEY_SCRIPT_ALLOW
        MergeFeatureGate.Feature.BACKUP -> MergePrefs.KEY_BACKUP_ON
        MergeFeatureGate.Feature.LAYOUT_CONVERT -> MergePrefs.KEY_LAYOUT
        MergeFeatureGate.Feature.IDS_LOOKUP -> MergePrefs.KEY_IDS_LOOKUP
        MergeFeatureGate.Feature.LANGUAGE_LEARNING -> MergePrefs.KEY_LANGUAGE_LEARNING
        MergeFeatureGate.Feature.POETRY_PROMPTS -> MergePrefs.KEY_POETRY
        MergeFeatureGate.Feature.KB_SCREENSHOT -> MergePrefs.KEY_KB_SCREENSHOT
        MergeFeatureGate.Feature.CONTACTS_SUGGEST -> MergePrefs.KEY_CONTACTS_SUGGEST
        MergeFeatureGate.Feature.CALCULATOR -> MergePrefs.KEY_CALCULATOR
    }

    /** 设置页初始快照：先同步再读门控。 */
    fun gateSnapshot(context: Context): Map<MergeFeatureGate.Feature, Boolean> {
        syncFromPrefs(context)
        return MergeFeatureGate.Feature.entries.associateWith { MergeFeatureGate.isEnabled(it) }
    }

    fun isNeighborCorrectEnabled(context: Context): Boolean =
        prefs(context).getBoolean(MergePrefs.KEY_NEIGHBOR_CORRECT, true)

    /** G04：邻近键纠错开关写盘（默认开）。 */
    fun setNeighborCorrectEnabled(context: Context, enabled: Boolean) {
        runCatching {
            prefs(context).edit().putBoolean(MergePrefs.KEY_NEIGHBOR_CORRECT, enabled).apply()
        }
    }

    /**
     * F02 纠错学习持久化（进程内只加载一次）：
     * 计数存在 merge_prefs（[MergePrefs.KEY_NEIGHBOR_LEARNED]），
     * 进程启动后首次纠错／记录时读入内存；此后只记不读。
     * 顺序铁律：记录前必须先加载（否则加载会盖掉已记的计数）。
     */
    @Volatile
    private var neighborLearnedLoaded = false

    fun ensureNeighborLearnedLoaded(context: Context) {
        if (neighborLearnedLoaded) return
        synchronized(this) {
            if (neighborLearnedLoaded) return
            val raw = runCatching {
                prefs(context).getString(MergePrefs.KEY_NEIGHBOR_LEARNED, "").orEmpty()
            }.getOrDefault("")
            NeighborCorrection.restore(NeighborLearnStore.decode(raw))
            neighborLearnedLoaded = true
        }
    }

    private fun persistNeighborLearned(context: Context) {
        runCatching {
            prefs(context).edit()
                .putString(
                    MergePrefs.KEY_NEIGHBOR_LEARNED,
                    NeighborLearnStore.encode(NeighborCorrection.snapshot()),
                )
                .apply()
        }
    }

    fun isFuzzyEnabled(context: Context): Boolean =
        prefs(context).getBoolean(MergePrefs.KEY_FUZZY_SOUND, true)

    /** G04：模糊音开关写盘（默认开）。 */
    fun setFuzzyEnabled(context: Context, enabled: Boolean) {
        runCatching {
            prefs(context).edit().putBoolean(MergePrefs.KEY_FUZZY_SOUND, enabled).apply()
        }
    }

    /**
     * 双拼提示（C19）：当前方案应画的提示表（字母 → 韵母）。
     * 只读存过的提示文档与当前方案 kind：双拼 kind 下取选中预设
     * 的提示，全拼 kind 或文档损坏时为空（见 ShuangpinHints）。
     * 未存过文档时走默认快照（开启 + 内置预设），切双拼即见。
     */
    fun shuangpinHints(context: Context, schemaKind: String?): Map<Char, String> {
        val doc = prefs(context).getString(MergePrefs.KEY_SHUANGPIN_HINTS, null)
        return com.jobeen.hime.skin.layout.ShuangpinHints.resolveHints(doc, schemaKind)
    }

    /** 双拼提示文档写入（供后续设置页接线；null = 清除，回到默认快照）。 */
    fun setShuangpinHintDocument(context: Context, text: String?) {
        val editor = prefs(context).edit()
        if (text == null) editor.remove(MergePrefs.KEY_SHUANGPIN_HINTS) else editor.putString(MergePrefs.KEY_SHUANGPIN_HINTS, text)
        editor.apply()
    }

    /**
     * 双拼提示快照（C19，G01）：已存文档解出快照；未存或损坏时
     * 回默认快照（开启 + 内置预设），设置页只读此口，不自解 JSON。
     */
    fun shuangpinSnapshot(context: Context): ShuangpinHintSnapshot {
        val doc = runCatching {
            prefs(context).getString(MergePrefs.KEY_SHUANGPIN_HINTS, null)
        }.getOrNull() ?: return ShuangpinHints.defaultSnapshot
        return runCatching { ShuangpinHintSnapshot.decode(doc) }
            .getOrDefault(ShuangpinHints.defaultSnapshot)
    }

    /**
     * 双拼提示已存文档的解码错误（C19，G01）：无文档或解码成功
     * 时 null；损坏时返回拒绝原因（问题 + 字段），供设置页顶
     * 部错误行逐项提示。
     */
    fun shuangpinDocumentError(context: Context): ShuangpinHintException? {
        val doc = runCatching {
            prefs(context).getString(MergePrefs.KEY_SHUANGPIN_HINTS, null)
        }.getOrNull() ?: return null
        return runCatching { ShuangpinHintSnapshot.decode(doc) }
            .exceptionOrNull() as? ShuangpinHintException
    }

    fun isClipboardChunkEnabled(context: Context): Boolean =
        prefs(context).getBoolean(MergePrefs.KEY_CLIPBOARD_CHUNK_ON, false)

    fun currentScheme(context: Context): String =
        prefs(context).getString(MergePrefs.KEY_SCHEME, "wanxiang") ?: "wanxiang"

    /**
     * 显式设置的方案偏好：未写入过返回 null（区分“未设置”与“已设置”），
     * 已写入返回原值。输入启动只在非 null 时才考虑应用，避免默认值
     * 干扰用户当前方案。
     */
    fun schemePrefOrNull(context: Context): String? {
        val p = prefs(context)
        if (!p.contains(MergePrefs.KEY_SCHEME)) return null
        return p.getString(MergePrefs.KEY_SCHEME, null)?.trim()?.takeIf { it.isNotEmpty() }
    }

    /**
     * 输入启动目标方案：显式偏好经 [SchemeIdMap.startupTarget] 校验已装
     * 列表后决定；未设置或未命中已装均回退 [fallbackId]，不盲目切换。
     */
    fun schemeStartupTarget(
        context: Context,
        available: List<String>,
        fallbackId: String?,
    ): String? = SchemeIdMap.startupTarget(schemePrefOrNull(context), available, fallbackId)

    /**
     * 磁盘已装方案池：与输入启动（KeyboardStateManager.refreshSchemasOnce）
     * 同口径——已启用顺序（schema_settings 的 enabled_schema_ids）∩
     * 磁盘发现（discoverSchemes(userDataDir, sharedDataDir) 的 id），
     * 按启用顺序保序，返回磁盘侧的真实 schema_id。设置页预览与启动
     * 共用本池，消除此前预览用内置池参考、启动用磁盘池实切的观测差。
     * 读取失败（DataManager/偏好等抛异常）记日志返回 null，调用方
     * 须保持当前方案并明示，不盲切；读取成功但无可用方案时返回空列表。
     */
    fun installedSchemePool(context: Context): List<String>? {
        return try {
            val schemaPrefs = context.applicationContext.getSharedPreferences(
                SchemaManager.PREFS_NAME,
                Context.MODE_PRIVATE,
            )
            val enabledIds = schemaPrefs.getString(SchemaManager.KEY_ENABLED_IDS, "")
                ?.split(",")
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                ?: emptyList()
            val diskIds = discoverSchemes(
                DataManager.userDataDir,
                DataManager.sharedDataDir,
            ).map { it.id }
            val diskById = diskIds.associateBy { it }
            enabledIds.mapNotNull { id -> diskById[id] }
        } catch (ex: Exception) {
            DiagLog.w(
                "merge",
                "installed_pool_failed",
                mapOf("error" to ex.javaClass.simpleName),
                ex,
            )
            null
        }
    }

    /**
     * 设置页预览方案：与启动同一严格顺序、同一磁盘已装池。
     * 池读取失败（null）或空池时返回当前方案（[currentScheme]），不
     * 回内置默认、不盲切；成功时以池首项为 fallback 走
     * [SchemeIdMap.previewTarget]，命中即预览命中 ID，未命中保持
     * fallback，与 [schemeStartupTarget] 在同一池下结果一致。
     * [prefKey] 默认为显式偏好（[schemePrefOrNull]）；设置页传入
     * 当前点选的方案 ID 做实时预览。
     */
    fun previewScheme(
        context: Context,
        prefKey: String? = schemePrefOrNull(context),
    ): String? {
        val pool = installedSchemePool(context) ?: return currentScheme(context)
        if (pool.isEmpty()) return currentScheme(context)
        val fallback = pool.firstOrNull() ?: return currentScheme(context)
        return SchemeIdMap.previewTarget(prefKey, pool, fallback) ?: fallback
    }

    /** 设置页写入方案偏好（纯设置写，不读引擎、不改键盘服务）。 */
    fun setScheme(context: Context, id: String) {
        val k = id.trim()
        if (k.isEmpty()) return
        prefs(context).edit().putString(MergePrefs.KEY_SCHEME, k).apply()
    }

    fun floatingScale(context: Context): Float =
        prefs(context).getFloat(MergePrefs.KEY_FLOATING_SCALE, FloatingKeyboard.SCALE_MEDIUM)

    /**
     * 悬浮形态总开关（读偏好真值，不经门控节流）：键盘视图每启输入时读一次，
     * 开则进窗内浮动形态、关则回普通全宽键盘。异常回关，绝不拖垮输入进程。
     */
    fun isFloatingOn(context: Context): Boolean = runCatching {
        prefs(context).getBoolean(MergePrefs.KEY_FLOATING_ON, false)
    }.getOrDefault(false)

    /** 悬浮位置/尺寸的比例存取（-1 未设时视图走默认起伏）。 */
    fun floatingStore(context: Context): FloatingGeometry.Store = runCatching {
        val p = prefs(context)
        FloatingGeometry.Store(
            xRatio = p.getFloat(MergePrefs.KEY_FLOATING_X_RATIO, FloatingGeometry.UNSET),
            yRatio = p.getFloat(MergePrefs.KEY_FLOATING_Y_RATIO, FloatingGeometry.UNSET),
            wRatio = p.getFloat(MergePrefs.KEY_FLOATING_W_RATIO, FloatingGeometry.UNSET),
            hRatio = p.getFloat(MergePrefs.KEY_FLOATING_H_RATIO, FloatingGeometry.UNSET),
        )
    }.getOrDefault(FloatingGeometry.Store())

    /** 拖动/缩放松手后把比例落盘；旋转后按比例重算，不保留旧像素。 */
    fun saveFloatingStore(context: Context, store: FloatingGeometry.Store) {
        runCatching {
            prefs(context).edit()
                .putFloat(MergePrefs.KEY_FLOATING_X_RATIO, store.xRatio)
                .putFloat(MergePrefs.KEY_FLOATING_Y_RATIO, store.yRatio)
                .putFloat(MergePrefs.KEY_FLOATING_W_RATIO, store.wRatio)
                .putFloat(MergePrefs.KEY_FLOATING_H_RATIO, store.hRatio)
                .apply()
        }
    }

    /**
     * F07 分体配置（读偏好真值）：激活态默认 automatic（仅宽面分），
     * 拆点与缺口走默认（行中点、自动缺口）；异常回默认，绝不拖垮输入进程。
     */
    fun splitConfiguration(context: Context): SplitConfiguration = runCatching {
        val activation = prefs(context)
            .getString(MergePrefs.KEY_SPLIT_ACTIVATION, MergePrefs.defaultFor(MergePrefs.KEY_SPLIT_ACTIVATION))
        SplitConfiguration(activation = SplitConfiguration.fromActivation(activation))
    }.getOrDefault(SplitConfiguration())

    /** F07 分体激活态写盘（off/automatic/always，非法值由读侧回落 automatic）。 */
    fun setSplitActivation(context: Context, activation: SplitConfiguration.Activation) {
        runCatching {
            prefs(context).edit()
                .putString(
                    MergePrefs.KEY_SPLIT_ACTIVATION,
                    SplitConfiguration.activationName(activation),
                ).apply()
        }
    }

    /**
     * 九键分体数字在右（§3.2-19：中缝对调按钮点一下换边并记住；
     * 默认左数字、右字母）。不进设置页，偏好只由对调按钮写。
     */
    fun isT9SplitNumbersRight(context: Context): Boolean = runCatching {
        prefs(context).getBoolean(MergePrefs.KEY_T9_SPLIT_NUMBERS_RIGHT, false)
    }.getOrDefault(false)

    /** 九键分体数字在右写盘（对调按钮用）。 */
    fun setT9SplitNumbersRight(context: Context, right: Boolean) {
        runCatching {
            prefs(context).edit()
                .putBoolean(MergePrefs.KEY_T9_SPLIT_NUMBERS_RIGHT, right)
                .apply()
        }
    }

    /** F07 单手模式（读偏好真值，0 关、1 左、2 右；异常回关）。 */
    fun oneHandMode(context: Context): OneHandMode = runCatching {
        OneHandMode.fromInt(prefs(context).getInt(MergePrefs.KEY_ONE_HAND_MODE, 0))
    }.getOrDefault(OneHandMode.OFF)

    /** F07 单手模式写盘。 */
    fun setOneHandMode(context: Context, mode: OneHandMode) {
        runCatching {
            prefs(context).edit().putInt(MergePrefs.KEY_ONE_HAND_MODE, mode.toInt()).apply()
        }
    }

    /** F07 横屏封顶居中开关（默认关）。 */
    fun isLandscapeCentered(context: Context): Boolean = runCatching {
        prefs(context).getBoolean(MergePrefs.KEY_LANDSCAPE_CENTER, false)
    }.getOrDefault(false)

    /** F07 横屏封顶居中开关写盘。 */
    fun setLandscapeCentered(context: Context, on: Boolean) {
        runCatching {
            prefs(context).edit().putBoolean(MergePrefs.KEY_LANDSCAPE_CENTER, on).apply()
        }
    }

    /** C20 空格滑行移光标开关（默认开，与现状行为一致）。 */
    fun isSpaceCursorDragEnabled(context: Context): Boolean = runCatching {
        prefs(context).getBoolean(MergePrefs.KEY_SPACE_CURSOR_DRAG, true)
    }.getOrDefault(true)

    /** C20 空格滑行移光标开关写盘。 */
    fun setSpaceCursorDragEnabled(context: Context, on: Boolean) {
        runCatching {
            prefs(context).edit().putBoolean(MergePrefs.KEY_SPACE_CURSOR_DRAG, on).apply()
        }
    }

    /** E01 上屏回退总开关（默认开，与现状行为一致）。 */
    fun isCommitRollbackEnabled(context: Context): Boolean = runCatching {
        prefs(context).getBoolean(MergePrefs.KEY_COMMIT_ROLLBACK, true)
    }.getOrDefault(true)

    /** E01 上屏回退总开关写盘。 */
    fun setCommitRollbackEnabled(context: Context, on: Boolean) {
        runCatching {
            prefs(context).edit().putBoolean(MergePrefs.KEY_COMMIT_ROLLBACK, on).apply()
        }
    }

    /** E01 上屏回退单次最多回退码点数（默认 500，钳在 50..1000）。 */
    fun commitRollbackMaxCodePoints(context: Context): Int = runCatching {
        prefs(context).getInt(MergePrefs.KEY_COMMIT_ROLLBACK_MAX, CommitRollback.DEFAULT_MAX_CODE_POINTS)
    }.getOrDefault(CommitRollback.DEFAULT_MAX_CODE_POINTS).coerceIn(50, 1000)

    /** E01 上屏回退单次最多回退码点数写盘（钳在 50..1000）。 */
    fun setCommitRollbackMaxCodePoints(context: Context, max: Int) {
        runCatching {
            prefs(context).edit()
                .putInt(MergePrefs.KEY_COMMIT_ROLLBACK_MAX, max.coerceIn(50, 1000)).apply()
        }
    }

    // ── 轻量功能（无重依赖，随开关即用） ──

    /** 剪贴板长文本分块：开关关闭时整段返回（保持旧行为）。 */
    fun chunkClipboard(context: Context, text: String): List<String> {
        if (!isClipboardChunkEnabled(context)) {
            return if (text.isEmpty()) emptyList() else listOf(text)
        }
        return ClipboardChunker.chunk(text)
    }

    fun fuzzyNormalize(context: Context, pinyin: String): String =
        if (isFuzzyEnabled(context)) FuzzySound.normalize(pinyin) else pinyin.lowercase()

    fun neighborCorrect(context: Context, key: Char): Char {
        if (!isNeighborCorrectEnabled(context)) return key.lowercaseChar()
        ensureNeighborLearnedLoaded(context)
        return NeighborCorrection.correct(key)
    }

    /**
     * F02 生产学习入口：退格删错键后立即重打邻键时由输入分发调用
     * （见 KeyActionHandler 的删后重打观测）；计数先入内存、随即
     * 落盘，重启后仍在。注意：设置页自检演示不得调本函数（会污染
     * 真实学习计数），演示走按方案隔离的 NeighborCorrection 直调。
     */
    fun neighborRecord(context: Context, wrong: Char, intended: Char) {
        if (!isNeighborCorrectEnabled(context)) return
        ensureNeighborLearnedLoaded(context)
        NeighborCorrection.recordMistake(wrong, intended)
        persistNeighborLearned(context)
    }

    /**
     * F15 计算器候选（门控，默认开）：返回格式化结果或 null。生产热
     * 路径由 RimeEngine.restoreCandidates 直接注入候选栏（text=结果、
     * comment=表达式，与计算器条点选只上屏结果一致）；本桥保留为
     * 设置层复用入口，与热路径同口径调用同一求值函数，且同受
     * [MergeFeatureGate.Feature.CALCULATOR] 门控。真机候选
     * 验证未验。
     */
    fun calculatorCandidate(text: String): String? =
        MergeFeatureGate.runIfEnabled(
            MergeFeatureGate.Feature.CALCULATOR,
            null,
        ) { CalculatorExpression.candidateForCandidateBar(text) }

    /**
     * F01 词库导入并写盘：解析（坏行跳过计数，不整批失败）→ 与既有
     * 磁盘词库 importTransactional 合并（同词取最大重量）→ 原子写盘
     * （先写临时文件再改名，失败时原文件不动）。落盘格式为 PLAIN
     * 「词 权重」逐行，可由 CandidateDict.parse 往返读取
     * （CandidateDict.serialize 保稳态排序）。
     * 诚实边界：本格式无编码列，不可直接作为 Rime 词库 live 导入
     * （librime import 需词+编码，编码来源未接入，RimeApi.
     * importUserDictLive 未在此接线）；本入口仅保证解析、合并与写盘
     * 真实可达，真机验证未验。
     */
    fun importUserDictToDisk(context: Context, text: String, name: String = "wanxiang"): String {
        // 输入有界：词库解析的单次输入超过上限直接拒绝，避免设置页主线程
        // 读入超大文本后整表解析/排序造成 ANR 与内存峰值。5000 条入口
        // 的存储上限决定了上限的量级，500_000 字符已留足正常词库余量。
        if (text.length > MAX_DICT_INPUT_CHARS) {
            return "导入失败：输入过大（>${MAX_DICT_INPUT_CHARS} 字符），请分批导入（磁盘词库未改动）"
        }
        val safeName = name.replace(USER_DICT_NAME_REGEX, "_").ifBlank { "wanxiang" }
        val dir = File(context.filesDir, "hime-userdict")
        val target = File(dir, "$safeName.txt")
        val tmp = File(dir, "$safeName.txt.tmp")
        val parsed = CandidateDict.parseWithSkipped(text, CandidateDict.Source.PLAIN)
        return try {
            dir.mkdirs()
            val existing = if (target.exists()) {
                // 既有文件同样设防：异常大文件直接拒绝，避免 readText 整体
                // 载入后才发现过大。本函数写盘的产物恒为有序 5000 条以内，
                // 2MB 已是数量级上的安全余量。
                if (target.length() > MAX_EXISTING_DICT_BYTES) {
                    return "导入失败：磁盘词库过大（>${MAX_EXISTING_DICT_BYTES} 字节），请先清理（磁盘词库未改动）"
                }
                CandidateDict.parseWithSkipped(target.readText(Charsets.UTF_8), CandidateDict.Source.PLAIN).entries
            } else {
                emptyList()
            }
            val merged = CandidateDict.importTransactional(existing, parsed.entries)
            tmp.writeText(CandidateDict.serialize(merged), Charsets.UTF_8)
            if (!tmp.renameTo(target)) {
                // renameTo 跨文件系统等极端路径失败时走流式拷贝落盘，
                // 不把完整词库再经 readText 字符串读回内存。
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            "已导入 ${parsed.entries.size} 条（跳过 ${parsed.skipped} 行），磁盘词库共 ${merged.size} 条，已写盘 ${target.absolutePath}"
        } catch (e: Exception) {
            try {
                if (tmp.exists()) tmp.delete()
            } catch (deleteError: Exception) {
                // P1-6：失败路径的清理失败也落盘（不再空 catch）。
                DiagLog.w("merge", "import_cleanup_delete_failed", mapOf("error" to deleteError.javaClass.simpleName), deleteError)
            }
            "导入失败：${e.message}（磁盘词库未改动）"
        }
    }

    /**
     * F01 词库导入进 Rime live：磁盘写盘（既有 [importUserDictToDisk]，
     * 原子写盘不动）＋ 编码派生 ＋ 引擎线程串行导入（见 [DictLiveImport]）。
     * live 失败不回滚磁盘写盘，结果里如实报数。
     */
    suspend fun importUserDictToDiskAndLive(context: Context, text: String, name: String = "wanxiang"): String =
        DictLiveImport.importDiskAndLive(context, text, name)

    fun schemePreset(id: String): SchemePresets.Preset? = SchemePresets.byId(id)

    fun schemePresets(): List<SchemePresets.Preset> = SchemePresets.all

    /** 外置期望映射（万象外 7 预设 → 期望 schema_id）：仅查询，不落引擎。 */
    fun presetExternalMapping(): Map<String, String> = SchemePresets.externalMapping()

    // ── F05/F06 键位生成与编辑回喂（纯函数，无门控） ──

    /**
     * F05 键位分组生成：按激活方案字母表产出 9/14/18/26 键分组。
     * 纯函数无门控，供设置页布局入口与自检调用；非法键数/空表返回空。
     * 与三仓真实视觉无关，不冒充 18 键视觉（见 KeyLayoutGen 头注）。
     */
    fun keyLayoutGenerate(keyCount: Int, alphabet: String): List<String> =
        KeyLayoutGen.generate(keyCount, alphabet)

    /** F05 分组完整性校验：每字母恰一次且无多余。 */
    fun keyLayoutIsValid(groups: List<String>, alphabet: String): Boolean =
        KeyLayoutGen.isValidPartition(groups, alphabet)

    /**
     * F05→键位回喂：把分组转为统一键位，并经 F06 重排/校验后返回。
     * stableId 为 "key_<原下标>"（重排只改顺序不改 ID）；生成为空、
     * 重排非法（丢键）或校验失败时返回空，不抛异常。
     */
    fun keyLayoutKeyDefs(
        keyCount: Int,
        alphabet: String,
        moves: List<Pair<Int, Int>> = emptyList(),
    ): List<LayoutImport.KeyDef> {
        val groups = keyLayoutGenerate(keyCount, alphabet)
        if (groups.isEmpty() || !keyLayoutIsValid(groups, alphabet)) return emptyList()
        val defs = groups.mapIndexed { i, g -> LayoutImport.KeyDef("key_$i", g) }
        val ids = defs.map { it.label }
        val reorderedIds = LayoutEditorModel.reorder(ids, moves) ?: return emptyList()
        if (!LayoutEditorModel.validateIds(reorderedIds)) return emptyList()
        val byId = defs.associateBy { it.label }
        return reorderedIds.mapNotNull { byId[it] }
    }

    /** F06 重排：只改顺序不改 ID，丢键直接拒绝（返回 null）。 */
    fun layoutEditorReorder(ids: List<String>, moves: List<Pair<Int, Int>>): List<String>? =
        LayoutEditorModel.reorder(ids, moves)

    // ── F05 自动键位生成（纯函数，无门控） ──

    /** F05：预设 id → 方案按键画像；目录外 id 返回 null。 */
    fun autoLayoutProfile(presetId: String): SchemaKeyProfile? =
        AutoLayoutGenerator.profileForPreset(presetId)

    /** F05：给一个预设生成 26 键布局；画像未知返回 null。 */
    fun autoLayoutKeys26(presetId: String): com.jobeen.hime.skin.layout.LayoutModel? {
        val schemaId = AutoLayoutGenerator.schemaIdForPreset(presetId) ?: return null
        val profile = AutoLayoutGenerator.profileForPreset(presetId) ?: return null
        val preset = SchemePresets.byId(presetId) ?: return null
        return AutoLayoutGenerator.keys26(schemaId, preset.name, profile)
    }

    /** F05：给一个预设生成笔画板；非笔画型返回 null。 */
    fun autoLayoutStrokes(presetId: String): com.jobeen.hime.skin.layout.LayoutModel? {
        val schemaId = AutoLayoutGenerator.schemaIdForPreset(presetId) ?: return null
        val profile = AutoLayoutGenerator.profileForPreset(presetId) ?: return null
        val preset = SchemePresets.byId(presetId) ?: return null
        return AutoLayoutGenerator.strokes(schemaId, preset.name, profile)
    }

    /** F05：给一个预设生成折叠布局（9/14/18）；非音节型返回 null。 */
    fun autoLayoutFolded(presetId: String, keyCount: Int): com.jobeen.hime.skin.layout.LayoutModel? {
        val schemaId = AutoLayoutGenerator.schemaIdForPreset(presetId) ?: return null
        val profile = AutoLayoutGenerator.profileForPreset(presetId) ?: return null
        val preset = SchemePresets.byId(presetId) ?: return null
        return AutoLayoutGenerator.folded(schemaId, preset.name, keyCount, profile)
    }

    /** F06 键 ID 校验：非空、无重复、无空白项。 */
    fun layoutEditorValidateIds(ids: List<String>): Boolean =
        LayoutEditorModel.validateIds(ids)

    // ── 重功能（门控，未开启返回默认值且不初始化） ──

    /** 悬浮几何（门控默认关）：clamp 已被键盘窗几何复用，键盘视图的悬浮帧走 FloatingGeometry 真形态。 */
    fun floatingFrame(
        context: Context, x: Int, y: Int, w: Int, h: Int, screenW: Int, screenH: Int,
    ): FloatingKeyboard.Frame = MergeFeatureGate.runIfEnabled(
        MergeFeatureGate.Feature.FLOATING,
        FloatingKeyboard.Frame(0, 0, 0, 0),
    ) {
        FloatingKeyboard.clamp(x, y, w, h, screenW, screenH)
    }

    /** 悬浮尺寸（门控默认关）：sized 几何供设置页预览；关时返回 0 to 0。 */
    fun floatingSize(context: Context, screenW: Int, baseHeight: Int): Pair<Int, Int> =
        MergeFeatureGate.runIfEnabled(
            MergeFeatureGate.Feature.FLOATING,
            0 to 0,
        ) {
            FloatingKeyboard.sized(floatingScale(context), screenW, baseHeight)
        }

    /** F08 常用句学习开关（偏好，默认关）。 */
    fun isSentenceLearningEnabled(context: Context): Boolean =
        prefs(context).getBoolean(MergePrefs.KEY_SENTENCE_LEARNING, false)

    /** F08 常用句学习开关写盘（候选页入口）。 */
    fun setSentenceLearningEnabled(context: Context, enabled: Boolean) {
        runCatching {
            prefs(context).edit().putBoolean(MergePrefs.KEY_SENTENCE_LEARNING, enabled).apply()
        }
    }

    /**
     * F08 记录一次整句上屏（纯函数）：编码 + 句子 + 时刻 → 新编码；
     * 未开启／密码框／空句返回原编码。7 天 3 次口径见 [SentenceLearner]。
     */
    fun recordLearnedSentence(
        encoded: String,
        sentence: String,
        nowMs: Long,
        isPasswordField: Boolean,
        learningEnabled: Boolean,
    ): String {
        val learner = SentenceLearner()
        learner.restore(SentenceLearnStore.decode(encoded))
        if (!learner.record(sentence, nowMs, isPasswordField, learningEnabled)) return encoded
        return SentenceLearnStore.encode(learner.snapshot())
    }

    /** F08 已学整句建议（纯函数）：窗口内满 3 次的整句，按次数降序。 */
    fun learnedSentenceSuggestions(
        encoded: String,
        nowMs: Long,
        learningEnabled: Boolean,
    ): List<String> {
        if (!learningEnabled) return emptyList()
        val learner = SentenceLearner()
        learner.restore(SentenceLearnStore.decode(encoded))
        return learner.suggestions(nowMs)
    }

    /**
     * F08 记录一次整句上屏并落盘（偏好）：未开启／密码框时不写盘。
     * 只记已上屏整句与时间戳，不记输入过程与凭证。
     */
    fun recordLearnedSentencePersisted(
        context: Context,
        sentence: String,
        nowMs: Long,
        isPasswordField: Boolean,
    ) {
        if (!isSentenceLearningEnabled(context) || isPasswordField) return
        runCatching {
            val raw = prefs(context).getString(MergePrefs.KEY_SENTENCE_LEARNED, "").orEmpty()
            val next = recordLearnedSentence(raw, sentence, nowMs, isPasswordField, true)
            if (next != raw) {
                prefs(context).edit().putString(MergePrefs.KEY_SENTENCE_LEARNED, next).apply()
            }
        }
    }

    /** F08 候选降权一次并落盘（偏好）：计数 +1，上限 99 次。 */
    fun demoteCandidatePersisted(context: Context, text: String) {
        if (text.isEmpty()) return
        runCatching {
            val raw = prefs(context).getString(MergePrefs.KEY_CANDIDATE_DEMOTED, "").orEmpty()
            val counts = CandidateWeightStore.decode(raw).toMutableMap()
            counts[text] = ((counts[text] ?: 0) + 1).coerceAtMost(CandidateWeightStore.MAX_COUNT)
            prefs(context).edit()
                .putString(MergePrefs.KEY_CANDIDATE_DEMOTED, CandidateWeightStore.encode(counts))
                .apply()
        }
    }

    /**
     * C05 硬件键盘按键判定（纯函数，无门控）：输入法服务 `onKeyDown`
     * 与设置页自检共用同一判定；无门控——判定本身不初始化任何
     * 重依赖，开关由 [HardwareKeyboardOptions] 逐项管。
     */
    fun hardwareKeyboardAction(
        keyCode: Int,
        metaState: Int,
        action: Int,
        repeatCount: Int,
        options: HardwareKeyboardOptions,
        isComposing: Boolean,
        isAsciiMode: Boolean,
        isPasswordField: Boolean,
    ): HardwareKeyboardShortcuts.HardwareKeyboardAction =
        HardwareKeyboardShortcuts.resolve(
            keyCode, metaState, action, repeatCount,
            options, isComposing, isAsciiMode, isPasswordField,
        )

    /**
     * C05 光标跟随候选条放置（纯函数，无门控）：只算位置，不碰视图；
     * 真浮动候选视图待悬浮宿主合入后挂接，此处只供设置页自检与
     * 悬浮宿主调用，不得宣称已上屏。
     */
    fun hardwareCandidatePlacement(
        anchor: HardwareKeyboardCandidateFollow.CursorAnchor?,
        cardW: Int,
        cardH: Int,
        viewportW: Int,
        viewportH: Int,
        editor: HardwareKeyboardCandidateFollow.CursorAnchor?,
        options: HardwareKeyboardOptions,
    ): HardwareKeyboardCandidateFollow.Placement =
        HardwareKeyboardCandidateFollow.place(
            anchor, cardW, cardH, viewportW, viewportH, editor, options,
        )

    /** C05 外接键盘状态条文本（纯函数，无门控）：只显状态，不显输入内容。 */
    fun hardwareKeyboardStatusText(
        connected: Boolean,
        schemeLabel: String?,
        asciiMode: Boolean,
        punctFullWidth: Boolean,
        voiceActive: Boolean?,
    ): String = HardwareKeyboardStatus(
        connected, schemeLabel, asciiMode, punctFullWidth, voiceActive,
    ).statusText()

    fun clipboardSyncDiff(
        local: List<ClipboardSync.Entry>, remote: List<ClipboardSync.Entry>,
    ): ClipboardSync.Diff = MergeFeatureGate.runIfEnabled(
        MergeFeatureGate.Feature.CLIPBOARD_SYNC,
        ClipboardSync.Diff(emptyList(), emptyList(), emptyList()),
    ) {
        ClipboardSync.diff(local, remote)
    }

    fun assistantPrompt(intent: Assistant.Intent, contextText: String): String =
        MergeFeatureGate.runIfEnabled(
            MergeFeatureGate.Feature.AI_ASSISTANT, "",
        ) {
            Assistant.buildPrompt(intent, contextText)
        }

    /** 命令字面量解析（纯函数，无门控）：设置页自检调用，防止整函数被裁。 */
    fun assistantParseIntent(command: String): String =
        Assistant.parseIntent(command).name

    /** 回复清洗（纯函数，无门控）：设置页自检调用，防止整函数被裁。 */
    fun assistantCleanReply(reply: String): String =
        Assistant.cleanReply(reply)

    /**
     * 助手端点（设置偏好 merge_ai_endpoint，默认空＝未配置）。
     * 未配置时输入路径绝不发起网络调用（见 InputPathRouter.buildAssistantRequest）。
     */
    fun assistantEndpoint(context: Context): String =
        prefs(context).getString(MergePrefs.KEY_AI_ENDPOINT, "")?.trim().orEmpty()

    /**
     * 外部引擎端点字面量（内存形态，见 [ExternalEndpointCodec]）。
     * 格式见 EngineLink.parseTarget：`host:port` 或 `host:port|token`。
     * 落盘形态是 `host:port` 或 `host:port|enc:v1:…`，此处已解密回内存形态；
     * 旧明文存量原样返回（设置页进入时加密回写，见
     * [migrateLegacyExternalEndpointIfNeeded]）。未配置时输入路径走
     * 编解码回显、不建连；本函数只读偏好、不联网。
     */
    fun externalEndpoint(context: Context): String =
        ExternalEndpointCodec.decodeStored(
            prefs(context).getString(MergePrefs.KEY_EXTERNAL_ENDPOINT, "")?.trim().orEmpty(),
        )

    /**
     * 外部引擎 Target（偏好解析，空/非法返回 null）：供异步调用方传入
     * InputPathRouter.externalIpc；绝不在输入热路径同步调用联网入口。
     */
    fun externalTarget(context: Context): EngineLink.Target? =
        EngineLink.parseTarget(externalEndpoint(context))

    /**
     * 写 AI 端点偏好（trim 后写盘，空=未配置）。纯设置写：不校验、
     * 不联网、不自动连；合法性由设置页保存时校验（AiHttp 准入）。
     */
    fun setAssistantEndpoint(context: Context, value: String) {
        prefs(context).edit().putString(MergePrefs.KEY_AI_ENDPOINT, value.trim()).apply()
    }

    /**
     * 写外部端点偏好（trim 后写盘，空=未配置）。纯设置写：不校验、
     * 不联网、不自动连；合法性由设置页保存时校验（EngineLink 解析）。
     * token 经 [ExternalEndpointCodec] 加密后落盘；非法格式或 Keystore
     * 不可用时不写盘、返 false（绝不回退明文）；空清键返 true。
     */
    fun setExternalEndpoint(context: Context, value: String): Boolean {
        val trimmed = value.trim()
        if (trimmed.isEmpty()) {
            prefs(context).edit().remove(MergePrefs.KEY_EXTERNAL_ENDPOINT).apply()
            return true
        }
        val stored = ExternalEndpointCodec.encodeStored(trimmed) ?: return false
        prefs(context).edit().putString(MergePrefs.KEY_EXTERNAL_ENDPOINT, stored).apply()
        return true
    }

    /**
     * 旧明文 token 存量一次性加密回写（G7-P1-1）：无 token／已是密文／
     * 空时 no-op；加密失败（Keystore 不可用）原样保留，下次再试，绝不丢
     * 配置。由设置页进入时调一次，不在 getter 里写回（与
     * UserDictPrefs.migrateLegacyPasswordIfNeeded 同口径）。
     */
    fun migrateLegacyExternalEndpointIfNeeded(context: Context) {
        val stored = prefs(context).getString(MergePrefs.KEY_EXTERNAL_ENDPOINT, "")?.trim().orEmpty()
        if (stored.isEmpty() || '|' !in stored) return
        val idx = stored.indexOf('|')
        val hostPort = stored.substring(0, idx)
        val tokenPart = stored.substring(idx + 1)
        if (tokenPart.isEmpty()) return
        if (ExternalEndpointCodec.isEncrypted(tokenPart)) {
            // 已是密文：只在旧别名下可解时才加密回写到新别名。
            if (!ExternalEndpointCodec.needsAliasMigration(tokenPart)) return
            val plain = ExternalEndpointCodec.decryptFromStorage(tokenPart)
            if (plain.isEmpty()) return
            val reEncrypted = ExternalEndpointCodec.encryptForStorage(plain) ?: return
            prefs(context).edit().putString(MergePrefs.KEY_EXTERNAL_ENDPOINT, "$hostPort|$reEncrypted").apply()
            return
        }
        val encrypted = ExternalEndpointCodec.encryptForStorage(tokenPart) ?: return
        prefs(context).edit().putString(MergePrefs.KEY_EXTERNAL_ENDPOINT, "$hostPort|$encrypted").apply()
    }

    /**
     * 拼保存端点字面量（纯函数，G7-P3-1 设置页两字段共用）：
     * 新 token 非空则替换、留空则沿用已存 token；host 与 token 均空
     * 返回 ""（清配置）；host 空而 token 非空、或拼后非法，返回 null。
     * 清 token 不单独提供：留空＝保持，须清 token 时清空 host 字段整体清配置。
     */
    fun buildExternalEndpointLiteral(hostPort: String, newToken: String, preservedToken: String?): String? {
        val host = hostPort.trim()
        val token = newToken.trim()
        if (host.isEmpty()) return if (token.isEmpty()) "" else null
        val kept = token.ifEmpty { preservedToken.orEmpty() }
        val literal = if (kept.isEmpty()) host else "$host|$kept"
        return if (EngineLink.parseTarget(literal) != null) literal else null
    }

    /** 输入路径路由（带脚本门控）：/script 窄拦截见 InputPathRouter 注释。 */
    fun inputPathDecision(
        text: String,
        aiEnabled: Boolean,
        externalEnabled: Boolean,
        multilangEnabled: Boolean,
        scriptEnabled: Boolean,
    ): InputPathRouter.RouteDecision =
        InputPathRouter.decideCommit(text, aiEnabled, externalEnabled, multilangEnabled, scriptEnabled)

    /**
     * 输入路径路由：键序决策（带当前方案）。粤语方案激活且已安装时键序
     * 标记粤语引擎，不再恒透传；其余沿用字符类别路由预览。
     */
    fun inputSequenceDecision(
        sequence: String,
        multilangEnabled: Boolean,
        activeSchemeId: String?,
        activeSchemeInstalled: Boolean,
    ): InputPathRouter.RouteDecision =
        InputPathRouter.decideSequence(sequence, multilangEnabled, activeSchemeId, activeSchemeInstalled)

    /**
     * 粤语方案是否激活：当前方案偏好为粤语、且启用表里有粤语。
     * 仅两次 SharedPreferences 内存读（热路径可用）；严格的磁盘已装池
     * 校验在切换时（MultilangInstall.switchTarget）与输入启动时
     * （SchemeIdMap.startupTarget）做，这里只给键序决策提供激活信号。
     */
    fun isJyutpingActive(context: Context): Boolean {
        val current = currentScheme(context).trim().lowercase()
        if (current != MultilangSchemes.JYUTPING_ID) return false
        val enabled = runCatching {
            context.applicationContext.getSharedPreferences(
                SchemaManager.PREFS_NAME,
                Context.MODE_PRIVATE,
            ).getString(SchemaManager.KEY_ENABLED_IDS, "").orEmpty()
                .split(",").map { it.trim().lowercase() }
        }.getOrDefault(emptyList())
        return MultilangSchemes.JYUTPING_ID in enabled
    }

    fun multilangRoute(text: String): String = MergeFeatureGate.runIfEnabled(
        MergeFeatureGate.Feature.MULTILANG_ENGINE, MultilangEngine.DEFAULT_ENGINE,
    ) {
        MultilangEngine.route(text)
    }

    /**
     * 外部编解码（门控默认关）：编码/解码纯函数。已配置端点时生产输入
     * 热路径（KeyActionHandler）经 runExternalAsync 异步真建连（握手/鉴权，
     * 见 InputPathRouter.externalIpc），未配置端点时只走 codecEcho 回显、
     * 不同步联网；回显本身不是真 IPC，只保留为未配置时的回退与测试桩。
     */
    fun externalEncode(text: String): ByteArray = MergeFeatureGate.runIfEnabled(
        MergeFeatureGate.Feature.EXTERNAL_ENGINE, ByteArray(0),
    ) {
        ExternalEngine.encode(text)
    }

    /** 外部解码（门控默认关）：关时返回空，与 encode 对应。 */
    fun externalDecode(bytes: ByteArray): String = MergeFeatureGate.runIfEnabled(
        MergeFeatureGate.Feature.EXTERNAL_ENGINE, "",
    ) {
        ExternalEngine.decode(bytes)
    }

    /** 脚本校验（PREVIEW，门控默认关）：清单校验 + /script 窄拦截经 ScriptExecutor.runBuiltin 可达；完整 JS 引擎见 [JsToolbarRuntime]（F16，工具栏插件真执行）。 */
    fun scriptValidate(
        name: String, version: String, commands: List<ScriptExtension.Command>,
    ): String? = MergeFeatureGate.runIfEnabled(
        MergeFeatureGate.Feature.SCRIPT_EXT, "disabled",
    ) {
        ScriptExtension.validate(name, version, commands)
    }

    /**
     * JS 工具栏插件导入（F16，门控 SCRIPT_EXT）：真引擎识别 → 落盘 →
     * 目录失效。识别失败直接返回原因，不落盘；保存失败同样返回失败，
     * 不留半个插件。导入即启用；声明确认对话框由设置页在调本函数前
     * 按识别结果展示（本函数只做识别与落盘，不弹 UI）。
     */
    fun jsToolbarImport(
        context: Context,
        script: String,
        sourceName: String,
    ): JsToolbarRuntime.ImportResult {
        if (!MergeFeatureGate.isEnabled(MergeFeatureGate.Feature.SCRIPT_EXT)) {
            return JsToolbarRuntime.ImportResult.Failure(
                JsPluginImportPolicy.Reason.LOAD_FAILED, "script extension disabled",
            )
        }
        val store = JsPluginStore(context.filesDir)
        val inspected = JsToolbarRuntime().inspect(script, importedIds = store.importedIds())
        if (inspected !is JsToolbarRuntime.ImportResult.Success) return inspected
        val record = JsPluginRecord(
            inspected.meta, sourceName, System.currentTimeMillis(),
        )
        if (!store.save(record, script)) {
            return JsToolbarRuntime.ImportResult.Failure(
                JsPluginImportPolicy.Reason.LOAD_FAILED, "save failed",
            )
        }
        JsPluginCatalog.invalidate()
        return inspected
    }

    /** JS 工具栏插件列表（F16，门控 SCRIPT_EXT）：关时返回空，不读盘。 */
    fun jsToolbarList(context: Context): List<JsPluginRecord> =
        MergeFeatureGate.runIfEnabled(
            MergeFeatureGate.Feature.SCRIPT_EXT, emptyList(),
        ) {
            JsPluginStore(context.filesDir).list()
        }

    /** JS 工具栏插件删除（F16，门控 SCRIPT_EXT）：脚本与元数据一起删，密钥按插件清掉，目录失效。 */
    fun jsToolbarDelete(context: Context, pluginId: String): Boolean =
        MergeFeatureGate.runIfEnabled(
            MergeFeatureGate.Feature.SCRIPT_EXT, false,
        ) {
            val id = pluginId.removePrefix(JsPluginMeta.PROVIDER_ID_PREFIX)
            val prefs = com.jobeen.hime.base.speech.cloud.SharedPrefsStore(
                context, JsPluginStore.DIR_NAME,
            )
            JsPluginSecrets.deleteForPlugin(JsToolbarSecretStore(prefs), "js:$id")
            val deleted = JsPluginStore(context.filesDir).delete(id)
            if (deleted) JsPluginCatalog.invalidate()
            deleted
        }

    fun backupBuild(entries: List<UnifiedBackup.Entry>): UnifiedBackup.Manifest? =
        MergeFeatureGate.runIfEnabled(
            MergeFeatureGate.Feature.BACKUP, null,
        ) {
            UnifiedBackup.build(entries)
        }

    fun backupVerify(manifest: UnifiedBackup.Manifest): Boolean =
        MergeFeatureGate.runIfEnabled(
            MergeFeatureGate.Feature.BACKUP, false,
        ) {
            UnifiedBackup.verify(manifest)
        }

    /** 备份打包：门控开启时经 [BackupCodec] 组装清单并写入 Store。 */
    fun backupPack(entries: List<UnifiedBackup.Entry>, store: BackupIo.Store): Boolean =
        MergeFeatureGate.runIfEnabled(
            MergeFeatureGate.Feature.BACKUP, false,
        ) {
            BackupCodec.packEntries(entries, store)
        }

    /** 备份还原：门控开启时经 [BackupCodec] 读回已校验清单。 */
    fun backupUnpack(store: BackupIo.Store): UnifiedBackup.Manifest? =
        MergeFeatureGate.runIfEnabled(
            MergeFeatureGate.Feature.BACKUP, null,
        ) {
            BackupCodec.unpackVerified(store)
        }

    /**
     * F14：统一备份的加密清单打包——先经 [BackupCodec] 组装清单
     * （含每条 SHA-256 校验和），再把清单明文整体用口令加密
     * （[BackupManager.encryptBytes]，与 .jbk 备份同一套 JSON 头部
     * 格式：PBKDF2 派生＋头部作 GCM AAD），以单个 `backup.enc` 落盘。
     * 篡改、口令错误、迭代数越界时加密返回 null，本函数返回 false，
     * 磁盘不留半包。iterations 只供单测加速，生产用默认值。codec 只供
     * JVM 单测注入 JDK 实现，生产默认 Android 实现。
     */
    fun backupPackEncrypted(
        entries: List<UnifiedBackup.Entry>,
        store: BackupIo.Store,
        password: CharArray,
        iterations: Int = BackupManager.DEFAULT_ITERATIONS,
        codec: Base64Codec = AndroidBase64Codec,
    ): Boolean = MergeFeatureGate.runIfEnabled(
        MergeFeatureGate.Feature.BACKUP, false,
    ) {
        val tmp = BackupIo.MemoryStore()
        if (!BackupCodec.packEntries(entries, tmp)) return@runIfEnabled false
        val manifestBytes = tmp.read("manifest.txt") ?: return@runIfEnabled false
        val blob = BackupManager.encryptBytes(manifestBytes, password, iterations, codec)
            ?: return@runIfEnabled false
        store.write("backup.enc", blob)
    }

    /**
     * F14：[backupPackEncrypted] 的逆向——口令解密（GCM tag 校验
     * 失败即 null，篡改与口令错误诚实返回 null，不写脏数据），再
     * 经 [BackupCodec] 二次校验清单摘要与结构。解密后先在内存
     * Store 里补写 manifest.digest，复用同一条校验链，不另发明格式。
     */
    fun backupUnpackEncrypted(
        store: BackupIo.Store,
        password: CharArray,
        codec: Base64Codec = AndroidBase64Codec,
    ): UnifiedBackup.Manifest? =
        MergeFeatureGate.runIfEnabled(
            MergeFeatureGate.Feature.BACKUP, null,
        ) {
            val blob = store.read("backup.enc") ?: return@runIfEnabled null
            val plain = BackupManager.decryptBytes(blob, password, codec) ?: return@runIfEnabled null
            unpackDecryptedManifest(plain, BackupCodec::unpackVerified)
        }

    /** F14：加密清单的还原专用版——解密校验后去掉设备本地条目，调用方只写返回清单的条目。 */
    fun backupUnpackEncryptedForRestore(
        store: BackupIo.Store,
        password: CharArray,
        codec: Base64Codec = AndroidBase64Codec,
    ): UnifiedBackup.Manifest? =
        MergeFeatureGate.runIfEnabled(
            MergeFeatureGate.Feature.BACKUP, null,
        ) {
            val blob = store.read("backup.enc") ?: return@runIfEnabled null
            val plain = BackupManager.decryptBytes(blob, password, codec) ?: return@runIfEnabled null
            unpackDecryptedManifest(plain, BackupCodec::unpackForRestore)
        }

    /**
     * 解密后的清单进内存 Store 补写 manifest.digest 再解包：
     * [backupUnpackEncrypted] 与 [backupUnpackEncryptedForRestore]
     * 共用此步，只差最后的解包口（全量校验／去掉设备本地条目）。
     */
    private fun unpackDecryptedManifest(
        plain: ByteArray,
        unpack: (BackupIo.Store) -> UnifiedBackup.Manifest?,
    ): UnifiedBackup.Manifest? {
        val tmp = BackupIo.MemoryStore()
        if (!tmp.write("manifest.txt", plain)) return null
        if (!tmp.write("manifest.digest", BackupIo.sha256(plain).toByteArray(Charsets.UTF_8))) return null
        return unpack(tmp)
    }

    /**
     * F14：统一备份的生产全量出包——门控开启时经 [BackupManager]
     * 采集设置／剪贴板／常用语／选词偏好／输入统计／布局主题／用户词库
     * （逐库文本快照）并口令加密，返回完整备份文件字节（头部＋GCM 密文）。
     * 此前 backup_unified 只有清单演示，无生产调用；此函数把真系统接进登记路径。失败返回 null。
     */
    suspend fun backupFullCreate(password: CharArray): ByteArray? {
        if (!MergeFeatureGate.isEnabled(MergeFeatureGate.Feature.BACKUP)) return null
        return try {
            BackupManager.createBackup(password).bytes
        } catch (e: Exception) {
            // EXT-P2-1：空 catch 吞异常——失败要留日志（事件＋异常类名），不只返回 null。
            DiagLog.w("merge", "backup_full_create_failed", mapOf("error" to e.javaClass.simpleName), e)
            null
        }
    }

    /**
     * F14：统一备份的生产全量还原——门控开启时经 [BackupManager]
     * 解密、逐项核对清单、合并写回。返回还原时跳过的孤儿 AI 消息
     * 条数；口令错误／文件篡改／清单不符时返回 null（不写脏数据）。
     */
    suspend fun backupFullRestore(bytes: ByteArray, password: CharArray): Int? {
        if (!MergeFeatureGate.isEnabled(MergeFeatureGate.Feature.BACKUP)) return null
        return try {
            BackupManager.restoreBackup(bytes, password).skippedAiMessages
        } catch (e: Exception) {
            // EXT-P2-1：空 catch 吞异常——失败要留日志（事件＋异常类名），不只返回 null。
            DiagLog.w("merge", "backup_full_restore_failed", mapOf("error" to e.javaClass.simpleName), e)
            null
        }
    }

    fun parseLayoutYaml(text: String): List<LayoutImport.KeyDef> =
        MergeFeatureGate.runIfEnabled(
            MergeFeatureGate.Feature.LAYOUT_CONVERT, emptyList(),
        ) {
            LayoutImport.parseYaml(text)
        }

    fun parseLayoutIni(text: String): List<LayoutImport.KeyDef> =
        MergeFeatureGate.runIfEnabled(
            MergeFeatureGate.Feature.LAYOUT_CONVERT, emptyList(),
        ) {
            LayoutImport.parseIni(text)
        }

    fun layoutToYaml(keys: List<LayoutImport.KeyDef>): String =
        MergeFeatureGate.runIfEnabled(
            MergeFeatureGate.Feature.LAYOUT_CONVERT, "",
        ) {
            LayoutConvert.toYaml(keys)
        }

    fun layoutToDvorak(keys: List<LayoutImport.KeyDef>): List<LayoutImport.KeyDef> =
        MergeFeatureGate.runIfEnabled(
            MergeFeatureGate.Feature.LAYOUT_CONVERT, emptyList(),
        ) {
            LayoutConvert.toDvorak(keys)
        }


    // ── 布局应用 / 模糊音补丁 / 皮肤包真装配（布局转换门控） ──

    /** 模糊音启用组：偏好逗号分隔，空偏好走全组。 */
    fun fuzzyGroups(context: Context): Set<String> {
        val raw = prefs(context).getString(MergePrefs.KEY_FUZZY_GROUPS, "").orEmpty().trim()
        if (raw.isEmpty()) return FuzzySound.GROUP_IDS.toSet()
        val parsed = raw.split(',').map { it.trim() }.filter { it in FuzzySound.GROUP_IDS }
        return parsed.toSet()
    }

    fun setFuzzyGroups(context: Context, groups: Set<String>) {
        val valid = groups.filter { it in FuzzySound.GROUP_IDS }
        prefs(context).edit().putString(MergePrefs.KEY_FUZZY_GROUPS, valid.joinToString(",")).apply()
    }

    /**
     * 模糊音补丁写入当前方案：写 <schema>.custom.yaml 的 speller/algebra
     * 块并部署生效。返回部署结果（true=已部署 COMPLETED）；文件写成功
     * 但部署失败时仍返回 false，调用方按失败提示（引擎下次部署会带上）。
     * schemaId 非空时写指定方案；空时用当前方案（schemePrefOrNull 优先）。
     */
    suspend fun applyFuzzyPatch(context: Context, schemaId: String = ""): Boolean {
        val schema = schemaId.trim().ifEmpty {
            schemePrefOrNull(context) ?: currentScheme(context)
        }
        if (!SchemeEnabled.isValidSchemaId(schema)) return false
        val groups = fuzzyGroups(context)
        val file = File(DataManager.userDataDir, "$schema.custom.yaml")
        val ok = runCatching {
            val existing = if (file.exists()) file.readText() else null
            AtomicFiles.write(file, FuzzyPatch.applyToCustomYaml(existing, groups))
            true
        }.getOrDefault(false)
        if (!ok) return false
        val engine = EngineFactory.current() as? RimeEngine ?: return false
        val deployed = engine.deployAndAwait(60_000, acquireUpdateImportGate = false)
        return deployed == com.jobeen.hime.data.manager.DeployAwaitResult.COMPLETED
    }

    /** 当前自定义布局 id（空 = 未应用）。 */
    fun currentCustomLayout(context: Context): String =
        prefs(context).getString(MergePrefs.KEY_CURRENT_CUSTOM_LAYOUT, "").orEmpty().trim()

    fun setCurrentCustomLayout(context: Context, id: String) {
        prefs(context).edit()
            .putString(MergePrefs.KEY_CURRENT_CUSTOM_LAYOUT, id.trim()).apply()
    }

    /** 最近应用的皮肤包布局 id（空 = 未应用）。 */
    fun currentBdsSkin(context: Context): String =
        prefs(context).getString(MergePrefs.KEY_BDS_SKIN, "").orEmpty().trim()

    /**
     * 布局文本应用到键盘：解析（YAML/INI）→ 装行 → 落自定义布局存储
     * → 设当前布局。门控关闭或解析为空返回 false，绝不写盘。
     */
    fun applyLayoutFromYaml(context: Context, text: String, layoutId: String): Boolean =
        MergeFeatureGate.runIfEnabled(MergeFeatureGate.Feature.LAYOUT_CONVERT, false) {
            applyLayoutKeys(context, LayoutImport.parseYaml(text), layoutId)
        }

    fun applyLayoutFromIni(context: Context, text: String, layoutId: String): Boolean =
        MergeFeatureGate.runIfEnabled(MergeFeatureGate.Feature.LAYOUT_CONVERT, false) {
            applyLayoutKeys(context, LayoutImport.parseIni(text), layoutId)
        }

    private fun applyLayoutKeys(
        context: Context,
        keys: List<LayoutImport.KeyDef>,
        layoutId: String,
    ): Boolean {
        val id = layoutId.trim()
        if (!CustomLayoutStore.isValidId(id) || keys.isEmpty()) return false
        val rows = LayoutRows.build(keys)
        if (rows.isEmpty()) return false
        val compat = CompatLayout(
            layoutId = id,
            name = id,
            rows = rows.map { row ->
                row.map { CompatKey(label = it.label, widthWeight = it.width, text = it.text) }
            },
            style = CompatStyleSnapshot(),
        )
        if (!CustomLayoutStore.save(context, compat)) return false
        setCurrentCustomLayout(context, id)
        return true
    }

    /**
     * 皮肤导入（F10）：皮肤包 / YAML 主题 / 外观·布局 JSON 直读导入。
     * 导入本身不设门控（纯文件操作）；激活才放行生产路径（见 [activateSkin]）。
     * 返回快照（外观-only 导入暂无布局时为 null）与 issue 列表。
     */
    fun importSkin(
        context: Context,
        bytes: ByteArray,
        fileName: String,
        hintId: String? = null,
    ): SkinImporter.ImportResult {
        return runCatching {
            SkinImporter.import(App.skinLibraryDir, bytes, fileName, hintId)
        }.getOrElse { e ->
            SkinImporter.ImportResult(
                null, null,
                listOf(skinReadIssue("import_failed", e.message ?: "导入失败", hintId ?: fileName)),
            )
        }
    }

    /**
     * 皮肤激活：登记激活 + 开启布局转换门控（生产路径放行）+ 设当前布局。
     * 激活要求快照有布局；外观-only 登记返回 false。
     * B3 互斥：导入皮肤与内置主题包二选一，激活皮肤时清生效包家族
     * （SkinLibraryPrefs 的 active_pack_family），不留双生效。
     * S17：同时清编辑器覆盖层内存快照（paired invalidate）——
     * 否则真机 resolve() 里旧草稿仍在、无快照分支时盖掉新皮肤配色；
     * 只清内存，覆盖层文件留在盘上，停用皮肤后 ensureLoaded 仍可重载。
     * M-U2/P-02：皮肤激活即一次皮肤应用事务，以
     * `measureStage(SKIN_APPLY)` 计时；与 `SkinSnapshotStore.applyDraft`
     * 是两条互斥的应用路径（编辑器应用／皮肤激活），不双记。
     */
    fun activateSkin(context: Context, skinId: String): Boolean =
        PerfMonitor.measureStage(PerfMonitor.Event.SKIN_APPLY) {
            val root = App.skinLibraryDir
            SkinSnapshotFactory.configure(root)
            val snapshot = SkinSnapshotFactory.peek(skinId)
            activateSkinTransaction(
                hasUsableLayout = snapshot != null &&
                    snapshot.layout.rows.isNotEmpty(),
                setActivated = { SkinCatalog.setActivated(root, skinId) },
            ) {
                SkinLibraryPrefs.setActivePackFamily(context, null)
                // S17：同步清编辑器覆盖层内存快照（见上方 doc）。
                SkinSnapshotStore.peek()?.let { SkinSnapshotStore.invalidate(it.skinId) }
                setFeature(context, MergeFeatureGate.Feature.LAYOUT_CONVERT, true)
                setCurrentCustomLayout(context, skinId)
                prefs(context).edit().putString(MergePrefs.KEY_BDS_SKIN, skinId).apply()
                // M-R8：皮肤激活即换主题图集，图片缓存世代失效，在途的旧图
                // 解码结果作废（包家族清口本身未变时不触发失效，见下）。
                SkinImageStore.invalidate()
            }
        }

    /**
     * 激活事务顺序（纯逻辑接缝，可单测）：先判布局可用（快照存在
     * 且行数非空），不满足直接 false 且零副作用；再登记激活，
     * 失败同样零副作用；两关都过才执行其余副作用并返回 true。
     * 旧口径把行数判定放副作用之后，0 行布局返回 false 却已激活。
     */
    internal fun activateSkinTransaction(
        hasUsableLayout: Boolean,
        setActivated: () -> Boolean,
        applySideEffects: () -> Unit,
    ): Boolean {
        if (!hasUsableLayout) return false
        if (!setActivated()) return false
        applySideEffects()
        return true
    }

    /** 当前激活的导入皮肤登记条目（无激活返回 null；B3 停用入口的展示源）。 */
    fun activeSkin(): SkinCatalog.Entry? =
        SkinCatalog.active(App.skinLibraryDir)

    /**
     * 停用导入皮肤（B3 停用入口）：清登记激活态 + 失效内存快照 +
     * 清属于该皮肤的当前自定义布局与 BDS 记录。用户手制布局（当前
     * 布局 id 不是该皮肤 id）不受影响；无激活皮肤时直接返回 true。
     * 写盘失败返回 false（调用方提示重试，不谎报已停用）。
     * 注意：布局转换门控（LAYOUT_CONVERT）不动——它是用户级功能
     * 开关，停用皮肤不擅自关。
     */
    fun deactivateSkin(context: Context): Boolean {
        val root = App.skinLibraryDir
        val active = SkinCatalog.active(root)
        if (!SkinCatalog.clearActivated(root)) return false
        if (active != null) {
            SkinSnapshotFactory.invalidate(active.id)
            if (currentCustomLayout(context) == active.id) {
                setCurrentCustomLayout(context, "")
            }
            if (currentBdsSkin(context) == active.id) {
                prefs(context).edit().remove(MergePrefs.KEY_BDS_SKIN).apply()
            }
        }
        return true
    }

    /** 当前激活皮肤的快照（只读缓存 peek；未激活返回 null）。 */
    fun peekSnapshot(): SkinSnapshot? {
        return runCatching {
            SkinSnapshotFactory.configure(App.skinLibraryDir)
            SkinSnapshotFactory.peekActive()
        }.getOrNull()
    }

    /**
     * 皮肤包真装配应用：直读导入（皮肤包 → 快照）→ 激活 → 设当前。
     * 无可用布局返回 false（纯图片键面无文本无法装配，诚实报无，不编造按键）。
     * 激活时一并开启布局转换门控（见 [activateSkin]）。
     */
    fun applyBdsSkin(context: Context, bdsBytes: ByteArray, layoutId: String): Boolean {
        if (bdsBytes.isEmpty()) return false
        val hint = layoutId.trim().takeIf { SkinImporter.isValidSkinId(it) }
        val result = importSkin(context, bdsBytes, "skin.bds", hint)
        val skinId = result.skinId ?: return false
        val snapshot = result.snapshot ?: return false
        if (snapshot.layout.rows.isEmpty()) return false
        return activateSkin(context, skinId)
    }

    // ── 状态（设置页展示） ──

    fun featureEntries(): List<FeatureRegistry.Entry> = FeatureRegistry.entries

    fun statusLines(): List<String> =
        FeatureRegistry.entries.map { "${it.id} · ${it.status}" }

    // ── 接线真反应（本批真合并） ──

    /**
     * 悬浮候选栏布局（门控 FLOATING 的可见反应）：
     * gateOn=false 直接返回 null（调用方走原全宽布局）；
     * 开启时按悬浮缩放宽 + 左内缩返回候选栏 Frame。
     * 纯计算（仅布尔与传入尺寸），KeyboardWindowView.onLayout 每布局调一次，
     * 异常回 null，绝不拖垮输入进程。真悬浮窗口（含拖动层）仍未接，
     * 状态保持 PREVIEW，不得宣称整键盘悬浮已可用。
     */
    fun floatingCandidateLayout(
        gateOn: Boolean,
        scale: Float,
        gridH: Int,
        windowW: Int,
        windowH: Int,
        anchorY: Int,
    ): FloatingKeyboard.Frame? {
        if (!gateOn || windowW <= 0 || windowH <= 0 || gridH <= 0) return null
        return try {
            val (w, _) = FloatingKeyboard.sized(scale, windowW, gridH)
            FloatingKeyboard.candidateFloatingFrame(w, gridH, anchorY, windowW, windowH)
        } catch (e: Exception) {
            // EXT-P2-1：空 catch 吞异常——失败要留日志（事件＋窗口／缩放上下文＋异常类名），不只返回 null。
            DiagLog.w(
                "merge", "floating_layout_failed",
                mapOf(
                    "error" to e.javaClass.simpleName,
                    "scale" to scale, "gridH" to gridH,
                    "window" to "${windowW}x$windowH", "anchorY" to anchorY,
                ),
                e,
            )
            null
        }
    }

    /**
     * 白名单脚本执行（门控 SCRIPT_EXT 的可见反应）：
     * 固定指令 echo/len/upper/now，参数来自调用方；门控关返回说明，绝不执行。
     * 这是 ScriptExecutor 的生产调用之一（另一处见 KeyActionHandler /script 路径）；/script 内置命令层保持原样，
     * 完整 JS 插件执行见 [JsToolbarRuntime]（F16）。
     */
    fun scriptRun(context: Context, echoArg: String, now: java.util.Date = java.util.Date()): String {
        if (!MergeFeatureGate.isEnabled(MergeFeatureGate.Feature.SCRIPT_EXT)) {
            return "脚本扩展未开启（白名单演示未执行）"
        }
        val commands = listOf(
            ScriptExtension.Command("echo", 1),
            ScriptExtension.Command("len", 1),
            ScriptExtension.Command("upper", 1),
            ScriptExtension.Command("now", 0),
        )
        val outcome = ScriptExecutor.exec(
            commands,
            listOf("echo", "len", "upper", "now"),
            mapOf("echo" to echoArg, "len" to echoArg, "upper" to echoArg),
            now,
        )
        return when (outcome.code) {
            ScriptSandbox.Code.OK -> "执行成功：${outcome.value}"
            else -> "执行被拒：${outcome.code}"
        }
    }

    private fun mergeBackupStore(context: Context): BackupReal.FileBackupStore =
        BackupReal.FileBackupStore(File(context.filesDir, "hime-backup"))

    /** 偏好值类型标签（备份编解码）：b=布尔、f=浮点、s=字符串。 */
    private fun typedPrefValue(v: Any?): String = when (v) {
        is Boolean -> "b:$v"
        is Float -> "f:$v"
        else -> "s:${v?.toString().orEmpty()}"
    }

    /** 全部合并偏好编码为“键→类型标签值”（换行压空格，内容文件与清单共用同一编码）。 */
    private fun encodeTypedPrefs(all: Map<String, *>): Map<String, String> =
        all.entries.associate { (k, v) -> k to typedPrefValue(v).replace("\n", " ") }

    /** 编码后的偏好条目转清单条目（字节数与 SHA-256 与内容文件逐行一致）。 */
    private fun typedPrefsToEntries(encoded: Map<String, String>): List<UnifiedBackup.Entry> =
        encoded.entries.map { (k, text) ->
            UnifiedBackup.Entry(k, text.length.toLong(), BackupIo.sha256(text.toByteArray(Charsets.UTF_8)))
        }

    /** 类型标签值解回（标签，值）：标签缺失或非法返回 null，调用方跳过该条。 */
    private fun parseTypedPref(typed: String): Pair<String, String>? {
        val sep = typed.indexOf(':')
        if (sep <= 0) return null
        return typed.substring(0, sep) to typed.substring(sep + 1)
    }

    /**
     * 合并偏好快照（门控 BACKUP 的可见反应）：merge_prefs 除端点键外全部条目
     * 写内容文件、清单经 [backupPack] 打包（含每条 SHA-256 校验和）落盘到
     * 本地文件 Store。端点键（含已加密 token）永不进快照（G7-P1-1，与
     * .jbk 剔键同口径），还原时旧快照里的端点键也丢弃。
     * 只含合并偏好，不是整机备份；唯一全量备份入口是 [BackupManager] 的 .jbk 包。
     * 须在 IO 线程调用；门控关或偏好为空绝不写盘。
     */
    fun snapshotMergePrefsNow(context: Context): String {
        if (!MergeFeatureGate.isEnabled(MergeFeatureGate.Feature.BACKUP)) return "快照未开启（未写盘）"
        return try {
            val p = prefs(context)
            val all = p.all
            if (all.isEmpty()) return "合并偏好为空，未写盘"
            // G7-P1-1：端点键（含已加密 token）永不进快照文件，与 .jbk 剔键同口径。
            val encoded = encodeTypedPrefs(all.filterKeys { it != MergePrefs.KEY_EXTERNAL_ENDPOINT })
            val entries = typedPrefsToEntries(encoded)
            val store = mergeBackupStore(context)
            val content = encoded.entries.joinToString("\n") { (k, v) -> "$k=$v" }
            if (!store.write("merge_prefs.txt", content.toByteArray(Charsets.UTF_8))) {
                return "快照写盘失败（磁盘未改动）"
            }
            if (!backupPack(entries, store)) return "快照清单打包失败（磁盘未改动）"
            "已保存快照 ${entries.size} 条合并偏好"
        } catch (ex: Exception) {
            // P1-6：备份失败落盘记一条；结果文案同时回给调用方在界面显示。
            DiagLog.w("merge", "backup_failed", mapOf("error" to ex.javaClass.simpleName), ex)
            "快照失败：${ex.javaClass.simpleName}（磁盘未改动）"
        }
    }

    /**
     * 从快照还原合并偏好（门控 BACKUP 配套）：先验清单完整，再按内容文件逐条
     * 校验 SHA-256 与类型标签后写回 merge_prefs；校验不符的条目跳过，绝不写脏数据。
     * 须在 IO 线程调用；门控关或无快照返回说明。
     */
    fun restoreMergePrefsSnapshot(context: Context): String {
        if (!MergeFeatureGate.isEnabled(MergeFeatureGate.Feature.BACKUP)) return "快照未开启（未还原）"
        return try {
            val store = mergeBackupStore(context)
            val manifest = backupUnpack(store) ?: return "无可用快照（未还原）"
            val content = store.read("merge_prefs.txt")?.toString(Charsets.UTF_8)
                ?: return "无可用快照（未还原）"
            val byPath = content.lineSequence().mapNotNull { line ->
                val eq = line.indexOf('=')
                if (eq <= 0) null else line.substring(0, eq) to line.substring(eq + 1)
            }.toMap()
            val editor = prefs(context).edit()
            var restored = 0
            for (entry in manifest.entries) {
                // G7-P1-1：旧快照里的端点键还原时丢弃（须在新设备上重新填写）。
                if (entry.path == MergePrefs.KEY_EXTERNAL_ENDPOINT) continue
                val typed = byPath[entry.path] ?: continue
                if (BackupIo.sha256(typed.toByteArray(Charsets.UTF_8)) != entry.checksum) continue
                val (tag, value) = parseTypedPref(typed) ?: continue
                when (tag) {
                    "b" -> editor.putBoolean(entry.path, value.toBoolean())
                    "f" -> editor.putFloat(entry.path, value.toFloatOrNull() ?: continue)
                    else -> editor.putString(entry.path, value)
                }
                restored++
            }
            if (restored == 0) return "快照内容与清单不一致（未还原）"
            editor.apply()
            syncFromPrefs(context)
            "已从快照还原 $restored 条合并偏好"
        } catch (ex: Exception) {
            // P1-6：还原失败落盘记一条；结果文案同时回给调用方在界面显示。
            DiagLog.w("merge", "restore_failed", mapOf("error" to ex.javaClass.simpleName), ex)
            "还原失败：${ex.javaClass.simpleName}（偏好未改动）"
        }
    }

    private const val SYNC_SNAPSHOT_FILE = "clipboard-sync.snapshot"

    /**
     * 剪贴板本地同步快照（门控 CLIPBOARD_SYNC 的可见反应）：
     * 读 Room 剪贴板真源条目文本，写本地快照文件并与上一份做差异计数。
     * 须在 IO 线程调用（suspend 读库）；门控关返回说明，绝不写盘。
     * 跨设备传输未接入（需配对与传输通道），状态保持 OFFLINE。
     */
    suspend fun clipboardSyncSnapshot(context: Context): String {
        if (!MergeFeatureGate.isEnabled(MergeFeatureGate.Feature.CLIPBOARD_SYNC)) {
            return "剪贴板同步未开启（快照未执行）"
        }
        return try {
            val entries = com.jobeen.hime.data.manager.ClipboardManager.getEntriesOrNull(context)
                ?: return "剪贴板库读取失败（快照未执行）"
            val texts = entries.map { it.text }.filter { it.isNotBlank() }
            val store = BackupReal.FileBackupStore(File(context.filesDir, "hime-backup"))
            val previous = store.read(SYNC_SNAPSHOT_FILE)
                ?.toString(Charsets.UTF_8)
                ?.split("\n")?.filter { it.isNotBlank() }?.toSet() ?: emptySet()
            val current = texts.toSet()
            val added = (current - previous).size
            val snapshot = texts.joinToString("\n")
            if (!store.write(SYNC_SNAPSHOT_FILE, snapshot.toByteArray(Charsets.UTF_8))) {
                return "同步快照写盘失败（磁盘未改动）"
            }
            "已快照 ${texts.size} 条，本轮新增 $added 条"
        } catch (ex: Exception) {
            // P1-6：快照失败落盘记一条；结果文案同时回给调用方在界面显示。
            DiagLog.w("merge", "clipboard_snapshot_failed", mapOf("error" to ex.javaClass.simpleName), ex)
            "同步快照失败：${ex.javaClass.simpleName}（未执行）"
        }
    }
}
