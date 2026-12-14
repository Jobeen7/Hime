// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jobeen.hime.R
import com.jobeen.hime.base.util.AppLanguage
import com.jobeen.hime.data.keyboard.theme.FontChoice
import com.jobeen.hime.data.keyboard.theme.FontRole
import com.jobeen.hime.data.keyboard.theme.GlobalFonts
import com.jobeen.hime.data.keyboard.theme.NamedSets
import com.jobeen.hime.ui.theme.prism.PrismTextField
import com.jobeen.hime.skin.font.BundledThemeFonts
import android.text.format.Formatter
import com.jobeen.hime.ui.screen.ScreenComponent.GroupCard
import com.jobeen.hime.ui.screen.ScreenComponent.NavRow
import com.jobeen.hime.ui.screen.ScreenComponent.SettingsGroup
import com.jobeen.hime.ui.screen.ScreenComponent.SingleChoiceDialog
import com.jobeen.hime.ui.screen.SettingsPageScaffold
import com.jobeen.hime.ui.theme.AppAppearanceMode
import com.jobeen.hime.ui.theme.LauncherIcon
import com.jobeen.hime.ui.theme.rememberLauncherIconPainter
import java.io.ByteArrayOutputStream
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import com.jobeen.hime.ui.theme.prism.prismColors

/** 键盘字体页（应用外观／外观编辑已删，桌面图标与应用语言在外观与主题页）。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppearanceScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // ---- 字体 ----
    var fontChoices by remember {
        mutableStateOf(FontRole.entries.associateWith { GlobalFonts.getChoice(context, it) })
    }
    var fontTarget by remember { mutableStateOf<FontRole?>(null) }
    // m-14：导入失败原因（null＝无失败；其余为 GlobalFonts 失败码
    // ext_unsupported/size_invalid/font_invalid/unreadable 等，旧口径
    // 只有一个布尔值，所有失败都显示同一句“文件无效、格式不支持或超过 32MB”）。
    var fontImportError by remember { mutableStateOf<String?>(null) }
    // 导入字体管理（施工单 9 特征 2）：列表在点行时现取，不在组合中做文件 IO。
    var showManageFonts by remember { mutableStateOf(false) }
    var managedFonts by remember { mutableStateOf<List<GlobalFonts.ImportedFont>>(emptyList()) }
    var fontDeleteTarget by remember { mutableStateOf<GlobalFonts.ImportedFont?>(null) }
    var pendingFontRole by remember { mutableStateOf<FontRole?>(null) }
    var fontSets by remember { mutableStateOf(NamedSets.fontSets(context)) }
    var showSaveFontSet by remember { mutableStateOf(false) }
    var fontSetName by remember { mutableStateOf("") }
    val fontPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        val role = pendingFontRole
        pendingFontRole = null
        if (uri == null || role == null) return@rememberLauncherForActivityResult
        fontImportError = null
        // 安全：至多 32MB 的读流/写盘/字体解析不在主线程做（防冻结/ANR）。
        scope.launch {
        val outcome = withContext(Dispatchers.IO) {
        // m-14：失败原因分流——读流失败/超大/导入校验各有其码，不再
        // 全部坍缩成一个布尔值。
        var failReason: String? = null
        val imported = runCatching {
            val input = context.contentResolver.openInputStream(uri)
                ?: run { failReason = "unreadable"; return@runCatching null }
            input.use { stream ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var total = 0L
                var overflow = false
                while (true) {
                    val n = stream.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > GlobalFonts.MAX_IMPORT_BYTES) {
                        overflow = true
                        break
                    }
                    out.write(buf, 0, n)
                }
                if (overflow) {
                    failReason = "size_invalid"
                    return@runCatching null
                }
                val bytes = out.toByteArray()
                val mime = context.contentResolver.getType(uri)
                val ext = when (mime) {
                    "font/ttf", "application/x-font-ttf" -> "ttf"
                    "font/otf", "application/x-font-opentype" -> "otf"
                    else -> uri.lastPathSegment
                        ?.substringAfterLast('.', "")
                        ?.lowercase()
                        .orEmpty()
                        .takeIf { it.matches(Regex("[a-z0-9]{1,5}")) }
                        .orEmpty()
                }
                GlobalFonts.importFont(context, bytes, ext)
            }
        }.getOrNull()
        imported to failReason
        }
        when (val imported = outcome.first) {
            is GlobalFonts.ImportResult.Ok -> {
                GlobalFonts.setChoice(context, role, FontChoice.Imported(imported.fileId))
                fontChoices = FontRole.entries.associateWith { GlobalFonts.getChoice(context, it) }
            }
            is GlobalFonts.ImportResult.Failed -> fontImportError = imported.reason
            else -> fontImportError = outcome.second ?: "unknown"
        }
        }
    }

    BackHandler { onBack() }

    // 顶栏随直达分类走，与入口同名：键盘字体／应用外观／外观编辑
    // 三入口进页不许全叫「外观」（复查组 C 入口标题核对）。
    SettingsPageScaffold(title = stringResource(R.string.keyboard_fonts), onBack = onBack) {
                    SettingsGroup(title = stringResource(R.string.fonts_title)) {
                        val importError = fontImportError
                        if (importError != null) {
                            Text(
                                text = stringResource(fontImportErrorRes(importError)),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        for (role in FontRole.entries) {
                            NavRow(
                                title = fontRoleLabel(role),
                                subtitle = fontChoiceLabel(fontChoices[role]),
                                onClick = { fontTarget = role },
                            )
                        }
                        NavRow(
                            title = stringResource(R.string.font_set_save_current),
                            onClick = { fontSetName = ""; showSaveFontSet = true },
                        )
                        for ((setName, setChoices) in fontSets) {
                            NavRow(
                                title = setName,
                                subtitle = stringResource(R.string.font_set_apply_hint),
                                onClick = {
                                    GlobalFonts.setChoices(context, setChoices)
                                    fontChoices = FontRole.entries.associateWith {
                                        GlobalFonts.getChoice(context, it)
                                    }
                                },
                                trailing = {
                                    Box(
                                        modifier = Modifier.size(48.dp).clickable {
                                            NamedSets.deleteFontSet(context, setName)
                                            fontSets = NamedSets.fontSets(context)
                                        },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            Icons.Filled.Delete,
                                            contentDescription = stringResource(
                                                R.string.named_set_delete,
                                            ),
                                            tint = prismColors.secondaryLabel,
                                            modifier = Modifier.size(22.dp),
                                        )
                                    }
                                },
                            )
                        }
                        NavRow(
                            title = stringResource(R.string.font_manage_imported),
                            onClick = {
                                managedFonts = GlobalFonts.listImported(context)
                                showManageFonts = true
                            },
                        )
                    }
    }

    if (showSaveFontSet) {
        SettingsDialog(
            onDismissRequest = { showSaveFontSet = false },
            title = stringResource(R.string.font_set_save_current),
            body = {
                PrismTextField(
                    value = fontSetName,
                    onValueChange = { fontSetName = it },
                    label = { Text(stringResource(R.string.font_set_name)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
            },
            actions = listOf(
                SettingsDialogAction(
                    text = stringResource(R.string.cancel),
                    onClick = { showSaveFontSet = false },
                ),
                SettingsDialogAction(
                    text = stringResource(R.string.save),
                    onClick = {
                        if (NamedSets.saveFontSet(
                                context, fontSetName,
                                GlobalFonts.getAllChoices(context),
                            )
                        ) {
                            fontSets = NamedSets.fontSets(context)
                        }
                        showSaveFontSet = false
                    },
                ),
            ),
        )
    }

    // 导入字体管理（施工单 9 特征 2）：列表＋逐个删除确认；删除后 purge
    // 由 GlobalFonts.deleteImported 一次完成（删文件＋清引用＋版本＋1＋清缓存）。
    if (showManageFonts) {
        SettingsDialog(
            onDismissRequest = { showManageFonts = false },
            title = stringResource(R.string.font_manage_imported),
            body = {
                Column {
                    if (managedFonts.isEmpty()) {
                        Text(
                            text = stringResource(R.string.font_manage_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = prismColors.secondaryLabel,
                        )
                    } else {
                        for (font in managedFonts) {
                            val usedByLabels = mutableListOf<String>()
                            for (role in font.usedBy) usedByLabels.add(fontRoleLabel(role))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text(
                                        text = font.fileId,
                                        style = MaterialTheme.typography.bodyLarge,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = Formatter.formatFileSize(context, font.sizeBytes) +
                                            " · " + if (usedByLabels.isEmpty()) {
                                                stringResource(R.string.font_manage_unused)
                                            } else {
                                                stringResource(
                                                    R.string.font_manage_used_by,
                                                    usedByLabels.joinToString("、"),
                                                )
                                            },
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = prismColors.secondaryLabel,
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clickable { fontDeleteTarget = font },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        Icons.Filled.Delete,
                                        contentDescription = stringResource(R.string.font_delete),
                                        tint = prismColors.secondaryLabel,
                                        modifier = Modifier.size(22.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            },
            actions = listOf(
                SettingsDialogAction(
                    text = stringResource(R.string.cancel),
                    onClick = { showManageFonts = false },
                ),
            ),
        )
    }

    val deleteTarget = fontDeleteTarget
    if (deleteTarget != null) {
        val usedByLabels = mutableListOf<String>()
        for (role in deleteTarget.usedBy) usedByLabels.add(fontRoleLabel(role))
        SettingsConfirmDialog(
            onDismissRequest = { fontDeleteTarget = null },
            title = deleteTarget.fileId,
            text = stringResource(R.string.font_delete_confirm, deleteTarget.fileId) +
                if (usedByLabels.isEmpty()) {
                    ""
                } else {
                    "\n" + stringResource(
                        R.string.font_delete_used_by,
                        usedByLabels.joinToString("、"),
                    )
                },
            confirmText = stringResource(R.string.font_delete),
            onConfirm = {
                GlobalFonts.deleteImported(context, deleteTarget.fileId)
                managedFonts = GlobalFonts.listImported(context)
                fontChoices = FontRole.entries.associateWith { GlobalFonts.getChoice(context, it) }
                fontDeleteTarget = null
            },
            dismissText = stringResource(R.string.cancel),
            confirmColor = MaterialTheme.colorScheme.error,
        )
    }

    val role = fontTarget
    if (role != null) {
        val choice = fontChoices[role] ?: FontChoice.Follow
        // m-13：主题绑定字体（C7）曾无专属选项，对话框把它标成“跟随”，
        // 与实际生效字体不符；现补第六项显示绑定字体名并高亮它。
        val fontLabels = listOf(
            stringResource(R.string.font_follow),
            stringResource(R.string.font_sans),
            stringResource(R.string.font_serif),
            stringResource(R.string.font_mono),
            stringResource(R.string.font_import),
        ) + if (choice is FontChoice.Bundled) {
            listOf(
                String.format(
                    stringResource(R.string.font_bundled),
                    BundledThemeFonts.displayName(choice.fontId),
                ),
            )
        } else {
            emptyList()
        }
        val selected = when (choice) {
            FontChoice.Follow -> 0
            is FontChoice.System -> when (choice.family) {
                "sans-serif" -> 1
                "serif" -> 2
                "monospace" -> 3
                else -> 0
            }
            is FontChoice.Imported -> 4
            is FontChoice.Bundled -> 5
        }
        SingleChoiceDialog(
            title = fontRoleLabel(role),
            options = fontLabels,
            selectedIndex = selected,
            onSelect = { index ->
                fontTarget = null
                when (index) {
                    0 -> GlobalFonts.setChoice(context, role, FontChoice.Follow)
                    1 -> GlobalFonts.setChoice(
                        context, role, FontChoice.System("sans-serif"),
                    )
                    2 -> GlobalFonts.setChoice(
                        context, role, FontChoice.System("serif"),
                    )
                    3 -> GlobalFonts.setChoice(
                        context, role, FontChoice.System("monospace"),
                    )
                    4 -> {
                        pendingFontRole = role
                        fontPicker.launch(arrayOf("font/ttf", "font/otf", "application/x-font-ttf", "application/x-font-opentype"))
                    }
                    // m-13：第 6 项是当前绑定字体本身，点选即保持原值。
                    5 -> if (choice is FontChoice.Bundled) {
                        GlobalFonts.setChoice(context, role, choice)
                    }
                }
                fontChoices = FontRole.entries.associateWith { GlobalFonts.getChoice(context, it) }
            },
            onDismiss = { fontTarget = null },
        )
    }
}

/** 字体角色名。 */
@Composable
private fun fontRoleLabel(role: FontRole): String = stringResource(
    when (role) {
        FontRole.KEY -> R.string.font_role_key
        FontRole.CANDIDATE -> R.string.font_role_candidate
        FontRole.COMMENT -> R.string.font_role_comment
        FontRole.INDEX -> R.string.font_role_index
        FontRole.POPUP -> R.string.font_role_popup
        FontRole.PREEDIT -> R.string.font_role_preedit
        FontRole.TOOLBAR -> R.string.font_role_toolbar
        FontRole.SIDEPANEL -> R.string.font_role_sidepanel
    },
)

/** 字体导入失败码 → 提示文案（m-14：按原因区分，不再一句通用失败）。 */
internal fun fontImportErrorRes(reason: String): Int = when (reason) {
    "size_invalid" -> R.string.font_import_failed_size
    "ext_unsupported" -> R.string.font_import_failed_format
    "font_invalid" -> R.string.font_import_failed_invalid
    "unreadable" -> R.string.font_import_failed_io
    else -> R.string.font_import_failed
}

/** 字体选择副标题（导入文件不显示无意义的内部 id）。 */
@Composable
private fun fontChoiceLabel(choice: FontChoice?): String = when (choice) {
    null, FontChoice.Follow -> stringResource(R.string.font_follow)
    is FontChoice.System -> when (choice.family) {
        "sans-serif" -> stringResource(R.string.font_sans)
        "serif" -> stringResource(R.string.font_serif)
        "monospace" -> stringResource(R.string.font_mono)
        else -> stringResource(R.string.font_follow)
    }
    is FontChoice.Imported -> stringResource(R.string.font_imported)
    // 主题绑定字体（C7）：显示登记清单里的中性文件名（去扩展名）。
    is FontChoice.Bundled -> BundledThemeFonts.displayName(choice.fontId)
}


