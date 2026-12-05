// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.jobeen.hime.R
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 行定位注册表：通用渲染器的搜索定位用。
 * 行组件在布局时把标题→根坐标 Y 登记进来；页脚手架按标题滚动到该行。
 * 标题重复时取最靠上的一行（最小 Y，即同页第一行）：每行布局变化
 * （如滚动）都会重登记，只比大小、不比先后，故滚动时仍跟住第一行；
 * 标题不在本页时定位静默放弃。
 */
class RowAnchorRegistry {
    val offsets = mutableStateMapOf<String, Float>()
    var columnY by mutableStateOf(0f)

    /** 登记一行：同标题只留最小 Y（第一行），后登记的重名行不覆盖。 */
    fun record(title: String, y: Float) {
        val prev = offsets[title]
        if (prev == null || y < prev) offsets[title] = y
    }
}

val LocalRowAnchors = compositionLocalOf<RowAnchorRegistry?> { null }

/** 行定位锚点：无脚手架提供注册表时为空操作，可安全用在任何行上。 */
fun Modifier.rowAnchor(title: String): Modifier = composed {
    val registry = LocalRowAnchors.current
    if (registry == null) {
        this
    } else {
        onGloballyPositioned { coords: LayoutCoordinates ->
            registry.record(title, coords.positionInRoot().y)
        }
    }
}

/**
 * 跨页定位请求：搜索页设置后打开目标页，目标页脚手架首次组合时消费一次。
 * 尽力而为：进程重建、标题不在本页时静默放弃，不报错、不阻塞。
 * 隐藏项的键也要消费掉：目标行被条件隐藏时不把键留给下一页，
 * 否则下次进页会误滚（键消费规则）。
 */
object PendingFocus {
    var title: String? = null

    /** 目标行所在分段标题：目标行不显示时退而定位到分段；与 title 一起消费。 */
    var sectionTitle: String? = null

    /** 一次取走标题与分段（两者一起清掉，不残留）。 */
    fun consume(): Pair<String?, String?> =
        (title to sectionTitle).also { title = null; sectionTitle = null }
}

/**
 * 通用设置页脚手架：所有设置页共用同一结构，不再各写 Scaffold。
 * 顶栏＝返回＋标题＋可选操作；内容＝纵向滚动列，左右 16dp 页边距；
 * focusTitle（或 PendingFocus）命中时滚动定位到该标题行；目标行
 * 不显示（被条件隐藏）时退而定位到 focusSectionTitle 所在分段。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsPageScaffold(
    title: String,
    onBack: () -> Unit,
    actions: @Composable RowScope.() -> Unit = {},
    focusTitle: String? = null,
    focusSectionTitle: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val scrollState = rememberScrollState()
    val registry = remember { RowAnchorRegistry() }
    val (pendingTitle, pendingSection) = remember { PendingFocus.consume() }
    val targetTitle = focusTitle ?: pendingTitle
    val targetSection = focusSectionTitle ?: pendingSection
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = title,
                        fontSize = ScreenComponent.barFontSize,
                        fontWeight = FontWeight.Medium,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.back),
                        )
                    }
                },
                actions = actions,
                // 顶栏不设背景，透出窗口底色；
                // TopAppBar 默认用 surface，比列表底色更亮，会把顶栏和内容切成两块。
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
    ) { padding ->
        CompositionLocalProvider(LocalRowAnchors provides registry) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(scrollState)
                    .padding(horizontal = 16.dp)
                    .onGloballyPositioned { coords: LayoutCoordinates ->
                        registry.columnY = coords.positionInRoot().y
                    },
                content = content,
            )
        }
        LaunchedEffect(targetTitle) {
            val wanted = targetTitle ?: return@LaunchedEffect
            val absoluteY = withTimeoutOrNull(2000) {
                snapshotFlow { registry.offsets[wanted] }.filterNotNull().first()
            } ?: run {
                // 目标行不显示（被条件隐藏）：退而定位到所在分段；
                // 分段标题与目标行同名时第一次等待已覆盖，不再等一次。
                val section = targetSection?.takeIf { it != wanted } ?: return@LaunchedEffect
                withTimeoutOrNull(1000) {
                    snapshotFlow { registry.offsets[section] }.filterNotNull().first()
                }
            } ?: return@LaunchedEffect
            val top = (absoluteY - registry.columnY).toInt().coerceAtLeast(0)
            scrollState.animateScrollTo(top)
        }
    }
}

/**
 * 懒列设置页脚手架：与通用脚手架同一顶栏与页边距，但内容自身滚动
 * （LazyColumn 等懒列不能嵌进纵向滚动列）。搜索定位不适用此类页
 * （仅页级结果，无行级定位），故不提供注册表与定位逻辑。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsPageLazyScaffold(
    title: String,
    onBack: () -> Unit,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = title,
                        fontSize = ScreenComponent.barFontSize,
                        fontWeight = FontWeight.Medium,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.back),
                        )
                    }
                },
                actions = actions,
                // 顶栏不设背景，透出窗口底色；
                // TopAppBar 默认用 surface，比列表底色更亮，会把顶栏和内容切成两块。
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
            content = { content() },
        )
    }
}

/**
 * 父页分类列表（分类迁移）：合并后的父页（输入方案／候选与预测／词库／
 * 符号栏／工具栏／剪贴板／命令面板／文件）共用的一层列表——一组 GroupCard
 * 内 NavRow，点行开子页；子页自带脚手架，返回即回列表。
 * title 已是解析后的字符串（Activity 内 stringResource 取）。
 */
data class ParentSectionRow(
    val title: String,
    val subtitle: String? = null,
    val onClick: () -> Unit,
)

@Composable
fun ParentSectionList(
    title: String,
    onBack: () -> Unit,
    rows: List<ParentSectionRow>,
) {
    SettingsPageScaffold(
        title = title,
        onBack = onBack,
    ) {
        ScreenComponent.GroupCard {
            rows.forEach { row ->
                ScreenComponent.NavRow(
                    title = row.title,
                    subtitle = row.subtitle,
                    onClick = row.onClick,
                )
            }
        }
    }
}

/**
 * 对话框操作字：默认主题强调色；传 color 可覆盖（如错误色用于破坏性确认）。 */
data class SettingsDialogAction(
    val text: String,
    val onClick: () -> Unit,
    val color: Color? = null,
    val enabled: Boolean = true,
)

/**
 * 通用设置对话框：对话框＋子卡分段＋操作字（参考对话框结构，颜色用 Hime 主题）。
 * 对话框底＝莫奈卡片色 圆角 28dp；分段子卡＝ surface 圆角 20dp；
 * 操作字默认主题强调色；3 个及以上操作字左右铺开，2 个及以下靠右。
 * scrollable 为 false 时内容自身滚动（如单选列表自带滚动），默认整框滚动。
 *
 * 内边距分层（对齐 MaterialAlertDialogBuilder）：标题／说明 24dp；
 * 正文由 bodyPadding 决定——外观编辑器按
 * 内边距（左右 12dp，上 4dp，下 12dp）传 12dp，
 * 其余对话框保持 24dp；操作字外层 12dp，叠加 TextButton 自带 12dp 后文字对齐 24dp。
 * containerColor 缺省＝surfaceContainerHigh；框内分区卡 surface，恢复色阶区分。
 * 调用方可显式覆盖。
 */
@Composable
fun SettingsDialog(
    onDismissRequest: () -> Unit,
    title: String,
    description: String? = null,
    sections: List<Pair<String, @Composable () -> Unit>> = emptyList(),
    body: (@Composable () -> Unit)? = null,
    actions: List<SettingsDialogAction>,
    scrollable: Boolean = true,
    bodyPadding: PaddingValues = PaddingValues(horizontal = 24.dp),
    containerColor: Color? = null,
) {
    Dialog(onDismissRequest = onDismissRequest) {
        Card(
            shape = MaterialTheme.shapes.extraLarge,
            colors = CardDefaults.cardColors(
                // 弹出卡片面＝surfaceContainerHigh（缺省）；调用方可显式覆盖。
                // 框内分区卡为 surface，两层色阶区分。
                containerColor = containerColor ?: MaterialTheme.colorScheme.surfaceContainerHigh,
            ),
        ) {
            val scroll = rememberScrollState()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (scrollable) Modifier.verticalScroll(scroll) else Modifier)
                    .padding(vertical = 20.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.padding(horizontal = 24.dp),
                )
                if (description != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = description,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 24.dp),
                    )
                }
                if (sections.isNotEmpty() || body != null) {
                    Spacer(Modifier.height(16.dp))
                }
                sections.forEach { (sectionTitle, sectionContent) ->
                    Card(
                        modifier = Modifier.padding(horizontal = 24.dp),
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surface,
                        ),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                        ) {
                            Text(
                                text = sectionTitle,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Spacer(Modifier.height(8.dp))
                            sectionContent()
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }
                if (body != null) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bodyPadding),
                    ) {
                        body()
                    }
                    Spacer(Modifier.height(16.dp))
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp),
                    horizontalArrangement =
                        if (actions.size >= 3) Arrangement.SpaceBetween
                        else Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    actions.forEach { action ->
                        TextButton(onClick = action.onClick, enabled = action.enabled) {
                            Text(
                                text = action.text,
                                color = action.color
                                    ?: MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 二选确认对话框：标题＋说明文字＋取消／确认操作字（确认可传错误色）。 */
@Composable
fun SettingsConfirmDialog(
    onDismissRequest: () -> Unit,
    title: String,
    text: String,
    confirmText: String,
    onConfirm: () -> Unit,
    dismissText: String? = null,
    onDismiss: (() -> Unit)? = null,
    confirmColor: Color? = null,
) {
    val actions = buildList {
        if (dismissText != null) {
            add(SettingsDialogAction(dismissText, onDismiss ?: onDismissRequest))
        }
        add(SettingsDialogAction(confirmText, onConfirm, confirmColor))
    }
    SettingsDialog(
        onDismissRequest = onDismissRequest,
        title = title,
        body = {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        actions = actions,
    )
}
