package com.jobeen.hime.skin.library

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.dp
import com.jobeen.hime.data.keyboard.theme.KeyboardColors
import com.jobeen.hime.input.keyboard.impl.NumberKeyboard
import com.jobeen.hime.input.keyboard.impl.QwertyKeyboard
import com.jobeen.hime.input.keyboard.impl.T14Keyboard
import com.jobeen.hime.input.keyboard.impl.T15Keyboard
import com.jobeen.hime.input.keyboard.impl.T17Keyboard
import com.jobeen.hime.input.keyboard.impl.T18Keyboard
import com.jobeen.hime.input.keyboard.impl.T9Keyboard
import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.input.keyboard.key.KeyDef.Appearance.Variant
import kotlin.math.pow

/** 迷你预览的键种类：只取配色，不复用真实键盘几何（键数/宽度为示意）。 */
enum class MiniKeyKind { KEY, SPECIAL, ACCENT }

/**
 * 迷你预览行结构（纯数据，可单测）：首行是候选条，其后 3 行 × 4 键，
 * 每行含 1 个特殊键与 1 个强调键，位置轮换，避免预览看起来全同色。
 */
val MINI_PREVIEW_ROWS: List<List<MiniKeyKind>> = listOf(
    listOf(MiniKeyKind.SPECIAL, MiniKeyKind.KEY, MiniKeyKind.KEY, MiniKeyKind.ACCENT),
    listOf(MiniKeyKind.KEY, MiniKeyKind.ACCENT, MiniKeyKind.KEY, MiniKeyKind.SPECIAL),
    listOf(MiniKeyKind.KEY, MiniKeyKind.KEY, MiniKeyKind.SPECIAL, MiniKeyKind.ACCENT),
)

/** 布局感知预览的一键：行内权重（已归一化，和为 1）＋颜色种类。 */
data class MiniPreviewKey(val weight: Float, val kind: MiniKeyKind, val label: String = "")

/**
 * 从已解析布局（快照 resolvedLayout.baseLayout）派生迷你预览行
 * （纯函数，可单测；覆盖全部布局矩阵的自定义布局侧）：
 *
 * - 行/键结构与宽度取 KeyDef.appearance.percentWidth（自创布局构建期
 *   已按行内权重算出，含 11/14/17/18 键等任意键数与跨键宽度）；
 * - 权重非法（≤0/非有限）时该行退化为等分，绝不除零、不崩；
 * - 颜色种类只按 variant 与侧栏角色定（Accent→强调，Alternative/
 *   SidePannel→特殊，其余→普通），不猜标签含义；
 * - 跨行键（rowSpan>1，如九宫格回车）在迷你预览中只画首行：迷你图
 *   不拉通行高，属已记录的简化（见报告），不按多行重复画；
 * - 空布局/全空行 → null，调用方退化为通用示意行。
 *
 * 内置布局（九宫格/26 键/十五键/数字）不走此路：卡片与开发屏的
 * 内置预览由 [builtinPreviewRows] 直接取各键盘出厂 buildLayout
 * 的真实几何；未选内置布局且皮肤未绑自定义布局时，卡片用通用
 * 示意行只呈现配色（配色与布局无关，同一皮肤在四种内置键盘上
 * 颜色相同，故此降级不构成错绘）。
 */
fun layoutPreviewRows(baseLayout: List<List<KeyDef>>): List<List<MiniPreviewKey>>? {
    // 迷你图预算：最多 8 行 × 24 键，超限布局截断预览不全量绘制。
    val rows = baseLayout.take(8).mapNotNull { rawRow ->
        val row = rawRow.take(24)
        if (row.isEmpty()) return@mapNotNull null
        val rawWeights = row.map { def ->
            val w = def.appearance.percentWidth
            if (w.isFinite() && w > 0f) w else 0f
        }
        val total = rawWeights.sum()
        val weights = if (total > 0f) {
            rawWeights.map { it / total }
        } else {
            List(row.size) { 1f / row.size }
        }
        row.mapIndexed { index, def ->
            val kind = when {
                def.appearance.variant == KeyDef.Appearance.Variant.Accent -> MiniKeyKind.ACCENT
                def.appearance.variant == KeyDef.Appearance.Variant.Alternative -> MiniKeyKind.SPECIAL
                def.appearance is KeyDef.Appearance.SidePannel -> MiniKeyKind.SPECIAL
                else -> MiniKeyKind.KEY
            }
            val label = when (val a = def.appearance) {
                is KeyDef.Appearance.AltText -> a.displayText
                is KeyDef.Appearance.Text -> a.displayText
                else -> ""
            }
            MiniPreviewKey(weights[index], kind, label)
        }
    }
    return rows.ifEmpty { null }
}

/** 通用示意行转带权行（等分，供无绑定布局的卡片用）。 */
fun genericPreviewRows(): List<List<MiniPreviewKey>> =
    MINI_PREVIEW_ROWS.map { row ->
        row.map { kind -> MiniPreviewKey(1f / row.size, kind) }
    }

/**
 * 内置布局的迷你预览行（纯函数，可单测；覆盖九宫格/26 键/十五键/
 * 数字键盘——直接复用各键盘出厂 buildLayout 的真实行/键结构与宽度，
 * 不是手抄几何：buildLayout 只取回车变体一个参数，与主题颜色无关，
 * 此处传 Normal（回车在预览中按普通键着色，不影响行/键结构）。
 *
 * 简化（与自定义布局侧一致）：跨行键只画首行；行内无宽度信息
 * 的键（如 26 键字母键 percentWidth 缺省）由 layoutPreviewRows
 * 归一化为等分，不崩；侧栏键按 SidePannel 计特殊色。
 */
enum class BuiltinPreviewLayout(val label: String) {
    T9("九宫格"),
    QWERTY("26键"),
    T15("十五键"),
    T14("十四键"),
    T17("十七键"),
    T18("十八键"),
    NUMBER("数字"),
}

/**
 * 方案 layout 名 → 内置预览布局（纯函数，可单测；未知／空名 → null，
 * 调用方退化为通用示意行，不伪造布局几何）。
 */
fun previewLayoutForName(name: String): BuiltinPreviewLayout? = when (name) {
    T9Keyboard.NAME -> BuiltinPreviewLayout.T9
    QwertyKeyboard.NAME -> BuiltinPreviewLayout.QWERTY
    T14Keyboard.NAME -> BuiltinPreviewLayout.T14
    T15Keyboard.NAME -> BuiltinPreviewLayout.T15
    T17Keyboard.NAME -> BuiltinPreviewLayout.T17
    T18Keyboard.NAME -> BuiltinPreviewLayout.T18
    NumberKeyboard.NAME -> BuiltinPreviewLayout.NUMBER
    else -> null
}

fun builtinPreviewRows(layout: BuiltinPreviewLayout): List<List<MiniPreviewKey>>? {
    val base = when (layout) {
        BuiltinPreviewLayout.T9 -> T9Keyboard.buildLayout(Variant.Normal)
        BuiltinPreviewLayout.QWERTY -> QwertyKeyboard.buildLayout(Variant.Normal)
        BuiltinPreviewLayout.T15 -> T15Keyboard.buildLayout(Variant.Normal)
        BuiltinPreviewLayout.T14 -> T14Keyboard.buildLayout(Variant.Normal)
        BuiltinPreviewLayout.T17 -> T17Keyboard.buildLayout(Variant.Normal)
        BuiltinPreviewLayout.T18 -> T18Keyboard.buildLayout(Variant.Normal)
        BuiltinPreviewLayout.NUMBER -> NumberKeyboard.buildLayout(Variant.Normal)
    }
    return layoutPreviewRows(base)
}

/** 从已解析快照配色取迷你预览调色（纯函数，可单测）。 */
data class MiniPreviewPalette(
    val background: Color,
    val candidateBackground: Color,
    val candidateText: Color,
    val key: Color,
    val keyText: Color,
    val special: Color,
    val specialText: Color,
    val accent: Color,
    val accentText: Color,
)

/**
 * Preview-only edge that keeps keycaps distinguishable when a skin uses a dark
 * background and omits a visible key border. The live keyboard keeps the skin's
 * own border settings; this is only a thumbnail cue.
 */
internal fun miniPreviewOutlineColor(surface: Color): Color =
    if (relativeLuminance(surface) < 0.5f) Color.White.copy(alpha = 0.40f)
    else Color.Black.copy(alpha = 0.28f)

private fun relativeLuminance(color: Color): Float {
    fun linear(channel: Float): Float =
        if (channel <= 0.04045f) channel / 12.92f
        else ((channel + 0.055f) / 1.055f).toDouble().pow(2.4).toFloat()

    return 0.2126f * linear(color.red) +
        0.7152f * linear(color.green) +
        0.0722f * linear(color.blue)
}

/**
 * 缩略图配色。图片键面皮肤（fileImage / 透明底）转换后背景与键面角色
 * 可能是全透明：真机键盘靠贴图显色，缩略图只画纯色会变成空白卡片。
 * 这里对透明角色按文字明暗补一个中性底/键面色，保证卡片始终能看出
 * 键盘形状；其余皮肤原样使用配色。
 */
fun miniPreviewPalette(scheme: KeyboardColors.ColorScheme): MiniPreviewPalette {
    val rawBg = Color(scheme.background)
    val rawText = Color(scheme.keyText)
    val darkSurface = rawText.alpha >= 0.05f && relativeLuminance(rawText) > 0.5f
    fun fallback(dark: Color, light: Color) = if (darkSurface) dark else light
    val bg = if (rawBg.alpha < 0.05f) fallback(Color(0xFF20242B), Color(0xFFF3F4F6)) else rawBg
    val key = Color(scheme.keyBackground).let {
        if (it.alpha < 0.05f) fallback(Color(0xFF3A4049), Color(0xFFFFFFFF)) else it
    }
    val text = if (rawText.alpha < 0.05f) {
        fallback(Color(0xFFFFFFFF), Color(0xFF1F2329))
    } else {
        rawText
    }
    fun role(raw: Color, fallbackColor: Color): Color =
        if (raw.alpha < 0.05f) fallbackColor else raw
    return MiniPreviewPalette(
        background = bg,
        candidateBackground = role(
            Color(scheme.panel.candidateBackground),
            fallback(Color(0xFF2A2F37), Color(0xFFE9EBEF)),
        ),
        candidateText = role(
            Color(scheme.panel.candidateText),
            fallback(Color(0xFFFFFFFF), Color(0xFF1F2329)),
        ),
        key = key,
        keyText = text,
        special = role(
            Color(scheme.specialKeyBackground),
            fallback(Color(0xFF2E343C), Color(0xFFE3E6EB)),
        ),
        specialText = role(
            Color(scheme.specialKeyText),
            text,
        ),
        accent = role(
            Color(scheme.accentKeyBackground),
            fallback(Color(0xFF4C8DFF), Color(0xFF1162FF)),
        ),
        accentText = role(
            Color(scheme.accentKeyText),
            fallback(Color(0xFFFFFFFF), Color(0xFFFFFFFF)),
        ),
    )
}

/**
 * 基于皮肤快照的迷你预览渲染（第三组预览图方案）：
 *
 * 库里此前没有快照预览机制（只有配色二维码用的快照构建），故本实现
 * 不复用旧机制，而是直接以快照配色画 Canvas 示意键盘：候选条＋键行。
 * 绑定了自定义布局的皮肤画其真实行/键结构与宽度（[layoutRows]）；
 * 未绑定布局的皮肤画通用示意行（只呈现配色，不伪造内置布局几何）。
 * 刻意不画背景图——快照只记背景预处理产物引用、不持位图，卡片内
 * 解码背景图会打破“当前皮肤 1 份位图”上限；有背景图的皮肤在卡片
 * 上只呈现其底色，此限制如实记入报告与真机验证项。快照构建失败
 * 时调用方退化为纯色占位卡（不崩）。
 */
@Composable
fun SkinMiniPreview(
    palette: MiniPreviewPalette,
    layoutRows: List<List<MiniPreviewKey>>? = null,
    modifier: Modifier = Modifier,
) {
    val rows = layoutRows ?: genericPreviewRows()
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(72.dp),
    ) {
        val w = size.width
        val h = size.height
        drawRect(color = palette.background, size = size)
        val gap = 4.dp.toPx()
        val stripH = h * 0.22f
        drawRect(
            color = palette.candidateBackground,
            topLeft = Offset(gap, gap),
            size = Size(w - gap * 2, stripH - gap),
        )
        drawRect(
            color = miniPreviewOutlineColor(palette.candidateBackground),
            topLeft = Offset(gap, gap),
            size = Size(w - gap * 2, stripH - gap),
            style = Stroke(width = 0.7.dp.toPx()),
        )
        val rowsTop = stripH + gap
        val rowH = (h - rowsTop - gap) / rows.size
        for ((rowIndex, row) in rows.withIndex()) {
            val top = rowsTop + rowIndex * rowH + gap / 2
            val keyH = rowH - gap
            val usableW = w - gap * (row.size + 1)
            var left = gap
            for (key in row) {
                val keyW = (usableW * key.weight).coerceAtLeast(1f)
                val fill = when (key.kind) {
                    MiniKeyKind.KEY -> palette.key
                    MiniKeyKind.SPECIAL -> palette.special
                    MiniKeyKind.ACCENT -> palette.accent
                }
                val outline = miniPreviewOutlineColor(fill)
                drawRoundRect(
                    color = fill,
                    topLeft = Offset(left, top),
                    size = Size(keyW, keyH),
                    cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
                )
                drawRoundRect(
                    color = outline,
                    topLeft = Offset(left, top),
                    size = Size(keyW, keyH),
                    cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
                    style = Stroke(width = 0.7.dp.toPx()),
                )
                // 真机 dt46：预览只有白骨架条、无字看不出深浅。
                // 键字按调色文字色画在键心（标签来自真实布局）。
                if (key.label.isNotEmpty()) {
                    val paint = android.graphics.Paint().apply {
                        isAntiAlias = true
                        textAlign = android.graphics.Paint.Align.CENTER
                        textSize = (keyH * 0.52f).coerceAtMost(11.dp.toPx())
                        color = when (key.kind) {
                            MiniKeyKind.ACCENT -> palette.accentText
                            MiniKeyKind.SPECIAL -> palette.specialText
                            MiniKeyKind.KEY -> palette.keyText
                        }.let {
                            android.graphics.Color.argb(
                                (it.alpha * 255).toInt(), (it.red * 255).toInt(),
                                (it.green * 255).toInt(), (it.blue * 255).toInt(),
                            )
                        }
                    }
                    drawContext.canvas.nativeCanvas.drawText(
                        key.label.take(4), left + keyW / 2f,
                        top + keyH / 2f - (paint.descent() + paint.ascent()) / 2f,
                        paint,
                    )
                }
                left += keyW + gap
            }
        }
    }
}
