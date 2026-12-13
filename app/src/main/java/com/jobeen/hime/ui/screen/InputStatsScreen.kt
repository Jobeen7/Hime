package com.jobeen.hime.ui.screen

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.jobeen.hime.R
import com.jobeen.hime.data.keyboard.theme.KeyboardColors
import com.jobeen.hime.input.stats.InputStats
import com.jobeen.hime.skin.runtime.EnterKeyVariant
import com.jobeen.hime.ui.screen.ScreenComponent.GroupCard
import com.jobeen.hime.ui.theme.prism.PrismGlassMenu
import com.jobeen.hime.ui.theme.prism.PrismGlassMenuItem
import com.jobeen.hime.ui.theme.prism.PrismIconButton
import com.jobeen.hime.ui.theme.prism.PrismMoreButton
import com.jobeen.hime.ui.theme.prism.PrismSmallButton
import com.jobeen.hime.ui.theme.prism.prismColors
import com.jobeen.hime.ui.theme.prism.prismType
import com.jobeen.hime.ui.theme.prism.topBarMenuOffset
import java.io.File
import java.io.InputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 输入统计仪表盘（2026-10-29 22:04 Lee 口述结构，逐项执行）：
 * 顶栏（分享＋⋮）＋总开关行＋渐变 hero 卡＋近 30 天／累计双卡
 * ＋个人巅峰纪录＋活跃日历（52 周）＋历史速度趋势（近 50 次）
 * ＋速度区间分布＋方案行＋今日／本周／本月／今年＋分段四项
 * （上屏次数／输入字数／击键次数／误触率）＋输入速度（极速／
 * 均速）＋效率诊断（12 项）＋词长分布（三档）＋码长分布（空态）
 * ＋键盘热力＋最近会话＋本地统计脚注。
 *
 * 口径说明（数据层与存储语义不动，除新增采集外）：
 * - 段位为五阶（2026-10-29 22:09 Lee 决定，取代图示凡键境／初识
 *   键盘与旧七段位）：炼气期／筑基期／金丹期／元婴期／化神期，
 *   阈值 0／2000／8000／20000／150000（旧七段位表合并边界，
 *   已定口径）；Lv＝段位序＋1；EXP＝段内已获字数 ／ 到下一
 *   段位差距（新鲜用户 0 / 2000，不是图示 0 / 100，已定口径）。
 * - 迅速评级←全局最快速度，精准评级←本年准确率推断值；阈值
 *   与零数据默认值（无数据均→炼气期）均为已定口径（与段位统
 *   一用段位名，2026-10-31 定）。
 * - 词长显示三档：单字／双字词／多字词（多字词＝三字＋四字以上
 *   求和），存储四计数不动；总量 0 时行显 0% 并追加“暂无数据”。
 * - 码长分布：提交路径只有提交文本，引擎不回传码长／预编辑，
 *   无干净采集源，故只留“暂无数据”空态，不建脏近似采集。
 * - 效率诊断（12 项）：本期全局量，不受方案过滤影响；有效击键
 *   数＝输入＋空格＋选词三类按键数，键准＝有效击键数 ÷ 总击键
 *   数，实际码长＝总击键数 ÷ 输入字数，次均字数＝输入字数 ÷
 *   上屏次数，词组字占比＝（输入字数－单字提交数）÷ 输入字数，
 *   首选命中率／选重翻页率来自候选点选／翻页向前采集（历史为
 *   0）；理论码长无数据源，显“—”。
 * - 键盘热力：按键身份采集（InputStats.heatKeyOf，向前采集，
 *   历史为 0%）；热力为全局量，不受方案过滤影响；网格跟当期
 *   多数布局（九宫格画九宫格，26 键画 26 键，见
 *   InputStats.dominantLayout）；每格按键盘皮肤做（键面／键字
 *   色按变体取皮肤槽，角半径与行列间距取皮肤值，热度作主题
 *   强调色叠加，见 heatKeyVariant／heatKeyFaceColors／
 *   heatCellColor）。
 * - 方案行：标准导航行，点按开方案选择对话框；仅 period＝DAY
 *   且当日字数为 0 时追加“ · 🐢 今天刚起步～”。
 * - 近 30 天／累计／巅峰／日历／趋势／分布／会话均为全局量，
 *   不受周期／方案过滤影响；爆发峰值与最近会话向前采集，
 *   历史为 0／无数据。
 * - 速度卡第二行“—”在图示中无法识别为何值，故只渲染值＋单位。
 * - 打字时长与按键类别分布不再上屏（数据仍采集）；底部按钮行
 *   移除，功能迁入：导出／导入→⋮菜单的备份与恢复，分享为图→
 *   分享对话框的图片项，清统计→⋮菜单的清空项。
 * - WEEK 聚合仍是滚动 7 天，仅标签按参考写作“本周”。
 * - 误触率＝误触修正数 ÷ 按键总数（删除后 5000ms 内再输入记 1 次，
 *   一次删除事件只记 1 次；0 按键显“—”）；误触新定义本身仍等
 *   Lee 一句话（2026-10-29 19:36 起未答复），不催。
 * - 准确率是推断值（提交字数 ÷（提交字数＋删除数）），界面注明。
 * - 数据仅存本机，不上传；清统计只清除周期数据，段位与累计保留。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InputStatsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val labels = statsLabels()
    // 回调内不可用 stringResource，提前在组合阶段解析（P3-30）。
    val msgImportSuccess = stringResource(R.string.import_success)
    val msgImportFailedFormat = stringResource(R.string.stats_import_failed_format)
    val msgExportJsonTitle = stringResource(R.string.stats_export_json_title)
    val msgShareImageFailed = stringResource(R.string.stats_share_image_failed)
    val msgShareImageTitle = stringResource(R.string.stats_share_image_title)
    val msgCopyFailed = stringResource(R.string.stats_copy_failed)
    val msgStatsTitle = stringResource(R.string.input_stats_title)
    val msgCopied = stringResource(R.string.copied)
    val msgCleared = stringResource(R.string.stats_cleared)
    val msgFastestCleared = stringResource(R.string.stats_fastest_cleared)
    val msgImageShareOnly = stringResource(R.string.stats_image_share_only)
    val scope = rememberCoroutineScope()
    var period by remember { mutableStateOf(InputStats.Period.DAY) }
    var scheme by remember { mutableStateOf<String?>(null) }
    var refreshTick by remember { mutableStateOf(0) }
    var showClearConfirm by remember { mutableStateOf(false) }
    var showClearFastestConfirm by remember { mutableStateOf(false) }
    var showShareDialog by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }
    var showSchemeDialog by remember { mutableStateOf(false) }
    var showBackupDialog by remember { mutableStateOf(false) }
    // 输入统计总开关（默认开＝现行行为）：写同一偏好键（见 InputStats）。
    var statsEnabledUi by remember { mutableStateOf(InputStats.isStatsEnabled(context)) }
    var shareOption by remember { mutableStateOf(ShareOption.SHORT) }
    // 一图分享：图片模块多选，记住上次勾选（旋转保留；存枚举名）。
    var selectedModules by rememberSaveable(
        stateSaver = Saver<Set<InputStatsImage.StatModule>, List<String>>(
            save = { modules -> modules.map { it.name } },
            restore = { names ->
                names.mapNotNull {
                    runCatching { InputStatsImage.StatModule.valueOf(it) }.getOrNull()
                }.toSet()
            },
        ),
    ) { mutableStateOf(InputStatsImage.StatModule.entries.toSet()) }

    // refreshTick 变化时重读快照（Compose 内读纯函数，无 IO）。
    @Suppress("UNUSED_VARIABLE")
    val tick = refreshTick
    val stats = InputStats.snapshot(period, scheme)
    val heroStats = InputStats.snapshot(period, null)
    val yearStats = InputStats.snapshot(InputStats.Period.YEAR, null)
    val rank = InputStats.rank()
    val fastest = InputStats.fastestDaySpeed()
    // 全局量（双卡／巅峰／日历／趋势／分布／会话）：不受周期／方案
    // 过滤影响，只随 refreshTick 重读。
    val global = InputStats.globalStats()
    val schemes = InputStats.schemeIds(period)

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val text = context.contentResolver.openInputStream(uri)
                        ?.let(::readStatsImportText) ?: return@runCatching false
                    InputStats.importJson(text)
                }.getOrDefault(false)
            }
            Toast.makeText(
                context,
                if (ok) msgImportSuccess
                else msgImportFailedFormat,
                Toast.LENGTH_SHORT,
            ).show()
            refreshTick++
        }
    }

    fun toast(message: String) {
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }

    fun shareFile(file: File, type: String, title: String) {
        val uri = FileProvider.getUriForFile(
            context, "${context.packageName}.fileprovider", file,
        )
        val intent = Intent(Intent.ACTION_SEND).apply {
            this.type = type
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(intent, title))
    }

    fun shareJson() {
        scope.launch {
            val file = withContext(Dispatchers.IO) {
                val dir = File(context.cacheDir, "shared").apply { mkdirs() }
                // 安全：每次导出唯一文件名，旧接收方授权读不到后续导出。
                dir.listFiles { f -> f.name.startsWith("input-stats") }?.forEach { it.delete() }
                File(dir, "input-stats-${java.util.UUID.randomUUID()}.json").apply {
                    writeText(InputStats.exportJson(), Charsets.UTF_8)
                }
            }
            shareFile(file, "application/json", msgExportJsonTitle)
        }
    }

    fun shareImage() {
        scope.launch {
            val file = withContext(Dispatchers.IO) {
                InputStatsImage.renderToFile(context, period, heroStats, rank, fastest, selectedModules)
            }
            if (file == null) {
                toast(msgShareImageFailed)
            } else {
                shareFile(file, "image/png", msgShareImageTitle)
            }
        }
    }

    fun shareText(text: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
            if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(intent, msgShareImageTitle))
    }

    fun copyText(text: String) {
        val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        if (manager == null) {
            toast(msgCopyFailed)
        } else {
            manager.setPrimaryClip(ClipData.newPlainText(msgStatsTitle, text))
            toast(msgCopied)
        }
    }

    SettingsPageLazyScaffold(
        title = stringResource(R.string.input_stats_title),
        onBack = onBack,
        actions = {
            PrismIconButton(
                icon = Icons.Filled.Share,
                contentDescription = stringResource(R.string.share),
                onClick = { showShareDialog = true },
            )
            PrismMoreButton(
                contentDescription = stringResource(R.string.more),
                onClick = { showMenu = true },
            )
        },
        // 顶栏 ⋯ 菜单：Material DropdownMenu 在独立 Popup 窗口里绘制，采样不到
        // 主窗口的背板图层，只能是一块不透明卡片。换成同窗口玻璃弹层。
        overlay = {
            PrismGlassMenu(
                expanded = showMenu,
                onDismiss = { showMenu = false },
                offset = topBarMenuOffset(),
                items = listOf(
                    PrismGlassMenuItem(stringResource(R.string.stats_clear_data)) {
                        showClearConfirm = true
                    },
                    PrismGlassMenuItem(stringResource(R.string.stats_clear_fastest)) {
                        showClearFastestConfirm = true
                    },
                    PrismGlassMenuItem(stringResource(R.string.stats_backup_restore)) {
                        showBackupDialog = true
                    },
                ),
            )
        },
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {

            item {
                // 总开关行（标题＋一行说明＋右侧 Switch，与设置页
                // 开关行同一口径），包进分组卡。
                GroupCard {
                    ScreenComponent.SwitchRow(
                        title = stringResource(R.string.stats_enabled_title),
                        checked = statsEnabledUi,
                        onCheckedChange = { checked ->
                            InputStats.setStatsEnabled(context, checked)
                            statsEnabledUi = checked
                        },
                    )
                }
            }
            item {
                // Hero 卡：五阶段位 pill＋Lv＋EXP 条＋累计／迅速／精准；
                // 渐变用 Hime 主题色，不用图示暗红。
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.horizontalGradient(
                                listOf(
                                    MaterialTheme.colorScheme.primaryContainer,
                                    MaterialTheme.colorScheme.secondaryContainer,
                                ),
                            ),
                            MaterialTheme.shapes.large,
                        )
                        .padding(16.dp),
                ) {
                    val onHero = MaterialTheme.colorScheme.onPrimaryContainer
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .background(
                                        onHero.copy(alpha = 0.2f),
                                        MaterialTheme.shapes.medium,
                                    )
                                    .padding(horizontal = 10.dp, vertical = 4.dp),
                            ) {
                                Text(
                                    rank.name,
                                    style = prismType.subheadline,
                                    fontWeight = FontWeight.Bold,
                                    color = onHero,
                                )
                            }
                            Text(
                                "Lv.${rank.level + 1}",
                                style = prismType.body,
                                fontWeight = FontWeight.Bold,
                                color = onHero,
                            )
                        }
                        LinearProgressIndicator(
                            progress = rank.progress.toFloat(),
                            modifier = Modifier.fillMaxWidth(),
                            color = onHero,
                            trackColor = onHero.copy(alpha = 0.25f),
                        )
                        Text(
                            stageExpText(rank, labels),
                            style = prismType.footnote,
                            color = onHero,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    stringResource(R.string.stats_xp_words, rank.xp),
                                    fontWeight = FontWeight.Bold,
                                    color = onHero,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(stringResource(R.string.stats_total_input), style = prismType.caption1, color = onHero)
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                // 段位名较长（「炼气期·迅速」），必须单行截断，
                                // 否则会溢出到右边那一列上。
                                Text(
                                    stringResource(R.string.stats_speed_rating, speedRating(fastest, labels)),
                                    fontWeight = FontWeight.Bold,
                                    color = onHero,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    formatSpeed(fastest, labels),
                                    style = prismType.caption1,
                                    color = onHero,
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    stringResource(R.string.stats_accuracy_rating, accuracyRating(yearStats.accuracy, labels)),
                                    fontWeight = FontWeight.Bold,
                                    color = onHero,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    formatAccuracy(yearStats.accuracy),
                                    style = prismType.caption1,
                                    color = onHero,
                                )
                            }
                        }
                        Text(
                            stringResource(R.string.stats_accuracy_note),
                            style = prismType.caption1,
                            color = onHero.copy(alpha = 0.8f),
                        )
                    }
                }
            }
            item {
                Summary30dCard(global.summary30d, labels)
            }
            item {
                SummaryTotalCard(global.summaryTotal, labels)
            }
            item {
                PeakRecordsCard(global, labels)
            }
            item {
                ActivityCalendarCard(global.calendar)
            }
            item {
                SpeedTrendCard(global.speedSamples, labels)
            }
            item {
                SpeedDistributionCard(global.speedSamples)
            }
            item {
                // 方案行：标准导航行，点按开方案选择对话框。
                GroupCard {
                    ScreenComponent.NavRow(
                        title = stringResource(
                            R.string.stats_scheme_line,
                            scheme?.ifBlank { stringResource(R.string.stats_unknown_scheme) }
                                ?: stringResource(R.string.schema_manage_all),
                            if (period == InputStats.Period.DAY &&
                                stats.total.chars == 0L
                            ) {
                                stringResource(R.string.stats_just_started)
                            } else {
                                ""
                            },
                        ),
                        onClick = { showSchemeDialog = true },
                    )
                }
            }
            item {
                // 周期分段：玻璃小胶囊（选中＝强调色实心），
                // 宽度随文字自适应；用 PrismWideButton 会四等分挤压（曾把
                // 「今日」压成两字宽的细条）。
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (p in InputStats.Period.entries) {
                        PrismSmallButton(
                            text = segmentLabel(p, labels),
                            onClick = { period = p; scheme = null },
                            selected = p == period,
                        )
                    }
                }
            }
            item {
                // 分段四项：上屏次数／输入字数／击键次数／误触率；
                // 0 值显“—”（与图示零数据态一致）。
                val t = stats.total
                GroupCard {
                    Column(
                        modifier = Modifier.padding(vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(segmentLabel(period, labels), fontWeight = FontWeight.Bold)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            StatMetric(
                                stringResource(R.string.stats_commits),
                                if (t.commits == 0L) "—" else "${t.commits}",
                                Modifier.weight(1f),
                            )
                            StatMetric(
                                stringResource(R.string.stats_chars),
                                if (t.chars == 0L) "—" else "${t.chars}",
                                Modifier.weight(1f),
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            StatMetric(
                                stringResource(R.string.stats_keypresses),
                                if (t.keypresses == 0L) "—" else "${t.keypresses}",
                                Modifier.weight(1f),
                            )
                            StatMetric(
                                stringResource(R.string.stats_mistouch_rate),
                                formatMistouchRate(t.corrections, t.keypresses),
                                Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
            item {
                // 速度卡：极速（全局最快单日）／均速（本期全局均速，
                // 不受方案过滤影响，与 hero 同口径）。
                GroupCard {
                    Column(
                        modifier = Modifier.padding(vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(stringResource(R.string.stats_input_speed), fontWeight = FontWeight.Bold)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            StatMetric(
                                stringResource(R.string.stats_fastest),
                                formatSpeed(fastest, labels),
                                Modifier.weight(1f),
                            )
                            StatMetric(
                                stringResource(R.string.stats_avg_speed),
                                formatSpeed(heroStats.avgSpeed, labels),
                                Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
            item {
                // 效率诊断卡（12 项）：本期全局量，与速度卡／热力卡
                // 同口径，不受方案过滤影响；理论码长无数据源，显
                // “—”；0 值显“—”（与分段四项同口径）。
                val diagnosis = InputStats.diagnose(heroStats.total, heroStats.categories)
                val dt = heroStats.total
                val tiles = listOf(
                    stringResource(R.string.stats_commits) to
                        if (dt.commits == 0L) "—" else "${dt.commits}",
                    stringResource(R.string.stats_chars) to
                        if (dt.chars == 0L) "—" else "${dt.chars}",
                    stringResource(R.string.stats_typing_time) to
                        formatTypingMinutes(dt.typingMs, labels),
                    stringResource(R.string.stats_keypresses) to
                        if (dt.keypresses == 0L) "—" else "${dt.keypresses}",
                    stringResource(R.string.stats_effective_keypresses) to
                        if (diagnosis.effectiveKeypresses == 0L) {
                            "—"
                        } else {
                            "${diagnosis.effectiveKeypresses}"
                        },
                    stringResource(R.string.stats_key_accuracy) to
                        formatPercent1(diagnosis.keyAccuracy),
                    stringResource(R.string.stats_actual_code_len) to
                        formatDecimal2(diagnosis.actualCodeLength),
                    stringResource(R.string.stats_theoretical_code_len) to "—",
                    stringResource(R.string.stats_chars_per_commit) to
                        formatDecimal2(diagnosis.charsPerCommit),
                    stringResource(R.string.stats_phrase_char_ratio) to
                        formatPercent1(diagnosis.phraseCharRatio),
                    stringResource(R.string.stats_first_choice_rate) to
                        formatPercent1(diagnosis.firstChoiceRate),
                    stringResource(R.string.stats_page_flip_rate) to
                        formatPercent1(diagnosis.pageFlipRate),
                )
                GroupCard {
                    Column(
                        modifier = Modifier.padding(vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            stringResource(R.string.stats_diagnosis_title),
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            stringResource(R.string.stats_diagnosis_global_note),
                            style = prismType.caption1,
                            color = prismColors.secondaryLabel,
                        )
                        for (row in tiles.chunked(4)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                for ((label, value) in row) {
                                    StatMetric(label, value, Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }
            item {
                // 词长分布卡：三档显示（多字词＝三字＋四字以上求和）；
                // 总量 0 时行显 0% 并追加“暂无数据”。
                val wl = stats.total
                val single = wl.wordLen1
                val double = wl.wordLen2
                val multi = wl.wordLen3 + wl.wordLen4plus
                val wlTotal = single + double + multi
                GroupCard {
                    Column(
                        modifier = Modifier.padding(vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(stringResource(R.string.stats_word_len_dist), fontWeight = FontWeight.Bold)
                        for ((label, count) in listOf(
                            stringResource(R.string.stats_word_len_1) to single,
                            stringResource(R.string.stats_word_len_2) to double,
                            stringResource(R.string.stats_word_len_multi) to multi,
                        )) {
                            val fraction =
                                if (wlTotal > 0L) count.toFloat() / wlTotal else 0f
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(label, style = prismType.footnote, modifier = Modifier.width(76.dp))
                                DistributionBar(fraction, Modifier.weight(1f))
                                Text(
                                    if (wlTotal > 0L) {
                                        "%.0f%%".format(fraction * 100)
                                    } else {
                                        "0%"
                                    },
                                    style = prismType.footnote,
                                    modifier = Modifier.width(40.dp),
                                    textAlign = TextAlign.End,
                                )
                            }
                        }
                        if (wlTotal <= 0L) {
                            Text(
                                stringResource(R.string.stats_no_data),
                                style = prismType.footnote,
                                color = prismColors.secondaryLabel,
                            )
                        }
                    }
                }
            }
            item {
                // 码长分布卡：无干净采集源，只留空态（不建脏近似采集）。
                GroupCard {
                    Column(
                        modifier = Modifier.padding(vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(stringResource(R.string.stats_code_len_dist), fontWeight = FontWeight.Bold)
                        Text(
                            stringResource(R.string.stats_no_data),
                            style = prismType.footnote,
                            color = prismColors.secondaryLabel,
                        )
                    }
                }
            }
            item {
                // 键盘热力卡：按键盘皮肤做（2026-12-10 施工单 18 第 4 项）——
                // 网格跟当期多数布局（九宫格／26 键，见 dominantLayout：
                // 布局按键数多者胜，平票用 lastLayout，切英文打几个字母
                // 跳不回 26 键）；每格＝皮肤键面色（按变体取键面／键字
                // 色，见 heatKeyVariant／heatKeyFaceColors），热度作主题
                // 强调色叠加（heatCellColor）；角半径＝皮肤 cornerRadius，
                // 行列间距＝皮肤 keyHMargin／keyVMargin（全局量，不受
                // 方案过滤影响；历史为 0%，向前采集）。
                val heat = heroStats.heat
                val heatTotal = heat.values.sum()
                val heatMax = heat.values.maxOrNull() ?: 0L
                val heatLayout = InputStats.dominantLayout(heroStats.layoutPresses, heroStats.lastLayout)
                val heatGrid = InputStats.heatGridForLayout(heatLayout)
                val skinColors = KeyboardColors.resolve(context)
                val returnVariant = EnterKeyVariant.resolve(context)
                val primary = MaterialTheme.colorScheme.primary
                val cellShape = RoundedCornerShape(skinColors.cornerRadius.dp)
                GroupCard {
                    Column(
                        modifier = Modifier.padding(vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(stringResource(R.string.stats_keyboard_heat), fontWeight = FontWeight.Bold)
                            Text(
                                stringResource(R.string.stats_heat_total, heatTotal),
                                style = prismType.caption1,
                                color = prismColors.secondaryLabel,
                            )
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(skinColors.keyVMargin.dp)) {
                        for (rowKeys in heatGrid) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(skinColors.keyHMargin.dp),
                            ) {
                                for (key in rowKeys) {
                                    val n = heat[key] ?: 0L
                                    val pct = if (heatTotal > 0L) {
                                        "%.0f%%".format(n * 100.0 / heatTotal)
                                    } else {
                                        "0%"
                                    }
                                    val variant = InputStats.heatKeyVariant(key, heatLayout, returnVariant)
                                    val (face, faceText) = heatKeyFaceColors(variant, skinColors)
                                    val fraction = if (n <= 0L || heatMax <= 0L) {
                                        0f
                                    } else {
                                        n.toFloat() / heatMax
                                    }
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .background(heatCellColor(face, fraction, primary), cellShape)
                                            .padding(vertical = 4.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                        ) {
                                            Text(key, style = prismType.footnote, color = faceText)
                                            Text(
                                                pct,
                                                style = prismType.caption1,
                                                color = Color(skinColors.altText),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            val normalFace = Color(skinColors.keyBackground)
                            for ((label, swatch) in listOf(
                                stringResource(R.string.stats_heat_legend_untouched) to
                                    normalFace,
                                stringResource(R.string.stats_heat_legend_low) to
                                    // 下限：刚有点按时的叠加（0.20＋0.40×0.01≈0.20，与公式下限一致）。
                                    heatCellColor(normalFace, 0.01f, primary),
                                stringResource(R.string.stats_heat_legend_high) to
                                    heatCellColor(normalFace, 1f, primary),
                            )) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .width(12.dp)
                                            .height(12.dp)
                                            .background(swatch, MaterialTheme.shapes.extraSmall),
                                    )
                                    Text(
                                        label,
                                        style = prismType.caption1,
                                        color = prismColors.secondaryLabel,
                                    )
                                }
                            }
                        }
                        if (heatTotal <= 0L) {
                            Text(
                                stringResource(R.string.stats_no_data),
                                style = prismType.footnote,
                                color = prismColors.secondaryLabel,
                            )
                        }
                    }
                }
            }
            item {
                LastSessionCard(global.lastSession, System.currentTimeMillis(), labels)
            }
            item {
                Text(
                    stringResource(R.string.stats_privacy_note),
                    style = prismType.caption1,
                    color = prismColors.secondaryLabel,
                )
            }
        }
    }

    if (showClearConfirm) {
        SettingsConfirmDialog(
            onDismissRequest = { showClearConfirm = false },
            title = stringResource(R.string.stats_clear_title),
            text = stringResource(R.string.stats_clear_message),
            confirmText = stringResource(R.string.stats_clear_confirm),
            onConfirm = {
                InputStats.clearPeriods()
                showClearConfirm = false
                refreshTick++
                toast(msgCleared)
            },
            dismissText = stringResource(R.string.cancel),
        )
    }

    if (showClearFastestConfirm) {
        SettingsConfirmDialog(
            onDismissRequest = { showClearFastestConfirm = false },
            title = stringResource(R.string.stats_clear_fastest),
            text = stringResource(R.string.stats_clear_fastest_message),
            confirmText = stringResource(R.string.stats_clear_confirm),
            onConfirm = {
                InputStats.clearFastest()
                showClearFastestConfirm = false
                refreshTick++
                toast(msgFastestCleared)
            },
            dismissText = stringResource(R.string.cancel),
        )
    }

    if (showSchemeDialog) {
        SettingsDialog(
            onDismissRequest = { showSchemeDialog = false },
            title = stringResource(R.string.stats_choose_scheme),
            body = {
                Column {
                    CheckRow(
                        label = stringResource(R.string.schema_manage_all),
                        selected = scheme == null,
                        onClick = {
                            scheme = null
                            showSchemeDialog = false
                        },
                    )
                    for (id in schemes) {
                        CheckRow(
                            label = id.ifBlank { stringResource(R.string.stats_unknown_scheme) },
                            selected = scheme == id,
                            onClick = {
                                scheme = id
                                showSchemeDialog = false
                            },
                        )
                    }
                }
            },
            actions = listOf(
                SettingsDialogAction(
                    text = stringResource(R.string.cancel),
                    onClick = { showSchemeDialog = false },
                ),
            ),
        )
    }

    if (showBackupDialog) {
        SettingsDialog(
            onDismissRequest = { showBackupDialog = false },
            title = stringResource(R.string.stats_backup_restore),
            body = {
                Text(
                    stringResource(R.string.stats_backup_desc),
                    style = MaterialTheme.typography.bodyMedium,
                    color = prismColors.secondaryLabel,
                )
            },
            actions = listOf(
                SettingsDialogAction(
                    text = stringResource(R.string.stats_export_json),
                    onClick = {
                        showBackupDialog = false
                        shareJson()
                    },
                ),
                SettingsDialogAction(
                    text = stringResource(R.string.stats_import_json),
                    onClick = {
                        showBackupDialog = false
                        importLauncher.launch("*/*")
                    },
                ),
                SettingsDialogAction(
                    text = stringResource(R.string.cancel),
                    onClick = { showBackupDialog = false },
                ),
            ),
        )
    }

    if (showShareDialog) {
        val shortText = shortStatsReport(rank, stats, fastest, labels)
        val longText = longStatsReport(segmentLabel(period, labels), rank, stats, fastest, labels)
        SettingsDialog(
            onDismissRequest = { showShareDialog = false },
            title = stringResource(R.string.stats_share_title),
            body = {
                Column {
                    CheckRow(
                        label = stringResource(R.string.stats_share_short),
                        selected = shareOption == ShareOption.SHORT,
                        onClick = { shareOption = ShareOption.SHORT },
                    )
                    CheckRow(
                        label = stringResource(R.string.stats_share_long),
                        selected = shareOption == ShareOption.LONG,
                        onClick = { shareOption = ShareOption.LONG },
                    )
                    CheckRow(
                        label = stringResource(R.string.stats_share_image),
                        selected = shareOption == ShareOption.IMAGE,
                        onClick = { shareOption = ShareOption.IMAGE },
                    )
                    // 一图分享：IMAGE 选项下多选模块清单（复用 CheckRow，
                    // 至少选一项；零选时分享按钮置灰）。图片独有的「类别
                    // 热力」「按方案分」为可选项（默认勾选）。
                    if (shareOption == ShareOption.IMAGE) {
                        Text(
                            text = stringResource(R.string.stats_share_image_modules),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(start = 16.dp, top = 8.dp),
                        )
                        for (module in InputStatsImage.StatModule.entries) {
                            CheckRow(
                                label = stringResource(moduleLabel(module)),
                                selected = module in selectedModules,
                                onClick = {
                                    selectedModules = if (module in selectedModules) {
                                        selectedModules - module
                                    } else {
                                        selectedModules + module
                                    }
                                },
                            )
                        }
                    }
                }
            },
            actions = listOf(
                SettingsDialogAction(
                    text = stringResource(R.string.copy),
                    onClick = {
                        when (shareOption) {
                            ShareOption.SHORT -> {
                                copyText(shortText)
                                showShareDialog = false
                            }
                            ShareOption.LONG -> {
                                copyText(longText)
                                showShareDialog = false
                            }
                            ShareOption.IMAGE -> {
                                toast(msgImageShareOnly)
                            }
                        }
                    },
                ),
                SettingsDialogAction(
                    text = stringResource(R.string.share),
                    enabled = shareOption != ShareOption.IMAGE || selectedModules.isNotEmpty(),
                    onClick = {
                        when (shareOption) {
                            ShareOption.SHORT -> {
                                shareText(shortText)
                                showShareDialog = false
                            }
                            ShareOption.LONG -> {
                                shareText(longText)
                                showShareDialog = false
                            }
                            ShareOption.IMAGE -> {
                                shareImage()
                                showShareDialog = false
                            }
                        }
                    },
                ),
            ),
        )
    }
}

private enum class ShareOption { SHORT, LONG, IMAGE }

/**
 * 导入 JSON 的流读取：读完即关流（此前直接 readText() 不关流，
 * 每次导入漏一个 fd）。关的是底层 InputStream，包着的 reader 随之关。
 */
internal fun readStatsImportText(stream: InputStream): String =
    stream.use {
        // 安全：有界读（32MiB），超限抛错由调用方按导入失败处理，
        // 不把任意大文件整份读进内存。
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (true) {
            val n = it.read(buf)
            if (n < 0) break
            total += n
            require(total <= 32 * 1024 * 1024) { "stats import too large" }
            out.write(buf, 0, n)
        }
        out.toString(Charsets.UTF_8.name())
    }

/** 图片模块在清单里的名字，与屏幕 LazyColumn 的卡标题一致。 */
private fun moduleLabel(module: InputStatsImage.StatModule): Int = when (module) {
    InputStatsImage.StatModule.HERO -> R.string.stats_module_hero
    InputStatsImage.StatModule.TOTALS -> R.string.stats_module_totals
    InputStatsImage.StatModule.CATEGORY_HEAT -> R.string.stats_img_category_heat
    InputStatsImage.StatModule.SPEED -> R.string.stats_input_speed
    InputStatsImage.StatModule.WORD_LEN -> R.string.stats_word_len_dist
    InputStatsImage.StatModule.CODE_LEN -> R.string.stats_code_len_dist
    InputStatsImage.StatModule.KEYBOARD_HEAT -> R.string.stats_keyboard_heat
    InputStatsImage.StatModule.BY_SCHEME -> R.string.stats_img_by_scheme
}

@Composable
private fun CheckRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(vertical = 12.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
        if (selected) {
            Icon(
                imageVector = Icons.Filled.Check,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun StatMetric(label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(value, fontWeight = FontWeight.Bold, style = prismType.body)
        Text(
            label,
            style = prismType.caption1,
            color = prismColors.secondaryLabel,
        )
    }
}

@Composable
private fun DistributionBar(fraction: Float, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .height(8.dp)
            .background(
                prismColors.secondaryLabel.copy(alpha = 0.2f),
                MaterialTheme.shapes.extraSmall,
            ),
    ) {
        if (fraction > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction.coerceIn(0f, 1f))
                    .height(8.dp)
                    .background(
                        MaterialTheme.colorScheme.primary,
                        MaterialTheme.shapes.extraSmall,
                    ),
            )
        }
    }
}

/**
 * 统计页展示文案束：组合期从 strings.xml 一次解析（第七遍 G3-P2-4）。
 * 五阶段位名取 [InputStats.rankNames]（Lee 已定中文名，各语言同值）。
 */
@Composable
private fun statsLabels(): StatsLabels = StatsLabels(
    periodDay = stringResource(R.string.stats_period_day),
    periodWeek = stringResource(R.string.stats_period_week),
    periodMonth = stringResource(R.string.stats_period_month),
    periodYear = stringResource(R.string.stats_period_year),
    speedUnit = stringResource(R.string.stats_speed_unit),
    fullLevel = stringResource(R.string.stats_full_level),
    rankNames = InputStats.rankNames(),
    reportTitle = stringResource(R.string.stats_report_title),
    rankLine = stringResource(R.string.stats_rank_line),
    totalsLine = stringResource(R.string.stats_totals_line),
    avgSpeedLine = stringResource(R.string.stats_avg_speed_line),
    fastestLine = stringResource(R.string.stats_fastest_line),
    accuracyLine = stringResource(R.string.stats_accuracy_line),
    periodLine = stringResource(R.string.stats_period_line),
    wordLenLine = stringResource(R.string.stats_word_len_line),
    mistouchLine = stringResource(R.string.stats_mistouch_line),
    heatLine = stringResource(R.string.stats_heat_line),
    heatEmpty = stringResource(R.string.stats_heat_empty),
    typingSeconds = stringResource(R.string.stats_typing_seconds),
    typingMinutes = stringResource(R.string.stats_typing_minutes),
    typingHours = stringResource(R.string.stats_typing_hours),
    seconds1 = stringResource(R.string.stats_seconds1),
    sessionToday = stringResource(R.string.stats_session_today),
)

// ---- 第 3 项卡片（2026-12-10 施工单 16 第 3 项，对齐对端录屏） ----

@Composable
private fun Summary30dCard(summary: InputStats.Summary30d, labels: StatsLabels) {
    GroupCard {
        Column(
            modifier = Modifier.padding(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(stringResource(R.string.stats_summary_30d), fontWeight = FontWeight.Bold)
            Text(
                if (summary.chars == 0L) "—" else stringResource(R.string.stats_xp_words, summary.chars),
                style = prismType.title3,
                fontWeight = FontWeight.Bold,
            )
            Text(
                stringResource(
                    R.string.stats_summary_active_avg,
                    summary.activeDays,
                    summary.avgCharsPerDay,
                ),
                style = prismType.footnote,
            )
            Text(
                stringResource(
                    R.string.stats_summary_30d_detail,
                    formatTypingMinutes(summary.typingMs, labels),
                    formatAccuracy(summary.accuracy),
                    summary.corrections,
                ),
                style = prismType.footnote,
                color = prismColors.secondaryLabel,
            )
        }
    }
}

@Composable
private fun SummaryTotalCard(summary: InputStats.SummaryTotal, labels: StatsLabels) {
    GroupCard {
        Column(
            modifier = Modifier.padding(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(stringResource(R.string.stats_summary_total), fontWeight = FontWeight.Bold)
            Text(
                if (summary.chars == 0L) "—" else stringResource(R.string.stats_xp_words, summary.chars),
                style = prismType.title3,
                fontWeight = FontWeight.Bold,
            )
            Text(
                stringResource(
                    R.string.stats_summary_active_avg,
                    summary.totalDays,
                    summary.avgCharsPerDay,
                ),
                style = prismType.footnote,
            )
            Text(
                stringResource(
                    R.string.stats_summary_total_detail,
                    formatTypingMinutes(summary.typingMs, labels),
                    summary.longestStreakDays,
                ),
                style = prismType.footnote,
                color = prismColors.secondaryLabel,
            )
        }
    }
}

@Composable
private fun PeakRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, style = prismType.footnote)
        Text(value, style = prismType.footnote, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun PeakRecordsCard(global: InputStats.GlobalStats, labels: StatsLabels) {
    GroupCard {
        Column(
            modifier = Modifier.padding(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(stringResource(R.string.stats_peak_title), fontWeight = FontWeight.Bold)
            PeakRow(
                stringResource(R.string.stats_peak_burst15),
                if (global.burstPeak15Chars > 0L && global.burstPeak15Date != null) {
                    stringResource(
                        R.string.stats_peak_with_date,
                        formatSpeed(global.burstPeak15Chars * 4.0, labels),
                        formatMonthDay(global.burstPeak15Date),
                    )
                } else {
                    "—"
                },
            )
            PeakRow(
                stringResource(R.string.stats_peak_burst60),
                if (global.burstPeak60Chars > 0L && global.burstPeak60Date != null) {
                    stringResource(
                        R.string.stats_peak_with_date,
                        formatSpeed(global.burstPeak60Chars.toDouble(), labels),
                        formatMonthDay(global.burstPeak60Date),
                    )
                } else {
                    "—"
                },
            )
            PeakRow(
                stringResource(R.string.stats_peak_day),
                global.peakDay?.let { (dateKey, chars) ->
                    stringResource(
                        R.string.stats_peak_day_value,
                        chars,
                        formatMonthDay(dateKey),
                    )
                } ?: "—",
            )
        }
    }
}

@Composable
private fun ActivityCalendarCard(calendar: List<List<InputStats.ActivityDay>>) {
    val levelColors = listOf(
        prismColors.secondaryLabel.copy(alpha = 0.08f),
        MaterialTheme.colorScheme.primary.copy(alpha = 0.30f),
        MaterialTheme.colorScheme.primary.copy(alpha = 0.50f),
        MaterialTheme.colorScheme.primary.copy(alpha = 0.75f),
        MaterialTheme.colorScheme.primary,
    )
    GroupCard {
        Column(
            modifier = Modifier.padding(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(stringResource(R.string.stats_calendar_title), fontWeight = FontWeight.Bold)
            Text(
                stringResource(R.string.stats_calendar_note),
                style = prismType.caption1,
                color = prismColors.secondaryLabel,
            )
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val labelW = 18.dp
                val pitch = (maxWidth - labelW) / 52
                val cell = (pitch - 1.dp).coerceAtLeast(2.dp)
                val gridH = pitch * 7
                Row {
                    // 星期标签：一／三／五／日（行 0／2／4／6）。
                    Column(Modifier.width(labelW).height(gridH)) {
                        for (i in 0 until 7) {
                            Box(
                                Modifier.height(pitch),
                                contentAlignment = Alignment.CenterStart,
                            ) {
                                if (i == 0 || i == 2 || i == 4 || i == 6) {
                                    Text(
                                        listOf("一", "三", "五", "日")[i / 2],
                                        style = prismType.caption2,
                                        color = prismColors.secondaryLabel,
                                    )
                                }
                            }
                        }
                    }
                    Column {
                        // 月份标签：含当月 1 号的那一周标“M月”；首周（月中开始）标首日月份。
                        Row(Modifier.height(16.dp)) {
                            for ((wi, week) in calendar.withIndex()) {
                                Box(Modifier.width(pitch)) {
                                    val monthDay = week.firstOrNull {
                                        it.dateKey.substring(6, 8) == "01"
                                    } ?: if (wi == 0) week.firstOrNull() else null
                                    if (monthDay != null) {
                                        Text(
                                            "${monthDay.dateKey.substring(4, 6).toInt()}月",
                                            style = prismType.caption2,
                                            color = prismColors.secondaryLabel,
                                        )
                                    }
                                }
                            }
                        }
                        Canvas(
                            Modifier
                                .fillMaxWidth()
                                .height(gridH),
                        ) {
                            val pitchPx = pitch.toPx()
                            val cellPx = cell.toPx()
                            val radius = CornerRadius(1.dp.toPx())
                            for ((wi, week) in calendar.withIndex()) {
                                for ((di, day) in week.withIndex()) {
                                    drawRoundRect(
                                        color = levelColors[day.level.coerceIn(0, 4)],
                                        topLeft = Offset(wi * pitchPx, di * pitchPx),
                                        size = Size(cellPx, cellPx),
                                        cornerRadius = radius,
                                    )
                                }
                            }
                        }
                    }
                }
            }
            // 图例：少 → 多。
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.stats_calendar_less),
                    style = prismType.caption1,
                    color = prismColors.secondaryLabel,
                )
                for (level in 0..4) {
                    Box(
                        modifier = Modifier
                            .width(12.dp)
                            .height(12.dp)
                            .background(levelColors[level], MaterialTheme.shapes.extraSmall),
                    )
                }
                Text(
                    stringResource(R.string.stats_calendar_more),
                    style = prismType.caption1,
                    color = prismColors.secondaryLabel,
                )
            }
        }
    }
}

@Composable
private fun TrendLegendSwatch(color: Color, label: String) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .width(12.dp)
                .height(4.dp)
                .background(color, MaterialTheme.shapes.extraSmall),
        )
        Text(label, style = prismType.caption1, color = prismColors.secondaryLabel)
    }
}

@Composable
private fun SpeedTrendCard(samples: List<InputStats.SpeedSample>, labels: StatsLabels) {
    GroupCard {
        Column(
            modifier = Modifier.padding(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(stringResource(R.string.stats_trend_title), fontWeight = FontWeight.Bold)
            if (samples.isEmpty()) {
                Text(
                    stringResource(R.string.stats_no_data),
                    style = prismType.footnote,
                    color = prismColors.secondaryLabel,
                )
            } else {
                val (avg10, avg50) = InputStats.speedTrendAverages(samples)
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    TrendLegendSwatch(
                        MaterialTheme.colorScheme.tertiary,
                        stringResource(R.string.stats_trend_avg10, formatSpeed(avg10, labels)),
                    )
                    TrendLegendSwatch(
                        MaterialTheme.colorScheme.primary,
                        stringResource(R.string.stats_trend_avg50, formatSpeed(avg50, labels)),
                    )
                }
                val chartH = 160.dp
                val yMax = maxOf(120.0, samples.maxOf { it.speed })
                Row {
                    // Y 轴：0／40／80／120，标在格线高度（上下各留半字高）；
                    // yMax＞120 时顶格线（yMax）也标值，否则高于 120 的线无刻度可读。
                    val yLabels = if (yMax > 120.0) {
                        listOf(yMax, 120.0, 80.0, 40.0, 0.0)
                    } else {
                        listOf(120.0, 80.0, 40.0, 0.0)
                    }
                    Box(Modifier.width(28.dp).height(chartH)) {
                        for (v in yLabels) {
                            val yDp = (chartH * (1 - v / yMax).toFloat() - 6.dp)
                                .coerceIn(0.dp, chartH - 14.dp)
                            Text(
                                "${v.toInt()}",
                                style = prismType.caption2,
                                color = prismColors.secondaryLabel,
                                modifier = Modifier.offset(y = yDp),
                            )
                        }
                    }
                    val gridColor = prismColors.secondaryLabel.copy(alpha = 0.2f)
                    val primary = MaterialTheme.colorScheme.primary
                    val tertiary = MaterialTheme.colorScheme.tertiary
                    Canvas(Modifier.weight(1f).height(chartH)) {
                        val w = size.width
                        val h = size.height
                        fun yFor(speed: Double): Float = h * (1 - speed / yMax).toFloat()
                        for (v in listOf(0.0, 40.0, 80.0, 120.0)) {
                            drawLine(gridColor, Offset(0f, yFor(v)), Offset(w, yFor(v)), strokeWidth = 1.dp.toPx())
                        }
                        if (yMax > 120.0) {
                            drawLine(gridColor, Offset(0f, yFor(yMax)), Offset(w, yFor(yMax)), strokeWidth = 1.dp.toPx())
                        }
                        avg10?.let {
                            drawLine(tertiary, Offset(0f, yFor(it)), Offset(w, yFor(it)), strokeWidth = 1.5.dp.toPx())
                        }
                        avg50?.let {
                            drawLine(primary, Offset(0f, yFor(it)), Offset(w, yFor(it)), strokeWidth = 1.5.dp.toPx())
                        }
                        if (samples.size == 1) {
                            drawCircle(primary, radius = 3.dp.toPx(), center = Offset(w / 2, yFor(samples[0].speed)))
                        } else {
                            val path = Path()
                            samples.forEachIndexed { i, s ->
                                val x = w * i / (samples.size - 1)
                                val y = yFor(s.speed)
                                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                            }
                            drawPath(
                                path,
                                primary,
                                style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                            )
                        }
                    }
                }
                if (samples.size == 1) {
                    Text(
                        formatMonthDay(samples.first().dateKey),
                        style = prismType.caption1,
                        color = prismColors.secondaryLabel,
                        modifier = Modifier.fillMaxWidth().padding(start = 28.dp),
                    )
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 28.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            formatMonthDay(samples.first().dateKey),
                            style = prismType.caption1,
                            color = prismColors.secondaryLabel,
                        )
                        Text(
                            formatMonthDay(samples.last().dateKey),
                            style = prismType.caption1,
                            color = prismColors.secondaryLabel,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SpeedDistributionCard(samples: List<InputStats.SpeedSample>) {
    val counts = InputStats.speedDistribution(samples)
    val max = counts.maxOrNull() ?: 0
    val labels = listOf("<50", "50", "60", "70", "80", "90", "100", "110", "120+")
    val barMaxH = 120.dp
    GroupCard {
        Column(
            modifier = Modifier.padding(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.stats_dist_title), fontWeight = FontWeight.Bold)
                Box(
                    modifier = Modifier
                        .background(
                            MaterialTheme.colorScheme.primaryContainer,
                            MaterialTheme.shapes.medium,
                        )
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    Text(
                        stringResource(R.string.stats_dist_comfort),
                        style = prismType.caption1,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
            if (samples.isEmpty()) {
                Text(
                    stringResource(R.string.stats_no_data),
                    style = prismType.footnote,
                    color = prismColors.secondaryLabel,
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    for ((i, count) in counts.withIndex()) {
                        Column(
                            Modifier.weight(1f),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Box(
                                Modifier.height(barMaxH),
                                contentAlignment = Alignment.BottomCenter,
                            ) {
                                if (count > 0) {
                                    Box(
                                        Modifier
                                            .fillMaxWidth()
                                            .height(barMaxH * count / max)
                                            .background(
                                                MaterialTheme.colorScheme.primary,
                                                MaterialTheme.shapes.extraSmall,
                                            ),
                                    )
                                }
                            }
                            Text(labels[i], style = prismType.caption2)
                            Text(
                                "$count",
                                style = prismType.caption2,
                                color = prismColors.secondaryLabel,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LastSessionCard(session: InputStats.SessionRecord?, nowMs: Long, labels: StatsLabels) {
    GroupCard {
        Column(
            modifier = Modifier.padding(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(stringResource(R.string.stats_session_title), fontWeight = FontWeight.Bold)
            if (session == null) {
                Text(
                    stringResource(R.string.stats_no_data),
                    style = prismType.footnote,
                    color = prismColors.secondaryLabel,
                )
            } else {
                val schemeLabel = session.scheme.ifBlank {
                    stringResource(R.string.stats_unknown_scheme)
                }
                Text(
                    "${formatSessionTime(session.startMs, nowMs, labels)} · $schemeLabel",
                    style = prismType.footnote,
                )
                Text(
                    stringResource(
                        R.string.stats_session_chars_time,
                        session.chars,
                        formatSeconds1(session.typingMs, labels),
                    ),
                    style = prismType.footnote,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatMetric(
                        stringResource(R.string.stats_session_speed),
                        formatSpeed(session.speed(), labels),
                        Modifier.weight(1f),
                    )
                    StatMetric(
                        stringResource(R.string.stats_session_keypress_ratio),
                        formatDecimal2(session.keypressesPerCommit()),
                        Modifier.weight(1f),
                    )
                    StatMetric(
                        stringResource(R.string.stats_session_code_len),
                        formatDecimal2(session.codeLength()),
                        Modifier.weight(1f),
                    )
                    StatMetric(
                        stringResource(R.string.stats_session_accuracy),
                        formatAccuracy(session.accuracy()),
                        Modifier.weight(1f),
                    )
                    StatMetric(
                        stringResource(R.string.stats_session_corrections),
                        "${session.corrections}",
                        Modifier.weight(1f),
                    )
                }
            }
        }
    }
}
