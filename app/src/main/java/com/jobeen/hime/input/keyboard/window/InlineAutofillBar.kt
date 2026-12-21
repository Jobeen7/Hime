package com.jobeen.hime.input.keyboard.window

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import com.jobeen.hime.data.keyboard.theme.KeyboardColors

/**
 * 内联自动填充条区是否显示（纯函数，供 JVM 测试）：
 * 收到非空建议、用户未组字、输入会话有效时才显示；任一条件不满足即隐藏，
 * 隐藏后恢复其下的正常条区（工具栏／候选），条区视图本身从不 GONE。
 */
internal fun inlineAutofillShouldShow(
    hasSuggestions: Boolean,
    isComposing: Boolean,
    fieldActive: Boolean,
): Boolean = hasSuggestions && !isComposing && fieldActive

/** 内联自动填充新建议到达时的处置（纯函数，供 JVM 测试）。 */
internal enum class InlineAutofillArrival {
    /** 门控通过，显示胶囊。 */
    SHOW,
    /** 空列表到达（R-1）：清待重放缓存并隐藏旧胶囊，不让过期内容残留。 */
    HIDE,
    /** 组字中且会话有效（R-2）：暂存建议，组字结束时重放一次。 */
    CACHE,
    /** 其余拦掉（会话无效等）：直接丢弃，不缓存。 */
    DISCARD,
}

/**
 * 新建议到达时如何处置（纯函数，供 JVM 测试）：空列表 → HIDE；
 * 门控通过 → SHOW；组字中且会话有效 → CACHE；其余拦掉 → DISCARD。
 */
internal fun inlineAutofillArrival(
    hasSuggestions: Boolean,
    isComposing: Boolean,
    fieldActive: Boolean,
): InlineAutofillArrival = when {
    !hasSuggestions -> InlineAutofillArrival.HIDE
    inlineAutofillShouldShow(hasSuggestions, isComposing, fieldActive) ->
        InlineAutofillArrival.SHOW
    isComposing && fieldActive -> InlineAutofillArrival.CACHE
    else -> InlineAutofillArrival.DISCARD
}

/**
 * 组字结束时是否重放缓存的建议（纯函数，供 JVM 测试）：有缓存且输入
 * 会话仍有效时才重放；会话已失效则丢弃缓存。
 */
internal fun inlineAutofillShouldReplay(
    hasPending: Boolean,
    fieldActive: Boolean,
): Boolean = hasPending && fieldActive

/**
 * 条区优先级仲裁（纯函数，供 JVM 测试）：自动填充胶囊与剪贴板提示
 * （复制提示条／候选条胶囊，含验证码）同占条区时胶囊优先——密码框
 * 场景下系统递送的账号建议比剪贴板提示更贴合当前字段，且两者叠画
 * 会互相遮挡、触摸穿透到被盖住的提示。胶囊显示期间提示让位（不
 * 标记已展示）；胶囊消失后提示仍在 F13d 新鲜期内则恢复，已过期
 * 则丢弃，绝不重放过期验证码。
 */
internal enum class ClipboardPromptArbitration {
    /** 无胶囊占用且提示新鲜：正常显示。 */
    SHOW,
    /** 胶囊占用条区：提示让位，待胶囊消失后按新鲜度再判。 */
    SUPPRESS,
    /** 胶囊已消失但提示已过期：丢弃，不恢复。 */
    EXPIRE,
    /** 无待显示提示：无事发生。 */
    NONE,
}

internal fun clipboardPromptArbitration(
    inlineAutofillVisible: Boolean,
    hasPendingPrompt: Boolean,
    promptFresh: Boolean,
): ClipboardPromptArbitration = when {
    !hasPendingPrompt -> ClipboardPromptArbitration.NONE
    inlineAutofillVisible -> ClipboardPromptArbitration.SUPPRESS
    promptFresh -> ClipboardPromptArbitration.SHOW
    else -> ClipboardPromptArbitration.EXPIRE
}

/**
 * 内联自动填充胶囊主题规格（纯映射，供 JVM 测试）：胶囊底取
 * keyBackground、主文字取 keyText（二者深浅配套，见 PinnerColors
 * 同款口径，绝不取 accentKeyText 白字压浅底）、副文字与图标取
 * altText。深浅两档随当前键盘主题走，不写死颜色。
 */
internal data class InlineAutofillChipStyle(
    val chipBackground: Int,
    val titleText: Int,
    val subtitleText: Int,
    val iconTint: Int,
    val titleTextSizeSp: Float,
    val subtitleTextSizeSp: Float,
)

internal fun inlineAutofillChipStyle(
    scheme: KeyboardColors.ColorScheme,
): InlineAutofillChipStyle = InlineAutofillChipStyle(
    chipBackground = scheme.keyBackground,
    titleText = scheme.keyText,
    subtitleText = scheme.altText,
    iconTint = scheme.altText,
    // 字号照来源仓三家同构段：主 14sp、副 12sp。
    titleTextSizeSp = 14f,
    subtitleTextSizeSp = 12f,
)

/**
 * 内联自动填充（Android 11+ IME Inline Autofill）条区覆盖层。
 *
 * 与 HIME 已有「内联建议」（PreeditPinner 幽灵文本）是两个功能：这里显示的是
 * 密码管理器给出的 InlineContentView 胶囊，点击由系统直接填入，绝不走
 * commitText、绝不进用户词库；胶囊由密码管理器进程渲染，输入法只拿到视图句柄。
 *
 * 布局：覆盖在条区矩形（与 panel.view 同 rect）上，父层按条区尺寸精确度量；
 * 本层默认 GONE，显示时才参与度量／布局。内容分两区：横向滚动的胶囊行、
 * 右固定槽（pinned 建议，如密码管理器归属 chip）；固定槽有内容时给滚动区
 * 留出等宽右 padding，避免胶囊滑到固定槽下面。
 */
internal class InlineAutofillBar(context: Context) : FrameLayout(context) {

    private val chipScroll = HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
    }
    private val chipRow = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
    }
    private val pinnedRow = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
    }

    init {
        visibility = View.GONE
        // 仲裁：本层盖住条区时吞掉空白处触摸，不穿透到被盖住的
        // 剪贴板提示／工具栏（胶囊自身点击不受影响）。
        isClickable = true
        isFocusable = false
        chipScroll.addView(
            chipRow,
            LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )
        addView(
            chipScroll,
            LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )
        val pinnedParams = LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        )
        pinnedParams.gravity = Gravity.END or Gravity.CENTER_VERTICAL
        addView(pinnedRow, pinnedParams)
    }

    /** 替换全部胶囊（调用方已在主线程；空列表时调用方应直接 hide，不走这里）。 */
    fun setSuggestions(pinned: List<View>, scrollable: List<View>) {
        chipRow.removeAllViews()
        pinnedRow.removeAllViews()
        scrollable.forEach { chipRow.addView(it) }
        pinned.forEach { pinnedRow.addView(it) }
        pinnedRow.measure(
            MeasureSpec.UNSPECIFIED,
            MeasureSpec.UNSPECIFIED,
        )
        chipScroll.setPadding(0, 0, pinnedRow.measuredWidth, 0)
    }

    /** 清空胶囊并释放视图（InlineContentView 随 detach 由框架回收）。 */
    fun clear() {
        chipRow.removeAllViews()
        pinnedRow.removeAllViews()
        chipScroll.setPadding(0, 0, 0, 0)
    }
}
