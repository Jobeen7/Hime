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

/**
 * 外观页：分类列表页（与键盘设置同构）。主页行＝字体／应用外观／外观编辑，
 * 各行进各详情页；各详情页内容复用旧长页的各段，不新做设置项、不改行为。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppearanceScreen(
    mode: AppAppearanceMode,
    onModeChange: (AppAppearanceMode) -> Unit,
    launcherIcon: String,
    onLauncherIconChange: (String) -> Unit,
    onBack: () -> Unit,
    /** C10：当前应用语言 tag（AppLanguage.supportedTags 之一）；null = 不提供入口。 */
    language: String = AppLanguage.FOLLOW_SYSTEM,
    onLanguageChange: ((String) -> Unit)? = null,
    /**
     * 主页直达的分类（Jime 主页第一层就是「键盘字体」，不经过「外观」中间页）。
     * 取值 "fonts" / "app" / "editor"；null＝兜底「应用外观」（分类列表层已删）。
     */
    initialCategoryKey: String? = null,
) {
    val context = LocalContext.current
    var showModeDialog by remember { mutableStateOf(false) }
    var showIconDialog by remember { mutableStateOf(false) }
    var showLanguageDialog by remember { mutableStateOf(false) }
    // C10：语言选项与 supportedTags 按下标配对（跟随系统／简体中文／English）；
    // 语言名用自称，不翻译，增项须同序增标签。
    val languageLabels = listOf(
        stringResource(R.string.language_follow_system),
        "简体中文",
        "English",
    )
    // 2026-11-01 默认跟随系统：选项为跟随系统／莫奈色／亮色／暗色
    // （与枚举顺序一致；标签与 modeValues 按下标配对，增项须同序增标签）。
    val modeLabels = listOf(
        stringResource(R.string.app_appearance_follow_system),
        stringResource(R.string.app_appearance_monet),
        stringResource(R.string.app_appearance_light),
        stringResource(R.string.app_appearance_dark),
    )
    val modeValues = AppAppearanceMode.entries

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
    val fontPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        val role = pendingFontRole
        pendingFontRole = null
        if (uri == null || role == null) return@rememberLauncherForActivityResult
        fontImportError = null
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
                }
                GlobalFonts.importFont(context, bytes, ext)
            }
        }.getOrNull()
        when (imported) {
            is GlobalFonts.ImportResult.Ok -> {
                GlobalFonts.setChoice(context, role, FontChoice.Imported(imported.fileId))
                fontChoices = FontRole.entries.associateWith { GlobalFonts.getChoice(context, it) }
            }
            is GlobalFonts.ImportResult.Failed -> fontImportError = imported.reason
            else -> fontImportError = failReason ?: "unknown"
        }
    }

    // 2026-12-10 拍平：主页「外观」组的三行（键盘字体／应用外观／外观编辑）
    // 各带分类键直达本页对应分段，中间那层「外观」列表不再挡在主页与设置项
    // 之间 —— Jime 的主页第一层就是「键盘字体」。
    var category by remember {
        mutableStateOf(
            when (initialCategoryKey) {
                "fonts" -> AppearanceCategory.FONTS
                "app" -> AppearanceCategory.APP
                "editor" -> AppearanceCategory.EDITOR
                else -> null
            },
        )
    }
    // 分类列表层已删：返回即离开本页（不再有「先弹回三行列表」这一层）。
    BackHandler { onBack() }

    // 顶栏随直达分类走，与入口同名：键盘字体／应用外观／外观编辑
    // 三入口进页不许全叫「外观」（复查组 C 入口标题核对）。
    SettingsPageScaffold(
        title = stringResource(
            when (category ?: AppearanceCategory.APP) {
                AppearanceCategory.FONTS -> R.string.keyboard_fonts
                AppearanceCategory.APP -> R.string.app_appearance
                AppearanceCategory.EDITOR -> R.string.appearance_editor_title
            },
        ),
        onBack = onBack,
    ) {
        // 缺失分类键（异常路径）兜底到「应用外观」，不再退回列表。
        when (category ?: AppearanceCategory.APP) {
                AppearanceCategory.FONTS -> {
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
                            title = stringResource(R.string.font_manage_imported),
                            subtitle = stringResource(R.string.font_manage_imported_desc),
                            onClick = {
                                managedFonts = GlobalFonts.listImported(context)
                                showManageFonts = true
                            },
                        )
                    }
                }
                AppearanceCategory.EDITOR -> {
                    AppearanceEditorScreen()
                }
                AppearanceCategory.APP -> {
                    // P2-8：去掉与首行完全同名的组标题“应用外观”，只留行
                    // （组标题与行标题重复是本项的原问题；取修法二，不改文案）。
                    GroupCard {
                        NavRow(
                            title = stringResource(R.string.app_appearance),
                            subtitle = modeLabels[modeValues.indexOf(mode)],
                            onClick = { showModeDialog = true },
                        )
                        NavRow(
                            title = stringResource(R.string.launcher_icon_title),
                            subtitle = LauncherIcon.displayName(context, launcherIcon),
                            onClick = { showIconDialog = true },
                            trailing = {
                                Image(
                                    painter = rememberLauncherIconPainter(launcherIcon),
                                    contentDescription = null,
                                    modifier = Modifier
                                        .size(32.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant)
                                        .border(
                                            1.dp,
                                            MaterialTheme.colorScheme.outlineVariant,
                                            RoundedCornerShape(8.dp),
                                        ),
                                )
                            },
                        )
                        // C10 应用语言：与应用外观同组；切后 Activity 重建即生效。
                        if (onLanguageChange != null) {
                            NavRow(
                                title = stringResource(R.string.app_language),
                                subtitle = languageLabels[
                                    AppLanguage.supportedTags.indexOf(
                                        AppLanguage.normalizeTag(language),
                                    ).coerceAtLeast(0)
                                ],
                                onClick = { showLanguageDialog = true },
                            )
                        }
                        // P2-8：莫奈说明移入卡内，统一为 14sp（bodyMedium）
                        // onSurfaceVariant 说明行，不再是卡外无样式裸 Text。
                        Text(
                            text = stringResource(R.string.app_appearance_monet_note),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 4.dp, top = 8.dp),
                        )
                    }
                    Spacer(Modifier.height(20.dp))
                }
        }
    }

    if (showModeDialog) {
        SingleChoiceDialog(
            title = stringResource(R.string.app_appearance),
            options = modeLabels,
            selectedIndex = modeValues.indexOf(mode),
            onSelect = { index ->
                onModeChange(modeValues[index])
                showModeDialog = false
            },
            onDismiss = { showModeDialog = false },
        )
    }

    if (showLanguageDialog && onLanguageChange != null) {
        SingleChoiceDialog(
            title = stringResource(R.string.app_language),
            options = languageLabels,
            selectedIndex = AppLanguage.supportedTags.indexOf(
                AppLanguage.normalizeTag(language),
            ).coerceAtLeast(0),
            onSelect = { index ->
                onLanguageChange(AppLanguage.supportedTags[index])
                showLanguageDialog = false
            },
            onDismiss = { showLanguageDialog = false },
        )
    }

    if (showIconDialog) {
        val iconOptions = remember {
            LauncherIcon.SLUGS.map { it to LauncherIcon.displayName(context, it) }
        }
        IconPickerDialog(
            title = stringResource(R.string.launcher_icon_title),
            options = iconOptions,
            selectedIndex = LauncherIcon.SLUGS.indexOf(launcherIcon),
            onSelect = { index ->
                onLauncherIconChange(LauncherIcon.SLUGS[index])
                showIconDialog = false
            },
            onDismiss = { showIconDialog = false },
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
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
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

private enum class AppearanceCategory { FONTS, APP, EDITOR }

