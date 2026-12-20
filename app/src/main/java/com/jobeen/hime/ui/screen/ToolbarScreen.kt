// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import android.content.Context
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt
import com.jobeen.hime.ui.theme.prism.PrismChevron
import com.jobeen.hime.ui.theme.prism.PrismHairline
import com.jobeen.hime.ui.theme.prism.PrismMetrics
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.EmojiEmotions
import androidx.compose.material.icons.outlined.List
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.OpenWith
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Redo
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.Undo
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import com.jobeen.hime.ui.theme.prism.PrismCard
import com.jobeen.hime.ui.theme.prism.PrismGlassMenu
import com.jobeen.hime.ui.theme.prism.PrismGlassMenuItem
import com.jobeen.hime.ui.theme.prism.PrismMoreButton
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jobeen.hime.R
import com.jobeen.hime.input.panel.toolbar.CustomButtonSlot
import com.jobeen.hime.input.panel.toolbar.CustomDisplayKind
import com.jobeen.hime.input.panel.toolbar.ToolbarActionBinding
import com.jobeen.hime.input.panel.toolbar.ToolbarBackground
import com.jobeen.hime.input.panel.toolbar.ToolbarButtonEntry
import com.jobeen.hime.input.panel.toolbar.ToolbarConfig
import com.jobeen.hime.input.panel.toolbar.ToolbarCustomButton
import com.jobeen.hime.input.panel.toolbar.ToolbarCustomConfig
import com.jobeen.hime.input.panel.toolbar.ToolbarSkinState
import com.jobeen.hime.input.panel.toolbar.ToolbarUserData
import com.jobeen.hime.input.panel.toolbar.ToolbarUserStore
import com.jobeen.hime.skin.icon.MaterialSymbols
import androidx.activity.ComponentActivity
import com.jobeen.hime.skin.model.WhitelistAction
import com.jobeen.hime.base.log.DiagLog
import com.jobeen.hime.ui.screen.ScreenComponent.GroupCard
import com.jobeen.hime.ui.screen.ScreenComponent.NavRow
import com.jobeen.hime.ui.screen.ScreenComponent.SettingsGroup
import com.jobeen.hime.ui.screen.ScreenComponent.SliderRow
import com.jobeen.hime.ui.screen.ScreenComponent.SwitchRow
import com.jobeen.hime.ui.theme.prism.prismColors
import com.jobeen.hime.ui.theme.prism.prismType
import com.jobeen.hime.ui.theme.prism.PrismTextButton
import com.jobeen.hime.ui.theme.prism.prismType
import java.io.File
import java.util.UUID
import com.jobeen.hime.ui.theme.prism.PrismIconButton
import com.jobeen.hime.ui.theme.prism.ArrowDirection
import com.jobeen.hime.ui.theme.prism.PrismArrowButton
import com.jobeen.hime.ui.theme.prism.PrismSmallButton
import com.jobeen.hime.ui.theme.prism.PrismSwitch
import com.jobeen.hime.ui.theme.prism.PrismTextField
import com.jobeen.hime.ui.theme.prism.PrismWideButton

/**
 * App 内工具栏编辑页（2026-10-29 工具栏编辑轮）。
 *
 * 分层与存储见 [ToolbarUserStore]：用户编辑按皮肤 id 分键，
 * 胜过皮肤工具栏；皮肤未定义处回落出厂默认。编辑在工具栏
 * 下次刷新时生效（键盘重开或皮肤／主题刷新，与皮肤工具栏
 * 改动同口径）。本页不设隐藏工具栏开关——Hime 无此能力，
 * 不造开关。
 *
 * 页内导航（单 Activity 内状态机，不另起 Activity）：
 * 主页 → 编辑按钮／添加按钮／新建自定义按钮／自定义工具栏
 * → 各表单；返回一律回主页（表单内返回回来源页）。
 * 切换行为只走选择自定义工具栏对话框（管理页只做新建／编辑
 * ／删除，不留行内切换入口，避免双入口歧义）。
 */
private enum class ToolbarPage {
    MAIN, EDIT, TOOLBARS,
}

/**
 * 编辑草稿列的保存器（U-M1）：ToolbarButtonEntry 只有 ref＋enabled，
 * 展平成字符串表保存（不拼分隔符，ref 含任意字符也安全），按对还原。
 */
private val toolbarEntryListSaver: Saver<List<ToolbarButtonEntry>, List<String>> = Saver(
    save = { entries -> entries.flatMap { listOf(it.ref, it.enabled.toString()) } },
    restore = { flat ->
        flat.chunked(2).mapNotNull { pair ->
            pair.getOrNull(0)?.let { ToolbarButtonEntry(it, pair.getOrNull(1).toBoolean()) }
        }
    },
)
private val nullableToolbarEntryListSaver: Saver<List<ToolbarButtonEntry>?, List<String>> = Saver(
    // 不直接调 toolbarEntryListSaver.save：Saver.save 是 SaverScope 上的
    // 成员扩展，let 内收不到接收者；直接内联同一段扁平化逻辑。
    save = { entries -> entries?.flatMap { listOf(it.ref, it.enabled.toString()) } },
    restore = { flat -> toolbarEntryListSaver.restore(flat) },
)

/**
 * 图标覆盖草稿的保存器（与编辑草稿列同式）：map 展平成
 * [k1, v1, k2, v2, …] 保存，按对还原。
 */
private val toolbarIconMapSaver: Saver<Map<String, String>, List<String>> = Saver(
    save = { map -> map.flatMap { (k, v) -> listOf(k, v) } },
    restore = { flat ->
        flat.chunked(2).mapNotNull { pair ->
            pair.getOrNull(0)?.let { it to (pair.getOrNull(1) ?: "") }
        }.toMap()
    },
)

/**
 * 自定义按钮绑定草稿的保存器（G3-P2-1）：map 展平成字符串表保存，
 * 每项 4 个——槽位 json 名、动作 format 名、有值标志（1/0）、值；
 * 与编辑草稿列的 toolbarEntryListSaver 同式（不拼分隔符，值含任意
 * 字符也安全；null 值与空串以标志位区分）。
 */
private val toolbarBindingsSaver: Saver<Map<CustomButtonSlot, ToolbarActionBinding>, List<String>> = Saver(
    save = { bindings ->
        bindings.flatMap { (slot, binding) ->
            listOf(
                slot.jsonName,
                binding.action.formatName,
                if (binding.value != null) "1" else "0",
                binding.value.orEmpty(),
            )
        }
    },
    restore = { flat ->
        flat.chunked(4).mapNotNull { quad ->
            val slot = CustomButtonSlot.entries.firstOrNull { it.jsonName == quad.getOrNull(0) }
                ?: return@mapNotNull null
            val action = WhitelistAction.fromFormatName(quad.getOrNull(1) ?: "")
                ?: return@mapNotNull null
            val value = if (quad.getOrNull(2) == "1") quad.getOrNull(3) else null
            slot to ToolbarActionBinding(action, value)
        }.toMap()
    },
)

/**
 * Return image basenames still referenced by a saved toolbar configuration.
 * Uploaded images can be shared by a custom button, a toolbar background, or
 * an icon override, so deletion must happen only after the new data is known
 * and only when no remaining reference points at the file.
 */
private fun referencedToolbarImageFiles(data: ToolbarUserData): Set<String> = buildSet {
    data.customButtons.values.forEach { button ->
        ToolbarUserStore.sanitizeImageFile(button.imageFile)?.let(::add)
    }
    data.customToolbars.values.forEach { toolbar ->
        (toolbar.background as? ToolbarBackground.Image)?.file?.let {
            ToolbarUserStore.sanitizeImageFile(it)?.let(::add)
        }
        toolbar.iconOverrides.values
            .filter { it.startsWith(ToolbarUserStore.IMAGE_ICON_PREFIX) }
            .map { it.removePrefix(ToolbarUserStore.IMAGE_ICON_PREFIX) }
            .mapNotNull(ToolbarUserStore::sanitizeImageFile)
            .forEach(::add)
    }
    data.skins.values.flatMap { it.iconOverrides.values }
        .filter { it.startsWith(ToolbarUserStore.IMAGE_ICON_PREFIX) }
        .map { it.removePrefix(ToolbarUserStore.IMAGE_ICON_PREFIX) }
        .mapNotNull(ToolbarUserStore::sanitizeImageFile)
        .forEach(::add)
}

private fun deleteUnreferencedToolbarImage(
    imageDir: File,
    fileName: String?,
    data: ToolbarUserData,
) {
    val safe = ToolbarUserStore.sanitizeImageFile(fileName) ?: return
    if (safe !in referencedToolbarImageFiles(data)) {
        runCatching { File(imageDir, safe).delete() }
    }
}

@Composable
fun ToolbarScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val storeFile = remember { File(context.filesDir, ToolbarUserStore.FILE_NAME) }
    val imageDir = remember { File(context.filesDir, ToolbarUserStore.IMAGE_DIR) }
    // 当前皮肤 id：current() 触发持久化 verified 记录加载，与输入
    // 服务面板创建后的 peek() 口径一致（设置页进程可能尚未加载
    // 快照，直接 peek 会误取 builtin 键、与键盘侧串台）。
    val skinId = remember {
        ToolbarUserStore.BUILTIN_SKIN_KEY
    }
    var data by remember { mutableStateOf(ToolbarUserStore.load(storeFile).data) }
    // U-M1：页内导航与编辑草稿随页内态保存——旋转不再丢编辑页与未保存
    // 的草稿（data 本身由防抖盘＋退出刷盘覆盖，不进 rememberSaveable）。
    // ToolbarPage 是枚举（Serializable），直接保存；草稿列用上方的保存器。
    // 外部皮肤式三段页签：0 工具栏项 / 1 键盘工具栏 / 2 设置。
    var tab by rememberSaveable { mutableIntStateOf(0) }
    // 编辑草稿是否已按当前工具栏初始化（首次进页或换工具栏后置位）。
    var editReady by rememberSaveable { mutableStateOf(false) }
    // 编辑目标列：null＝当前皮肤默认列；toolbarId＝该自定义栏的列。
    var editToolbarId by rememberSaveable { mutableStateOf<String?>(null) }
    // 编辑草稿（仅皮肤默认列起步情形）：seed == null 表示非起步
    // （用户列非空或自定义栏编辑），草稿即当前列；seed 非空时
    // 草稿起步于生效列，且仅草稿与起步列不同时才写盘。
    var editSeed by rememberSaveable(stateSaver = nullableToolbarEntryListSaver) {
        mutableStateOf<List<ToolbarButtonEntry>?>(null)
    }
    var editDraft by rememberSaveable(stateSaver = toolbarEntryListSaver) {
        mutableStateOf<List<ToolbarButtonEntry>>(emptyList())
    }
    // 图标覆盖草稿（与编辑草稿列同步进出编辑页；写盘与列表写盘同目标）。
    var editIconDraft by rememberSaveable(stateSaver = toolbarIconMapSaver) {
        mutableStateOf<Map<String, String>>(emptyMap())
    }
    // 图标选择对话框目标：null＝关闭；ref＝正在改图标的按钮。
    var iconPickerRef by rememberSaveable { mutableStateOf<String?>(null) }
    // 自定义按钮表单目标：null＝新建；id＝编辑既有定义。
    var customFormId by rememberSaveable { mutableStateOf<String?>(null) }
    // 自定义栏表单目标：null＝新建；id＝编辑既有栏。
    var toolbarFormId by rememberSaveable { mutableStateOf<String?>(null) }
    // 对话框态：添加／自定义按钮表单／自定义栏表单均为对话框（页式入口已拆除）；
    // customFormId／toolbarFormId 沿用“null＝新建、id＝编辑”语义。
    var addDialog by rememberSaveable { mutableStateOf(false) }
    var customFormOpen by rememberSaveable { mutableStateOf(false) }
    var toolbarFormOpen by rememberSaveable { mutableStateOf(false) }
    // 选择自定义工具栏对话框（切换唯一入口；管理页不再行内切换）。
    var selectDialog by rememberSaveable { mutableStateOf(false) }
    // 工具栏项页右上「⋯」菜单。
    var moreOpen by remember { mutableStateOf(false) }

    fun persist(next: ToolbarUserData) {
        data = next
        ToolbarUserStore.saveDebounced(storeFile, next)
    }
    // 退出前刷盘：500ms 防抖内返回不丢最后一次编辑。
    DisposableEffect(Unit) {
        onDispose { ToolbarUserStore.flush() }
    }

    fun clearEditState() {
        editToolbarId = null
        editSeed = null
        editDraft = emptyList()
        editIconDraft = emptyMap()
        iconPickerRef = null
        editReady = false
    }

    fun currentSkinState(): ToolbarSkinState =
        data.skins[skinId] ?: ToolbarSkinState()

    fun activeToolbar(): ToolbarCustomConfig? =
        currentSkinState().activeToolbarId?.let { data.customToolbars[it] }

    fun currentList(): List<ToolbarButtonEntry> =
        editToolbarId?.let { data.customToolbars[it]?.buttons }
            ?: currentSkinState().buttons

    /** 当前编辑目标的图标覆盖（皮肤默认列或当前自定义栏）。 */
    fun currentIcons(): Map<String, String> =
        editToolbarId?.let { data.customToolbars[it]?.iconOverrides }
            ?: currentSkinState().iconOverrides

    fun setCurrentList(
        list: List<ToolbarButtonEntry>,
        icons: Map<String, String> = currentIcons(),
    ) {
        val next = if (editToolbarId == null) {
            data.copy(
                skins = data.skins + (
                    skinId to currentSkinState().copy(buttons = list, iconOverrides = icons)
                ),
            )
        } else {
            val config = data.customToolbars[editToolbarId] ?: return
            data.copy(
                customToolbars = data.customToolbars +
                    (editToolbarId!! to config.copy(buttons = list, iconOverrides = icons)),
            )
        }
        persist(next)
    }

    /** 图标覆盖写盘（与列表写盘同目标；图标改动本身即写盘，不受列表起步门控约束）。 */
    fun setCurrentIcons(icons: Map<String, String>) {
        setCurrentList(currentList(), icons)
    }

    /** 图标覆盖提交：草稿＋写盘。 */
    fun applyEditIcons(icons: Map<String, String>) {
        editIconDraft = icons
        setCurrentIcons(icons)
    }

    /** 进入编辑页：皮肤默认列且用户列为空时以生效列起步（不写盘）；其余用当前列。 */
    fun enterEdit() {
        val targetId = currentSkinState().activeToolbarId
        editToolbarId = targetId
        editIconDraft = currentIcons()
        if (targetId == null && currentSkinState().buttons.isEmpty()) {
            // 皮肤 v3 死壳删除后无皮肤栏按钮 id，起步列恒取默认 5 项。
            editSeed = ToolbarUserStore.seedEntries(null)
            editDraft = editSeed!!
        } else {
            editSeed = null
            editDraft = currentList()
        }
        editReady = true
        tab = 0
    }
    // 首次进页（默认就是「工具栏项」页签）：自动按当前工具栏起步草稿。
    LaunchedEffect(Unit) {
        if (!editReady) enterEdit()
    }

    /** 草稿提交：非起步情形、或草稿与起步列不同时才写盘。 */
    fun applyEditList(next: List<ToolbarButtonEntry>) {
        editDraft = next
        // 删钮连同删其图标覆盖（悬空覆盖渲染层本就忽略，此处顺手清掉、
        // 不让配置里攒陈旧项；与列表同一次写盘带走）。
        val pruned = editIconDraft.filterKeys { ref -> next.any { it.ref == ref } }
        if (pruned != editIconDraft) editIconDraft = pruned
        if (ToolbarUserStore.shouldPersistEdit(editSeed, next)) setCurrentList(next, pruned)
    }

    @Composable
    fun editTitle(): String {
        val active = editToolbarId?.let { data.customToolbars[it] }
        return if (active != null) {
            stringResource(R.string.toolbar_edit_named, active.name)
        } else {
            stringResource(R.string.toolbar_edit_buttons)
        }
    }

    SettingsPageScaffold(
        title = when (tab) {
            0 -> stringResource(R.string.toolbar_tab_items)
            1 -> stringResource(R.string.toolbar_tab_keyboard)
            else -> stringResource(R.string.toolbar_tab_settings)
        },
        onBack = {
            if (customFormOpen) customFormOpen = false
            else if (toolbarFormOpen) toolbarFormOpen = false
            else if (addDialog) addDialog = false
            else if (iconPickerRef != null) iconPickerRef = null
            else if (selectDialog) selectDialog = false
            else onBack()
        },
        actions = {
            // 外部皮肤「工具栏项」页：右上「添加」＋「更多」；「键盘工具栏」页
            // 右上无动作（重置/保存在编辑面板内）。
            if (tab == 0) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    com.jobeen.hime.ui.theme.prism.PrismIconButton(
                        icon = Icons.Filled.Add,
                        contentDescription = stringResource(R.string.toolbar_add),
                        onClick = { addDialog = true },
                    )
                    PrismMoreButton(
                        contentDescription = stringResource(R.string.more),
                        onClick = { moreOpen = true },
                    )
                }
            }
        },
        overlay = {
            if (tab == 0) {
                PrismGlassMenu(
                    expanded = moreOpen,
                    onDismiss = { moreOpen = false },
                    offset = com.jobeen.hime.ui.theme.prism.topBarMenuOffset(),
                    items = buildList {
                        add(
                            PrismGlassMenuItem(stringResource(R.string.toolbar_select_toolbar)) {
                                moreOpen = false
                                selectDialog = true
                            },
                        )
                        add(
                            PrismGlassMenuItem(stringResource(R.string.toolbar_new_toolbar)) {
                                moreOpen = false
                                toolbarFormId = null
                                toolbarFormOpen = true
                            },
                        )
                    },
                )
            }
        },
    ) {
        // 三段页签（工具栏项／键盘工具栏／设置），轨道样式与键盘字体页一致。
        val tabTitles = listOf(
            stringResource(R.string.toolbar_tab_items),
            stringResource(R.string.toolbar_tab_keyboard),
            stringResource(R.string.toolbar_tab_settings),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(prismColors.fill)
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            tabTitles.forEachIndexed { index, title ->
                val selected = index == tab
                val accent = MaterialTheme.colorScheme.primary
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 44.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(if (selected) accent.copy(alpha = 0.18f) else Color.Transparent)
                        .clickable { tab = index }
                        .padding(horizontal = 2.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = title,
                        style = prismType.subheadline,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (selected) accent else prismColors.secondaryLabel,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        when (tab) {
            0 -> if (editReady) {
                ToolbarEditPage(
                    title = editTitle(),
                    list = editDraft,
                    icons = editIconDraft,
                    onListChange = ::applyEditList,
                    defOf = { data.customButtons[it] },
                    onAdd = { addDialog = true },
                    onEditCustom = { id ->
                        customFormId = id
                        customFormOpen = true
                    },
                    onIconPick = { iconPickerRef = it },
                )
            }
            1 -> ToolbarToolbarsPage(
                list = editDraft,
                defOf = { data.customButtons[it] },
                onIconPick = { iconPickerRef = it },
                onEditCustom = { id ->
                    customFormId = id
                    customFormOpen = true
                },
                onReset = { entry ->
                    applyEditList(
                        editDraft.map { if (it.ref == entry.ref) it.copy(enabled = true) else it },
                    )
                    if (editIconDraft.containsKey(entry.ref)) {
                        applyEditIcons(editIconDraft - entry.ref)
                    }
                },
                onMoveDown = { entry ->
                    val idx = editDraft.indexOfFirst { it.ref == entry.ref }
                    if (idx >= 0 && idx < editDraft.lastIndex) {
                        val next = editDraft.toMutableList()
                        val moved = next.removeAt(idx)
                        next.add(idx + 1, moved)
                        applyEditList(next)
                    }
                },
                onSave = { ToolbarUserStore.flush() },
            )
            else -> {
                // 设置（按外部皮肤「工具栏设置」页签重画）：一张玻璃卡＝
                // 隐藏工具栏开关＋新建自定义工具栏行，卡下灰色说明。
                HcCard {
                    HcSwitchRow(
                        title = stringResource(R.string.toolbar_hide_toolbar),
                        checked = data.hideToolbar,
                        onCheckedChange = { persist(data.copy(hideToolbar = it)) },
                    )
                    PrismHairline()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .clickable {
                                toolbarFormId = null
                                toolbarFormOpen = true
                            },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.toolbar_new_toolbar),
                            style = prismType.callout,
                            color = prismColors.label,
                            modifier = Modifier.weight(1f),
                        )
                        PrismChevron()
                    }
                }
                Text(
                    text = stringResource(R.string.toolbar_main_note),
                    style = prismType.footnote,
                    color = prismColors.secondaryLabel,
                    modifier = Modifier.padding(start = 4.dp, top = 10.dp),
                )
                Spacer(Modifier.height(20.dp))
            }
        }
        if (addDialog) {
            ToolbarAddDialog(
                list = editDraft,
                customButtons = data.customButtons,
                onAddPool = { id ->
                    applyEditList(editDraft + ToolbarButtonEntry(id))
                    addDialog = false
                },
                onAddCustom = { id ->
                    applyEditList(editDraft + ToolbarButtonEntry(id))
                    addDialog = false
                },
                onNewCustom = {
                    customFormId = null
                    customFormOpen = true
                    addDialog = false
                },
                onDismiss = { addDialog = false },
            )
        }
        if (iconPickerRef != null) {
            ToolbarIconPickerDialog(
                ref = iconPickerRef!!,
                current = editIconDraft[iconPickerRef],
                imageDir = imageDir,
                onSelect = { iconId ->
                    val ref = iconPickerRef!!
                    val next = if (iconId == null) editIconDraft - ref
                    else editIconDraft + (ref to iconId)
                    applyEditIcons(next)
                    iconPickerRef = null
                },
                onRemove = {
                    val ref = iconPickerRef!!
                    val idx = editDraft.indexOfFirst { it.ref == ref }
                    if (idx >= 0) {
                        val next = editDraft.toMutableList()
                        next.removeAt(idx)
                        applyEditList(next)
                    }
                    iconPickerRef = null
                },
                onDismiss = { iconPickerRef = null },
            )
        }
        if (customFormOpen) {
            ToolbarCustomFormDialog(
                existing = customFormId?.let { data.customButtons[it] },
                imageDir = imageDir,
                onSave = { def, isNew ->
                    val oldImage = customFormId?.let { data.customButtons[it] }?.imageFile
                    var next = data.copy(
                        customButtons = data.customButtons + (def.id to def),
                    )
                    // 新建保存后进当前列（列表未满时；满则只存定义）。
                    // 编辑页内新建走草稿：追加到草稿，草稿与起步列不同
                    // 才连同列写盘（加钮恒不同；只看不改不写盘）。
                    if (isNew && tab == 0 && editReady &&
                        editDraft.size < ToolbarUserStore.MAX_BUTTONS
                    ) {
                        val draftNext = editDraft + ToolbarButtonEntry(def.id)
                        editDraft = draftNext
                        if (ToolbarUserStore.shouldPersistEdit(editSeed, draftNext)) {
                            next = if (editToolbarId == null) {
                                val state = next.skins[skinId] ?: ToolbarSkinState()
                                next.copy(
                                    skins = next.skins +
                                        (skinId to state.copy(buttons = draftNext)),
                                )
                            } else {
                                val config = next.customToolbars[editToolbarId]
                                if (config != null) {
                                    next.copy(
                                        customToolbars = next.customToolbars +
                                            (editToolbarId!! to config.copy(
                                                buttons = draftNext,
                                            )),
                                    )
                                } else next
                            }
                        }
                    } else if (isNew && currentList().size < ToolbarUserStore.MAX_BUTTONS) {
                        if (editToolbarId == null) {
                            val state = next.skins[skinId] ?: ToolbarSkinState()
                            next = next.copy(
                                skins = next.skins +
                                    (skinId to state.copy(
                                        buttons = state.buttons + ToolbarButtonEntry(def.id),
                                    )),
                            )
                        } else {
                            val config = next.customToolbars[editToolbarId]
                            if (config != null) {
                                next = next.copy(
                                    customToolbars = next.customToolbars +
                                        (editToolbarId!! to config.copy(
                                            buttons = config.buttons + ToolbarButtonEntry(def.id),
                                        )),
                                )
                            }
                        }
                    }
                    persist(next)
                    if (oldImage != def.imageFile) {
                        deleteUnreferencedToolbarImage(imageDir, oldImage, next)
                    }
                    customFormOpen = false
                },
                onDelete = { def ->
                    val removedLists: (List<ToolbarButtonEntry>) -> List<ToolbarButtonEntry> =
                        { list -> list.filter { it.ref != def.id } }
                    // 删定义连同删其图标覆盖（自定义钮的覆盖本就不渲染，
                    // 但删定义时一并清掉、不留悬空项）。
                    val iconImageFiles = (
                        data.skins.values.mapNotNull { it.iconOverrides[def.id] } +
                            data.customToolbars.values.mapNotNull { it.iconOverrides[def.id] }
                        ).filter { it.startsWith(ToolbarUserStore.IMAGE_ICON_PREFIX) }
                        .mapNotNull {
                            ToolbarUserStore.sanitizeImageFile(
                                it.removePrefix(ToolbarUserStore.IMAGE_ICON_PREFIX),
                            )
                        }
                    var next = data.copy(
                        customButtons = data.customButtons - def.id,
                        customToolbars = data.customToolbars.mapValues { (_, config) ->
                            config.copy(
                                buttons = removedLists(config.buttons),
                                iconOverrides = config.iconOverrides - def.id,
                            )
                        },
                        skins = data.skins.mapValues { (_, state) ->
                            state.copy(
                                buttons = removedLists(state.buttons),
                                iconOverrides = state.iconOverrides - def.id,
                            )
                        },
                    )
                    persist(next)
                    if (def.kind == CustomDisplayKind.IMAGE) {
                        deleteUnreferencedToolbarImage(imageDir, def.imageFile, next)
                    }
                    iconImageFiles.forEach { name ->
                        deleteUnreferencedToolbarImage(imageDir, name, next)
                    }
                    customFormOpen = false
                },
                onDismiss = { customFormOpen = false },
            )
        }
        if (toolbarFormOpen) {
            ToolbarToolbarFormDialog(
                existing = toolbarFormId?.let { data.customToolbars[it] },
                customButtons = data.customButtons,
                imageDir = imageDir,
                skinId = skinId,
                data = data,
                onSave = { config, isNew ->
                    val oldBackground = toolbarFormId?.let { data.customToolbars[it] }
                        ?.background as? ToolbarBackground.Image
                    val next = data.copy(
                        customToolbars = data.customToolbars + (config.id to config),
                    )
                    persist(next)
                    val newBackground = config.background as? ToolbarBackground.Image
                    if (oldBackground?.file != newBackground?.file) {
                        deleteUnreferencedToolbarImage(imageDir, oldBackground?.file, next)
                    }
                    toolbarFormOpen = false
                    // 新建后直进该栏的按钮编辑；编辑既有栏关对话框回栏列表。
                    // 两路都须先设草稿（与主入口 enterEdit 同口径：以被
                    // 编辑栏当前列起步），否则编辑页列表为空／残留，添加
                    // 会整列覆盖原列。
                    if (isNew) {
                        editToolbarId = config.id
                        editSeed = null
                        editDraft = currentList()
                        editReady = true
                        tab = 0
                    }
                },
                onEditButtons = { id ->
                    editToolbarId = id
                    editSeed = null
                    editDraft = currentList()
                    editReady = true
                    tab = 0
                    toolbarFormOpen = false
                },
                onDelete = { config ->
                    var next = data.copy(customToolbars = data.customToolbars - config.id)
                    next = next.copy(
                        skins = next.skins.mapValues { (_, state) ->
                            if (state.activeToolbarId == config.id) {
                                state.copy(activeToolbarId = null)
                            } else state
                        },
                    )
                    persist(next)
                    if (config.background is ToolbarBackground.Image) {
                        deleteUnreferencedToolbarImage(imageDir, config.background.file, next)
                    }
                    toolbarFormOpen = false
                },
                onDismiss = { toolbarFormOpen = false },
            )
        }
        if (selectDialog) {
            ToolbarSelectDialog(
                data = data,
                activeId = currentSkinState().activeToolbarId,
                skinId = skinId,
                onUse = { id ->
                    persist(
                        data.copy(
                            skins = data.skins +
                                (skinId to currentSkinState().copy(activeToolbarId = id)),
                        ),
                    )
                    selectDialog = false
                },
                onUseDefault = {
                    persist(
                        data.copy(
                            skins = data.skins +
                                (skinId to currentSkinState().copy(activeToolbarId = null)),
                        ),
                    )
                    selectDialog = false
                },
                onDismiss = { selectDialog = false },
            )
        }
    }
}

@Composable
private fun ToolbarMainPage(
    data: ToolbarUserData,
    skinId: String,
    activeToolbar: ToolbarCustomConfig?,
    hideToolbar: Boolean,
    onHideChange: (Boolean) -> Unit,
    onEditCurrent: () -> Unit,
    onOpenToolbars: () -> Unit,
    onNewToolbar: () -> Unit,
) {
    val state = data.skins[skinId] ?: ToolbarSkinState()
    val context = LocalContext.current
    // 皮肤 v3 死壳删除后无皮肤栏按钮 id，主页计数恒回落默认 5 项。
    val currentCount = ToolbarUserStore.mainPageCount(
        skinId,
        data,
        null,
    )
    // 主页计数诊断（2026-11-02 修复批，2026-11-06 改与 resolve 同口径）：
    // 只在生效列变化时记一次，来源列按 resolve 抉择判定——栏 id 悬空
    // 时 resolve 直接回落皮肤／默认、不看用户列，便于下次主页与键盘
    // 实际渲染计数不一致时直接定位是哪一列胜出。
    LaunchedEffect(state, activeToolbar, data.customButtons) {
        val source = when {
            ToolbarUserStore.resolve(skinId, data) == null -> "default"
            state.activeToolbarId != null -> "active"
            else -> "user"
        }
        DiagLog.d(
            "toolbar", "main_page_count",
            mapOf(
                "count" to currentCount,
                "source" to source,
                "activeEnabled" to (activeToolbar?.buttons?.count { it.enabled } ?: -1),
                "userEnabled" to state.buttons.count { it.enabled },
            ),
        )
    }
    SettingsGroup(title = stringResource(R.string.toolbar_current)) {
        NavRow(
            title = activeToolbar?.name ?: stringResource(R.string.toolbar_default),
            subtitle = stringResource(R.string.toolbar_button_count, currentCount),
            onClick = onOpenToolbars,
        )
        NavRow(
            title = stringResource(R.string.toolbar_edit_buttons),
            onClick = onEditCurrent,
        )
        // 隐藏工具栏：全局开关（不分皮肤），开＝只藏中间按钮区
        // （首尾固定槽与候选不受影响，条高不变），改动在工具栏
        // 下次刷新时生效（与工具栏编辑同口径）。
        SwitchRow(
            title = stringResource(R.string.toolbar_hide_toolbar),
            checked = hideToolbar,
            onCheckedChange = onHideChange,
        )
    }
    SettingsGroup(title = stringResource(R.string.toolbar_custom_toolbars)) {
        NavRow(
            title = stringResource(R.string.toolbar_new_toolbar),
            onClick = onNewToolbar,
        )
    }
    // 说明文字进卡（原来裸在极光背景上，与全应用卡片体系断裂）。
    Spacer(Modifier.height(16.dp))
    ScreenComponent.GroupCard {
        Text(
            text = stringResource(R.string.toolbar_main_note),
            style = MaterialTheme.typography.bodySmall,
            color = prismColors.secondaryLabel,
            modifier = Modifier.padding(vertical = 12.dp),
        )
    }
    Spacer(Modifier.height(20.dp))
}

@Composable
private fun ToolbarEditPage(
    title: String,
    list: List<ToolbarButtonEntry>,
    icons: Map<String, String>,
    onListChange: (List<ToolbarButtonEntry>) -> Unit,
    defOf: (String) -> ToolbarCustomButton?,
    onAdd: () -> Unit,
    onEditCustom: (String) -> Unit,
    onIconPick: (String) -> Unit,
) {
    var deleteIndex by remember { mutableStateOf<Int?>(null) }
    // 外部皮肤「工具栏项」页：一张 GroupCard，每行＝名称（副标题同名/内部标识）
    // ＋ 右侧 ✓（启用）＋ 拖动手柄 ＋ ›（编辑/选图标）；长按整行拖动排序。
    if (list.isEmpty()) {
        Text(
            text = stringResource(R.string.toolbar_empty_note),
            style = MaterialTheme.typography.bodyMedium,
            color = prismColors.secondaryLabel,
            modifier = Modifier.padding(vertical = 12.dp),
        )
    }
    GroupCard {
        val dragState = remember { DragReorderState() }
        Column {
            list.forEachIndexed { index, entry ->
                val customDef = if (ToolbarUserStore.isCustomRef(entry.ref)) {
                    defOf(entry.ref)
                } else null
                val label = if (customDef != null) {
                    when {
                        customDef.kind == CustomDisplayKind.IMAGE ->
                            stringResource(R.string.toolbar_image_button)
                        else -> customDef.display.ifBlank { entry.ref }
                    }
                } else if (ToolbarUserStore.isCustomRef(entry.ref)) {
                    entry.ref
                } else {
                    ToolbarConfig.item(entry.ref)?.label ?: entry.ref
                }
                val subtitle = if (customDef != null) {
                    entry.ref
                } else {
                    ToolbarConfig.item(entry.ref)?.label ?: entry.ref
                }
                val isDragging = dragState.dragIndex == index
                val dragScale by animateFloatAsState(
                    targetValue = if (isDragging) 1.03f else 1f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessMedium,
                    ),
                    label = "toolbarDragScale",
                )
                Box(
                    modifier = Modifier
                        .zIndex(if (isDragging) 1f else 0f)
                        .offset {
                            IntOffset(
                                0,
                                if (isDragging) dragState.dragOffset.roundToInt() else 0,
                            )
                        }
                        .scale(dragScale)
                        .graphicsLayer {
                            this.shadowElevation = if (isDragging) 8f else 0f
                        }
                        .onGloballyPositioned {
                            if (dragState.itemHeight == 0f) {
                                dragState.itemHeight = it.size.height.toFloat()
                            }
                        }
                        .pointerInput(index, list.size) {
                            detectDragGesturesAfterLongPress(
                                onDragStart = { dragState.onDragStart(index) },
                                onDragEnd = {
                                    dragState.onDragEnd(list.size)?.let { (from, target) ->
                                        if (from != target && from in list.indices && target in list.indices) {
                                            val next = list.toMutableList()
                                            val item = next.removeAt(from)
                                            next.add(target, item)
                                            onListChange(next)
                                        }
                                    }
                                },
                                onDragCancel = { dragState.onDragCancel() },
                                onDrag = { change, amount ->
                                    if (!dragState.isDragging) return@detectDragGesturesAfterLongPress
                                    change.consume()
                                    dragState.onDrag(amount.y)
                                },
                            )
                        },
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = PrismMetrics.listRowMinHeight)
                            .clickable {
                                if (customDef != null) onEditCustom(entry.ref)
                                else onIconPick(entry.ref)
                            }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = subtitle,
                                style = prismType.footnote,
                                color = prismColors.secondaryLabel,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        // ✓ 启用／停用（外部皮肤行内勾选态）
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clickable {
                                    val next = list.toMutableList()
                                    next[index] = entry.copy(enabled = !entry.enabled)
                                    onListChange(next)
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = stringResource(
                                    if (entry.enabled) R.string.toolbar_disable else R.string.toolbar_enable,
                                ),
                                tint = if (entry.enabled) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    prismColors.secondaryLabel.copy(alpha = 0.35f)
                                },
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        // 外部皮肤行尾：✓ ＋ 复制图标 ＋ ›（复制＝在下方插入同一按钮副本）
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clickable(enabled = list.size < ToolbarUserStore.MAX_BUTTONS) {
                                    if (list.size < ToolbarUserStore.MAX_BUTTONS) {
                                        val next = list.toMutableList()
                                        next.add(index + 1, entry.copy())
                                        onListChange(next)
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.ContentCopy,
                                contentDescription = stringResource(R.string.toolbar_copy_button),
                                tint = if (list.size < ToolbarUserStore.MAX_BUTTONS) {
                                    prismColors.secondaryLabel
                                } else {
                                    prismColors.tertiaryLabel.copy(alpha = 0.4f)
                                },
                                modifier = Modifier.size(19.dp),
                            )
                        }
                        Spacer(Modifier.width(2.dp))
                        PrismChevron()
                        Spacer(Modifier.width(2.dp))
                    }
                }
                if (index < list.lastIndex) {
                    PrismHairline()
                }
            }
        }
    }
    Spacer(Modifier.height(12.dp))
    val full = list.size >= ToolbarUserStore.MAX_BUTTONS
    // 外部皮肤该页无底部「添加按钮」药丸，添加入口在右上「＋」。
    if (full) {
        Text(
            text = stringResource(R.string.toolbar_full_note, ToolbarUserStore.MAX_BUTTONS),
            style = MaterialTheme.typography.bodySmall,
            color = prismColors.secondaryLabel,
            modifier = Modifier.padding(start = 4.dp, top = 4.dp),
        )
    }
    Spacer(Modifier.height(20.dp))
    val doomed = deleteIndex?.let { list.getOrNull(it) }
    if (doomed != null) {
        SettingsDialog(
            onDismissRequest = { deleteIndex = null },
            title = stringResource(R.string.toolbar_delete_button_title),
            description = stringResource(R.string.toolbar_delete_button_note),
            actions = listOf(
                SettingsDialogAction(
                    text = stringResource(R.string.cancel),
                    onClick = { deleteIndex = null },
                ),
                SettingsDialogAction(
                    text = stringResource(R.string.toolbar_delete),
                    color = MaterialTheme.colorScheme.error,
                    onClick = {
                        val next = list.toMutableList()
                        next.removeAt(deleteIndex!!)
                        onListChange(next)
                        deleteIndex = null
                    },
                ),
            ),
        )
    }
}

/**
 * 图标选择对话框：默认（恢复默认图标）／内置图标（池子各钮的
 * 默认图标，按池子实时取，命令面板／语音插件等新项自动在列）／
 * 符号（Material Symbols 注册表）／上传图片（走自定义按钮
 * IMAGE 同款选图／存图，5MB 上限）。选后立即回调，不另存按钮。
 */
@Composable
private fun ToolbarIconPickerDialog(
    ref: String,
    current: String?,
    imageDir: File,
    onSelect: (String?) -> Unit,
    onRemove: (() -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var imageError by remember { mutableStateOf(false) }
    val imagePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        imageError = false
        // 安全：选图读流/写盘走 IO 线程，不在主线程同步阻塞。
        scope.launch {
            val imported = withContext(Dispatchers.IO) {
                importToolbarImage(context, imageDir, uri)
            }
            if (imported != null) {
                // Do not delete the currently saved image while this dialog is
                // still an uncommitted edit. The user may cancel or the host
                // may be recreated before the new override is persisted.
                onSelect(ToolbarUserStore.IMAGE_ICON_PREFIX + imported)
            } else {
                imageError = true
            }
        }
    }
    SettingsDialog(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.toolbar_icon_title),
        body = {
            Column {
                Text(
                    text = ToolbarConfig.item(ref)?.label ?: ref,
                    style = MaterialTheme.typography.bodyMedium,
                    color = prismColors.secondaryLabel,
                    modifier = Modifier.padding(start = 4.dp, bottom = 4.dp),
                )
                if (current != null) {
                    ToolbarIconPickRow(
                        text = stringResource(R.string.toolbar_icon_default),
                        selected = false,
                        onClick = { onSelect(null) },
                    )
                }
                ToolbarIconSectionHeader(stringResource(R.string.toolbar_icon_builtin))
                ToolbarConfig.POOL.forEach { item ->
                    ToolbarIconPickRow(
                        text = "${item.label} · ${item.id}",
                        selected = current == item.id,
                        onClick = { onSelect(item.id) },
                    )
                }
                ToolbarIconSectionHeader(stringResource(R.string.toolbar_icon_symbols))
                MaterialSymbols.NAMES.keys.sorted().forEach { name ->
                    ToolbarIconPickRow(
                        text = name,
                        selected = current == name,
                        onClick = { onSelect(name) },
                    )
                }
                Spacer(Modifier.height(8.dp))
                PrismWideButton(
                    text = stringResource(R.string.toolbar_icon_upload_image),
                    onClick = { imagePicker.launch(arrayOf("image/*")) },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (imageError) {
                    Text(
                        text = stringResource(R.string.toolbar_image_error),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(start = 4.dp, top = 4.dp),
                    )
                }
                if (onRemove != null) {
                    Spacer(Modifier.height(12.dp))
                    PrismTextButton(
                        text = stringResource(R.string.toolbar_delete),
                        onClick = onRemove,
                        contentColor = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        actions = listOf(
            SettingsDialogAction(
                text = stringResource(R.string.cancel),
                onClick = onDismiss,
            ),
        ),
    )
}

@Composable
private fun ToolbarIconSectionHeader(text: String) {
    Text(
        text = text,
        style = prismType.subheadline,
        fontWeight = FontWeight.SemiBold,
        color = prismColors.label,
        modifier = Modifier.padding(start = 4.dp, top = 8.dp, bottom = 6.dp),
    )
}

/** 图标选择行（与添加按钮对话框同式：名在左，已选灰字在右）。 */
@Composable
private fun ToolbarIconPickRow(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (selected) Modifier.alpha(0.5f)
                else Modifier.clickable { onClick() },
            )
            .padding(vertical = 12.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (selected) {
            Text(
                text = stringResource(R.string.toolbar_icon_selected),
                style = MaterialTheme.typography.bodyMedium,
                color = prismColors.secondaryLabel,
            )
        }
    }
}

/** 动作名（资源文案，与白名单一一对应）。 */
@Composable
internal fun whitelistActionLabel(action: WhitelistAction): String = stringResource(
    when (action) {
        WhitelistAction.COMMIT_DIRECT -> R.string.action_commit_direct
        WhitelistAction.LITERAL_NEWLINE -> R.string.action_literal_newline
        WhitelistAction.ENTER -> R.string.action_enter
        WhitelistAction.DELETE -> R.string.action_delete
        WhitelistAction.DELETE_FORWARD -> R.string.action_delete_forward
        WhitelistAction.SPACE -> R.string.action_space
        WhitelistAction.CURSOR_LEFT -> R.string.action_cursor_left
        WhitelistAction.CURSOR_RIGHT -> R.string.action_cursor_right
        WhitelistAction.ROTATE_SCHEMA -> R.string.action_rotate_schema
        WhitelistAction.OPEN_SCHEMA_PICKER -> R.string.action_open_schema_picker
        WhitelistAction.SWITCH_SCHEMA -> R.string.action_switch_schema
        WhitelistAction.SWITCH_SYSTEM_IME -> R.string.action_switch_system_ime
        WhitelistAction.OPEN_SYSTEM_IME_PICKER -> R.string.action_open_system_ime_picker
        WhitelistAction.HIDE_KEYBOARD -> R.string.action_hide_keyboard
        WhitelistAction.CAPS -> R.string.action_caps
        WhitelistAction.SWITCH_LAYOUT -> R.string.action_switch_layout
        WhitelistAction.RESUME -> R.string.action_resume
        WhitelistAction.CLEAR -> R.string.action_clear
        WhitelistAction.UNDO -> R.string.action_undo
        WhitelistAction.REDO -> R.string.action_redo
        WhitelistAction.VOICE_INPUT -> R.string.action_voice_input
        WhitelistAction.VOICE_TO_AI -> R.string.action_voice_to_ai
        // P3 新增通知动作（工具栏按钮亦可指派，执行见 KeyOverrideApplier）。
        WhitelistAction.CHARACTER -> R.string.action_character
        WhitelistAction.SEND_KEYS -> R.string.action_send_keys
        WhitelistAction.SEND_KEY_EVENT -> R.string.action_send_key_event
        WhitelistAction.RIME_OPTION -> R.string.action_rime_option
        WhitelistAction.DELAY -> R.string.action_delay
        WhitelistAction.SNIPPET -> R.string.action_snippet
        WhitelistAction.TOGGLE_ASCII_MODE -> R.string.action_toggle_ascii_mode
        WhitelistAction.TAB -> R.string.action_tab
        WhitelistAction.ESCAPE -> R.string.action_escape
        WhitelistAction.COMMAND -> R.string.action_command
        WhitelistAction.CONTROL -> R.string.action_control
        WhitelistAction.OPTION -> R.string.action_option
        WhitelistAction.HOME -> R.string.action_home
        WhitelistAction.END -> R.string.action_end
        WhitelistAction.SETTINGS -> R.string.action_settings
        WhitelistAction.SYSTEM_SETTINGS -> R.string.action_system_settings
        WhitelistAction.NONE -> R.string.action_none
        WhitelistAction.DISMISS_KEYBOARD -> R.string.action_dismiss_keyboard
        WhitelistAction.OPEN_URL -> R.string.action_open_url
        WhitelistAction.RETURN_PRIMARY_KEYBOARD -> R.string.action_return_primary_keyboard
        WhitelistAction.RETURN_LAST_KEYBOARD -> R.string.action_return_last_keyboard
        WhitelistAction.MOMENTARY_SHIFT -> R.string.action_momentary_shift
        WhitelistAction.SYMBOL -> R.string.action_symbol
        WhitelistAction.HASH_TRADITIONAL -> R.string.action_hash_traditional
        WhitelistAction.HASH_RIME_SWITCHER -> R.string.action_hash_rime_switcher
        WhitelistAction.HASH_SECOND_CANDIDATE -> R.string.action_hash_second_candidate
        WhitelistAction.HASH_THIRD_CANDIDATE -> R.string.action_hash_third_candidate
        WhitelistAction.HASH_SWITCH_SCHEME -> R.string.action_hash_switch_scheme
        WhitelistAction.HASH_LINE_START -> R.string.action_hash_line_start
        WhitelistAction.HASH_LINE_END -> R.string.action_hash_line_end
        WhitelistAction.HASH_NEWLINE -> R.string.action_hash_newline
        WhitelistAction.HASH_ENTER -> R.string.action_hash_enter
        WhitelistAction.HASH_RETYPE -> R.string.action_hash_retype
        WhitelistAction.HASH_CUT -> R.string.action_hash_cut
        WhitelistAction.HASH_COPY -> R.string.action_hash_copy
        WhitelistAction.HASH_PASTE -> R.string.action_hash_paste
        WhitelistAction.HASH_DELETE_TEXT -> R.string.action_hash_delete_text
        WhitelistAction.HASH_UNDO -> R.string.action_hash_undo
        WhitelistAction.HASH_REDO -> R.string.action_hash_redo
        WhitelistAction.HASH_VERTICAL_PAGE_UP -> R.string.action_hash_vertical_page_up
        WhitelistAction.HASH_VERTICAL_PAGE_DOWN -> R.string.action_hash_vertical_page_down
        WhitelistAction.HASH_SHOW_PHRASE_VIEW -> R.string.action_hash_show_phrase_view
        WhitelistAction.HASH_CANDIDATES_BAR_TOGGLE -> R.string.action_hash_candidates_bar_toggle
        WhitelistAction.HASH_RIME_PREV_PAGE -> R.string.action_hash_rime_prev_page
        WhitelistAction.HASH_RIME_NEXT_PAGE -> R.string.action_hash_rime_next_page
        WhitelistAction.HASH_RIME_DEPLOY -> R.string.action_hash_rime_deploy
        WhitelistAction.HASH_RIME_SYNC -> R.string.action_hash_rime_sync
        WhitelistAction.HASH_TOGGLE_EMBEDDED_INPUT -> R.string.action_hash_toggle_embedded_input
        WhitelistAction.HASH_KEYBOARD_MENU -> R.string.action_hash_keyboard_menu
        WhitelistAction.HASH_TOGGLE_COMMAND_VIEW -> R.string.action_hash_toggle_command_view
        WhitelistAction.HASH_CLEAR_CLIPBOARD -> R.string.action_hash_clear_clipboard
        WhitelistAction.HASH_SELECT_TEXT -> R.string.action_hash_select_text
        WhitelistAction.HASH_SHOW_PASTEBOARD_VIEW -> R.string.action_hash_show_pasteboard_view
        WhitelistAction.HASH_SUB_COLLECTION_PAGE_UP -> R.string.action_hash_sub_collection_page_up
        WhitelistAction.HASH_SUB_COLLECTION_PAGE_DOWN -> R.string.action_hash_sub_collection_page_down
        WhitelistAction.HASH_KEYBOARD_PERFORMANCE -> R.string.action_hash_keyboard_performance
        WhitelistAction.TOGGLE_FLOATING -> R.string.action_toggle_floating
        WhitelistAction.TOGGLE_SPLIT -> R.string.action_toggle_split
        WhitelistAction.SET_SKIN_STATE -> R.string.action_set_skin_state
    },
)

@Composable
internal fun customSlotLabel(slot: CustomButtonSlot): String = stringResource(
    when (slot) {
        CustomButtonSlot.TAP -> R.string.slot_tap
        CustomButtonSlot.LONG_PRESS -> R.string.slot_long_press
        CustomButtonSlot.DOUBLE_TAP -> R.string.slot_double_tap
        CustomButtonSlot.SWIPE_UP -> R.string.slot_swipe_up
        CustomButtonSlot.SWIPE_DOWN -> R.string.slot_swipe_down
        CustomButtonSlot.SWIPE_LEFT -> R.string.slot_swipe_left
        CustomButtonSlot.SWIPE_RIGHT -> R.string.slot_swipe_right
    },
)

@Composable
internal fun customKindLabel(kind: CustomDisplayKind): String = stringResource(
    when (kind) {
        CustomDisplayKind.TEXT -> R.string.kind_text
        CustomDisplayKind.EMOJI -> R.string.kind_emoji
        CustomDisplayKind.IMAGE -> R.string.kind_image
    },
)

/** 必填值动作的输入提示（其余动作无值字段）。 */
@Composable
internal fun requiredValueHint(action: WhitelistAction): String = stringResource(
    when (action) {
        WhitelistAction.COMMIT_DIRECT -> R.string.value_hint_commit
        WhitelistAction.SWITCH_SCHEMA -> R.string.value_hint_schema
        WhitelistAction.SWITCH_LAYOUT -> R.string.value_hint_layout
        else -> R.string.value_hint_generic
    },
)

internal fun newImageFileName(mime: String?, fallbackExt: String): String {
    val ext = when (mime) {
        "image/png" -> "png"
        "image/jpeg" -> "jpg"
        "image/webp" -> "webp"
        "image/gif" -> "gif"
        "image/bmp" -> "bmp"
        // 安全：provider 控制的扩展名只认短字母数字，含斜杠等一律 bin，
        // 不写出嵌套孤儿文件。
        else -> fallbackExt.lowercase().takeIf { it.matches(Regex("[a-z0-9]{1,5}")) } ?: "bin"
    }
    return "img_" + UUID.randomUUID().toString().substring(0, 8) + "." + ext
}

/**
 * 从系统选图导入一张工具栏图片（与自定义按钮同口径：5MB 上限，
 * 按 mime 定扩展名、随机文件名存入图目录）：成功返回新文件名，
 * 失败返回 null。
 */
private fun importToolbarImage(context: Context, imageDir: File, uri: Uri): String? {
    return runCatching {
        val input = context.contentResolver.openInputStream(uri)
            ?: return@runCatching null
        input.use { stream ->
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(8192)
            var total = 0L
            var overflow = false
            while (true) {
                val n = stream.read(buf)
                if (n < 0) break
                total += n
                if (total > 5L * 1024 * 1024) {
                    overflow = true
                    break
                }
                out.write(buf, 0, n)
            }
            if (overflow) return@runCatching null
            val mime = context.contentResolver.getType(uri)
            val ext = uri.lastPathSegment
                ?.substringAfterLast('.', "")
                ?.lowercase()
                .orEmpty()
            val name = newImageFileName(mime, ext)
            val file = File(imageDir, name)
            file.parentFile?.mkdirs()
            file.writeBytes(out.toByteArray())
            name
        }
    }.getOrNull()
}

/** 预设色（与外观页预设同值，工具栏页自有副本，不改外观页）。 */
private val TOOLBAR_COLOR_PRESETS: List<Pair<Int, Int?>> = listOf(
    R.string.follow to null,
    R.string.color_white to 0xFFFFFFFF.toInt(),
    R.string.color_light_gray to 0xFFEEEEEE.toInt(),
    R.string.color_dark_gray to 0xFF424242.toInt(),
    R.string.color_black to 0xFF000000.toInt(),
    R.string.color_red to 0xFFE53935.toInt(),
    R.string.color_green to 0xFF43A047.toInt(),
    R.string.color_blue to 0xFF1E88E5.toInt(),
    R.string.color_orange to 0xFFFB8C00.toInt(),
)

@Composable
private fun presetColorName(value: Int?): String {
    if (value == null) return stringResource(R.string.follow)
    val res = TOOLBAR_COLOR_PRESETS.firstOrNull { it.second == value }?.first
    return if (res != null) stringResource(res) else stringResource(R.string.color_custom)
}

@Composable
private fun toolbarBackgroundSummary(background: ToolbarBackground): String {
    return when (background) {
        is ToolbarBackground.Color -> stringResource(
            R.string.toolbar_bg_color_named, presetColorName(background.argb),
        )
        is ToolbarBackground.Transparent -> stringResource(R.string.toolbar_bg_transparent)
        is ToolbarBackground.Image -> stringResource(R.string.toolbar_bg_image)
    }
}

/** 预设色选择对话框（跟随＋8 色；返回 null＝跟随；栏背景不含跟随项）。 */
@Composable
private fun ToolbarColorDialog(
    selected: Int?,
    includeFollow: Boolean = true,
    onSelect: (Int?) -> Unit,
    onDismiss: () -> Unit,
) {
    SettingsDialog(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.toolbar_pick_color),
        body = {
            Column {
                TOOLBAR_COLOR_PRESETS.filter { includeFollow || it.second != null }.forEach { (nameRes, argb) ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onSelect(argb)
                                onDismiss()
                            }
                            .padding(vertical = 10.dp),
                    ) {
                        Text(
                            text = stringResource(nameRes),
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f),
                        )
                        if (argb == selected) {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = null,
                            )
                        }
                    }
                }
            }
        },
        actions = listOf(
            SettingsDialogAction(
                text = stringResource(R.string.cancel),
                onClick = onDismiss,
            ),
        ),
    )
}

/**
 * 自定义工具栏管理页（外部皮肤「键盘工具栏」页签）：上方当前工具栏按钮磁贴
 * （横向可滑），下方一块编辑面板——左上图标＝选图标／编辑自定义按钮，
 * 右上向下箭头＝把选中项在工具栏里后移一位（末位时禁用，对应外部皮肤
 * 「向下移动」），两枚按钮右上各带红底白「−」圆点（外部皮肤同款装饰），
 * 面板内无文字，重置／保存两枚药丸位于面板上半部。
 */
@Composable
private fun ToolbarToolbarsPage(
    list: List<ToolbarButtonEntry>,
    defOf: (String) -> ToolbarCustomButton?,
    onIconPick: (String) -> Unit,
    onEditCustom: (String) -> Unit,
    onReset: (ToolbarButtonEntry) -> Unit,
    onMoveDown: (ToolbarButtonEntry) -> Unit,
    onSave: () -> Unit,
) {
    var selectedRef by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(list) {
        if (selectedRef == null || list.none { it.ref == selectedRef }) {
            selectedRef = list.firstOrNull()?.ref
        }
    }
    if (list.isEmpty()) {
        HcCard {
            Text(
                text = stringResource(R.string.toolbar_empty_note),
                style = prismType.callout,
                color = prismColors.secondaryLabel,
                modifier = Modifier.padding(vertical = 8.dp),
            )
        }
        Spacer(Modifier.height(20.dp))
        return
    }
    val selected = list.firstOrNull { it.ref == selectedRef } ?: list.first()
    val selectedIndex = list.indexOfFirst { it.ref == selected.ref }
    val canMoveDown = selectedIndex in 0 until list.lastIndex
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        list.forEach { entry ->
            val customDef = if (ToolbarUserStore.isCustomRef(entry.ref)) {
                defOf(entry.ref)
            } else null
            val label = if (customDef != null) {
                when {
                    customDef.kind == CustomDisplayKind.IMAGE ->
                        stringResource(R.string.toolbar_image_button)
                    else -> customDef.display.ifBlank { entry.ref }
                }
            } else if (ToolbarUserStore.isCustomRef(entry.ref)) {
                entry.ref
            } else {
                ToolbarConfig.item(entry.ref)?.label ?: entry.ref
            }
            ToolbarTile(
                label = label,
                icon = toolbarTileIcon(entry.ref, customDef != null),
                selected = entry.ref == selected.ref,
                enabled = entry.enabled,
                onClick = { selectedRef = entry.ref },
            )
        }
    }
    Spacer(Modifier.height(16.dp))
    val selectedDef = if (ToolbarUserStore.isCustomRef(selected.ref)) {
        defOf(selected.ref)
    } else null
    PrismCard(cornerRadius = 24.dp) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .height(340.dp)
                .padding(horizontal = 20.dp, vertical = 16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BadgedPanelButton(
                    tint = MaterialTheme.colorScheme.primary,
                    enabled = true,
                    onClick = {
                        if (selectedDef != null) onEditCustom(selected.ref)
                        else onIconPick(selected.ref)
                    },
                ) {
                    Icon(
                        imageVector = toolbarTileIcon(selected.ref, selectedDef != null),
                        contentDescription = stringResource(R.string.toolbar_icon_title),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp),
                    )
                }
                Spacer(Modifier.weight(1f))
                BadgedPanelButton(
                    tint = if (canMoveDown) prismColors.label else prismColors.tertiaryLabel,
                    enabled = canMoveDown,
                    onClick = { onMoveDown(selected) },
                ) {
                    PanelDownChevron(
                        tint = if (canMoveDown) prismColors.label else prismColors.tertiaryLabel,
                        contentDescription = stringResource(R.string.toolbar_move_down),
                    )
                }
            }
            Spacer(Modifier.height(48.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Spacer(Modifier.weight(1f))
                PanelPill(
                    text = stringResource(R.string.toolbar_reset),
                    container = Color(0xFFE5484D),
                    content = Color.White,
                    onClick = { onReset(selected) },
                )
                Spacer(Modifier.weight(1f))
                PanelPill(
                    text = stringResource(R.string.toolbar_save),
                    container = MaterialTheme.colorScheme.primary,
                    content = MaterialTheme.colorScheme.onPrimary,
                    onClick = onSave,
                )
                Spacer(Modifier.weight(1f))
            }
            Spacer(Modifier.weight(1f))
        }
    }
    Spacer(Modifier.height(20.dp))
}

/** 编辑面板圆钮（外部皮肤同款：右上角带红底白「−」小圆点装饰）。 */
@Composable
private fun BadgedPanelButton(
    tint: Color,
    enabled: Boolean,
    onClick: () -> Unit,
    iconContent: @Composable () -> Unit,
) {
    Box(modifier = Modifier.size(44.dp)) {
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .size(44.dp)
                .clip(CircleShape)
                .clickable(enabled = enabled, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            iconContent()
        }
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset(x = 2.dp, y = (-2).dp)
                .size(16.dp)
                .clip(CircleShape)
                .background(Color(0xFFE5484D)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Filled.Remove,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(10.dp),
            )
        }
    }
}

/** 编辑面板向下箭头（外部皮肤「向下移动」）：自绘圆端折线，不用尖角图标字形。 */
@Composable
private fun PanelDownChevron(
    tint: Color,
    contentDescription: String,
    modifier: Modifier = Modifier,
) {
    Canvas(
        modifier = modifier
            .size(22.dp)
            .semantics { this.contentDescription = contentDescription },
    ) {
        val w = size.width
        val h = size.height
        val stroke = 2.dp.toPx()
        drawLine(
            color = tint,
            start = Offset(w * 0.2f, h * 0.36f),
            end = Offset(w * 0.5f, h * 0.66f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.5f, h * 0.66f),
            end = Offset(w * 0.8f, h * 0.36f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
    }
}

/** 编辑面板药丸（外部皮肤「重置」红底白字／「保存」强调色底）。 */
@Composable
private fun PanelPill(
    text: String,
    container: Color,
    content: Color,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .height(34.dp)
            .clip(RoundedCornerShape(50))
            .background(container)
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = prismType.subheadline,
            fontWeight = FontWeight.SemiBold,
            color = content,
            maxLines = 1,
        )
    }
}

/** 键盘工具栏磁贴（外部皮肤同款近方贴，约 92dp 见方）：图标在上、名称在下。 */
@Composable
private fun ToolbarTile(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val accent = MaterialTheme.colorScheme.primary
    val shape = RoundedCornerShape(24.dp)
    val base = if (selected) accent.copy(alpha = 0.22f) else prismColors.fill
    Column(
        modifier = Modifier
            .size(width = 92.dp, height = 92.dp)
            .clip(shape)
            .background(base)
            .then(
                if (selected) {
                    Modifier.border(1.dp, accent.copy(alpha = 0.7f), shape)
                } else {
                    Modifier
                },
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = when {
                !enabled -> prismColors.tertiaryLabel
                selected -> accent
                else -> prismColors.label
            },
            modifier = Modifier.size(24.dp),
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = label,
            style = prismType.footnote,
            color = if (enabled) prismColors.label else prismColors.tertiaryLabel,
            maxLines = 2,
            textAlign = TextAlign.Center,
            lineHeight = 15.sp,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 工具栏按钮 id → 磁贴图标（Hime 无外部皮肤符号资产，取近似 Material 图标）。 */
private fun toolbarTileIcon(ref: String, isCustom: Boolean): ImageVector {
    if (isCustom) return Icons.Outlined.Widgets
    return when (ref) {
        "emoji" -> Icons.Outlined.EmojiEmotions
        "symbol" -> Icons.Outlined.Category
        "select_all" -> Icons.Outlined.SelectAll
        "copy" -> Icons.Outlined.ContentCopy
        "paste" -> Icons.Outlined.ContentPaste
        "clipboard" -> Icons.Outlined.List
        "phrases" -> Icons.Outlined.ChatBubbleOutline
        "voice" -> Icons.Outlined.Mic
        "cursor" -> Icons.Outlined.OpenWith
        "undo" -> Icons.Outlined.Undo
        "redo" -> Icons.Outlined.Redo
        "palette" -> Icons.Outlined.Palette
        "random_theme" -> Icons.Outlined.Shuffle
        "traditional_chinese" -> Icons.Outlined.Translate
        "command_panel" -> Icons.Outlined.Terminal
        "assistant_panel" -> Icons.Outlined.AutoAwesome
        "voice_plugin" -> Icons.Outlined.RecordVoiceOver
        "kb_screenshot" -> Icons.Outlined.CameraAlt
        else -> Icons.Outlined.Widgets
    }
}

/** 选择自定义工具栏对话框：切换唯一入口——列出自定义栏（点行
 * 使用并关闭），使用中行只标“使用中”不点；有使用中栏时给回默认
 * 动作；空表时只显示暂无文案＋取消。 */
@Composable
private fun ToolbarSelectDialog(
    data: ToolbarUserData,
    activeId: String?,
    skinId: String,
    onUse: (String) -> Unit,
    onUseDefault: () -> Unit,
    onDismiss: () -> Unit,
) {
    SettingsDialog(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.toolbar_select_toolbar),
        body = {
            Column {
                if (data.customToolbars.isEmpty()) {
                    Text(
                        text = stringResource(R.string.toolbar_no_toolbars),
                        style = MaterialTheme.typography.bodyMedium,
                        color = prismColors.secondaryLabel,
                        modifier = Modifier.padding(vertical = 12.dp),
                    )
                }
                data.customToolbars.values.forEach { config ->
                    val isActive = config.id == activeId
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (isActive) Modifier
                                else Modifier.clickable { onUse(config.id) },
                            )
                            .padding(vertical = 12.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = config.name,
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = stringResource(
                                    R.string.toolbar_config_summary,
                                    ToolbarUserStore.listRowCount(
                                        skinId,
                                        data,
                                        null,
                                        config,
                                        isActive,
                                    ),
                                    toolbarBackgroundSummary(config.background),
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                color = prismColors.secondaryLabel,
                            )
                        }
                        if (isActive) {
                            Text(
                                text = stringResource(R.string.toolbar_in_use),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(start = 8.dp),
                            )
                        }
                    }
                }
            }
        },
        actions = buildList {
            if (activeId != null) {
                add(
                    SettingsDialogAction(
                        text = stringResource(R.string.toolbar_use_default),
                        onClick = onUseDefault,
                    ),
                )
            }
            add(
                SettingsDialogAction(
                    text = stringResource(R.string.cancel),
                    onClick = onDismiss,
                ),
            )
        },
    )
}

/** 添加按钮对话框：新建行在首，其后池行（副标题带 Hime 原生 id），最后未进列表的自定义行。 */
@Composable
private fun ToolbarAddDialog(
    list: List<ToolbarButtonEntry>,
    customButtons: Map<String, ToolbarCustomButton>,
    onAddPool: (String) -> Unit,
    onAddCustom: (String) -> Unit,
    onNewCustom: () -> Unit,
    onDismiss: () -> Unit,
) {
    SettingsDialog(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.toolbar_add_button),
        body = {
            Column {
                ToolbarUserStore.toolbarAddRows(list, customButtons).forEach { row ->
                    when (row) {
                        is ToolbarUserStore.ToolbarAddRow.NewCustom -> Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onNewCustom() }
                                .padding(vertical = 12.dp),
                        ) {
                            // 新建行：单行（与池行名·id 同行一致；说明行已并入标题省略号）。
                            Text(
                                text = stringResource(R.string.toolbar_new_custom_button) + "...",
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        is ToolbarUserStore.ToolbarAddRow.Pool -> Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(
                                    if (row.added) Modifier.alpha(0.5f)
                                    else Modifier.clickable { onAddPool(row.id) },
                                )
                                .padding(vertical = 12.dp),
                        ) {
                            // 添加行：名·id 同行（池 id 即 Hime 原生 id）。
                            Text(
                                text = "${row.label} · ${row.id}",
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (row.added) {
                                Text(
                                    text = stringResource(R.string.toolbar_added),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = prismColors.secondaryLabel,
                                )
                            }
                        }
                        is ToolbarUserStore.ToolbarAddRow.Custom -> Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onAddCustom(row.id) }
                                .padding(vertical = 12.dp),
                        ) {
                            // 添加行：名·id 同行（自定义钮 id 即内部标识）。
                            Text(
                                text = if (row.isImage) {
                                    "${stringResource(R.string.toolbar_image_button)} · ${row.id}"
                                } else {
                                    "${row.display} · ${row.id}"
                                },
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        },
        actions = listOf(
            SettingsDialogAction(
                text = stringResource(R.string.cancel),
                onClick = onDismiss,
            ),
        ),
    )
}

/** 自定义按钮单个手势槽行：动作行＋必填值输入框（与页式表单同口径）。 */
@Composable
private fun ToolbarCustomSlotRow(
    slot: CustomButtonSlot,
    binding: ToolbarActionBinding?,
    onPick: () -> Unit,
    onValueChange: (String) -> Unit,
) {
    NavRow(
        title = customSlotLabel(slot),
        subtitle = when {
            binding == null -> stringResource(R.string.toolbar_unspecified)
            binding.action.valueRule == WhitelistAction.ValueRule.REQUIRED &&
                binding.value.isNullOrBlank() -> stringResource(R.string.toolbar_value_missing)
            else -> whitelistActionLabel(binding.action)
        },
        onClick = onPick,
    )
    if (binding != null &&
        binding.action.valueRule == WhitelistAction.ValueRule.REQUIRED
    ) {
        PrismTextField(
            shape = MaterialTheme.shapes.medium,
            value = binding.value ?: "",
            onValueChange = onValueChange,
            label = { Text(text = requiredValueHint(binding.action)) },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
        )
    }
}

/** 新建／编辑自定义按钮对话框：基本＋点击＋外观＋更多手势与尺寸（默认收起）。 */
@Composable
private fun ToolbarCustomFormDialog(
    existing: ToolbarCustomButton?,
    imageDir: File,
    onSave: (ToolbarCustomButton, Boolean) -> Unit,
    onDelete: (ToolbarCustomButton) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // G3-P2-1：新建／编辑自定义按钮对话框的字段态改 rememberSaveable——
    // 旋转后对话框不关、已填字段不丢；bindings（Map，非 Bundle 类型）
    // 经 toolbarBindingsSaver 展平成字符串表保存。
    var kind by rememberSaveable { mutableStateOf(existing?.kind ?: CustomDisplayKind.TEXT) }
    var display by rememberSaveable { mutableStateOf(existing?.display ?: "") }
    var imageFile by rememberSaveable { mutableStateOf(existing?.imageFile) }
    var iconSize by rememberSaveable {
        mutableStateOf((existing?.iconSizeDp ?: ToolbarUserStore.DEFAULT_ICON_DP).toFloat())
    }
    var width by rememberSaveable {
        mutableStateOf((existing?.widthDp ?: ToolbarUserStore.DEFAULT_WIDTH_DP).toFloat())
    }
    var backgroundArgb by rememberSaveable { mutableStateOf(existing?.backgroundArgb) }
    var fontSizeSp by rememberSaveable { mutableStateOf(existing?.fontSizeSp) }
    var borderArgb by rememberSaveable { mutableStateOf(existing?.borderArgb) }
    var borderWidthDp by rememberSaveable { mutableStateOf(existing?.borderWidthDp ?: 0f) }
    var pressedArgb by rememberSaveable { mutableStateOf(existing?.pressedArgb) }
    var bindings by rememberSaveable(stateSaver = toolbarBindingsSaver) {
        mutableStateOf(existing?.bindings ?: emptyMap())
    }
    var errorText by rememberSaveable { mutableStateOf<String?>(null) }
    var imageError by remember { mutableStateOf(false) }
    var actionSlot by remember { mutableStateOf<CustomButtonSlot?>(null) }
    var colorDialog by remember { mutableStateOf(false) }
    var borderColorDialog by remember { mutableStateOf(false) }
    var pressedColorDialog by remember { mutableStateOf(false) }
    var appearanceDialog by remember { mutableStateOf(false) }
    var moreExpanded by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    val imagePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        imageError = false
        scope.launch {
            val imported = withContext(Dispatchers.IO) {
                importToolbarImage(context, imageDir, uri)
            }
            if (imported != null) {
                // Keep the old image while this form is still a draft. It may
                // still be referenced by the saved definition if the user
                // cancels or the host is recreated before saving.
                imageFile = imported
                kind = CustomDisplayKind.IMAGE
            } else {
                imageError = true
            }
        }
    }

    SettingsDialog(
        onDismissRequest = onDismiss,
        title = if (existing == null) {
            stringResource(R.string.toolbar_new_custom_button)
        } else {
            stringResource(
                R.string.toolbar_edit_named,
                if (existing.kind == CustomDisplayKind.IMAGE) {
                    stringResource(R.string.toolbar_image_button)
                } else {
                    existing.display
                },
            )
        },
        body = {
            Column {
                ToolbarFormHeading(stringResource(R.string.toolbar_form_display))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                ) {
                    CustomDisplayKind.entries.forEach { entry ->
                        PrismSmallButton(
                            text = customKindLabel(entry),
                            onClick = { kind = entry },
                            selected = kind == entry,
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                }
                if (kind != CustomDisplayKind.IMAGE) {
                    PrismTextField(
                        shape = MaterialTheme.shapes.medium,
                        value = display,
                        onValueChange = { display = it },
                        label = {
                            Text(
                                text = if (kind == CustomDisplayKind.EMOJI) {
                                    stringResource(R.string.toolbar_display_emoji)
                                } else {
                                    stringResource(R.string.toolbar_display_text)
                                },
                            )
                        },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                    )
                } else {
                    PrismWideButton(
                        text = if (imageFile != null) {
                            stringResource(R.string.toolbar_image_picked, imageFile!!)
                        } else {
                            stringResource(R.string.toolbar_pick_image)
                        },
                        onClick = { imagePicker.launch(arrayOf("image/*")) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                    )
                    if (imageError) {
                        Text(
                            text = stringResource(R.string.toolbar_image_error),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(start = 4.dp),
                        )
                    }
                }
                SliderRow(
                    title = stringResource(R.string.toolbar_icon_size),
                    value = iconSize,
                    defaultValue = 24f,
                    valueLabel = stringResource(R.string.toolbar_dp_value, iconSize.toInt()),
                    range = ToolbarUserStore.MIN_ICON_DP.toFloat()..ToolbarUserStore.MAX_ICON_DP.toFloat(),
                    onValueChange = { iconSize = it },
                )
                ScreenComponent.GroupDivider()
                ToolbarFormHeading(stringResource(R.string.toolbar_form_actions))
                ToolbarCustomSlotRow(
                    slot = CustomButtonSlot.TAP,
                    binding = bindings[CustomButtonSlot.TAP],
                    onPick = { actionSlot = CustomButtonSlot.TAP },
                    onValueChange = { value ->
                        bindings[CustomButtonSlot.TAP]?.let { current ->
                            bindings = bindings + (CustomButtonSlot.TAP to current.copy(value = value))
                        }
                    },
                )
                NavRow(
                    title = stringResource(R.string.toolbar_button_appearance),
                    subtitle = presetColorName(backgroundArgb),
                    onClick = { appearanceDialog = true },
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { moreExpanded = !moreExpanded }
                        .padding(vertical = 12.dp),
                ) {
                    Text(
                        text = stringResource(R.string.toolbar_more_gestures_size),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = if (moreExpanded) "▼" else "▶",
                        style = MaterialTheme.typography.bodyMedium,
                        color = prismColors.secondaryLabel,
                    )
                }
                if (moreExpanded) {
                    ToolbarFormHeading(stringResource(R.string.toolbar_more_gestures_size))
                    SliderRow(
                        title = stringResource(R.string.toolbar_button_width),
                        value = width,
                        defaultValue = 48f,
                        valueLabel = stringResource(R.string.toolbar_dp_value, width.toInt()),
                        range = ToolbarUserStore.MIN_WIDTH_DP.toFloat()..ToolbarUserStore.MAX_WIDTH_DP.toFloat(),
                        onValueChange = { width = it },
                    )
                    listOf(
                        CustomButtonSlot.LONG_PRESS,
                        CustomButtonSlot.DOUBLE_TAP,
                        CustomButtonSlot.SWIPE_UP,
                        CustomButtonSlot.SWIPE_DOWN,
                        CustomButtonSlot.SWIPE_LEFT,
                        CustomButtonSlot.SWIPE_RIGHT,
                    ).forEach { slot ->
                        ToolbarCustomSlotRow(
                            slot = slot,
                            binding = bindings[slot],
                            onPick = { actionSlot = slot },
                            onValueChange = { value ->
                                bindings[slot]?.let { current ->
                                    bindings = bindings + (slot to current.copy(value = value))
                                }
                            },
                        )
                    }
                }
                if (errorText != null) {
                    Text(
                        text = errorText!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(start = 4.dp, top = 4.dp),
                    )
                }
                if (existing != null) {
                    Spacer(Modifier.height(8.dp))
                    PrismWideButton(
                        text = stringResource(R.string.toolbar_delete),
                        onClick = { confirmDelete = true },
                        primary = false,
                        contentColor = MaterialTheme.colorScheme.error,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        actions = listOf(
            SettingsDialogAction(
                text = stringResource(R.string.cancel),
                onClick = onDismiss,
            ),
            SettingsDialogAction(
                text = stringResource(R.string.toolbar_save),
                onClick = {
                    val id = existing?.id ?: ToolbarUserStore.newCustomButtonId()
                    val (def, problems) = ToolbarUserStore.buildCustomButton(
                        id = id,
                        kind = kind,
                        display = display,
                        imageFile = imageFile,
                        iconSizeDp = iconSize.toInt(),
                        widthDp = width.toInt(),
                        backgroundArgb = backgroundArgb,
                        fontSizeSp = fontSizeSp,
                        borderArgb = borderArgb,
                        borderWidthDp = borderWidthDp,
                        pressedArgb = pressedArgb,
                        bindings = bindings,
                    )
                    if (def != null) {
                        errorText = null
                        onSave(def, existing == null)
                    } else {
                        errorText = problems.joinToString("；")
                    }
                },
            ),
        ),
    )
    // 按钮外观子对话框：控件直写表单态（与颜色对话框同口径），完成即关闭，
    // 真正保存仍由主表单的保存按钮完成。
    if (appearanceDialog) {
        SettingsDialog(
            onDismissRequest = { appearanceDialog = false },
            title = stringResource(R.string.toolbar_button_appearance),
            body = {
                Column {
                    SwitchRow(
                        title = stringResource(R.string.toolbar_font_follow_icon),
                        checked = fontSizeSp == null,
                        onCheckedChange = { follow ->
                            fontSizeSp = if (follow) null else ToolbarUserStore.DEFAULT_FONT_SP
                        },
                    )
                    val fontSp = fontSizeSp
                    if (fontSp != null) {
                        SliderRow(
                            title = stringResource(R.string.toolbar_font_size),
                            value = fontSp,
                            defaultValue = 14f,
                            valueLabel = stringResource(R.string.toolbar_sp_value, fontSp.toInt()),
                            range = ToolbarUserStore.MIN_FONT_SP..ToolbarUserStore.MAX_FONT_SP,
                            onValueChange = { fontSizeSp = it },
                        )
                    }
                    NavRow(
                        title = stringResource(R.string.toolbar_button_background),
                        subtitle = presetColorName(backgroundArgb),
                        onClick = { colorDialog = true },
                    )
                    SliderRow(
                        title = stringResource(R.string.toolbar_border_width),
                        value = borderWidthDp,
                        defaultValue = 0f,
                        valueLabel = stringResource(R.string.toolbar_dp_value, borderWidthDp.toInt()),
                        range = ToolbarUserStore.MIN_BORDER_DP..ToolbarUserStore.MAX_BORDER_DP,
                        onValueChange = { v ->
                            borderWidthDp = v
                            if (v > 0f && borderArgb == null) {
                                borderArgb = ToolbarUserStore.DEFAULT_BORDER_ARGB
                            }
                        },
                    )
                    NavRow(
                        title = stringResource(R.string.toolbar_button_border_color),
                        subtitle = borderArgb?.let { presetColorName(it) }
                            ?: stringResource(R.string.toolbar_border_none),
                        onClick = { borderColorDialog = true },
                    )
                    NavRow(
                        title = stringResource(R.string.toolbar_pressed_color),
                        subtitle = pressedArgb?.let { presetColorName(it) }
                            ?: stringResource(R.string.toolbar_pressed_default),
                        onClick = { pressedColorDialog = true },
                    )
                }
            },
            actions = listOf(
                SettingsDialogAction(
                    text = stringResource(R.string.toolbar_done),
                    onClick = { appearanceDialog = false },
                ),
            ),
        )
    }
    if (colorDialog) {
        ToolbarColorDialog(
            selected = backgroundArgb,
            onSelect = { backgroundArgb = it },
            onDismiss = { colorDialog = false },
        )
    }
    if (borderColorDialog) {
        ToolbarColorDialog(
            selected = borderArgb,
            includeFollow = false,
            onSelect = { borderArgb = it },
            onDismiss = { borderColorDialog = false },
        )
    }
    if (pressedColorDialog) {
        ToolbarColorDialog(
            selected = pressedArgb,
            onSelect = { pressedArgb = it },
            onDismiss = { pressedColorDialog = false },
        )
    }
    val slot = actionSlot
    if (slot != null) {
        val current = bindings[slot]
        SettingsDialog(
            onDismissRequest = { actionSlot = null },
            title = stringResource(R.string.toolbar_pick_action, customSlotLabel(slot)),
            body = {
                Column {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                bindings = bindings - slot
                                actionSlot = null
                            }
                            .padding(vertical = 10.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.toolbar_unspecified),
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f),
                        )
                        if (current == null) {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = null,
                            )
                        }
                    }
                    WhitelistAction.entries.forEach { action ->
                        val voiceBlocked = action == WhitelistAction.VOICE_INPUT &&
                            slot != CustomButtonSlot.LONG_PRESS
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(
                                    if (voiceBlocked) Modifier.alpha(0.5f)
                                    else Modifier.clickable {
                                        bindings = bindings +
                                            (slot to ToolbarActionBinding(action, null))
                                        actionSlot = null
                                    },
                                )
                                .padding(vertical = 10.dp),
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = whitelistActionLabel(action),
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                                if (voiceBlocked) {
                                    Text(
                                        text = stringResource(R.string.toolbar_voice_long_only),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = prismColors.secondaryLabel,
                                    )
                                }
                            }
                            if (current?.action == action) {
                                Icon(
                                    imageVector = Icons.Filled.Check,
                                    contentDescription = null,
                                )
                            }
                        }
                    }
                }
            },
            actions = listOf(
                SettingsDialogAction(
                    text = stringResource(R.string.cancel),
                    onClick = { actionSlot = null },
                ),
            ),
        )
    }
    if (confirmDelete && existing != null) {
        SettingsDialog(
            onDismissRequest = { confirmDelete = false },
            title = stringResource(R.string.toolbar_delete_custom_title),
            description = stringResource(R.string.toolbar_delete_custom_note),
            actions = listOf(
                SettingsDialogAction(
                    text = stringResource(R.string.cancel),
                    onClick = { confirmDelete = false },
                ),
                SettingsDialogAction(
                    text = stringResource(R.string.toolbar_delete),
                    color = MaterialTheme.colorScheme.error,
                    onClick = {
                        confirmDelete = false
                        onDelete(existing)
                    },
                ),
            ),
        )
    }
}

@Composable
private fun ToolbarFormHeading(title: String) {
    Text(
        text = title,
        style = prismType.footnote,
        fontWeight = FontWeight.SemiBold,
        color = prismColors.secondaryLabel,
        modifier = Modifier.padding(top = 16.dp, bottom = 8.dp),
    )
}

/** 新建／编辑自定义工具栏对话框：栏名＋栏背景＋（既有栏）按钮编辑入口。 */
@Composable
private fun ToolbarToolbarFormDialog(
    existing: ToolbarCustomConfig?,
    customButtons: Map<String, ToolbarCustomButton>,
    imageDir: File,
    skinId: String,
    data: ToolbarUserData,
    onSave: (ToolbarCustomConfig, Boolean) -> Unit,
    onEditButtons: (String) -> Unit,
    onDelete: (ToolbarCustomConfig) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // 回调内不可用 stringResource，提前在组合阶段解析（P3-30）。
    val msgToolbarNameEmpty = stringResource(R.string.toolbar_name_empty)
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var background by remember {
        mutableStateOf<ToolbarBackground>(
            existing?.background ?: ToolbarBackground.Transparent,
        )
    }
    var errorText by remember { mutableStateOf<String?>(null) }
    var backgroundDialog by remember { mutableStateOf(false) }
    var colorDialog by remember { mutableStateOf(false) }
    var imageError by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    val imagePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        imageError = false
        scope.launch {
            val imported = withContext(Dispatchers.IO) {
                importToolbarImage(context, imageDir, uri)
            }
            if (imported != null) {
                // Keep the previous image until the form is committed. The
                // imported image is draft state and cancelling must leave the
                // saved background usable.
                background = ToolbarBackground.Image(imported)
            } else {
                imageError = true
            }
        }
    }

    SettingsDialog(
        onDismissRequest = onDismiss,
        title = if (existing == null) {
            stringResource(R.string.toolbar_new_toolbar)
        } else {
            stringResource(R.string.toolbar_edit_named, existing.name)
        },
        body = {
            Column {
                ToolbarFormHeading(stringResource(R.string.toolbar_form_details))
                PrismTextField(
                    shape = MaterialTheme.shapes.medium,
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(text = stringResource(R.string.toolbar_toolbar_name)) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                )
                NavRow(
                    title = stringResource(R.string.toolbar_toolbar_background),
                    subtitle = toolbarBackgroundSummary(background),
                    onClick = { backgroundDialog = true },
                )
                if (existing != null) {
                    ScreenComponent.GroupDivider()
                    ToolbarFormHeading(stringResource(R.string.toolbar_form_contents))
                    NavRow(
                        title = stringResource(R.string.toolbar_edit_buttons),
                        subtitle = stringResource(
                            R.string.toolbar_button_count,
                            ToolbarUserStore.listRowCount(
                                skinId,
                                data,
                                null,
                                existing,
                                existing.id == data.skins[skinId]?.activeToolbarId,
                            ),
                        ),
                        onClick = { onEditButtons(existing.id) },
                    )
                }
                if (imageError) {
                    Text(
                        text = stringResource(R.string.toolbar_image_error),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(start = 4.dp),
                    )
                }
                if (errorText != null) {
                    Text(
                        text = errorText!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(start = 4.dp, top = 4.dp),
                    )
                }
                if (existing != null) {
                    Spacer(Modifier.height(8.dp))
                    PrismWideButton(
                        text = stringResource(R.string.toolbar_delete),
                        onClick = { confirmDelete = true },
                        primary = false,
                        contentColor = MaterialTheme.colorScheme.error,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        actions = listOf(
            SettingsDialogAction(
                text = stringResource(R.string.cancel),
                onClick = onDismiss,
            ),
            SettingsDialogAction(
                text = stringResource(R.string.toolbar_save),
                onClick = {
                    if (name.isBlank()) {
                        errorText = msgToolbarNameEmpty
                    } else {
                        errorText = null
                        val config = ToolbarCustomConfig(
                            id = existing?.id ?: ToolbarUserStore.newCustomToolbarId(),
                            name = name.trim(),
                            buttons = existing?.buttons ?: emptyList(),
                            background = background,
                            // Editing the toolbar name/background must preserve
                            // per-button icon overrides already stored on it.
                            iconOverrides = existing?.iconOverrides.orEmpty(),
                        )
                        val problems = ToolbarUserStore.validateCustomToolbar(config, customButtons)
                        if (problems.isEmpty()) {
                            onSave(config, existing == null)
                        } else {
                            errorText = problems.joinToString("；")
                        }
                    }
                },
            ),
        ),
    )
    if (backgroundDialog) {
        SettingsDialog(
            onDismissRequest = { backgroundDialog = false },
            title = stringResource(R.string.toolbar_toolbar_background),
            body = {
                Column {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                backgroundDialog = false
                                colorDialog = true
                            }
                            .padding(vertical = 10.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.toolbar_bg_color),
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f),
                        )
                        if (background is ToolbarBackground.Color) {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = null,
                            )
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                background = ToolbarBackground.Transparent
                                backgroundDialog = false
                            }
                            .padding(vertical = 10.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.toolbar_bg_transparent),
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f),
                        )
                        if (background is ToolbarBackground.Transparent) {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = null,
                            )
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                backgroundDialog = false
                                imagePicker.launch(arrayOf("image/*"))
                            }
                            .padding(vertical = 10.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.toolbar_bg_image),
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f),
                        )
                        if (background is ToolbarBackground.Image) {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = null,
                            )
                        }
                    }
                }
            },
            actions = listOf(
                SettingsDialogAction(
                    text = stringResource(R.string.cancel),
                    onClick = { backgroundDialog = false },
                ),
            ),
        )
    }
    if (colorDialog) {
        ToolbarColorDialog(
            selected = (background as? ToolbarBackground.Color)?.argb,
            includeFollow = false,
            onSelect = { argb ->
                if (argb != null) background = ToolbarBackground.Color(argb)
            },
            onDismiss = { colorDialog = false },
        )
    }
    if (confirmDelete && existing != null) {
        SettingsDialog(
            onDismissRequest = { confirmDelete = false },
            title = stringResource(R.string.toolbar_delete_toolbar_title),
            description = stringResource(R.string.toolbar_delete_toolbar_note),
            actions = listOf(
                SettingsDialogAction(
                    text = stringResource(R.string.cancel),
                    onClick = { confirmDelete = false },
                ),
                SettingsDialogAction(
                    text = stringResource(R.string.toolbar_delete),
                    color = MaterialTheme.colorScheme.error,
                    onClick = {
                        confirmDelete = false
                        onDelete(existing)
                    },
                ),
            ),
        )
    }
}
