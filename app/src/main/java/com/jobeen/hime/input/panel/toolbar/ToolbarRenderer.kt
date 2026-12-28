package com.jobeen.hime.input.panel.toolbar

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.graphics.withRotation
import com.jobeen.hime.input.panel.PanelAction
import com.jobeen.hime.input.panel.IRenderer
import com.jobeen.hime.input.panel.KawaiiPanel
import com.jobeen.hime.input.panel.Paints
import com.jobeen.hime.input.panel.component.ClipboardTab
import com.jobeen.hime.skin.icon.IconAlias
import com.jobeen.hime.skin.icon.IconDrawableInfo
import com.jobeen.hime.skin.icon.KeyIconValueParser
import com.jobeen.hime.skin.icon.MaterialSymbols
import com.jobeen.hime.data.keyboard.theme.KeyboardColors
import com.jobeen.hime.skin.model.MenuAction
import com.jobeen.hime.skin.model.ToolbarSlot
import com.jobeen.hime.skin.model.toolbarSlotGeometry

/**
 * 自定义钮按压态：涟漪动画进行中（alpha>0 且半径未到峰值）且按压点落在该槽内。
 * 动画结束（半径到峰值）、取消（alpha 清零）后即不再是按压态，按下颜色随之收回；
 * 未设按下颜色时调用方回落背景色（旧行为不变）。
 */
internal fun customPressedFaceActive(
    pressAlpha: Int,
    pressRadius: Float,
    pressRadiusMax: Float,
    pressCx: Float,
    slotLeft: Float,
    slotRight: Float,
): Boolean = pressAlpha > 0 && pressRadiusMax > 0f && pressRadius < pressRadiusMax &&
    pressCx in slotLeft..slotRight

/**
 * 工具栏触摸分区：左固定槽 / 右固定槽 / 中间区。纯函数（与 hitTest
 * 同一套几何：48dp 边缘触摸区，右槽优先），供 JVM 测试；hitTest 直接
 * 用它分区，保证绘制与命中对同一 x 的判断一致。
 */
internal enum class ToolbarHitRegion { MENU, CLOSE, CENTER }

/**
 * MENU 槽位动作（W19-6b，纯函数）：皮肤 menuAction 决定 MENU 钮开什么——
 * panel → 8 钮快捷面板（ShortcutPanel）；menu（缺省）→ 原 16 项菜单（SwitchKeyboard）。
 */
internal fun menuSlotAction(menuAction: MenuAction): PanelAction =
    if (menuAction == MenuAction.PANEL) PanelAction.ShortcutPanel else PanelAction.SwitchKeyboard

internal data class ToolbarPresentation(val slots: List<ToolbarSlot>, val menuAction: MenuAction)

/** Geometry and actions must agree when a temporary Hime bar replaces the source bar. */
internal fun toolbarPresentation(
    externalSlots: List<ToolbarSlot>?,
    externalMenuAction: MenuAction,
    userCenterActive: Boolean = false,
    showArrow: Boolean = false,
    textEditingMode: Boolean = false,
    clipMode: Boolean = false,
    copyPrompt: Boolean = false,
): ToolbarPresentation {
    val fixed = userCenterActive || showArrow || textEditingMode || clipMode || copyPrompt
    val defaultSlots = listOf(ToolbarSlot.MENU, ToolbarSlot.CENTER, ToolbarSlot.CLOSE)
    return ToolbarPresentation(if (fixed) defaultSlots else externalSlots ?: defaultSlots,
        if (fixed) MenuAction.MENU else externalMenuAction)
}

/** 隐藏时中间区命中被压制；首尾固定槽不受影响。纯函数，供 JVM 测试。 */
internal fun toolbarCenterHitSuppressed(
    toolbarHidden: Boolean,
    region: ToolbarHitRegion,
): Boolean = toolbarHidden && region == ToolbarHitRegion.CENTER

/**
 * 槽位排列版触摸分区（审计 B 项）：首尾槽中心取槽位几何，
 * 缺失的槽不产生分区（落入中央区）；无布局时与旧分区一致。
 */
internal fun toolbarHitRegionLayout(
    x: Float,
    width: Int,
    density: Float,
    leftPadDp: Float,
    rightPadDp: Float,
    centerPadDp: Float,
    slots: List<ToolbarSlot>,
): ToolbarHitRegion {
    val geo = toolbarSlotGeometry(
        width, density, (leftPadDp + 4) * density, (rightPadDp + 4) * density,
        centerPadDp * density, slots,
    )
    val edgeTouchW = 48f * density
    // 右槽优先（与旧分区一致）：窄条上两触摸区重叠时归右槽。
    val closeCenter = geo.closeCenter
    if (closeCenter != null &&
        x in (closeCenter - edgeTouchW / 2f).coerceAtLeast(0f)..(closeCenter + edgeTouchW / 2f).coerceAtMost(width.toFloat())
    ) {
        return ToolbarHitRegion.CLOSE
    }
    val menuCenter = geo.menuCenter
    if (menuCenter != null &&
        x in (menuCenter - edgeTouchW / 2f).coerceAtLeast(0f)..(menuCenter + edgeTouchW / 2f).coerceAtMost(width.toFloat())
    ) {
        return ToolbarHitRegion.MENU
    }
    return ToolbarHitRegion.CENTER
}

class ToolbarRenderer(
    private val resources: ToolbarRendererResources,
    var horizontalPaddingDp: Float = 0f,
    var centerHorizontalPaddingDp: Float = 12f,
    var iconScale: Float = 0.94f,
    centerActions: List<PanelAction> = ToolbarConfig.DEFAULT_ACTIONS,
    centerIconOverrides: Map<String, String> = emptyMap(),
    /**
     * 固定槽图标主题覆盖（menu/back/close/add_phrase，见
     * FIXED_SLOT_CANDIDATES）：构造点注入，热更新经
     * updateCenterActions 同步；无覆盖回落内置图。
     */
    fixedIconOverrides: Map<String, String> = emptyMap(),
    /**
     * Symbol 名解析接线（参考项）：工具栏按钮 icon 不是包内
     * 资产 id 时查 Material Symbols 注册表。由构造点注入
     * （MaterialSymbols.drawable）；null = 无符号源，按旧口径绘制空白。
     * 皮肤工具栏构成字段（按钮清单/展开收起图标）由工具栏分流负责，
     * 本类只负责“非资产 id → 注册表”这一段接线。
     */
    private val symbolIconProvider: ((String) -> Drawable?)? = null,
    /**
     * 图标主题内联图标值（SVG／Vector／PNG data URI）解析接线：
     * 覆盖值是这类可渲染值时经此解码（构造点注入 KeyIconLoader，
     * 基准尺寸与默认图标同为 24dp）；null = 不解码，覆盖回落默认图，
     * 不许把 SVG 全文当符号名查注册表后把按钮过滤掉。
     */
    private val iconValueProvider:
        ((String, Int?, String) -> IconDrawableInfo?)? = null,
    /** 工具栏图标墨色（多色图近黑换墨用；建钮时求值）。 */
    private val toolbarInkColorProvider: (() -> Int?)? = null,
    /**
     * M-R3：皮肤工具栏已删——皮肤工具栏样式与布局字段全仓零赋值点
     * （解析函数已随皮肤 v3 死壳删除），工具栏定制只走
     * 图标主题覆盖（`toolbar.*` 槽位，见 `centerIconOverrides`）。
     * 几何恒为出厂口径（无条背景、无边框、无附加内边距、出厂排列）。
     */
    /**
     * 开关启用判定（E6）：构造点注入（StateRenders /
     * KawaiiPanelView，以 ToolbarToggleState.isActive 绑定上下文）；
     * null = 无判定（旧口径：池钮一律常态色）。函数型参数置末。
     */
    var toggleActive: ((PanelAction) -> Boolean)? = null,
    /**
     * 当前配色方案（P4：锁定通知样式解析用，由面板视图在构建与
     * refreshTheme 时同步；null = 不解析样式覆盖，只换动作）。
     */
    var scheme: KeyboardColors.ColorScheme? = null,
    /**
     * 语音入口可见判定（H2-13）：构造点注入（StateRenders /
     * KawaiiPanelView，以 voiceInputEnabled 绑定上下文）；null =
     * 无判定（旧口径：语音键一律可见）。函数型参数置末。
     * 绘制／命中时逐次求值，开关切换后下次绘制即生效。
     */
    var voiceEnabled: (() -> Boolean)? = null,
) : IRenderer {

    var textEditingMode: Boolean = false
    var copyText: String? = null
    var clipMode: Boolean = false
    // 剪贴板搜索态（仅 CLIPBOARD 分页）：true 时胶囊区改画搜索框
    var clipSearchMode: Boolean = false
    var clipSearchQuery: String = ""
    var clipSearchHint: String = ""
    // 剪贴板条目编辑态：true 时胶囊区改画提示行（全文编辑在列表区），
    // 动作区两槽改为「保存 / 取消」文字按钮
    var clipEditMode: Boolean = false
    var clipEditHint: String = ""
    var clipEditSaveLabel: String = ""
    var clipCancelLabel: String = ""
    // 剪贴板多选态：true 时胶囊区改画已选计数，动作区两槽为「删除 / 取消」
    var clipMultiMode: Boolean = false
    var clipMultiLabel: String = ""
    var clipDeleteLabel: String = ""
    // 排序态：胶囊区改画提示文字，动作区 slot1 为「完成」
    var clipReorderMode: Boolean = false
    var clipReorderLabel: String = ""
    var clipDoneLabel: String = ""
    var clipTab: ClipboardTab = ClipboardTab.CLIPBOARD
    var clipLabelClipboard: String = ""
    var clipLabelPhrase: String = ""
    var clipSelectedTextColor: Int = 0
    var clipSelectedBgColor: Int = 0
    override var recording: Boolean = false
    /**
     * 工具栏隐藏：true 时只藏中间按钮区，首尾 32dp 固定槽照常绘制
     * 与响应，候选渲染（ComposingRenderer）不受影响。条高不归零，
     * 由窗口层保证；此处只管本渲染器的绘制与命中。
     */
    var toolbarHidden: Boolean = false

    private data class ClipGeom(
        val capsuleLeft: Float, val capsuleRight: Float, val capsuleTop: Float, val capsuleH: Float,
        val actionLeft: Float, val actionRight: Float, val closeLeft: Float, val closeRight: Float,
    )

    private fun clipGeom(width: Int, height: Int, density: Float): ClipGeom {
        val hPad = (horizontalPaddingDp + 4) * density
        val fixedW = 32f * density
        val menuRight = hPad + fixedW
        val capsuleH = 32f * density
        val capsuleTop = (height - capsuleH) / 2f
        val btnW = 30f * density
        val btnGap = 6f * density
        val closeRight = width - hPad
        val closeLeft = closeRight - btnW
        val actionRight = closeLeft - btnGap
        val actionLeft = actionRight - btnW * 2f - btnGap
        val rightZone = actionLeft
        val leftZone = menuRight + centerHorizontalPaddingDp * density
        val availW = (rightZone - 8f * density - leftZone).coerceAtLeast(0f)
        val capsuleW = (180f * density).coerceAtMost(availW)
        val capsuleLeft = leftZone
        val capsuleRight = capsuleLeft + capsuleW
        return ClipGeom(
            capsuleLeft,
            capsuleRight,
            capsuleTop,
            capsuleH,
            actionLeft,
            actionRight,
            closeLeft,
            closeRight
        )
    }

    private fun actionSlotCenter(g: ClipGeom, index: Int, density: Float): Float {
        val btnW = 30f * density
        val gap = 6f * density
        return g.actionRight - btnW / 2f - index * (btnW + gap)
    }



    private fun dimColor(color: Int): Int {
        return if (recording) (color and 0x00FFFFFF) or 0x5A000000 else color
    }

    // 中央区按钮来源（M-R3：皮肤工具栏分流已删，恒为出厂默认）：
    // 长驻实例经 updateCenterActions（回落出厂默认）热更新。
    private var fallbackCenterActions: List<PanelAction> = centerActions
    private var fallbackCenterIconOverrides: Map<String, String> = centerIconOverrides
    private var fallbackFixedIconOverrides: Map<String, String> = fixedIconOverrides

    /** 固定槽主题图缓存（槽 id → 图+是否染色；null = 无主题图回落内置）。 */
    private val fixedDrawableCache =
        mutableMapOf<String, Pair<Int?, Pair<Drawable, Boolean>?>>()

    /** 中央钮构建时的简繁态（开关翻转时换 alt 图重建，见 draw）。 */
    private var builtTraditionalEnabled: Boolean? =
        toggleActive?.invoke(PanelAction.ToggleTraditionalChinese)
    private var usingAltTraditional: Boolean = false

    private var centerButtons: List<ImageButton> = buildCenterButtons()

    /** 语音总开关当前值（未注入＝旧口径：开）。 */
    private fun isVoiceEnabledNow(): Boolean = voiceEnabled?.invoke() ?: true

    /**
     * 当前可见的中央池钮（皮肤／默认路）：绘制与命中同取此表，
     * 几何一致；开关关时语音键不占槽位，其余钮重新均分。
     */
    private fun visibleCenterButtons(): List<ImageButton> =
        centerButtons.filter { isToolbarActionVisible(it.action, isVoiceEnabledNow()) }

    /**
     * 用户覆盖中央区（工具栏编辑轮）：非空时整段替换 [centerButtons]
     * （池钮与自定义钮按用户列顺序混排）。池钮复用 [ImageButton]
     * 绘制；自定义钮按定义绘制文字／表情／图片＋可选背景面。
     * 槽位宽：自定义钮取 widthDp，池钮均分剩余（剩余 ≤0 时池钮
     * 槽宽为 0、绘制与命中皆跳过）。与 [userCenterSlots] 同一数学，
     * 绘制与命中不得各算一套。
     */
    sealed interface UserCenterItem {
        data class Pool(val action: PanelAction) : UserCenterItem
        data class Custom(val def: ToolbarCustomButton, val bitmap: Bitmap?) : UserCenterItem
    }

    private var userCenter: List<UserCenterItem>? = null

    /**
     * 用户中央区图标覆盖（与 userCenter 同步更新）：
     * 键＝池钮 id；字符串覆盖走 iconFor（内置资产／符号名），
     * 上传图片覆盖是调用方解好的 Drawable（位图随旧值一并回收）。
     */
    private var userCenterIconOverrides: Map<String, String> = emptyMap()
    private var userCenterIconDrawables: Map<String, Drawable> = emptyMap()

    /** 热更新用户覆盖中央区（null＝清除，回落皮肤／默认；旧自定义位图随之回收）。 */
    fun updateUserCenter(
        items: List<UserCenterItem>?,
        iconOverrides: Map<String, String> = emptyMap(),
        iconDrawables: Map<String, Drawable> = emptyMap(),
    ) {
        userCenter?.forEach { item ->
            (item as? UserCenterItem.Custom)?.bitmap?.let { bitmap ->
                if (!bitmap.isRecycled) bitmap.recycle()
            }
        }
        recycleIconDrawables()
        userCenter = items
        userCenterIconOverrides = iconOverrides
        userCenterIconDrawables = iconDrawables
        // m5：图标解不到的池钮会被 userCenterSlots 过滤（不占槽位），
        // 在此处记一次日志（只记动作 id 元数据；配置应用期调用，
        // 非绘制热路径），否则用户无从知道按钮为何消失。
        items?.filterIsInstance<UserCenterItem.Pool>()?.forEach { item ->
            if (userCenterIconQuiet(item.action) == null) {
                val actionId = ToolbarConfig.POOL.find { it.action == item.action }?.id
                com.jobeen.hime.base.log.DiagLog.w(
                    "toolbar", "toolbar_icon_unresolved",
                    mapOf("actionId" to (actionId ?: item.action.toString())),
                )
            }
        }
    }

    fun clearUserCenter() {
        userCenter = null
        userCenterIconOverrides = emptyMap()
        recycleIconDrawables()
        userCenterIconDrawables = emptyMap()
    }

    private fun recycleIconDrawables() {
        userCenterIconDrawables.values.forEach { drawable ->
            (drawable as? BitmapDrawable)?.bitmap?.let { bitmap ->
                if (!bitmap.isRecycled) bitmap.recycle()
            }
        }
    }

    /** 中央区几何（与 draw／hitTest 同口径，出厂内边距与出厂排列）。 */
    private fun centerArea(width: Int, density: Float): Pair<Float, Float> {
        val hPad = (horizontalPaddingDp + 4) * density
        val rPad = hPad
        val geo = toolbarSlotGeometry(
            width, density, hPad, rPad,
            centerHorizontalPaddingDp * density, effectiveSlots(),
        )
        return geo.centerLeft to geo.centerWidth
    }

    private var externalSlots: List<ToolbarSlot>? = null
    private var externalMenuAction: MenuAction = MenuAction.MENU

    fun applyExternalPanel(panel: com.jobeen.hime.skin.model.ExternalPanelStyle?) {
        externalSlots = panel?.toolbarSlots
        externalMenuAction = panel?.toolbarMenuAction ?: MenuAction.MENU
    }

    /** User toolbars and temporary editing panels retain their own fixed controls. */
    private fun effectivePresentation(): ToolbarPresentation = toolbarPresentation(
        externalSlots, externalMenuAction, userCenter != null, showArrow, textEditingMode, clipMode, copyText != null,
    )

    private fun effectiveSlots(): List<ToolbarSlot> = effectivePresentation().slots

    /** 用户中央区槽位：项＋左右界（池钮槽宽为 0 时命中跳过）。 */
    private data class UserCenterSlot(val item: UserCenterItem, val left: Float, val right: Float)

    private fun userCenterSlots(width: Int, density: Float): List<UserCenterSlot>? {
        val items = userCenter ?: return null
        if (items.isEmpty()) return emptyList()
        // H2-13：语音总开关关时池钮语音键不占槽位（自定义钮不走此口，
        // 见 ToolbarVoiceVisibility）；其余池钮重新均分。
        // m5：图标解不到的池钮也不占槽位（空白按钮仍可触发是误触源；
        // 静默版解析，避免每帧刷日志；丢弃在 updateUserCenter 记一次）。
        val visibleItems = items.distinctBy { item ->
            when (item) {
                is UserCenterItem.Pool -> "pool:" + item.action
                is UserCenterItem.Custom -> "custom:" + item.def.id
            }
        }.filter { item ->
            item !is UserCenterItem.Pool ||
                (isToolbarActionVisible(item.action, isVoiceEnabledNow()) &&
                    userCenterIconQuiet(item.action) != null)
        }
        if (visibleItems.isEmpty()) return emptyList()
        val (areaLeft, areaW) = centerArea(width, density)
        var customTotal = 0f
        for (item in visibleItems) {
            if (item is UserCenterItem.Custom) customTotal += item.def.widthDp * density
        }
        val poolCount = visibleItems.count { it is UserCenterItem.Pool }
        val poolW = if (poolCount > 0) {
            ((areaW - customTotal) / poolCount).coerceAtLeast(0f)
        } else 0f
        val slots = mutableListOf<UserCenterSlot>()
        var x = areaLeft
        for (item in visibleItems) {
            val w = if (item is UserCenterItem.Custom) item.def.widthDp * density else poolW
            slots += UserCenterSlot(item, x, x + w)
            x += w
        }
        return slots
    }

    /** 纯探针（View 手势机 DOWN 用，无副作用，不改按压态）。 */
    fun userCenterHit(x: Float, width: Int, density: Float): UserCenterItem? {
        if (toolbarHidden) return null
        if (clipMode || copyText != null) return null
        val slots = userCenterSlots(width, density) ?: return null
        return slots.firstOrNull { x in it.left..it.right && it.right > it.left }?.item
    }

    private val customTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }

    private fun drawUserCenter(
        canvas: Canvas, height: Int, width: Int, paints: Paints, density: Float,
    ) {
        val slots = userCenterSlots(width, density) ?: return
        for (slot in slots) {
            if (slot.right <= slot.left) continue
            val cx = (slot.left + slot.right) / 2f
            val cy = height / 2f
            when (val item = slot.item) {
                is UserCenterItem.Pool -> {
                    val savedColor = paints.toolbarIconColor
                    val disabled = (textEditingMode && item.action in TEXT_EDIT_DISABLED) || recording
                    if (disabled) {
                        paints.toolbarIconColor = (savedColor and 0x00FFFFFF) or 0x62000000.toInt()
                    }
                    val themed = iconForThemed(item.action, userCenterIconOverrides, paints.toolbarIconColor)
                    val uploaded = userCenterIconDrawables[
                        ToolbarConfig.POOL.find { it.action == item.action }?.id
                    ]
                    ImageButton(
                        uploaded ?: themed?.first ?: userCenterIcon(item.action),
                        item.action,
                        iconScale = iconScale,
                        // 全彩主题/上传图不染色；tint=1 单色图与
                        // 默认图染工具栏图标色。
                        applyTint = themed?.second != false && uploaded == null,
                    ).draw(canvas, cx, cy, paints, density, slot.right - slot.left)
                    if (disabled) {
                        paints.toolbarIconColor = savedColor
                    }
                }
                is UserCenterItem.Custom -> {
                    val def = item.def
                    val pressed = customPressedFaceActive(
                        pressAlpha, pressRadius, pressRadiusMax,
                        pressCx, slot.left, slot.right,
                    )
                    val faceColor = if (pressed) {
                        def.pressedArgb ?: def.backgroundArgb
                    } else {
                        def.backgroundArgb
                    }
                    val inset = 2f * density
                    val faceTop = cy - 16f * density
                    val faceBottom = cy + 16f * density
                    if (faceColor != null) {
                        val facePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = dimColor(faceColor)
                        }
                        canvas.drawRoundRect(
                            slot.left + inset, faceTop,
                            slot.right - inset, faceBottom,
                            8f * density, 8f * density, facePaint,
                        )
                    }
                    if (def.borderWidthDp > 0f && def.borderArgb != null) {
                        val stroke = def.borderWidthDp * density
                        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = dimColor(def.borderArgb)
                            style = Paint.Style.STROKE
                            strokeWidth = stroke
                        }
                        canvas.drawRoundRect(
                            slot.left + inset + stroke / 2f, faceTop + stroke / 2f,
                            slot.right - inset - stroke / 2f, faceBottom - stroke / 2f,
                            8f * density, 8f * density, borderPaint,
                        )
                    }
                    val bitmap = item.bitmap
                    if (def.kind == CustomDisplayKind.IMAGE && bitmap != null) {
                        val box = def.iconSizeDp * density
                        val scale = minOf(box / bitmap.width, box / bitmap.height)
                        val w = bitmap.width * scale
                        val h = bitmap.height * scale
                        val dst = RectF(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f)
                        canvas.drawBitmap(bitmap, null, dst, null)
                    } else {
                        val text = when (def.kind) {
                            CustomDisplayKind.IMAGE -> def.display
                            else -> def.display
                        }
                        if (text.isNotEmpty()) {
                            customTextPaint.apply {
                                color = dimColor(paints.toolbarIconColor)
                                // 字号：自定义字号优先，否则跟随图标大小（旧行为）；
                                // 与图标大小同口径（乘 density，不另乘字体缩放）。
                                textSize = def.effectiveTextSizeDp() * density
                            }
                            val avail = slot.right - slot.left - 4f * density
                            val fitted = if (def.kind == CustomDisplayKind.EMOJI) {
                                // 表情不截断：超宽则等比缩小字号（下限 8dp），不断字形簇。
                                var size = customTextPaint.textSize
                                while (size > 8f * density &&
                                    customTextPaint.measureText(text) > avail
                                ) {
                                    size *= 0.9f
                                    customTextPaint.textSize = size
                                }
                                text
                            } else {
                                TextUtils.ellipsize(
                                    text, customTextPaint, avail,
                                    TextUtils.TruncateAt.END,
                                ).toString()
                            }
                            val textY = cy - (customTextPaint.descent() + customTextPaint.ascent()) / 2f
                            canvas.drawText(fitted, cx, textY, customTextPaint)
                        }
                    }
                }
            }
        }
    }

    private fun buildCenterButtons(
        useAltTraditional: Boolean = false,
    ): List<ImageButton> {
        // M-R3：皮肤工具栏分流已删，中央区恒为出厂默认动作。
        // m5：图标解不到（覆盖值非法／默认图缺失）的按钮直接不建，
        // 不占槽位——空白按钮仍可触发动作是误触源；缺图已在 iconFor
        // 记日志（toolbar_icon_unresolved / toolbar_icon_missing）。
        // 简繁状态换图：覆盖表 traditional_chinese 为构建时状态槽、
        // traditional_chinese_alt 为另一态槽，翻转时以 alt 重建。
        val overrides = if (useAltTraditional) {
            val alt = fallbackCenterIconOverrides["traditional_chinese_alt"]
            if (alt != null) {
                fallbackCenterIconOverrides + ("traditional_chinese" to alt)
            } else {
                fallbackCenterIconOverrides
            }
        } else {
            fallbackCenterIconOverrides
        }
        return fallbackCenterActions.distinct().mapNotNull { action ->
            iconForThemed(action, overrides, toolbarInkColorProvider?.invoke())
                ?.let { (drawable, applyTint) ->
                ImageButton(
                    drawable, action, iconScale = iconScale, applyTint = applyTint,
                )
            }
        }
    }

    /**
     * 固定槽主题图（菜单／返回／收起／常用语新增）：覆盖值经
     * drawableForIconId 解码（内联值走 iconValueProvider、资产 id
     * 走内置表、符号名走注册表），解不出返回 null 回落内置图；
     * tint 判定与中央池钮同口径（全彩不染、tint=1 单色染）。
     * 结果缓存，热更新时清。
     */
    private fun fixedThemed(id: String, inkColor: Int?): Pair<Drawable, Boolean>? {
        fixedDrawableCache[id]?.let { (cachedInk, result) ->
            if (cachedInk == inkColor) return result
        }
        val value = fallbackFixedIconOverrides[id]
        val info = value?.let {
            drawableInfoForIconId(it, inkColor, FIXED_SLOT_HINTS[id] ?: "toolbar.$id")
        }
        val result = info?.let { it.drawable to it.tintWithTheme }
        fixedDrawableCache[id] = inkColor to result
        return result
    }

    /**
     * 画固定槽图标：主题图优先（不旋转——hide_keyboard 本就是
     * 收起语义，展开态旋转只对内置收起图），无主题图回落内置
     * 图恒染色。尺寸取固有尺寸 × iconScale，固有尺寸缺失按
     * 24dp（与 ImageButton 同口径）；[heightDp] 非空时按该高
     * 等比缩放（剪贴板条新增钮）。
     */
    private fun drawFixedIcon(
        canvas: Canvas,
        id: String,
        fallback: Drawable?,
        centerX: Float,
        centerY: Float,
        paints: Paints,
        density: Float,
        dim: Boolean,
        rotate180: Boolean = false,
        heightDp: Float? = null,
    ) {
        val themed = fixedThemed(id, paints.toolbarIconColor)
        val drawable = themed?.first ?: fallback ?: return
        val applyTint = themed?.second ?: true
        val tintColor = if (dim) dimColor(paints.toolbarIconColor)
            else paints.toolbarIconColor
        if (applyTint) drawable.setTint(tintColor) else drawable.setTintList(null)
        val intrinsicW = drawable.intrinsicWidth.takeIf { it > 0 }?.toFloat()
            ?: 24f * density
        val intrinsicH = drawable.intrinsicHeight.takeIf { it > 0 }?.toFloat()
            ?: 24f * density
        val ih: Float
        val iw: Float
        if (heightDp != null) {
            ih = heightDp * density
            iw = ih * (intrinsicW / intrinsicH).coerceIn(0.5f, 4.5f)
        } else {
            iw = intrinsicW * iconScale
            ih = intrinsicH * iconScale
        }
        drawable.setBounds(
            (centerX - iw / 2f).toInt(), (centerY - ih / 2f).toInt(),
            (centerX + iw / 2f).toInt(), (centerY + ih / 2f).toInt(),
        )
        if (rotate180 && themed == null) {
            canvas.withRotation(180f, centerX, centerY) { drawable.draw(this) }
        } else {
            drawable.draw(canvas)
        }
    }







    /**
     * 热更新中央区按钮（长驻渲染器刷新用；面板态渲染器
     * 每次新建、本就读最新默认）。直接调用 = 明确回落出厂默认。
     */
    fun updateCenterActions(
        actions: List<PanelAction>,
        iconOverrides: Map<String, String> = emptyMap(),
        fixedIconOverrides: Map<String, String> = emptyMap(),
    ) {
        fallbackCenterActions = actions
        fallbackCenterIconOverrides = iconOverrides
        fallbackFixedIconOverrides = fixedIconOverrides
        fixedDrawableCache.clear()
        usingAltTraditional = false
        builtTraditionalEnabled =
            toggleActive?.invoke(PanelAction.ToggleTraditionalChinese)
        centerButtons = buildCenterButtons()
    }


    /**
     * 用户中央区池钮图标：上传图片覆盖优先，其次字符串覆盖
     * （内置资产／符号名），都没有回落该动作默认图标；覆盖值
     * 解析不到返回 null（m5：该池钮在 userCenterSlots 被过滤，
     * 不占槽位、不绘制、不命中；丢弃在 updateUserCenter 记一次，
     * 不再按既有行为画空白按钮）。
     */
    private fun userCenterIcon(action: PanelAction): Drawable? {
        val actionId = ToolbarConfig.POOL.find { it.action == action }?.id ?: return null
        userCenterIconDrawables[actionId]?.let { return it }
        return iconFor(action, userCenterIconOverrides)
    }

    /**
     * m5：用户中央区池钮图标静默版（与 [userCenterIcon] 同解析，
     * 不记日志），供 [userCenterSlots] 过滤用——槽位计算每帧跑，
     * 不能在里面记日志；覆盖值非法／默认图缺失都返回 null。
     */
    private fun userCenterIconQuiet(action: PanelAction): Drawable? {
        val actionId = ToolbarConfig.POOL.find { it.action == action }?.id ?: return null
        userCenterIconDrawables[actionId]?.let { return it }
        val iconId = userCenterIconOverrides[actionId] ?: actionId
        val ink = toolbarInkColorProvider?.invoke()
        return drawableInfoForIconId(iconId, ink, slotHintFor(actionId))?.drawable
            ?: if (iconId != actionId) {
                drawableInfoForIconId(actionId, ink, slotHintFor(actionId))?.drawable
            } else {
                null
            }
    }

    /**
     * 图标 + 是否染工具栏图标色（四修 Info 化）：tint 判定由
     * 解码侧随图返回，消费侧不再正则重算、不再靠同一性判定
     * 主题图是否生效；覆盖解不出回落默认图时照常染色。
     */
    private fun iconForThemed(
        action: PanelAction,
        iconOverrides: Map<String, String>,
        inkColor: Int?,
    ): Pair<Drawable, Boolean>? {
        val info = iconInfoFor(action, iconOverrides, inkColor) ?: return null
        return info.drawable to info.tintWithTheme
    }

    private fun iconFor(action: PanelAction, iconOverrides: Map<String, String>): Drawable? =
        iconInfoFor(action, iconOverrides, toolbarInkColorProvider?.invoke())?.drawable

    private fun iconInfoFor(
        action: PanelAction,
        iconOverrides: Map<String, String>,
        inkColor: Int?,
    ): IconDrawableInfo? {
        // JS 工具栏插件按钮（F16）：插件自带图标尚未接入，先用命令面板
        // 通用图标占位，按钮文字标签见设置页目录；不得画空白按钮。
        if (action is PanelAction.JsPluginApp) {
            return resources.commandPanel?.let { IconDrawableInfo(it, true) }
        }
        val actionId = ToolbarConfig.POOL.find { it.action == action }?.id ?: return null
        val iconId = iconOverrides[actionId] ?: actionId
        // 覆盖值解不出（坏 SVG／未知名）时回落默认图标，按钮不消失、
        // 不错位；缺图日志仍记，便于诊断。
        val info = drawableInfoForIconId(iconId, inkColor, slotHintFor(actionId))
            ?: if (iconId != actionId) {
                drawableInfoForIconId(actionId, inkColor, slotHintFor(actionId))
            } else {
                null
            }
        if (info == null && iconId != actionId) {
            com.jobeen.hime.base.log.DiagLog.w(
                "toolbar", "toolbar_icon_unresolved",
                mapOf("actionId" to actionId, "icon" to iconId),
            )
        }
        if (info == null && iconId == actionId) {
            com.jobeen.hime.base.log.DiagLog.w(
                "toolbar", "toolbar_icon_missing",
                mapOf("actionId" to actionId),
            )
        }
        return info
    }

    /** 池钮 id → 缩放槽位提示（text_editor. 归 key scale，来源仓口径）。 */
    private fun slotHintFor(actionId: String): String = when (actionId) {
        "select_all", "copy", "paste" -> "text_editor.$actionId"
        "emoji" -> "keys.emoji"
        "symbol" -> "keys.symbols"
        "phrases" -> "keys.quickphrase"
        "voice" -> "system.voice_input"
        "cursor" -> "toolbar.cursor_move"
        "palette" -> "toolbar.theme"
        "traditional_chinese" -> "toolbar.chinese_conversion.traditional"
        "command_panel" -> "toolbar.js_tools"
        "assistant_panel" -> "toolbar.ai_assistant"
        else -> "toolbar.$actionId"
    }

    /**
     * 图标值 → Info：内联可渲染值/file/短文本走 provider
     * （解码侧判定 tint），资产 id/符号名走内置表恒染色。
     */
    private fun drawableInfoForIconId(
        iconId: String,
        inkColor: Int?,
        slotHint: String,
    ): IconDrawableInfo? {
        val trimmed = iconId.trim()
        val themedValue = isRenderableIconValue(trimmed) ||
            KeyIconValueParser.isFileIconValue(trimmed) ||
            (trimmed !in NAMED_ICON_IDS &&
                IconAlias.resolve(trimmed, MaterialSymbols.NAMES.keys)
                    !in MaterialSymbols.NAMES.keys &&
                KeyIconValueParser.textIconValue(trimmed) != null)
        return if (themedValue) {
            iconValueProvider?.invoke(trimmed, inkColor, slotHint)
        } else {
            drawableForNamedIconId(trimmed)?.let { IconDrawableInfo(it, true) }
        }
    }

    /** 覆盖值是否为图标主题内联值（与校验侧同一前缀口径）。 */
    private fun isRenderableIconValue(value: String): Boolean {
        val trimmed = value.trim()
        return trimmed.startsWith("data:image/png;") ||
            trimmed.startsWith("<svg") ||
            trimmed.startsWith("<vector") ||
            trimmed.startsWith("svg:") ||
            (trimmed.startsWith("<?xml") && ("<svg" in trimmed || "<vector" in trimmed))
    }

    private fun drawableForNamedIconId(iconId: String): Drawable? = when (iconId) {
        "emoji" -> resources.emoji
        "select_all" -> resources.selectAll
        "copy" -> resources.copy
        "paste" -> resources.paste
        "clipboard" -> resources.clipboard
        "symbol" -> resources.symbol
        "phrases" -> resources.phrases
        "voice" -> resources.voice
        "cursor" -> resources.cursor
        "undo" -> resources.undo
        "redo" -> resources.redo
        "palette" -> resources.palette
        "traditional_chinese" -> resources.traditionalChinese
        "command_panel" -> resources.commandPanel
        "assistant_panel" -> resources.assistantPanel
        "voice_plugin" -> resources.voicePlugin
        "kb_screenshot" -> resources.kbScreenshot
        "random_theme" -> resources.randomTheme
        "menu" -> resources.menu
        "arrow" -> resources.arrow
        "expand" -> resources.expand
        "clear" -> resources.clear
        "search" -> resources.search
        // 非资产 id → Material Symbols 注册表（先经别名层规范化）；
        // 未知名返回 null。
        else -> symbolIconProvider?.invoke(
            IconAlias.resolve(iconId, MaterialSymbols.NAMES.keys) ?: iconId,
        )
    }

    companion object {
        /** 内置资产 id（与 drawableForNamedIconId 分支同源）。 */
        private val NAMED_ICON_IDS: Set<String> = setOf(
            "emoji", "select_all", "copy", "paste", "clipboard", "symbol",
            "phrases", "voice", "cursor", "undo", "redo", "palette",
            "traditional_chinese", "command_panel", "assistant_panel",
            "voice_plugin", "kb_screenshot", "random_theme", "menu",
            "arrow", "expand", "clear", "search",
        )

        /** 固定槽 id → 缩放槽位提示。 */
        private val FIXED_SLOT_HINTS: Map<String, String> = mapOf(
            "menu" to "toolbar.more",
            "back" to "system.back",
            "close" to "system.hide_keyboard",
            "add_phrase" to "toolbar.add_word",
            "clipboard_search" to "system.clipboard_search",
            "clipboard_clear" to "system.clipboard_delete",
            "clipboard_pill" to "toolbar.clipboard",
        )

        /**
         * 文本编辑态下禁用的中央按钮：与顺序无关、按动作判定
         * （旧实现按下标 i>=2 写死，中央区可排序后必然错位）。
         * 集合与改版前一致：复制 / 粘贴 / 剪贴板。
         */
        val TEXT_EDIT_DISABLED: Set<PanelAction> = setOf(
            PanelAction.Copy, PanelAction.Paste, PanelAction.Clipboard,
        )
    }

    var pressAlpha: Int = 0
    var pressCx: Float = 0f
    var pressCy: Float = 0f
    var pressRadius: Float = 0f
    var pressRadiusMax: Float = 0f
    private val pressPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    // M-R3：样式条背景／边框画笔已删（皮肤工具栏样式已删，无条背景／边框可画）。
    // draw 期复用：旧实现每次绘制新建 2-3 个 Paint（工具栏每帧重绘时持续分配）
    private val copyBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val dimTextPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val segPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val searchTextPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val searchLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    // 搜索文本尾部截断缓存：(查询, 可用宽, 字号) -> 显示文本
    private var searchEllipsizeKey: Triple<String, Float, Float>? = null
    private var searchEllipsizeValue: String = ""
    private val addPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    // 复制药丸截断缓存：（源文本, 可用宽, 字号）→ 截断结果
    private var ellipsizeCacheKey: Triple<String, Float, Float>? = null
    private var ellipsizeCacheValue: String? = null

    override fun draw(
        canvas: Canvas, width: Int, height: Int, paints: Paints,
        scrollX: Float, isExpanded: Boolean, density: Float,
    ) {
        if (width <= 0 || height <= 0) return
        // M-R3：皮肤工具栏样式已删，几何恒为出厂口径（无附加内边距，
        // 内容垂直居中）；绘制与命中同取此处（命中见 hitTest 主条分支）。
        val hPad = (horizontalPaddingDp + 4) * density
        val rPad = hPad
        val barCy = height / 2f
        val fixedW = 32f * density

        // 槽位排列：左菜单、中央区、右收起（出厂排列；缺失的槽不画）。
        val slots = effectiveSlots()
        val centerPad = centerHorizontalPaddingDp * density
        val geo = toolbarSlotGeometry(width, density, hPad, rPad, centerPad, slots)
        val menuCenter = geo.menuCenter
        val centerAreaLeft = geo.centerLeft
        val centerAreaW = geo.centerWidth

        // 隐藏时中间区的按压涟漪一并跳过（首尾槽的涟漪照常）。
        val centerRippleSuppressed = toolbarHidden &&
            pressCx in centerAreaLeft..(centerAreaLeft + centerAreaW)
        if (pressRadius > 0f && pressRadiusMax > 0f && !centerRippleSuppressed) {
            val progress = (pressRadius / pressRadiusMax).coerceIn(0f, 1f)
            val currentAlpha = (pressAlpha * (1f - progress)).toInt().coerceIn(0, 255)
            if (currentAlpha > 0) {
                pressPaint.color = paints.toolbarPressedColor
                pressPaint.alpha = currentAlpha
                canvas.drawCircle(pressCx, pressCy, pressRadius, pressPaint)
            }
        }

        if (clipMode) {
            drawClipbar(canvas, width, height, paints, density)
            return
        }

        // 简繁开关翻转（菜单／池钮切换后）：中央钮以另一态槽图
        // 重建，simplified／traditional 两槽随状态换图。
        val traditionalNow =
            toggleActive?.invoke(PanelAction.ToggleTraditionalChinese)
        if (traditionalNow != null && builtTraditionalEnabled != null &&
            traditionalNow != builtTraditionalEnabled
        ) {
            usingAltTraditional = !usingAltTraditional
            builtTraditionalEnabled = traditionalNow
            centerButtons = buildCenterButtons(usingAltTraditional)
        }

        // 最左侧槽：皮肤展开图标优先（解码失败则回落内置菜单/返回）；
        // 剪贴板态（drawClipbar）不走此分支，仍用内置返回箭头。
        // 布局无菜单槽时整段跳过（menuCenter 为 null）。
        if (menuCenter != null) {
            // 左固定槽接图标主题：菜单态 toolbar.more、返回态
            // system.back；无主题图回落内置菜单／返回箭头。
            val back = textEditingMode || copyText != null || showArrow
            drawFixedIcon(
                canvas,
                if (back) "back" else "menu",
                if (back) resources.arrow else resources.menu,
                menuCenter, barCy, paints, density, dim = true,
            )
        }

        // 隐藏时中间区整段跳过（复制 pill、用户中央区、中央按钮皆不画）；
        // 首尾固定槽在上下两段照常绘制。copyText 是可变属性，取局部
        // 量后判空再用，空时不画复制 pill（与原分支语义一致）。
        // 注意保持双层 if 形态：外层隐藏时三路分支全跳过，else if
        // 只挂内层判空分支，合并不改变求值口径。
        val t = copyText
        if (!toolbarHidden) if (t != null) {
            val textPaint = if (recording) dimTextPaint.apply {
                set(paints.candidateTextPaint)
                color = dimColor(paints.candidateTextPaint.color)
            } else paints.candidateTextPaint
            val bgPaint = copyBgPaint.apply {
                color = dimColor(paints.candidateBgPaint.color)
            }
            val pillR = 6f * density
            val pillH = 34f * density
            val pillPad = 8f * density
            val clipLeft = centerAreaLeft + 16f * density
            val clipRight = width - rPad - fixedW - centerPad - 16f * density
            val textCenterY = height / 2f
            val gap = 8f * density
            // 复制药丸剪贴板图标接图标主题 toolbar.clipboard，
            // 无主题图回落内置图（旧口径恒内置恒染色）。
            val pillThemed = fixedThemed("clipboard_pill", paints.toolbarIconColor)
            val pillIcon = pillThemed?.first ?: resources.clipboard
            val iconW =
                (pillIcon?.intrinsicWidth?.takeIf { it > 0 }?.toFloat()
                    ?.times(iconScale)?.toInt() ?: 0)
            val iconH =
                (pillIcon?.intrinsicHeight?.takeIf { it > 0 }?.toFloat()
                    ?.times(iconScale)?.toInt() ?: 0)
            val iconAvail = if (pillIcon != null) iconW + gap else 0f
            val availW = clipRight - clipLeft
            val maxTextW = availW - iconAvail - pillPad * 2
            val src = if (t.length > 256) t.take(256) else t
            // 截断结果缓存：按压动画约 18 帧重绘时 copyText 不变，此前每帧
            // 都重跑一遍二分（每轮迭代还新建子串+拼接串）
            val cacheKey = Triple(src, maxTextW, textPaint.textSize)
            // 缓存值是可变属性，取局部量；键命中但值为空（理论不
            // 一致态）时走重算分支、顺带修复缓存，不崩溃。
            val cachedEllipsized = ellipsizeCacheValue
            val ellipsized = if (cacheKey == ellipsizeCacheKey && cachedEllipsized != null) {
                cachedEllipsized
            } else {
                val computed = if (textPaint.measureText(src) <= maxTextW) {
                    src
                } else {
                    var lo = 0
                    var hi = src.length
                    while (lo < hi) {
                        val mid = (lo + hi) / 2
                        if (textPaint.measureText(src.take(mid) + "…") <= maxTextW) lo = mid + 1
                        else hi = mid
                    }
                    src.take((lo - 1).coerceAtLeast(0)) + "…"
                }
                ellipsizeCacheKey = cacheKey
                ellipsizeCacheValue = computed
                computed
            }
            val textW = textPaint.measureText(ellipsized)
            val totalW = iconAvail + textW
            val contentLeft = clipLeft + (availW - totalW) / 2f
            val bgLeft = contentLeft - pillPad
            val bgRight = contentLeft + totalW + pillPad
            val bgTop = textCenterY - pillH / 2f
            val bgBottom = textCenterY + pillH / 2f
            canvas.drawRoundRect(bgLeft, bgTop, bgRight, bgBottom, pillR, pillR, bgPaint)
            var drawX = contentLeft
            if (pillIcon != null) {
                if (pillThemed?.second != false) {
                    pillIcon.setTint(dimColor(paints.toolbarIconColor))
                } else {
                    pillIcon.setTintList(null)
                }
                val iconTop = (textCenterY - iconH / 2f).toInt()
                pillIcon.setBounds(
                    drawX.toInt(), iconTop, drawX.toInt() + iconW, iconTop + iconH
                )
                pillIcon.draw(canvas)
                drawX += iconW + gap
            }
            val textY = textCenterY - (textPaint.descent() + textPaint.ascent()) / 2f
            canvas.drawText(ellipsized, drawX, textY, textPaint)
        } else if (userCenter != null) {
            drawUserCenter(canvas, height, width, paints, density)
        } else if (ToolbarSlot.CENTER in slots) {
            // 布局无中央槽时池钮行不画（用户自定义区是用户层，仍画跨度）。
            // H2-13：只画可见钮（语音键关时不占槽位，其余钮重新均分；
            // 全隐藏时循环不执行）。
            val visibleButtons = visibleCenterButtons()
            val otherW = if (visibleButtons.isEmpty()) 0f else centerAreaW / visibleButtons.size
            for ((i, btn) in visibleButtons.withIndex()) {
                val savedColor = paints.toolbarIconColor
                val disabled = (textEditingMode && btn.action in TEXT_EDIT_DISABLED) || recording
                // 开关着色（E6）：开关且启用 → 启用色；禁用优先变暗
                // （与既有 disabled 分支同 save/restore 口径）。
                val toggleOn = !disabled && toggleActive?.invoke(btn.action) == true
                if (disabled) {
                    paints.toolbarIconColor = (savedColor and 0x00FFFFFF) or 0x62000000.toInt()
                } else if (toggleOn) {
                    paints.toolbarIconColor = paints.toolbarActivedColor
                }
                btn.draw(
                    canvas, centerAreaLeft + otherW * i + otherW / 2f,
                    barCy, paints, density, otherW,
                )
                if (disabled || toggleOn) {
                    paints.toolbarIconColor = savedColor
                }
            }
        }

        val expandCenter = geo.closeCenter
        // 最右侧槽接图标主题 system.hide_keyboard；无主题图回落
        // 内置收起图，展开态旋转 180° 只对内置图（主题图本就是
        // 收起语义不旋转）。布局无收起槽时整段跳过。
        if (expandCenter != null) {
            drawFixedIcon(
                canvas, "close", resources.expand,
                expandCenter, barCy, paints, density, dim = false,
                rotate180 = !textEditingMode && isExpanded,
            )
        }

        // M-R3：皮肤工具栏样式边框已删（恒无边框），主条末尾不再框边。
    }

    private fun drawClipbar(
        canvas: Canvas, width: Int, height: Int, paints: Paints, density: Float,
    ) {
        val hPad = (horizontalPaddingDp + 4) * density
        val fixedW = 32f * density
        val menuCenter = hPad + fixedW / 2f
        val g = clipGeom(width, height, density)

        // 返回箭头（接图标主题 system.back，无主题图回落内置）
        drawFixedIcon(
            canvas, "back", resources.arrow,
            menuCenter, height / 2f, paints, density, dim = true,
        )

        if (clipSearchMode) {
            drawClipSearchbar(canvas, g, height, paints, density)
            drawClipClose(canvas, g, height, paints, density)
            return
        }

        if (clipEditMode) {
            drawClipEditbar(canvas, g, height, paints, density)
            drawClipClose(canvas, g, height, paints, density)
            return
        }

        if (clipMultiMode) {
            drawClipMultibar(canvas, g, height, paints, density)
            drawClipClose(canvas, g, height, paints, density)
            return
        }

        if (clipReorderMode) {
            drawClipReorderbar(canvas, g, height, paints, density)
            drawClipClose(canvas, g, height, paints, density)
            return
        }

        // 胶囊（剪切板 / 快捷短语）
        trackPaint.color = paints.toolbarIconColor and 0x1FFFFFFF
        canvas.drawRoundRect(
            g.capsuleLeft,
            g.capsuleTop,
            g.capsuleRight,
            g.capsuleTop + g.capsuleH,
            g.capsuleH / 2f,
            g.capsuleH / 2f,
            trackPaint
        )
        val segW = (g.capsuleRight - g.capsuleLeft) / 2f
        val cy = g.capsuleTop + g.capsuleH / 2f
        val segPaint = this.segPaint
        // 两段标签直接展开绘制（此前每帧现建 List+Pair，与本文件绘制期
        // 复用的约定不一致）
        for (i in 0..1) {
            val label = if (i == 0) clipLabelClipboard else clipLabelPhrase
            val selected = (i == 0) == (clipTab == ClipboardTab.CLIPBOARD)
            val segLeft = g.capsuleLeft + segW * i
            val segRight = segLeft + segW
            if (selected) {
                canvas.drawRoundRect(
                    segLeft + 3f * density, g.capsuleTop + 3f * density,
                    segRight - 3f * density, g.capsuleTop + g.capsuleH - 3f * density,
                    g.capsuleH / 2f - 3f * density, g.capsuleH / 2f - 3f * density,
                    pressPaint.apply { color = clipSelectedBgColor; alpha = 255 },
                )
            }
            segPaint.color =
                if (selected) clipSelectedTextColor else dimColor(paints.toolbarIconColor)
            segPaint.textSize = 14f * density
            val fm = segPaint.fontMetrics
            canvas.drawText(
                label,
                (segLeft + segRight) / 2f,
                cy - fm.ascent / 2f - fm.descent / 2f,
                segPaint
            )
        }

        // 操作按钮：剪切板分页为「搜索（左槽）+清空」，常用语分页为「新增」和「全部删除」
        val actionCy = height / 2f
        if (clipTab == ClipboardTab.CLIPBOARD) {
            // 搜索/清空接图标主题 system.clipboard_search/delete，
            // 无主题图回落内置图（尺寸同旧内置画法 18dp）。
            drawFixedIcon(
                canvas, "clipboard_search", resources.search,
                actionSlotCenter(g, 1, density), actionCy,
                paints, density, dim = true, heightDp = 18f,
            )
            drawFixedIcon(
                canvas, "clipboard_clear", resources.clear,
                actionSlotCenter(g, 0, density), actionCy,
                paints, density, dim = true, heightDp = 18f,
            )
        } else {
            if (fixedThemed("add_phrase", paints.toolbarIconColor) != null) {
                // 常用语新增接图标主题 toolbar.add_word。
                drawFixedIcon(
                    canvas, "add_phrase", null,
                    actionSlotCenter(g, 1, density), actionCy,
                    paints, density, dim = true, heightDp = 20f,
                )
            } else {
                addPaint.textSize = 22f * density
                addPaint.color = dimColor(paints.toolbarIconColor)
                canvas.drawText(
                    "＋",
                    actionSlotCenter(g, 1, density),
                    actionCy - addPaint.ascent() / 2f - addPaint.descent() / 2f,
                    addPaint,
                )
            }
            drawFixedIcon(
                canvas, "clipboard_clear", resources.clear,
                actionSlotCenter(g, 0, density), actionCy,
                paints, density, dim = true, heightDp = 18f,
            )
        }

        // 关闭键盘按钮（始终显示）
        drawClipClose(canvas, g, height, paints, density)
    }

    private fun drawClipClose(
        canvas: Canvas, g: ClipGeom, height: Int, paints: Paints, density: Float,
    ) {
        // 关闭键盘按钮接图标主题 system.hide_keyboard。
        drawFixedIcon(
            canvas, "close", resources.expand,
            (g.closeLeft + g.closeRight) / 2f, height / 2f,
            paints, density, dim = true,
        )
    }

    /** 搜索态：胶囊区改画搜索框（图标+查询文本+尾部光标），动作区 slot0 画清除叉。 */
    private fun drawClipSearchbar(
        canvas: Canvas, g: ClipGeom, height: Int, paints: Paints, density: Float,
    ) {
        val fieldLeft = g.capsuleLeft
        val fieldRight = g.actionLeft - 6f * density
        val fieldTop = g.capsuleTop
        val fieldH = g.capsuleH
        trackPaint.color = paints.toolbarIconColor and 0x1FFFFFFF
        canvas.drawRoundRect(
            fieldLeft, fieldTop, fieldRight, fieldTop + fieldH,
            fieldH / 2f, fieldH / 2f, trackPaint
        )
        val cy = fieldTop + fieldH / 2f
        // 左侧放大镜（接图标主题 clipboard_search，无主题图回落内置）
        drawFixedIcon(
            canvas, "clipboard_search", resources.search,
            fieldLeft + 16f * density, cy,
            paints, density, dim = true, heightDp = 16f,
        )
        // 查询文本（或 hint）：超宽时保留尾部（最新输入在尾端）
        val textPaint = searchTextPaint
        textPaint.textSize = 14f * density
        val textLeft = fieldLeft + 28f * density
        val textRight = fieldRight - 10f * density
        val availW = (textRight - textLeft).coerceAtLeast(0f)
        val q = clipSearchQuery
        val showing: String
        if (q.isEmpty()) {
            textPaint.color = dimColor(paints.toolbarIconColor)
            showing = clipSearchHint
            val fm = textPaint.fontMetrics
            canvas.drawText(showing, textLeft, cy - fm.ascent / 2f - fm.descent / 2f, textPaint)
        } else {
            textPaint.color = paints.toolbarIconColor
            val key = Triple(q, availW, textPaint.textSize)
            showing = if (key == searchEllipsizeKey) {
                searchEllipsizeValue
            } else {
                var s = q
                while (s.isNotEmpty() && textPaint.measureText(s) > availW) s = s.drop(1)
                searchEllipsizeKey = key
                searchEllipsizeValue = s
                s
            }
            val fm = textPaint.fontMetrics
            val baseline = cy - fm.ascent / 2f - fm.descent / 2f
            canvas.drawText(showing, textLeft, baseline, textPaint)
            // 尾部光标（静态竖线，表达可继续输入）
            val cursorX = textLeft + textPaint.measureText(showing) + 2f * density
            searchLinePaint.color = paints.toolbarIconColor
            searchLinePaint.strokeWidth = 1.6f * density
            val halfTextH = (fm.descent - fm.ascent) / 2f * 0.8f
            canvas.drawLine(cursorX, cy - halfTextH, cursorX, cy + halfTextH, searchLinePaint)
        }
        // 动作区 slot0：清除叉（两条对角线，不依赖字体字形）
        val xCenter = actionSlotCenter(g, 0, density)
        val half = 6f * density
        searchLinePaint.color = dimColor(paints.toolbarIconColor)
        searchLinePaint.strokeWidth = 1.6f * density
        canvas.drawLine(xCenter - half, cy - half, xCenter + half, cy + half, searchLinePaint)
        canvas.drawLine(xCenter - half, cy + half, xCenter + half, cy - half, searchLinePaint)
    }

    /**
     * 编辑态：胶囊区只画一行提示（条目全文在上方列表区多行编辑），
     * 动作区两槽画「取消 / 保存」文字（slot1=取消、slot0=保存，
     * 与 hitTest 的槽位判定一致：靠右 btnW 内为 slot0）。
     */
    private fun drawClipEditbar(
        canvas: Canvas, g: ClipGeom, height: Int, paints: Paints, density: Float,
    ) {
        val cy = height / 2f
        val textPaint = searchTextPaint
        textPaint.textSize = 14f * density
        textPaint.color = dimColor(paints.toolbarIconColor)
        val fm = textPaint.fontMetrics
        canvas.drawText(
            clipEditHint, g.capsuleLeft + 4f * density,
            cy - fm.ascent / 2f - fm.descent / 2f, textPaint
        )
        drawClipTextAction(canvas, actionSlotCenter(g, 1, density), cy, clipCancelLabel, paints, density)
        drawClipTextAction(canvas, actionSlotCenter(g, 0, density), cy, clipEditSaveLabel, paints, density)
    }

    /** 多选态：胶囊区画已选计数文本，动作区两槽画「取消 / 删除」文字。 */
    private fun drawClipMultibar(
        canvas: Canvas, g: ClipGeom, height: Int, paints: Paints, density: Float,
    ) {
        val cy = height / 2f
        val textPaint = searchTextPaint
        textPaint.textSize = 14f * density
        textPaint.color = paints.toolbarIconColor
        val fm = textPaint.fontMetrics
        canvas.drawText(
            clipMultiLabel, g.capsuleLeft + 4f * density,
            cy - fm.ascent / 2f - fm.descent / 2f, textPaint
        )
        drawClipTextAction(canvas, actionSlotCenter(g, 1, density), cy, clipCancelLabel, paints, density)
        drawClipTextAction(canvas, actionSlotCenter(g, 0, density), cy, clipDeleteLabel, paints, density)
    }

    private fun drawClipReorderbar(
        canvas: Canvas, g: ClipGeom, height: Int, paints: Paints, density: Float,
    ) {
        val cy = height / 2f
        val textPaint = searchTextPaint
        textPaint.textSize = 14f * density
        textPaint.color = paints.toolbarIconColor
        val fm = textPaint.fontMetrics
        canvas.drawText(
            clipReorderLabel, g.capsuleLeft + 4f * density,
            cy - fm.ascent / 2f - fm.descent / 2f, textPaint
        )
        drawClipTextAction(canvas, actionSlotCenter(g, 1, density), cy, clipDoneLabel, paints, density)
    }

    /** 动作槽文字按钮（编辑/多选栏共用）：居中 14sp 文字。 */
    private fun drawClipTextAction(
        canvas: Canvas, cx: Float, cy: Float, label: String, paints: Paints, density: Float,
    ) {
        if (label.isEmpty()) return
        val p = searchTextPaint
        p.textSize = 14f * density
        p.color = paints.toolbarIconColor
        val w = p.measureText(label)
        val fm = p.fontMetrics
        canvas.drawText(label, cx - w / 2f, cy - fm.ascent / 2f - fm.descent / 2f, p)
    }

    override fun hitTest(
        x: Float, y: Float, width: Int, height: Int,
        scrollX: Float, isExpanded: Boolean, density: Float,
    ): KawaiiPanel.TouchResult? {
        if (width <= 0) return null
        val hPad = (horizontalPaddingDp + 4) * density
        val fixedW = 32f * density
        val edgeTouchW = 48f * density
        val clipMenuCenter = hPad + fixedW / 2f
        val clipCloseCenter = width - hPad - fixedW / 2f
        val clipMenuTouchLeft = (clipMenuCenter - edgeTouchW / 2f).coerceAtLeast(0f)
        val clipMenuTouchRight = (clipMenuCenter + edgeTouchW / 2f).coerceAtMost(width.toFloat())
        val clipCloseTouchLeft = (clipCloseCenter - edgeTouchW / 2f).coerceAtLeast(0f)
        val clipCloseTouchRight = (clipCloseCenter + edgeTouchW / 2f).coerceAtMost(width.toFloat())

        if (clipMode) {
            val g = clipGeom(width, height, density)
            val setPress = { cx: Float ->
                pressCx = cx
                pressCy = height / 2f
                pressRadiusMax = height * 0.55f
                pressRadius = 0f
            }
            if (clipSearchMode) {
                // 搜索态：左箭头=退出搜索，动作区 slot0=清除查询/退出，
                // slot1 与搜索框本身点击无动作，收起键照常
                if (x in clipMenuTouchLeft..clipMenuTouchRight) {
                    setPress(clipMenuCenter)
                    return KawaiiPanel.TouchResult.ToolbarAction(
                        PanelAction.ClipSearchExit, tapX = x, tapY = y
                    )
                }
                if (x in g.actionLeft..g.actionRight) {
                    val btnW = 30f * density
                    if (x < g.actionRight - btnW) return null
                    setPress(actionSlotCenter(g, 0, density))
                    return KawaiiPanel.TouchResult.ToolbarAction(
                        PanelAction.ClipSearchClear, tapX = x, tapY = y
                    )
                }
                if (x in clipCloseTouchLeft..clipCloseTouchRight) {
                    setPress((g.closeLeft + g.closeRight) / 2f)
                    return KawaiiPanel.TouchResult.ToolbarAction(
                        PanelAction.CloseKeyboard, tapX = x, tapY = y
                    )
                }
                return null
            }
            if (clipEditMode) {
                // 编辑态：左箭头=取消编辑，动作区 slot1=取消、slot0=保存，
                // 编辑框本身点击无动作，收起键照常
                if (x in clipMenuTouchLeft..clipMenuTouchRight) {
                    setPress(clipMenuCenter)
                    return KawaiiPanel.TouchResult.ToolbarAction(
                        PanelAction.ClipEditCancel, tapX = x, tapY = y
                    )
                }
                if (x in g.actionLeft..g.actionRight) {
                    val btnW = 30f * density
                    val slot0 = x >= g.actionRight - btnW
                    setPress(actionSlotCenter(g, if (slot0) 0 else 1, density))
                    return KawaiiPanel.TouchResult.ToolbarAction(
                        if (slot0) PanelAction.ClipEditSave else PanelAction.ClipEditCancel,
                        tapX = x, tapY = y
                    )
                }
                if (x in clipCloseTouchLeft..clipCloseTouchRight) {
                    setPress((g.closeLeft + g.closeRight) / 2f)
                    return KawaiiPanel.TouchResult.ToolbarAction(
                        PanelAction.CloseKeyboard, tapX = x, tapY = y
                    )
                }
                return null
            }
            if (clipMultiMode) {
                // 多选态：左箭头=退出多选，动作区 slot1=退出、slot0=删除所选，
                // 胶囊区点击无动作，收起键照常
                if (x in clipMenuTouchLeft..clipMenuTouchRight) {
                    setPress(clipMenuCenter)
                    return KawaiiPanel.TouchResult.ToolbarAction(
                        PanelAction.ClipMultiExit, tapX = x, tapY = y
                    )
                }
                if (x in g.actionLeft..g.actionRight) {
                    val btnW = 30f * density
                    val slot0 = x >= g.actionRight - btnW
                    setPress(actionSlotCenter(g, if (slot0) 0 else 1, density))
                    return KawaiiPanel.TouchResult.ToolbarAction(
                        if (slot0) PanelAction.ClipMultiDelete else PanelAction.ClipMultiExit,
                        tapX = x, tapY = y
                    )
                }
                if (x in clipCloseTouchLeft..clipCloseTouchRight) {
                    setPress((g.closeLeft + g.closeRight) / 2f)
                    return KawaiiPanel.TouchResult.ToolbarAction(
                        PanelAction.CloseKeyboard, tapX = x, tapY = y
                    )
                }
                return null
            }
            if (clipReorderMode) {
                // 排序态：左箭头与动作区（完成）都退出排序，收起键照常
                if (x in clipMenuTouchLeft..clipMenuTouchRight) {
                    setPress(clipMenuCenter)
                    return KawaiiPanel.TouchResult.ToolbarAction(
                        PanelAction.ClipReorderExit, tapX = x, tapY = y
                    )
                }
                if (x in g.actionLeft..g.actionRight) {
                    setPress(actionSlotCenter(g, 1, density))
                    return KawaiiPanel.TouchResult.ToolbarAction(
                        PanelAction.ClipReorderExit, tapX = x, tapY = y
                    )
                }
                if (x in clipCloseTouchLeft..clipCloseTouchRight) {
                    setPress((g.closeLeft + g.closeRight) / 2f)
                    return KawaiiPanel.TouchResult.ToolbarAction(
                        PanelAction.CloseKeyboard, tapX = x, tapY = y
                    )
                }
                return null
            }
            if (x in clipMenuTouchLeft..clipMenuTouchRight) {
                setPress(clipMenuCenter)
                return KawaiiPanel.TouchResult.ToolbarAction(
                    menuSlotAction(MenuAction.MENU),
                    tapX = x, tapY = y
                )
            }
            if (x in g.capsuleLeft..g.capsuleRight && y in g.capsuleTop..(g.capsuleTop + g.capsuleH)) {
                val segW = (g.capsuleRight - g.capsuleLeft) / 2f
                setPress(g.capsuleLeft + (if (x < g.capsuleLeft + segW) segW / 2f else segW + segW / 2f))
                val isClipboard = x < g.capsuleLeft + segW
                return KawaiiPanel.TouchResult.ToolbarAction(
                    PanelAction.ClipTab(isClipboard), tapX = x, tapY = y
                )
            }
            if (x in g.actionLeft..g.actionRight) {
                val action = if (clipTab == ClipboardTab.CLIPBOARD) {
                    val btnW = 30f * density
                    val slot = if (x > g.actionRight - btnW) 0 else 1
                    setPress(actionSlotCenter(g, slot, density))
                    if (slot == 0) PanelAction.ClearClipboard else PanelAction.ClipSearch
                } else {
                    val btnW = 30f * density
                    val slot = if (x > g.actionRight - btnW) 0 else 1
                    setPress(actionSlotCenter(g, slot, density))
                    if (slot == 0) PanelAction.ClearPhrases else PanelAction.AddPhrase
                }
                return KawaiiPanel.TouchResult.ToolbarAction(action, tapX = x, tapY = y)
            }
            if (x in clipCloseTouchLeft..clipCloseTouchRight) {
                setPress((g.closeLeft + g.closeRight) / 2f)
                return KawaiiPanel.TouchResult.ToolbarAction(
                    PanelAction.CloseKeyboard, tapX = x, tapY = y
                )
            }
            return null
        }

        // 主条生效几何（M-R3：皮肤工具栏样式已删，与 draw 同口径的
        // 出厂内边距；剪贴板态已在上文提前返回，不走此分支）。
        val effLeftPadDp = horizontalPaddingDp
        val effRightPadDp = horizontalPaddingDp
        val barCy = height / 2f
        val effHPad = (effLeftPadDp + 4) * density
        val effRPad = (effRightPadDp + 4) * density
        // 槽位几何（审计 B 项）：与 draw 同一套排列与内边距。
        val slots = effectiveSlots()
        val centerPad = centerHorizontalPaddingDp * density
        val geo = toolbarSlotGeometry(width, density, effHPad, effRPad, centerPad, slots)
        val centerAreaLeft = geo.centerLeft
        val centerAreaW = geo.centerWidth
        // H2-13：命中与绘制同取可见表（语音键关时不占槽位）。
        val visibleButtons = visibleCenterButtons()
        val otherW = if (visibleButtons.isEmpty()) 0f else centerAreaW / visibleButtons.size

        // 隐藏时中间区命中一律压制（首尾槽照常）；分区几何与上文同口径。
        if (toolbarCenterHitSuppressed(
                toolbarHidden,
                toolbarHitRegionLayout(x, width, density, effLeftPadDp, effRightPadDp, centerHorizontalPaddingDp, slots),
            )
        ) return null

        val closeCenter = geo.closeCenter
        val menuCenter = geo.menuCenter
        val closeTouchLeft = closeCenter?.let { (it - edgeTouchW / 2f).coerceAtLeast(0f) }
        val closeTouchRight = closeCenter?.let { (it + edgeTouchW / 2f).coerceAtMost(width.toFloat()) }
        val menuTouchLeft = menuCenter?.let { (it - edgeTouchW / 2f).coerceAtLeast(0f) }
        val menuTouchRight = menuCenter?.let { (it + edgeTouchW / 2f).coerceAtMost(width.toFloat()) }
        if (closeCenter != null && closeTouchLeft != null && closeTouchRight != null &&
            x in closeTouchLeft..closeTouchRight
        ) {
            pressCx = closeCenter
            pressCy = barCy
            pressRadiusMax = height * 0.55f
            pressRadius = 0f
            return KawaiiPanel.TouchResult.ToolbarAction(
                PanelAction.CloseKeyboard,
                tapX = x,
                tapY = y,
            )
        }
        if (menuCenter != null && menuTouchLeft != null && menuTouchRight != null &&
            x in menuTouchLeft..menuTouchRight
        ) {
            pressCx = menuCenter
            pressCy = barCy
            pressRadiusMax = height * 0.55f
            pressRadius = 0f
            return KawaiiPanel.TouchResult.ToolbarAction(
                menuSlotAction(effectivePresentation().menuAction),
                tapX = x,
                tapY = y,
            )
        }
        if (copyText != null) return null
        // 用户覆盖中央区：池钮走既有动作路；自定义钮返回 null
        // （手势归 View 的自定义手势机，命中探针走 userCenterHit）。
        // 用户层高于皮肤层：自定义区在跨度内仍命中，不受中央槽缺失影响。
        if (userCenter != null) {
                    val slots = userCenterSlots(width, density) ?: return null
                    val slot = slots.firstOrNull {
                        x in it.left..it.right && it.right > it.left
                    } ?: return null
                    val pool = slot.item as? UserCenterItem.Pool ?: return null
                    if (textEditingMode && pool.action in TEXT_EDIT_DISABLED) {
                        return null
                    }
                    pressCx = (slot.left + slot.right) / 2f
                    pressCy = barCy
                    pressRadiusMax = height * 0.55f
                    pressRadius = 0f
                    return KawaiiPanel.TouchResult.ToolbarAction(
                        pool.action,
                        tapX = x,
                        tapY = y,
                    )
                }
                // 布局无中央槽时池钮行不命中（与绘制一致）。
                if (ToolbarSlot.CENTER !in slots) return null
                val index = ((x - centerAreaLeft) / otherW).toInt()
                    .takeIf { it in visibleButtons.indices } ?: return null
                if (textEditingMode && visibleButtons[index].action in TEXT_EDIT_DISABLED) return null
                pressCx = centerAreaLeft + otherW * index + otherW / 2f
                pressCy = barCy
                pressRadiusMax = height * 0.55f
                pressRadius = 0f
                return KawaiiPanel.TouchResult.ToolbarAction(
                    visibleButtons[index].action,
                    tapX = x,
                    tapY = y,
                )
    }

    var showArrow: Boolean = false
}
