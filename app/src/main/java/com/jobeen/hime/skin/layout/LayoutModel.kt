package com.jobeen.hime.skin.layout

import com.jobeen.hime.skin.model.KeyStyleRole
import com.jobeen.hime.skin.model.KeyboardHeightTiers
import com.jobeen.hime.skin.model.SkinAction
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull

/**
 * 自创布局强类型模型（B3 详设 §2.1/§2.2）：layout.json 校验通过后的
 * 只读视图。原始 JSON 树仍是存储真相（未知节点随文件往返保留，
 * 不进本模型）。
 *
 * 键身份 = 逻辑 ID `{layout_id}:K-<stableId>`：stableId 在键创建
 * 时生成并随文件落盘，身份与行列坐标分离——重排/增删其他键，
 * 存量键 ID 不变（定稿六.2）。
 *
 * 宽度单位裁定（M-F2）：`widthWeight` 是分数（行和 ≤ 1.0，与
 * `LayoutEditorValidator.MAX_ROW_SUM` 同口径）；BDS 解析期把百分制
 * 除以 100 入模型（与 YAML 侧同口径），模型本身无单位标记，调用方
 * 不再换算。
 */
data class LayoutKeyModel(
    val stableId: String,
    /** 展示文本：文件 label，缺失时按 §2.1 回退链（tap 文本 → 空串）后的有效值。 */
    val label: String,
    /** 宽度权重原始值（裁定 B1：文件存原始值，比例只在构建期算，永不归一化回写）。 */
    val widthWeight: Double,
    val rowSpan: Int,
    val alignSpanEnd: Boolean,
    /**
     * L1 跨行列区间（可选）：span 在起始行键链中的列位置，
     * [spanCol, spanColEnd)——spanCol = 其左侧的行内键数（0 =
     * 行首）；spanColEnd = 预留列区间的右端（仅冲突判定用，
     * 几何定位只用 spanCol + 自身宽度）。缺省 = 沿用
     * alignSpanEnd 旧口径（左 → [0,1)，右 → [n,n+1)，n = 起始
     * 行行内键数）。校验：整数且 0 ≤ spanCol < spanColEnd，
     * 非法 → 字段级回落旧口径（布局保持有效）。
     */
    val spanCol: Int? = null,
    val spanColEnd: Int? = null,
    /**
     * Absolute normalized horizontal start for a source column span (0..1).
     * Unlike spanCol, this also orders columns when every key in a row spans
     * multiple rows and there are no ordinary-key columns to count.
     */
    val spanStart: Double? = null,
    /**
     * 点按动作；null = 文件未写 tap：构建器按 label 文字上屏
     * （[LayoutKeyDefBuilder.buildKey]：`tap?.let { toRuntimeOrNull(it) }
     * ?: KeySequenceAction(label)`；tap 不可映射时同此回落）。
     * M-F6：旧注所称的回落语义无实现——全仓核对：8 个解码／读入点
     * 全部默认或丢弃，预设要求非 null tap，唯一 null tap 产生点是
     * 编辑器空新建键（校验器 missing_tap 拦保存），文档曾引用的
     * 校验开关在代码中不存在。
     * 自创布局的 tap 必填，校验器保证非空。
     */
    val tap: SkinAction?,
    val swipeUp: SkinAction?,
    val swipeDown: SkinAction?,
    val longPress: List<SkinAction>?,
    /** 左右滑动作（工具项 11：布局键槽位与 keyMappings 对齐）。 */
    val swipeLeft: SkinAction? = null,
    val swipeRight: SkinAction? = null,
    /** 组合态点击／滑动动作（工具项 11：与 keyMappings 槽位对齐）。 */
    val preeditTap: SkinAction? = null,
    val preeditSwipeUp: SkinAction? = null,
    val preeditSwipeDown: SkinAction? = null,
    val preeditSwipeLeft: SkinAction? = null,
    val preeditSwipeRight: SkinAction? = null,
    /** 大写态点击动作（工具项 11：与 keyMappings 槽位对齐）。 */
    val uppercasedTap: SkinAction? = null,
    /** 长按重复动作（工具项 11：与 keyMappings 槽位对齐）。 */
    val repeat: SkinAction? = null,
    /**
     * 横屏宽度权重（2026-10-27 并入项）：横屏构建期取
     * 本值代替 widthWeight；null = 跟竖屏权重。文件存原始值，
     * 与 widthWeight 同口径永不归一化回写。
     */
    val landscapeWidthWeight: Double? = null,
    /** Split-mode width fraction from the skin page split size; null follows widthWeight. */
    val splitWidthWeight: Double? = null,
    /** 单键样式引用（2026-10-27 并入项）：keyStyles 表中的样式名；null = 不引用。 */
    val styleRef: String? = null,
    /** 单键样式覆盖（2026-10-27 并入项）：逐角色取值，优先于引用样式。 */
    val styleOverrides: Map<KeyStyleRole, String>? = null,
    /**
     * 副标（F10 外观 JSON 布局直读）：长按提示/次要文字，如 26 键字母键的数字角标；
     * null = 无副标。渲染侧有副标时按 AltText 口径显示。
     */
    val secondaryLabel: String? = null,
    /**
     * 图标槽位（布局文件 `iconSlot`）：显式点名活动图标主题的槽位，
     * 渲染时优先于动作→槽位映射；null = 按动作映射。布局编辑器
     * 键编辑对话框可选（词表 HimeIconTheme.KEY_SLOTS）。
     */
    val iconSlot: String? = null,
    /**
     * 按输入状态换肤变体（补缺批）：条件命中时覆盖样式/label，
     * 末匹配胜；空表＝无变体。判定与合并见
     * [com.jobeen.hime.skin.runtime.KeyVariant]。
     */
    val variants: List<com.jobeen.hime.skin.runtime.KeyVariant> = emptyList(),
)

/**
 * 左侧符号竖栏（aux_bar，14 键）：布局 `__meta__.aux_bar` 的解析产物。
 * 形状（与来源文件同款）：`{"position":"left","size_percent":12,
 * "keys":[{...与主行键同形...}]}`；`keys` 缺失时栏取默认 7 符号。
 * `code_choices` 是来源仓的布局提示（底行是否通栏等），本模型不消费。
 * 渲染：[LayoutKeyDefBuilder] 据此在首行首位补一个 SidePannel 占位键
 * （宽 = sizePercent，跨全部行），项定义经同一构建器转侧栏项；
 * 位置只接 `left`，其他值解析时直接忽略（键盘仍可用，只是不出栏）。
 */
data class AuxBar(
    val position: String,
    /** 栏宽占键盘宽百分比，如 12.0；解析期钳制在 5–30。 */
    val sizePercent: Double,
    val keys: List<LayoutKeyModel>,
) {
    companion object {
        const val POSITION_LEFT = "left"

        /** 无显式 keys 时的默认符号列（14 键 aux_bar 只给位置与宽度时的符号）。 */
        val DEFAULT_SYMBOLS: List<String> = listOf("，", "。", "？", "！", "、", "：", "；")

        /** 默认符号键（点按即提交该符号本身；stableId `aux0…`）。 */
        fun defaultKeys(): List<LayoutKeyModel> = DEFAULT_SYMBOLS.mapIndexed { index, symbol ->
            LayoutKeyModel(
                stableId = "aux$index",
                label = symbol,
                widthWeight = 0.1,
                rowSpan = 1,
                alignSpanEnd = false,
                tap = SkinAction.Text(symbol),
                swipeUp = null,
                swipeDown = null,
                longPress = null,
            )
        }

        /**
         * 解析 `__meta__.aux_bar` 节点：null 节点 → null（无栏）；
         * `size_percent` 缺失取 12、越界钳制 5–30；`keys` 缺失直接取默认符号。
         * FMT-m30：两处旧静默现经 [onIssue] 上报（code 串由调用方译成
         * 各自的 issue/note 口径，本层不依赖 compat 的 issue 类型）——
         * 位置非 left → null（不支持，不抛）；显式 `keys` 全不可解析时
         * 回落默认符号（栏仍显示，不因个别坏键丢整栏）。
         * [parseKey] 由调用方提供（各读器的键形不同），入参为键节点与下标。
         */
        fun parse(
            auxNode: JsonObject?,
            parseKey: (JsonObject, Int) -> LayoutKeyModel?,
            onIssue: ((code: String, arg: String) -> Unit)? = null,
        ): AuxBar? {
            val node = auxNode ?: return null
            val position = (node["position"] as? JsonPrimitive)?.contentOrNull
                ?.takeIf { it.isNotBlank() } ?: POSITION_LEFT
            if (position != POSITION_LEFT) {
                onIssue?.invoke("aux_bar_position_unsupported", position)
                return null
            }
            val sizePercent = (node["size_percent"] as? JsonPrimitive)?.doubleOrNull
                ?.coerceIn(5.0, 30.0) ?: 12.0
            val explicitKeys = (node["keys"] as? JsonArray)?.take(64)
                ?.mapIndexedNotNull { index, item ->
                    (item as? JsonObject)?.let { parseKey(it, index) }
                }
            if (node["keys"] != null && explicitKeys.isNullOrEmpty()) {
                onIssue?.invoke("aux_bar_keys_fallback_default", "")
            }
            val keys = explicitKeys?.takeIf { it.isNotEmpty() } ?: defaultKeys()
            return AuxBar(position = position, sizePercent = sizePercent, keys = keys)
        }
    }
}

/** 校验通过的布局（行序 = 文件数组序）。 */
data class LayoutModel(
    val layoutId: String,
    /** 显示名：meta.name，缺失时回退为 layoutId 本身（§2.1）。 */
    val name: String,
    val rows: List<List<LayoutKeyModel>>,
    /**
     * 布局专用高度百分比（2026-10-28 编辑器布局改版）：文件顶层
     * heightPercent，域 20–200；null = 未指定（走皮肤级 geometry /
     * App 设置）。键盘显示该布局时覆盖皮肤级 geometry 高度。
     * 分档口径（D 项）：本字段是手机竖屏档，也是其余三档的回落基线。
     */
    val heightPercent: Double? = null,
    /**
     * 手机横屏档（D 项）：文件顶层 heightPercentLandscape，域 20–200；
     * null = 回落 [heightPercent]。
     */
    val heightPercentLandscape: Double? = null,
    /**
     * 平板竖屏档（D 项）：文件顶层 heightPercentTablet，域 20–200；
     * null = 回落 [heightPercent]。
     */
    val heightPercentTablet: Double? = null,
    /**
     * 平板横屏档（D 项）：文件顶层 heightPercentTabletLandscape，域
     * 50–200；null = 回落顺序 heightPercentLandscape →
     * heightPercentTablet → [heightPercent]。
     */
    val heightPercentTabletLandscape: Double? = null,
    /**
     * 横屏补丁声明（2026-11-02 工具项 6）：文件顶层 patchOf，
     * 指向本布局作为横屏补丁的竖屏布局 id；仅快照工厂的横屏
     * 绑定路径认领（展开后才成完整横屏布局），竖屏绑定不认领。
     * null = 完整布局（非补丁）。
     */
    val patchOf: String? = null,
    /**
     * 左侧符号竖栏（aux_bar，14 键）：布局 `__meta__.aux_bar` 的解析产物；
     * null = 该布局无侧栏（既有布局全是 null，行为不变）。
     */
    val auxBar: AuxBar? = null,
    /**
     * 行高比例（外部皮肤列式布局）：与 [rows] 等长且总和为 1；null
     * 表示均分行高。外部九键列的 cell 可跨不等高区间（例如 1/3 与
     * 1/4），保留这些分段才能在通用键盘的纵向链中正确对齐。
     */
    val rowHeightWeights: List<Double>? = null,
) {
    val keyCount: Int get() = rows.sumOf { it.size }

    /**
     * 按设备/方向取布局总高（D 项）：手机/平板 × 竖/横四档，
     * 未指定的档逐级回落；全未指定返回 null（调用方回落 App 设置）。
     * 平板判定由调用方按 smallestScreenWidthDp ≥ 600dp 给出。
     */
    fun heightPercentFor(isTablet: Boolean, isLandscape: Boolean): Double? =
        KeyboardHeightTiers(
            portrait = heightPercent,
            landscape = heightPercentLandscape,
            tabletPortrait = heightPercentTablet,
            tabletLandscape = heightPercentTabletLandscape,
        ).percentFor(isTablet, isLandscape)

    fun logicalId(key: LayoutKeyModel): String = logicalId(layoutId, key.stableId)

    companion object {
        /** 逻辑 ID 拼装（定稿六.2 写死格式）。 */
        fun logicalId(layoutId: String, stableId: String): String = "$layoutId:K-$stableId"

        /**
         * 从 layout.json 原始树收集本布局全部逻辑 ID（G1 坐标覆写放宽口径）：
         * 只走 `rows[].keys[].stableId` 字符串，畸形行/键静默跳过——
         * 本函数不做布局校验（校验仍由 LayoutValidator 全权负责），
         * 仅供皮肤校验器在内置登记表之外另接受本布局的坐标 ID，
         * 使随包布局的坐标覆写在导入/快照工厂不被当成未知键剔掉。
         */
        fun logicalIdsFromTree(tree: JsonObject, layoutId: String): Set<String> {
            val rows = tree["rows"] as? JsonArray ?: return emptySet()
            val ids = LinkedHashSet<String>()
            for (rowNode in rows) {
                val keys = (rowNode as? JsonObject)?.get("keys") as? JsonArray ?: continue
                for (keyNode in keys) {
                    val stable = ((keyNode as? JsonObject)?.get("stableId") as? JsonPrimitive)
                        ?.contentOrNull
                    if (!stable.isNullOrEmpty()) ids += logicalId(layoutId, stable)
                }
            }
            return ids
        }

        /** 逻辑 ID → (layoutId, stableId)；不合格式返回 null。 */
        fun parseLogicalId(logicalId: String): Pair<String, String>? {
            val marker = logicalId.indexOf(":K-")
            if (marker <= 0) return null
            val stableId = logicalId.substring(marker + 3)
            if (stableId.isEmpty()) return null
            return logicalId.substring(0, marker) to stableId
        }
    }
}
