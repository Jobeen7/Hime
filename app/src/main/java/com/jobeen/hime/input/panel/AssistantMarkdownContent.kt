// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input.panel

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.ClickableText
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jobeen.hime.data.ai.assistant.AssistantMarkdownBlock
import com.jobeen.hime.data.ai.assistant.AssistantMarkdownParser
import com.jobeen.hime.data.ai.assistant.AssistantTableAlign
import com.jobeen.hime.ui.theme.prism.prismColors
import com.jobeen.hime.ui.theme.prism.prismType

/**
 * 助手 Markdown 的 Compose 渲染（S1 切片 2）。
 *
 * 块模型来自 [AssistantMarkdownParser]（纯 Kotlin 解析）；这里
 * 只画：段落／标题／列表／引用／代码块／表格。链接只认解析时已
 * 校验过的 http／https，点按时才开浏览器，不取媒体、不解释 HTML。
 */
@Composable
fun AssistantMarkdownContent(
    blocks: List<AssistantMarkdownBlock>,
    modifier: Modifier = Modifier,
    onLinkClick: (String) -> Unit = defaultAssistantLinkClick(),
) {
    Column(modifier = modifier.fillMaxWidth()) {
        for ((index, block) in blocks.withIndex()) {
            if (index > 0) {
                // 块间距 8dp（与来源 View 版一致）。
                Box(modifier = Modifier.padding(top = 8.dp))
            }
            when (block) {
                is AssistantMarkdownBlock.Paragraph -> LinkedText(block.text, onLinkClick)
                is AssistantMarkdownBlock.Heading -> Text(
                    text = block.text,
                    fontSize = floatArrayOf(22f, 20f, 18f, 17f, 16f, 15f)[block.level - 1].sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.fillMaxWidth(),
                )
                is AssistantMarkdownBlock.ListItem -> Text(
                    text = block.text,
                    style = prismType.subheadline,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = (block.indent * 16).dp),
                )
                is AssistantMarkdownBlock.Quote -> Text(
                    text = block.text,
                    style = prismType.subheadline,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.secondaryContainer)
                        .padding(12.dp, 8.dp),
                )
                is AssistantMarkdownBlock.Code -> AssistantCodeBlock(block, onLinkClick)
                is AssistantMarkdownBlock.Table -> AssistantTable(block, onLinkClick)
            }
        }
    }
}

@Composable
private fun defaultAssistantLinkClick(): (String) -> Unit {
    val context = LocalContext.current
    return { url ->
        if (AssistantMarkdownParser.safeHttp(url)) {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addCategory(Intent.CATEGORY_BROWSABLE)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                context.startActivity(intent)
            } catch (_: ActivityNotFoundException) {
                // 未装浏览器：不做任何事。
            } catch (_: SecurityException) {
                // 宿主策略可能禁开浏览器。
            }
        }
    }
}

@Composable
private fun LinkedText(
    text: androidx.compose.ui.text.AnnotatedString,
    onLinkClick: (String) -> Unit,
) {
    ClickableText(
        text = text,
        style = androidx.compose.ui.text.TextStyle(
            style = prismType.subheadline,
            color = MaterialTheme.colorScheme.onSurface,
            lineHeight = 22.sp,
        ),
        onClick = { offset ->
            text.getStringAnnotations("URL", offset, offset).firstOrNull()?.let { onLinkClick(it.item) }
        },
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun AssistantCodeBlock(
    block: AssistantMarkdownBlock.Code,
    onLinkClick: (String) -> Unit,
) {
    Surface(
        color = prismColors.block,
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            if (block.label.isNotEmpty()) {
                Text(
                    text = block.label,
                    style = prismType.caption1,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(12.dp, 8.dp, 12.dp, 0.dp),
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
            ) {
                Column(modifier = Modifier.padding(12.dp, 8.dp)) {
                    for (line in block.lines) {
                        val bg = line.background?.let { Color(it) }
                        Text(
                            text = line.text,
                            fontFamily = FontFamily.Monospace,
                            style = prismType.subheadline,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(if (bg != null) Modifier.background(bg) else Modifier),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AssistantTable(
    block: AssistantMarkdownBlock.Table,
    onLinkClick: (String) -> Unit,
) {
    val outline = MaterialTheme.colorScheme.outlineVariant
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
    ) {
        Surface(
            color = prismColors.page,
            shape = RoundedCornerShape(8.dp),
        ) {
            Column {
                TableRow(
                    cells = block.header,
                    aligns = block.aligns,
                    bold = true,
                    background = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                    outline = outline,
                    onLinkClick = onLinkClick,
                )
                for ((rowIndex, row) in block.rows.withIndex()) {
                    TableRow(
                        cells = row,
                        aligns = block.aligns,
                        bold = false,
                        background = if (rowIndex % 2 != 0) {
                            prismColors.block.copy(alpha = 0.35f)
                        } else {
                            prismColors.page
                        },
                        outline = outline,
                        onLinkClick = onLinkClick,
                    )
                }
            }
        }
    }
}

@Composable
private fun TableRow(
    cells: List<androidx.compose.ui.text.AnnotatedString>,
    aligns: List<AssistantTableAlign>,
    bold: Boolean,
    background: Color,
    outline: Color,
    onLinkClick: (String) -> Unit,
) {
    Row(
        modifier = Modifier
            .background(background)
            .height(IntrinsicSize.Min)
            .padding(1.dp),
    ) {
        for ((column, cell) in cells.withIndex()) {
            val align = aligns.getOrNull(column) ?: AssistantTableAlign.START
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .widthIn(min = 96.dp, max = 240.dp)
                    .padding(10.dp),
            ) {
                ClickableText(
                    text = cell,
                    style = androidx.compose.ui.text.TextStyle(
                        style = prismType.subheadline,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = if (bold) FontWeight.Bold else null,
                        textAlign = when (align) {
                            AssistantTableAlign.CENTER -> TextAlign.Center
                            AssistantTableAlign.END -> TextAlign.End
                            AssistantTableAlign.START -> TextAlign.Start
                        },
                    ),
                    onClick = { offset ->
                        cell.getStringAnnotations("URL", offset, offset).firstOrNull()?.let { onLinkClick(it.item) }
                    },
                )
            }
        }
    }
}
