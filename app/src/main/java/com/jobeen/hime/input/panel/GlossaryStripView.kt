// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input.panel

import android.content.Context
import android.graphics.Typeface
import android.text.TextUtils
import android.util.TypedValue
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.jobeen.hime.data.merge.LanguageLearning

/**
 * 外语学习条（E04）：候选栏上方的一组释义行，挂在 KeyboardWindowView
 * 内、候选条正上方（默认 GONE，不占高）。
 *
 * 一行一个候选：中文词在前、英文释义在后（最多 2 行，超长省略）；
 * 点一行即单独上屏该词（与点候选药丸同一通道，见 [onEntryClick]）。
 * 无释义的行（仅“全部显示”模式出现）只显示中文、略淡。
 * 行数由模型层封顶（[LanguageLearning.MAX_ROWS]），本视图只做呈现。
 */
class GlossaryStripView(context: Context) : LinearLayout(context) {

    private var onEntryClick: ((Int) -> Unit)? = null

    init {
        orientation = VERTICAL
        visibility = View.GONE
    }

    fun setOnEntryClickListener(listener: (Int) -> Unit) {
        onEntryClick = listener
    }

    /** 重建全部行；空表即隐藏。 */
    fun setEntries(entries: List<LanguageLearning.Entry>) {
        removeAllViews()
        if (entries.isEmpty()) {
            visibility = View.GONE
            return
        }
        val density = resources.displayMetrics.density
        val rowHPad = (12 * density).toInt()
        val rowVPad = (6 * density).toInt()
        val wordEndPad = (8 * density).toInt()
        // 文字色随生效皮肤（深色风景主题白字），不随系统主题：
        // 系统浅色下黑字压深红底图看不清（同类扫查）。
        val scheme = runCatching {
            com.jobeen.hime.data.keyboard.theme.KeyboardColors.resolve(context)
        }.getOrNull()
        val primary = scheme?.panel?.candidateText
            ?: resolveColor(android.R.attr.textColorPrimary, 0xFF000000.toInt())
        val secondary = scheme?.panel?.candidateIndex
            ?: resolveColor(android.R.attr.textColorSecondary, 0xFF666666.toInt())
        for (entry in entries) {
            val row = LinearLayout(context).apply {
                orientation = HORIZONTAL
                setPadding(rowHPad, rowVPad, rowHPad, rowVPad)
                // 可点反馈：解析主题的 selectableItemBackground（attr 本身不是
                // drawable id，不能直接传给 setBackgroundResource）。
                val bg = TypedValue()
                if (context.theme.resolveAttribute(android.R.attr.selectableItemBackground, bg, true)) {
                    setBackgroundResource(bg.resourceId)
                }
                isClickable = true
                isFocusable = true
                if (entry.unmatched) alpha = 0.8f
                setOnClickListener { onEntryClick?.invoke(entry.candidateIndex) }
            }
            val wordView = TextView(context).apply {
                text = entry.word
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setTextColor(primary)
                typeface = if (entry.highlighted) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, 0, wordEndPad, 0)
            }
            row.addView(wordView, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
            if (entry.definition != null) {
                val defView = TextView(context).apply {
                    text = entry.definition
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    setTextColor(secondary)
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                }
                row.addView(defView, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            }
            addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }
        visibility = View.VISIBLE
    }

    /** 清空并隐藏。 */
    fun clear() {
        removeAllViews()
        visibility = View.GONE
    }

    private fun resolveColor(attr: Int, fallback: Int): Int {
        val tv = TypedValue()
        if (!context.theme.resolveAttribute(attr, tv, true)) return fallback
        return if (tv.resourceId != 0) {
            runCatching { ContextCompat.getColor(context, tv.resourceId) }.getOrDefault(fallback)
        } else {
            tv.data
        }
    }
}
