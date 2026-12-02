// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.addon.sample

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.jobeen.hime.R
import com.jobeen.hime.addon.AddonPanelContext
import com.jobeen.hime.addon.AddonPanelHost
import com.jobeen.hime.addon.AddonTextQuery
import com.jobeen.hime.addon.AddonTextScope
import com.jobeen.hime.addon.AddonTextWrite

/**
 * 示例面板。普通 View 层级，在扩展自己的进程里画：固定 dp 高的细行，
 * 每个暴露的编辑器操作一个按钮（插入、向前删、读、要更多空间、关闭）。
 */
public class SamplePanelView(
    context: Context,
    private val panelHost: AddonPanelHost,
    initialContext: AddonPanelContext,
) : LinearLayout(context) {
    private val status: TextView = TextView(context)
    private var panelContext: AddonPanelContext = initialContext

    init {
        orientation = VERTICAL
        setPadding(dp(PADDING_DP), dp(PADDING_DP), dp(PADDING_DP), dp(PADDING_DP))
        val dark = initialContext.darkMode
        setBackgroundColor(
            initialContext.keyboardColor.takeIf { it != 0 } ?: if (dark) DARK_BACKGROUND else LIGHT_BACKGROUND,
        )
        val textColor = if (dark) Color.WHITE else Color.BLACK

        addView(
            textView(context, context.getString(R.string.addon_panel_title), textColor, titleHeight = true),
            LayoutParams(MATCH_PARENT, dp(TITLE_HEIGHT_DP)),
        )
        addView(
            textView(
                context,
                context.getString(
                    R.string.addon_panel_context,
                    initialContext.inputType,
                    initialContext.widthPx,
                    initialContext.heightPx,
                ),
                textColor,
            ),
            LayoutParams(MATCH_PARENT, dp(TITLE_HEIGHT_DP)),
        )
        addButton(context, R.string.addon_panel_commit, textColor) {
            val text = context.getString(R.string.addon_panel_plain_text)
            val result = panelHost.insertText(AddonTextWrite(text = text, deleteBefore = 0))
            showStatus(
                if (result.applied) {
                    context.getString(
                        R.string.addon_panel_committed,
                        text,
                    )
                } else {
                    context.getString(R.string.addon_panel_refused)
                },
            )
        }
        addButton(context, R.string.addon_panel_delete, textColor) {
            val result = panelHost.insertText(AddonTextWrite(text = "", deleteBefore = 1))
            showStatus(
                if (result.applied) {
                    context.getString(
                        R.string.addon_panel_deleted,
                    )
                } else {
                    context.getString(R.string.addon_panel_refused)
                },
            )
        }
        addButton(context, R.string.addon_panel_read, textColor) {
            val result = panelHost.readText(AddonTextQuery(mode = AddonTextScope.SELECTION, maxUnits = 200))
            val text = result.text
            showStatus(
                if (text.isNullOrEmpty()) {
                    context.getString(
                        R.string.addon_panel_no_text,
                    )
                } else {
                    context.getString(R.string.addon_panel_read_result, text)
                },
            )
        }
        addButton(context, R.string.addon_panel_resize, textColor) {
            val desired = (panelContext.heightPx * 1.5f).toInt().coerceAtLeast(panelContext.heightPx + 1)
            panelContext = panelHost.requestPanelSize(panelContext.widthPx, desired)
            showStatus(
                context.getString(
                    R.string.addon_panel_context,
                    panelContext.inputType,
                    panelContext.widthPx,
                    panelContext.heightPx,
                ),
            )
        }
        addButton(context, R.string.addon_panel_close, textColor) {
            panelHost.closePanel()
        }

        addView(status, LayoutParams(MATCH_PARENT, dp(TITLE_HEIGHT_DP)))
    }

    private fun showStatus(text: String) {
        status.text = text
    }

    private fun textView(
        context: Context,
        text: String,
        color: Int,
        titleHeight: Boolean = false,
    ): TextView =
        TextView(context).apply {
            this.text = text
            setTextColor(color)
            textSize = if (titleHeight) 16f else 14f
            gravity = Gravity.CENTER_VERTICAL
        }

    private fun addButton(
        context: Context,
        label: Int,
        color: Int,
        onClick: () -> Unit,
    ) {
        val button =
            Button(context).apply {
                text = context.getString(label)
                setTextColor(color)
                setOnClickListener { onClick() }
            }
        addView(button, LayoutParams(MATCH_PARENT, dp(BUTTON_HEIGHT_DP)))
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    public companion object {
        public const val PADDING_DP: Int = 8
        public const val TITLE_HEIGHT_DP: Int = 32
        public const val BUTTON_HEIGHT_DP: Int = 44

        private const val DARK_BACKGROUND: Int = 0xFF1B1B1F.toInt()
        private const val LIGHT_BACKGROUND: Int = 0xFFE8E8EC.toInt()
    }
}
