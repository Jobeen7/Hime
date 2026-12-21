// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.activity.ComponentActivity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.jobeen.hime.R
import com.jobeen.hime.data.database.PhraseVariable
import com.jobeen.hime.data.manager.PhraseManager
import com.jobeen.hime.ui.theme.prism.PrismGlassMenu
import com.jobeen.hime.ui.theme.prism.PrismGlassMenuItem
import com.jobeen.hime.ui.theme.prism.PrismMoreButton
import com.jobeen.hime.ui.theme.prism.PrismRow
import com.jobeen.hime.ui.theme.prism.PrismSwitch
import com.jobeen.hime.ui.theme.prism.prismColors
import com.jobeen.hime.ui.theme.prism.prismType
import com.jobeen.hime.ui.theme.prism.PrismTextField
import com.jobeen.hime.ui.theme.prism.PrismIconButton
import com.jobeen.hime.ui.theme.prism.PrismSmallButton
import com.jobeen.hime.ui.theme.prism.PrismWideButton
import kotlinx.coroutines.launch

/**
 * 常用语管理页（WO52 6.1，设置一级入口 `phrase`，标题“常用语”）：
 * 列表＋编辑页；`phrase?id=` deep link 的落点是本页的编辑态
 * （id 由 [PhraseActivity] 经 [initialPhraseId] 传入，路由本身由
 * 第 5 组 4.2 接，本组只做到“详情页可按 id 打开”）。
 *
 * 411dp 排布：行标题＋副标题（标题＋一行说明＋右侧 Switch 的家规；
 * 开关行与列表行均为单行标题＋省略副标题，无横向溢出）。
 */
@Composable
fun PhraseSettingsScreen(
    onBack: () -> Unit,
    initialPhraseId: Long = -1L,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var phrases by remember { mutableStateOf<List<PhraseManager.Phrase>>(emptyList()) }
    var query by remember { mutableStateOf("") }
    var shortcutEnabled by remember { mutableStateOf(PhraseManager.isShortcutEnabled(context)) }
    var autoSortEnabled by remember { mutableStateOf(PhraseManager.isAutoSortEnabled(context)) }
    var refreshTick by remember { mutableStateOf(0) }
    // G3-P2-1：编辑中短语（Phrase，非 Bundle 类型）进 ViewModel；
    // creating 是 Boolean，改 rememberSaveable。路子同 N-P2-1。
    val activity = context as? ComponentActivity
    val phraseVm = remember(activity) {
        activity?.let { ViewModelProvider(it)[PhraseSettingsViewModel::class.java] }
            ?: PhraseSettingsViewModel()
    }
    var editing by phraseVm.editingState
    var creating by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<PhraseManager.Phrase?>(null) }
    var favOnly by remember { mutableStateOf(false) }
    var selectedCategory by remember { mutableStateOf<String?>(null) }
    var menuPhrase by remember { mutableStateOf<PhraseManager.Phrase?>(null) }
    var menuAnchor by remember { mutableStateOf<Pair<DpOffset, Dp>?>(null) }
    val pinnedLabel = stringResource(R.string.clipboard_pin)

    // L-37：删内层 scope.launch，reload 改 suspend 直挂 LaunchedEffect。
    // DB 调用本身已在 PhraseManager.db() 内切 Dispatchers.IO。
    var allCategories by remember { mutableStateOf<List<String>>(emptyList()) }
    suspend fun reload() {
        phrases = if (query.isBlank()) PhraseManager.getAll(context)
        else PhraseManager.search(context, query.trim())
        // 分类 chip 由全量派生，搜索后已选分类不消失。
        allCategories = PhraseManager.getAll(context)
            .map { it.category.trim() }.filter { it.isNotEmpty() }.distinct()
        if (selectedCategory != null && selectedCategory !in allCategories) {
            selectedCategory = null
        }
    }

    LaunchedEffect(refreshTick, query) { reload() }
    // deep link 落点：带 id 进页即打开该条的编辑页；id 查不到时留在列表。
    LaunchedEffect(initialPhraseId) {
        if (initialPhraseId > 0) {
            PhraseManager.getById(context, initialPhraseId)?.let { editing = it }
        }
    }

    if (editing != null || creating) {
        PhraseEditPage(
            phrase = editing,
            onBack = { editing = null; creating = false; refreshTick++ },
            onSaved = { editing = null; creating = false; refreshTick++ },
            onDeleted = { editing = null; creating = false; refreshTick++ },
        )
        return
    }

    SettingsPageScaffold(
        title = stringResource(R.string.phrase_title),
        onBack = onBack,
        overlay = {
            val target = menuPhrase
            PrismGlassMenu(
                expanded = target != null,
                onDismiss = { menuPhrase = null },
                anchor = menuAnchor?.first,
                anchorTopY = menuAnchor?.second,
                items = listOf(
                    PrismGlassMenuItem(
                        stringResource(if (target?.pinned == true) R.string.clipboard_unpin else R.string.clipboard_pin),
                    ) {
                        menuPhrase = null
                        if (target != null) {
                            scope.launch {
                                PhraseManager.setPinned(context, target.id, !target.pinned)
                                refreshTick++
                            }
                        }
                    },
                    PrismGlassMenuItem(stringResource(R.string.phrase_edit_title)) {
                        menuPhrase = null
                        if (target != null) editing = target
                    },
                    PrismGlassMenuItem(stringResource(R.string.phrase_delete)) {
                        menuPhrase = null
                        if (target != null) confirmDelete = target
                    },
                ),
            )
            // 外部皮肤式右下角「＋ 新增」按钮。
            Row(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 20.dp, bottom = 112.dp)
                    .height(52.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(MaterialTheme.colorScheme.primary)
                    .clickable { creating = true }
                    .padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Filled.Add,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.phrase_add),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onPrimary,
                )
            }
        },
    ) {
        // Hime 既有：输入码快捷开关与自动排序（外部皮肤无对应项）。放在页首，
        // 让搜索框／筛选标签／卡片列表保持外部皮肤式的连续排布，右下 FAB 不压控件。
        ScreenComponent.GroupCard {
            val shortcutTitle = stringResource(R.string.phrase_shortcut_title)
            val onShortcutChange: (Boolean) -> Unit = {
                shortcutEnabled = it
                PhraseManager.setShortcutEnabled(context, it)
            }
            PrismRow(
                horizontalPadding = 0.dp,
                title = shortcutTitle,
                modifier = Modifier.rowAnchor(shortcutTitle),
                onClick = { onShortcutChange(!shortcutEnabled) },
                showChevron = false,
                trailing = {
                    PrismSwitch(checked = shortcutEnabled, onCheckedChange = onShortcutChange)
                },
            )
            ScreenComponent.GroupDivider()
            val autoSortTitle = stringResource(R.string.phrase_auto_sort_title)
            val onAutoSortChange: (Boolean) -> Unit = {
                autoSortEnabled = it
                PhraseManager.setAutoSortEnabled(context, it)
                refreshTick++
            }
            PrismRow(
                horizontalPadding = 0.dp,
                title = autoSortTitle,
                modifier = Modifier.rowAnchor(autoSortTitle),
                onClick = { onAutoSortChange(!autoSortEnabled) },
                showChevron = false,
                trailing = {
                    PrismSwitch(checked = autoSortEnabled, onCheckedChange = onAutoSortChange)
                },
            )
        }
        Spacer(Modifier.height(12.dp))
        PrismTextField(
            value = query,
            onValueChange = { query = it },
            singleLine = true,
            placeholder = { Text(stringResource(R.string.phrase_search_hint)) },
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(12.dp))
        val categories = allCategories
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            HcFilterChip(
                label = stringResource(R.string.clipboard_pin),
                selected = favOnly,
                star = true,
                onClick = { favOnly = !favOnly },
            )
            categories.forEach { category ->
                HcFilterChip(
                    label = category,
                    selected = selectedCategory == category,
                    star = false,
                    onClick = {
                        selectedCategory = if (selectedCategory == category) null else category
                    },
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        val visible = phrases.filter { p ->
            (!favOnly || p.pinned) &&
                (selectedCategory == null || p.category.trim() == selectedCategory)
        }
        if (visible.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 48.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(
                        if (phrases.isEmpty() && query.isBlank() && !favOnly &&
                            selectedCategory == null
                        ) {
                            R.string.phrase_empty
                        } else {
                            R.string.phrase_no_match
                        },
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = prismColors.secondaryLabel,
                )
            }
        } else {
            visible.forEachIndexed { index, phrase ->
                PhraseCard(
                    phrase = phrase,
                    pinnedLabel = pinnedLabel,
                    onClick = { editing = phrase },
                    onLongClick = {
                        scope.launch {
                            PhraseManager.setPinned(context, phrase.id, !phrase.pinned)
                            refreshTick++
                        }
                    },
                    onMore = { anchor, top ->
                        menuAnchor = anchor to top
                        menuPhrase = phrase
                    },
                )
                if (index < visible.lastIndex) Spacer(Modifier.height(10.dp))
            }
        }
        // 尾部留白：滚到底时最后一张卡片能露出右下 FAB 之上。
        Spacer(Modifier.height(88.dp))
    }

    val toDelete = confirmDelete
    if (toDelete != null) {
        SettingsConfirmDialog(
            onDismissRequest = { confirmDelete = null },
            title = stringResource(R.string.phrase_delete),
            text = stringResource(R.string.phrase_delete_confirm, toDelete.label),
            confirmText = stringResource(R.string.phrase_delete),
            onConfirm = {
                confirmDelete = null
                scope.launch {
                    PhraseManager.delete(context, toDelete.id)
                    refreshTick++
                }
            },
            dismissText = stringResource(R.string.phrase_cancel),
            confirmColor = MaterialTheme.colorScheme.error,
        )
    }
}

/**
 * 常用语页的状态持有者（G3-P2-1）：编辑中短语（Phrase，非 Bundle
 * 类型）活在 ViewModel 里，旋转不丢；返回／保存／删除时调用方显式
 * 置 null（屏内既有 onBack／onSaved／onDeleted 口径不变）。
 */
internal class PhraseSettingsViewModel : ViewModel() {
    val editingState = mutableStateOf<PhraseManager.Phrase?>(null)
}

/** 常用语编辑页（新建／编辑同一张表）：内容、标签、输入码、分类、标签、变量。 */
@Composable
private fun PhraseEditPage(
    phrase: PhraseManager.Phrase?,
    onBack: () -> Unit,
    onSaved: () -> Unit,
    onDeleted: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // G3-P2-1：编辑草稿字段是 String，改 rememberSaveable（键取短语 id，
    // 换条编辑时重取初值；新建时 id 为 -1）。
    val editKey = phrase?.id ?: -1L
    var text by rememberSaveable(editKey) { mutableStateOf(phrase?.text.orEmpty()) }
    var label by rememberSaveable(editKey) { mutableStateOf(phrase?.label.orEmpty()) }
    var shortcut by rememberSaveable(editKey) { mutableStateOf(phrase?.shortcut.orEmpty()) }
    var category by rememberSaveable(editKey) { mutableStateOf(phrase?.category.orEmpty()) }
    var tags by rememberSaveable(editKey) { mutableStateOf(phrase?.tags.orEmpty()) }
    val variables = rememberSaveable(
        editKey,
        saver = androidx.compose.runtime.saveable.listSaver(
            save = { list: androidx.compose.runtime.snapshots.SnapshotStateList<VariableDraft> ->
                list.map { listOf(it.key, it.value, it.isSecure.toString()) }
            },
            restore = { saved ->
                mutableStateListOf<VariableDraft>().also { list ->
                    saved.forEach { triple ->
                        list.add(
                            VariableDraft(
                                triple.getOrElse(0) { "" },
                                triple.getOrElse(1) { "" },
                                triple.getOrElse(2) { "false" }.toBoolean(),
                            ),
                        )
                    }
                }
            },
        ),
    ) {
        mutableStateListOf<VariableDraft>().also { list ->
            phrase?.variables?.forEach { list.add(VariableDraft(it.key, it.value, it.isSecure)) }
        }
    }
    var shortcutError by remember { mutableStateOf<Int?>(null) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    var saving by remember { mutableStateOf(false) }
    fun save() {
        if (saving) return
        val error = PhraseManager.validateShortcut(shortcut.trim().lowercase())
        shortcutError = error
        if (error != null) return
        saving = true
        scope.launch {
            val vars = variables.filter { it.key.isNotBlank() }
                .map { PhraseVariable(it.key.trim(), it.value, it.isSecure) }
            val ok = runCatching {
                if (phrase == null) {
                    PhraseManager.insert(
                        context, text, label,
                        shortcut = shortcut.trim().lowercase(),
                        category = category, tags = tags, variables = vars,
                    ) > 0
                } else {
                    PhraseManager.update(
                        context,
                        phrase.copy(
                            text = text, label = label,
                            shortcut = shortcut.trim().lowercase(),
                            category = category, tags = tags, variables = vars,
                        ),
                    )
                }
            }.getOrDefault(false)
            saving = false
            if (ok) {
                onSaved()
            } else {
                android.widget.Toast.makeText(
                    context, R.string.ai_instruction_save_failed,
                    android.widget.Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    SettingsPageScaffold(
        title = stringResource(
            if (phrase == null) R.string.phrase_add_title else R.string.phrase_edit_title,
        ),
        onBack = onBack,
    ) {
        ScreenComponent.SettingsGroup(title = stringResource(R.string.phrase_text_hint)) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                PrismTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text(stringResource(R.string.phrase_text_hint)) },
                    placeholder = { Text(stringResource(R.string.phrase_input_hint)) },
                    minLines = 4,
                    modifier = Modifier.fillMaxWidth(),
                )
                PrismTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text(stringResource(R.string.phrase_label_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        ScreenComponent.SettingsGroup(title = stringResource(R.string.phrase_shortcut_title)) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                PrismTextField(
                    value = shortcut,
                    onValueChange = {
                        shortcut = it.lowercase()
                        shortcutError = null
                    },
                    label = { Text(stringResource(R.string.phrase_shortcut_label)) },
                    placeholder = { Text(stringResource(R.string.phrase_shortcut_hint)) },
                    singleLine = true,
                    isError = shortcutError != null,
                    supportingText = shortcutError?.let { { Text(stringResource(it)) } },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Ascii,
                        imeAction = ImeAction.Done,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                PrismTextField(
                    value = category,
                    onValueChange = { category = it },
                    label = { Text(stringResource(R.string.phrase_category_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                PrismTextField(
                    value = tags,
                    onValueChange = { tags = it },
                    label = { Text(stringResource(R.string.phrase_tags_label)) },
                    placeholder = { Text(stringResource(R.string.phrase_tags_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        ScreenComponent.SettingsGroup(title = stringResource(R.string.phrase_variables_label)) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.phrase_variables_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = prismColors.secondaryLabel,
                )
                variables.forEachIndexed { index, draft ->
                    VariableRow(
                        draft = draft,
                        onRemove = { variables.removeAt(index) },
                    )
                    if (index < variables.lastIndex) ScreenComponent.GroupDivider()
                }
                PrismSmallButton(
                    text = stringResource(R.string.phrase_add),
                    leadingIcon = Icons.Filled.Add,
                    onClick = { variables.add(VariableDraft("", "", false)) },
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        PrismWideButton(
            text = stringResource(R.string.phrase_save),
            onClick = { save() },
            enabled = text.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
        )
        if (phrase != null) {
            Spacer(Modifier.height(12.dp))
            PrismWideButton(
                text = stringResource(R.string.phrase_delete),
                onClick = { showDeleteConfirm = true },
                primary = false,
                contentColor = MaterialTheme.colorScheme.error,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Spacer(Modifier.height(16.dp))
    }

    if (showDeleteConfirm && phrase != null) {
        SettingsConfirmDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = stringResource(R.string.phrase_delete),
            text = stringResource(R.string.phrase_delete_confirm, phrase.label),
            confirmText = stringResource(R.string.phrase_delete),
            onConfirm = {
                showDeleteConfirm = false
                scope.launch {
                    PhraseManager.delete(context, phrase.id)
                    onDeleted()
                }
            },
            dismissText = stringResource(R.string.phrase_cancel),
            confirmColor = MaterialTheme.colorScheme.error,
        )
    }
}

private class VariableDraft(
    key: String,
    value: String,
    isSecure: Boolean,
) {
    var key by mutableStateOf(key)
    var value by mutableStateOf(value)
    var isSecure by mutableStateOf(isSecure)
}

@Composable
private fun VariableRow(
    draft: VariableDraft,
    onRemove: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PrismTextField(
            value = draft.key,
            onValueChange = { draft.key = it },
            label = { Text("key") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        PrismTextField(
            value = draft.value,
            onValueChange = { draft.value = it },
            label = { Text("value") },
            singleLine = true,
            // 安全：isSecure 变量按其定义掩码显示，不在编辑页明文暴露。
            visualTransformation = if (draft.isSecure) {
                PasswordVisualTransformation()
            } else {
                VisualTransformation.None
            },
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PrismRow(
                title = stringResource(R.string.sensitive_label),
                onClick = { draft.isSecure = !draft.isSecure },
                horizontalPadding = 0.dp,
                showChevron = false,
                modifier = Modifier.weight(1f),
                trailing = {
                    PrismSwitch(checked = draft.isSecure, onCheckedChange = { draft.isSecure = it })
                },
            )
            PrismIconButton(
                icon = Icons.Filled.Delete,
                contentDescription = stringResource(R.string.phrase_delete),
                onClick = onRemove,
            )
        }
    }
}


/** 外部皮肤式筛选 chip（⭐收藏 / 分类）：描边药丸，选中时强调色底。 */
/** 常用语卡片：内容＋标签徽标＋⋮（点按编辑、长按置顶/取消置顶）。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PhraseCard(
    phrase: PhraseManager.Phrase,
    pinnedLabel: String,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onMore: (DpOffset, Dp) -> Unit,
) {
    val density = LocalDensity.current
    var coords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    HcCard(
        modifier = Modifier
            .fillMaxWidth()
            .onGloballyPositioned { coords = it }
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = phrase.text,
                    style = prismType.callout,
                    color = prismColors.label,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                val badges = buildList {
                    if (phrase.pinned) add(pinnedLabel)
                    if (phrase.category.isNotBlank()) add(phrase.category.trim())
                    if (phrase.shortcut.isNotBlank()) add(phrase.shortcut)
                    phrase.tags.split(',', '，', ' ')
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                        .forEach { add(it) }
                }
                if (badges.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        badges.take(4).forEach { badge ->
                            Text(
                                text = badge,
                                style = prismType.footnote,
                                color = prismColors.secondaryLabel,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(prismColors.fill)
                                    .padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
            PrismMoreButton(
                contentDescription = stringResource(R.string.more),
                onClick = {
                    val c = coords
                    if (c != null) {
                        with(density) {
                            val right = c.positionInRoot().x.toDp() + c.size.width.toDp()
                            val bottom = c.positionInRoot().y.toDp() + c.size.height.toDp()
                            val top = c.positionInRoot().y.toDp()
                            onMore(DpOffset(right, bottom), top)
                        }
                    }
                },
            )
        }
    }
}
