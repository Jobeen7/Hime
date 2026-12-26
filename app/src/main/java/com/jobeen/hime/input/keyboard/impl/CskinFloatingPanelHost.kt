// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.input.keyboard.impl

import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import com.jobeen.hime.skin.compat.cskin.CskinLayoutDocument
import kotlin.math.abs

/** floatKeyboardType 目标形态：悬浮键盘 / 悬浮面板。 */
enum class CskinFloatType { KEYBOARD, PANEL }

/**
 * 悬浮规格（纯数据）：floatTargetScale 缩放、floatKeyboardAlpha
 * 透明度、floatKeyboardLockedState 锁定（锁定后不可拖动）。
 */
data class CskinFloatingSpec(
    val type: CskinFloatType = CskinFloatType.KEYBOARD,
    val scaleX: Float = 1f,
    val scaleY: Float = 1f,
    val alpha: Float = 0.95f,
    val locked: Boolean = false,
) {
    fun widthFor(parentWidth: Int): Int =
        (parentWidth * scaleX.coerceIn(0.1f, 1f)).toInt().coerceAtLeast(1)

    fun heightFor(parentHeight: Int): Int =
        (parentHeight * scaleY.coerceIn(0.1f, 1f)).toInt().coerceAtLeast(1)

    companion object {
        /** 从布局文档声明取规格（数值钳制到合法域）。 */
        fun fromDocument(
            document: CskinLayoutDocument,
            type: CskinFloatType = CskinFloatType.KEYBOARD,
        ): CskinFloatingSpec = CskinFloatingSpec(
            type = type,
            scaleX = document.floatTargetScaleX.takeIf { it.isFinite() }
                ?.coerceIn(0.1f, 1f) ?: 1f,
            scaleY = document.floatTargetScaleY.takeIf { it.isFinite() }
                ?.coerceIn(0.1f, 1f) ?: 1f,
            // 面板页恒不透明+固定：包内底色近透明、宿主 alpha<1
            // 会透出下层键盘字；可拖会误拖偏移。悬浮键盘照声明。
            alpha = if (type == CskinFloatType.PANEL) {
                1f
            } else {
                document.floatKeyboardAlpha.takeIf { it.isFinite() }
                    ?.coerceIn(0.1f, 1f) ?: 0.95f
            },
            locked = type == CskinFloatType.PANEL ||
                document.floatKeyboardLocked,
        )

        /** floatKeyboardType 动作值归一："panel"→面板，其余→键盘。 */
        fun typeForActionValue(value: String?): CskinFloatType =
            if (value == "panel") CskinFloatType.PANEL else CskinFloatType.KEYBOARD

        /** 从归一动作取悬浮类型（非 floatKeyboardType 返回 null）。 */
        fun typeForAction(action: CskinKeyAction): CskinFloatType? =
            (action as? CskinKeyAction.Command)
                ?.takeIf { it.name == "floatKeyboardType" }
                ?.let { typeForActionValue(it.value) }
    }
}

/**
 * 悬浮宿主：按 [CskinFloatingSpec] 缩放/透明承载内容视图，
 * 未锁定时可拖动（位移钳制在父容器内），锁定时拖动无效。
 */
class CskinFloatingPanelHost(
    context: Context,
    private var spec: CskinFloatingSpec = CskinFloatingSpec(),
) : FrameLayout(context) {

    private var downRawX = 0f
    private var downRawY = 0f
    private var startTranslationX = 0f
    private var startTranslationY = 0f
    private var dragging = false

    init {
        applySpec()
    }

    fun currentSpec(): CskinFloatingSpec = spec

    fun updateSpec(newSpec: CskinFloatingSpec) {
        spec = newSpec
        applySpec()
        requestLayout()
    }

    fun updateDocument(document: CskinLayoutDocument, type: CskinFloatType = spec.type) {
        updateSpec(CskinFloatingSpec.fromDocument(document, type))
    }

    fun setLocked(locked: Boolean) {
        spec = spec.copy(locked = locked)
        if (locked) dragging = false
    }

    fun setContent(view: View) {
        removeAllViews()
        addView(
            view,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT),
        )
    }

    private fun applySpec() {
        alpha = spec.alpha.coerceIn(0.1f, 1f)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val parentW = MeasureSpec.getSize(widthMeasureSpec)
        val parentH = MeasureSpec.getSize(heightMeasureSpec)
        val width = spec.widthFor(parentW)
        val height = spec.heightFor(parentH)
        super.onMeasure(
            MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY),
        )
        setMeasuredDimension(width, height)
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        if (spec.locked) return false
        return when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawX = event.rawX
                downRawY = event.rawY
                startTranslationX = translationX
                startTranslationY = translationY
                dragging = false
                false
            }
            MotionEvent.ACTION_MOVE -> {
                // 超过拖动阈值才拦截，避免吞掉按键点按。
                if (abs(event.rawX - downRawX) > DRAG_THRESHOLD_PX ||
                    abs(event.rawY - downRawY) > DRAG_THRESHOLD_PX
                ) {
                    dragging = true
                    true
                } else {
                    false
                }
            }
            else -> false
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (spec.locked || !dragging) return super.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                val parentView = parent as? View
                val maxX = ((parentView?.width ?: width) - width).coerceAtLeast(0).toFloat()
                val maxY = ((parentView?.height ?: height) - height).coerceAtLeast(0).toFloat()
                translationX = (startTranslationX + event.rawX - downRawX)
                    .coerceIn(0f, maxX)
                translationY = (startTranslationY + event.rawY - downRawY)
                    .coerceIn(0f, maxY)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragging = false
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private companion object {
        const val DRAG_THRESHOLD_PX = 24f
    }
}
