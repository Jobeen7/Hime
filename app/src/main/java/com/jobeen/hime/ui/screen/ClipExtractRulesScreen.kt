// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.jobeen.hime.R
import com.jobeen.hime.data.clipboard.sync.ClipExtractEngine
import com.jobeen.hime.data.clipboard.sync.ClipExtractPrefs
import com.jobeen.hime.data.clipboard.sync.ClipExtractRule
import com.jobeen.hime.data.clipboard.sync.ClipExtractRulesJson
import com.jobeen.hime.ui.screen.ScreenComponent.NavRow
import com.jobeen.hime.ui.screen.ScreenComponent.SettingsGroup
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * G02 F13 自定义提取规则管理页（新建页）。
 *
 * - 列表：每条规则一行 NavRow（规则名 + 正则原文等宽字体副标题 +
 *   行尾删除按钮）；点行进编辑对话框；空态行写清内置规则始终可用。
 * - 新增/编辑对话框：名称 + 正则两行文本输入，失焦校验
 *   Regex(pattern)，非法框下给具体错误；底部取消／删除（仅编辑时）
 *   ／保存；编辑时另有“用当前剪贴板文本试提取”预览行。
 * - 删除二次确认：确认按钮写动词“删除规则”。
 * - 导入/导出：顶栏动作，JSON 文件往返（与偏好同一格式）。
 * - 读写只调现成 ClipExtractPrefs.loadRules/saveRules；满额
 *   （MAX_RULES）时“新增”置灰 + 锁定原因行。
 */
@Composable
fun ClipExtractRulesScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var rules by remember { mutableStateOf(ClipExtractPrefs.loadRules(context)) }
    var message by remember { mutableStateOf<String?>(null) }
    // 编辑态：null = 对话框关闭；index -1 = 新建，否则编辑 rules[index]。
    var editing by remember { mutableStateOf<Pair<Int, ClipExtractRule>?>(null) }
    var deleteIndex by remember { mutableIntStateOf(-1) }

    // 回调里只用组合期取好的文案/格式串，不调 context.getString
    // （与 ClipboardScreen 的 rulesMessage 同模式）。
    val importOkFormat = stringResource(R.string.clip_extract_rules_import_ok)
    val importPartialFormat = stringResource(R.string.clip_extract_rules_import_partial)
    val importBadText = stringResource(R.string.clip_extract_rules_import_bad)
    val importNoneText = stringResource(R.string.clip_extract_rules_import_none)
    val importNoValidText = stringResource(R.string.clip_extract_rules_import_no_valid)
    val exportOkFormat = stringResource(R.string.clip_extract_rules_export_ok)
    val exportBadText = stringResource(R.string.clip_extract_rules_export_bad)
    val rulesFullFormat = stringResource(R.string.clip_extract_rules_full)

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch(Dispatchers.IO) {
            val text = runCatching {
                context.contentResolver.openInputStream(uri)
                    ?.bufferedReader().use { it?.readText() }
            }.getOrNull()
            val decoded = text?.let { ClipExtractRulesJson.decode(it) }
            withContext(Dispatchers.Main) {
                if (decoded == null) {
                    message = importBadText
                    return@withContext
                }
                val valid = decoded.filter { it.compiled() != null }
                if (valid.isEmpty()) {
                    message = importNoValidText
                    return@withContext
                }
                val existingNames = rules.map { it.name }.toSet()
                val fresh = valid.filter { it.name !in existingNames }
                val merged = (rules + fresh).take(ClipExtractEngine.MAX_RULES)
                val added = merged.size - rules.size
                if (added <= 0) {
                    message = importNoneText
                    return@withContext
                }
                // 跳过数 = 文件里全部未导入的条数（无效正则＋同名＋超上限），
                // 不只算无效正则，否则超上限丢的条数会被瞒报。
                val skipped = decoded.size - added
                ClipExtractPrefs.saveRules(context, merged)
                rules = merged
                message = if (skipped > 0) {
                    String.format(importPartialFormat, added, skipped)
                } else {
                    String.format(importOkFormat, added)
                }
            }
        }
    }
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch(Dispatchers.IO) {
            val json = ClipExtractRulesJson.encode(rules)
            val count = rules.size
            val ok = runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(json.toByteArray(Charsets.UTF_8))
                } ?: throw IllegalStateException("open failed")
            }.isSuccess
            withContext(Dispatchers.Main) {
                message = if (ok) String.format(exportOkFormat, count) else exportBadText
            }
        }
    }

    SettingsPageScaffold(
        title = stringResource(R.string.clip_extract_rules_title),
        onBack = onBack,
        actions = {
            TextButton(
                enabled = rules.size < ClipExtractEngine.MAX_RULES,
                onClick = { editing = -1 to ClipExtractRule("", "") },
            ) {
                Text(stringResource(R.string.clip_extract_rules_add))
            }
            TextButton(onClick = { importLauncher.launch(arrayOf("application/json")) }) {
                Text(stringResource(R.string.clip_extract_rules_import))
            }
            TextButton(
                enabled = rules.isNotEmpty(),
                onClick = {
                    val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
                    exportLauncher.launch("hime-clip-extract-rules-$stamp.json")
                },
            ) {
                Text(stringResource(R.string.clip_extract_rules_export))
            }
        },
    ) {
        SettingsGroup(title = stringResource(R.string.clipboard_rules)) {
            if (rules.isEmpty()) {
                Text(
                    text = stringResource(R.string.clip_extract_rules_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            rules.forEachIndexed { index, rule ->
                NavRow(
                    title = rule.name,
                    subtitle = rule.pattern,
                    subtitleFontFamily = FontFamily.Monospace,
                    onClick = { editing = index to rule },
                    trailing = {
                        IconButton(onClick = { deleteIndex = index }) {
                            Icon(
                                imageVector = Icons.Filled.Delete,
                                contentDescription = stringResource(
                                    R.string.clip_extract_rules_delete,
                                ),
                                tint = MaterialTheme.colorScheme.error,
                            )
                        }
                    },
                )
            }
            if (rules.size >= ClipExtractEngine.MAX_RULES) {
                Text(
                    text = String.format(rulesFullFormat, ClipExtractEngine.MAX_RULES),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            if (message != null) {
                Text(
                    text = message!!,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    val edit = editing
    if (edit != null) {
        RuleEditDialog(
            initial = edit.second,
            isNew = edit.first < 0,
            onDismiss = { editing = null },
            onDelete = if (edit.first < 0) null else {
                { deleteIndex = edit.first; editing = null }
            },
            onSave = { saved ->
                val next = if (edit.first < 0) {
                    rules + saved
                } else {
                    rules.toMutableList().apply { set(edit.first, saved) }
                }
                ClipExtractPrefs.saveRules(context, next)
                rules = ClipExtractPrefs.loadRules(context)
                editing = null
            },
        )
    }

    if (deleteIndex >= 0) {
        // 目标行已被别处删掉时（正常流程走不到）复位，不在组合期写状态。
        LaunchedEffect(deleteIndex, rules) {
            if (rules.getOrNull(deleteIndex) == null) deleteIndex = -1
        }
        val target = rules.getOrNull(deleteIndex)
        if (target != null) {
            SettingsDialog(
                onDismissRequest = { deleteIndex = -1 },
                title = stringResource(R.string.clip_extract_rules_delete),
                body = {
                    Text(
                        text = stringResource(
                            R.string.clip_extract_rules_delete_confirm,
                            target.name,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                actions = listOf(
                    SettingsDialogAction(
                        text = stringResource(R.string.cancel),
                        onClick = { deleteIndex = -1 },
                    ),
                    SettingsDialogAction(
                        text = stringResource(R.string.clip_extract_rules_delete),
                        onClick = {
                            val next = rules.toMutableList().apply { removeAt(deleteIndex) }
                            ClipExtractPrefs.saveRules(context, next)
                            rules = next
                            deleteIndex = -1
                        },
                        color = MaterialTheme.colorScheme.error,
                    ),
                ),
            )
        }
    }
}

/**
 * G02：新增/编辑规则对话框。两行文本输入（标签在框上），失焦校验；
 * 非法时框下给具体错误，保存时再校验一次（未失焦直接点保存也拦得住）。
 * 编辑时底部另有删除按钮（点后走删除二次确认）；预览行用当前剪贴板
 * 文本对草稿正则试提取（剪贴板为空时只给说明，不报错）。
 */
@Composable
private fun RuleEditDialog(
    initial: ClipExtractRule,
    isNew: Boolean,
    onDismiss: () -> Unit,
    onDelete: (() -> Unit)?,
    onSave: (ClipExtractRule) -> Unit,
) {
    val context = LocalContext.current
    var name by remember(initial) { mutableStateOf(initial.name) }
    var pattern by remember(initial) { mutableStateOf(initial.pattern) }
    var nameError by remember { mutableStateOf<String?>(null) }
    var patternError by remember { mutableStateOf<String?>(null) }

    val nameRequiredText = stringResource(R.string.clip_extract_rules_name_required)
    val patternRequiredText = stringResource(R.string.clip_extract_rules_pattern_required)
    val patternTooLongText = stringResource(
        R.string.clip_extract_rules_pattern_too_long,
        ClipExtractEngine.MAX_PATTERN_CHARS,
    )
    val patternInvalidFormat = stringResource(R.string.clip_extract_rules_pattern_invalid)

    fun validateName(): String? {
        val err = if (name.isBlank()) nameRequiredText else null
        nameError = err
        return err
    }

    fun validatePattern(): String? {
        val err = when {
            pattern.isBlank() -> patternRequiredText
            pattern.length > ClipExtractEngine.MAX_PATTERN_CHARS -> patternTooLongText
            else -> runCatching { Regex(pattern) }.exceptionOrNull()?.let {
                String.format(
                    patternInvalidFormat,
                    it.message ?: it.javaClass.simpleName,
                )
            }
        }
        patternError = err
        return err
    }

    // 试提取预览：对话框打开时读一次当前剪贴板文本（前台读，不弹权限）。
    var clipboardText by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        clipboardText = runCatching {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE)
                as? android.content.ClipboardManager
            cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()
                ?.takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    SettingsDialog(
        onDismissRequest = onDismiss,
        title = stringResource(
            if (isNew) R.string.clip_extract_rules_new else R.string.clip_extract_rules_edit,
        ),
        body = {
            Column(modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; nameError = null },
                    label = { Text(stringResource(R.string.clip_extract_rules_name)) },
                    isError = nameError != null,
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { if (!it.hasFocus) validateName() },
                )
                if (nameError != null) {
                    Text(
                        text = nameError!!,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = pattern,
                    onValueChange = { pattern = it; patternError = null },
                    label = { Text(stringResource(R.string.clip_extract_rules_pattern)) },
                    isError = patternError != null,
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { if (!it.hasFocus) validatePattern() },
                )
                if (patternError != null) {
                    Text(
                        text = patternError!!,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.clip_extract_rules_preview_title),
                    style = MaterialTheme.typography.bodyMedium,
                )
                val previewText = clipboardText
                val hits: List<String>? = if (previewText == null) {
                    null
                } else {
                    runCatching { Regex(pattern) }.getOrNull()
                        ?.findAll(previewText)
                        ?.map { it.value }
                        ?.filter { it.isNotEmpty() }
                        ?.distinct()
                        ?.take(3)
                        ?.toList()
                }
                Text(
                    text = when {
                        previewText == null ->
                            stringResource(R.string.clip_extract_rules_preview_empty)
                        hits.isNullOrEmpty() ->
                            stringResource(R.string.clip_extract_rules_preview_none)
                        else -> stringResource(
                            R.string.clip_extract_rules_preview_hits,
                            hits.joinToString("、"),
                        )
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        actions = buildList {
            add(
                SettingsDialogAction(
                    text = stringResource(R.string.cancel),
                    onClick = onDismiss,
                ),
            )
            if (onDelete != null) {
                add(
                    SettingsDialogAction(
                        text = stringResource(R.string.clip_extract_rules_delete),
                        onClick = onDelete,
                        color = MaterialTheme.colorScheme.error,
                    ),
                )
            }
            add(
                SettingsDialogAction(
                    text = stringResource(R.string.save),
                    onClick = {
                        if (validateName() == null && validatePattern() == null) {
                            onSave(ClipExtractRule(name.trim(), pattern))
                        }
                    },
                ),
            )
        },
    )
}
