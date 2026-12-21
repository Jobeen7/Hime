// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jobeen.hime.R
import com.jobeen.hime.base.util.AppLanguage
import com.jobeen.hime.data.keyboard.theme.FontChoice
import com.jobeen.hime.data.keyboard.theme.FontRole
import com.jobeen.hime.data.keyboard.theme.GlobalFonts
import com.jobeen.hime.data.keyboard.theme.NamedSets
import com.jobeen.hime.ui.theme.prism.PrismChevron
import com.jobeen.hime.ui.theme.prism.PrismHairline
import com.jobeen.hime.ui.theme.prism.PrismIconButton
import com.jobeen.hime.ui.theme.prism.PrismTextField
import com.jobeen.hime.ui.theme.prism.PrismWideButton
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
import com.jobeen.hime.ui.theme.prism.prismType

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
    var fontTarget by rememberSaveable { mutableStateOf<FontRole?>(null) }
    // m-14：导入失败原因（null＝无失败；其余为 GlobalFonts 失败码
    // ext_unsupported/size_invalid/font_invalid/unreadable 等，旧口径
    // 只有一个布尔值，所有失败都显示同一句“文件无效、格式不支持或超过 32MB”）。
    var fontImportError by rememberSaveable { mutableStateOf<String?>(null) }
    // 导入字体管理（施工单 9 特征 2）：列表在点行时现取，不在组合中做文件 IO。
    var fontDetail by rememberSaveable { mutableStateOf<String?>(null) }
    // 键盘字体页三段页签：0 字体文件 / 1 键盘字体 / 2 设置（对齐外部皮肤）。
    var fontTab by rememberSaveable { mutableIntStateOf(0) }
    var managedFonts by remember { mutableStateOf<List<GlobalFonts.ImportedFont>>(emptyList()) }
    // 外部皮肤「键盘字体→设置」页：启用键盘字体总开关（关闭时全部角色回落系统默认）。
    var fontEnabled by remember { mutableStateOf(GlobalFonts.isKeyboardFontEnabled(context)) }
    // 「+」添加字体后待选角色（null＝未在选）。
    var addRoleChoice by remember { mutableStateOf<FontChoice?>(null) }
    LaunchedEffect(fontTab, fontDetail) {
        if (fontTab == 0 || fontDetail == "add") managedFonts = GlobalFonts.listImported(context)
    }
    var fontDeleteTarget by remember { mutableStateOf<GlobalFonts.ImportedFont?>(null) }
    var pendingFontRole by rememberSaveable { mutableStateOf<FontRole?>(null) }
    var fontSets by remember { mutableStateOf(NamedSets.fontSets(context)) }
    var fontSetName by remember { mutableStateOf("") }
    val fontPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        val role = pendingFontRole
        pendingFontRole = null
        fontImportError = null
        if (uri == null) return@rememberLauncherForActivityResult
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
                // 角色页导入＝导入并立即指派；字体文件页导入＝只入库，供「+」添加时选用。
                if (role != null) {
                    GlobalFonts.setChoice(context, role, FontChoice.Imported(imported.fileId))
                }
                managedFonts = GlobalFonts.listImported(context)
                fontChoices = FontRole.entries.associateWith { GlobalFonts.getChoice(context, it) }
            }
            is GlobalFonts.ImportResult.Failed -> fontImportError = imported.reason
            else -> fontImportError = outcome.second ?: "unknown"
        }
        }
    }

    BackHandler { if (fontDetail != null) { fontDetail = null; fontTarget = null } else onBack() }

    // 顶栏随直达分类走，与入口同名：键盘字体／应用外观／外观编辑
    // 三入口进页不许全叫「外观」（复查组 C 入口标题核对）。
    SettingsPageScaffold(
        title = when (fontDetail) {
            "save_set" -> stringResource(R.string.font_set_save_current)
            "manage" -> stringResource(R.string.font_manage_imported)
            "role" -> fontTarget?.let { fontRoleLabel(it) } ?: stringResource(R.string.keyboard_fonts)
            "add" -> stringResource(R.string.font_add_title)
            else -> stringResource(R.string.keyboard_fonts)
        },
        onBack = { if (fontDetail != null) { fontDetail = null; fontTarget = null } else onBack() },
        actions = {
            // 外部皮肤「键盘字体」页签右上角「+」：添加已导入的字体文件或系统字体。
            if (fontDetail == null && fontTab == 1) {
                PrismIconButton(
                    icon = Icons.Filled.Add,
                    contentDescription = stringResource(R.string.font_add_title),
                    onClick = { fontDetail = "add" },
                )
            }
        },
        overlay = {
            // 外部皮肤「字体文件」页签右下角「导入」按钮：只入库，不指派角色。
            if (fontDetail == null && fontTab == 0) {
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 20.dp, bottom = 112.dp)
                        .height(52.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(MaterialTheme.colorScheme.primary)
                        .clickable {
                            pendingFontRole = null
                            fontImportError = null
                            fontPicker.launch(arrayOf("font/ttf", "font/otf", "application/x-font-ttf", "application/x-font-opentype"))
                        }
                        .padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Description,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.font_import_button),
                        style = prismType.callout,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                }
            }
        },
    ) {
        if (fontDetail != null) {
            when (fontDetail) {
                "save_set" -> {
                    GroupCard {
                        PrismTextField(
                            value = fontSetName,
                            onValueChange = { fontSetName = it },
                            label = { Text(stringResource(R.string.font_set_name)) },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                        )
                        Spacer(Modifier.height(12.dp))
                        PrismWideButton(
                            text = stringResource(R.string.save),
                            enabled = fontSetName.isNotBlank(),
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                if (NamedSets.saveFontSet(context, fontSetName, GlobalFonts.getAllChoices(context))) {
                                    fontSets = NamedSets.fontSets(context)
                                }
                                fontDetail = null
                            },
                        )
                    }
                }
                "manage" -> {
                    GroupCard {
                        if (managedFonts.isEmpty()) {
                            Text(stringResource(R.string.font_manage_empty), color = prismColors.secondaryLabel, modifier = Modifier.padding(vertical = 8.dp))
                        } else {
                            managedFonts.forEachIndexed { index, font ->
                                val usedByLabels = mutableListOf<String>()
                                for (role in font.usedBy) usedByLabels.add(fontRoleLabel(role))
                                NavRow(
                                    title = font.fileId,
                                    subtitle = Formatter.formatFileSize(context, font.sizeBytes) + " · " +
                                        if (usedByLabels.isEmpty()) stringResource(R.string.font_manage_unused)
                                        else stringResource(R.string.font_manage_used_by, usedByLabels.joinToString("、")),
                                    onClick = { fontDeleteTarget = font },
                                    trailing = {
                                        Box(Modifier.size(48.dp).clickable { fontDeleteTarget = font }, contentAlignment = Alignment.Center) {
                                            Icon(Icons.Filled.Delete, stringResource(R.string.font_delete), tint = prismColors.secondaryLabel, modifier = Modifier.size(22.dp))
                                        }
                                    },
                                )
                                if (index < managedFonts.lastIndex) com.jobeen.hime.ui.theme.prism.PrismHairline()
                            }
                        }
                    }
                }
                // 外部皮肤「+」添加字体：系统字体 / 内置主题字体 / 已导入字体文件 → 选角色后生效。
                "add" -> {
                    HcCard {
                        Text(
                            text = stringResource(R.string.font_pick_system),
                            style = prismType.footnote,
                            color = prismColors.secondaryLabel,
                            modifier = Modifier.padding(vertical = 6.dp),
                        )
                        listOf(
                            "sans-serif" to R.string.font_sans,
                            "serif" to R.string.font_serif,
                            "monospace" to R.string.font_mono,
                        ).forEachIndexed { index, (family, labelRes) ->
                            if (index > 0) PrismHairline()
                            FontCardRow(
                                icon = Icons.Outlined.TextFields,
                                title = stringResource(labelRes),
                                subtitle = null,
                                onClick = { addRoleChoice = FontChoice.System(family) },
                                trailing = { PrismChevron() },
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    HcCard {
                        Text(
                            text = stringResource(R.string.font_pick_bundled),
                            style = prismType.footnote,
                            color = prismColors.secondaryLabel,
                            modifier = Modifier.padding(vertical = 6.dp),
                        )
                        BundledThemeFonts.FONTS.keys.toList().forEachIndexed { index, fontId ->
                            if (index > 0) PrismHairline()
                            FontCardRow(
                                icon = Icons.Outlined.TextFields,
                                title = BundledThemeFonts.displayName(fontId),
                                subtitle = null,
                                onClick = { addRoleChoice = FontChoice.Bundled(fontId) },
                                trailing = { PrismChevron() },
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    HcCard {
                        Text(
                            text = stringResource(R.string.font_imported),
                            style = prismType.footnote,
                            color = prismColors.secondaryLabel,
                            modifier = Modifier.padding(vertical = 6.dp),
                        )
                        if (managedFonts.isEmpty()) {
                            Text(
                                text = stringResource(R.string.font_files_empty_hint),
                                style = prismType.footnote,
                                color = prismColors.secondaryLabel,
                                modifier = Modifier.padding(vertical = 8.dp),
                            )
                        } else {
                            managedFonts.forEachIndexed { index, font ->
                                if (index > 0) PrismHairline()
                                FontCardRow(
                                    icon = Icons.Outlined.Description,
                                    title = font.fileId,
                                    subtitle = Formatter.formatFileSize(context, font.sizeBytes),
                                    onClick = { addRoleChoice = FontChoice.Imported(font.fileId) },
                                    trailing = { PrismChevron() },
                                )
                            }
                        }
                    }
                }
                "role" -> {
                    val role = fontTarget
                    if (role != null) {
                        val choice = fontChoices[role] ?: FontChoice.Follow
                        val labels = listOf(
                            stringResource(R.string.font_follow),
                            stringResource(R.string.font_sans),
                            stringResource(R.string.font_serif),
                            stringResource(R.string.font_mono),
                            stringResource(R.string.font_import),
                        )
                        val selected = when (choice) {
                            FontChoice.Follow -> 0
                            is FontChoice.System -> when (choice.family) {
                                "sans-serif" -> 1
                                "serif" -> 2
                                "monospace" -> 3
                                else -> 0
                            }
                            is FontChoice.Imported -> 4
                            is FontChoice.Bundled -> -1
                        }
                        GroupCard {
                            fontImportError?.let { reason ->
                                Text(
                                    stringResource(fontImportErrorRes(reason)),
                                    color = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.padding(vertical = 8.dp),
                                )
                            }
                            labels.forEachIndexed { index, label ->
                                NavRow(
                                    title = label,
                                    onClick = {
                                        if (index == 4) {
                                            pendingFontRole = role
                                            fontImportError = null
                                            fontPicker.launch(arrayOf("font/ttf", "font/otf", "application/x-font-ttf", "application/x-font-opentype"))
                                        } else {
                                            val next = when (index) {
                                                1 -> FontChoice.System("sans-serif")
                                                2 -> FontChoice.System("serif")
                                                3 -> FontChoice.System("monospace")
                                                else -> FontChoice.Follow
                                            }
                                            GlobalFonts.setChoice(context, role, next)
                                            fontChoices = FontRole.entries.associateWith { GlobalFonts.getChoice(context, it) }
                                            fontDetail = null
                                            fontTarget = null
                                        }
                                    },
                                    trailing = if (index == selected) {
                                        { Text("✓", color = MaterialTheme.colorScheme.primary) }
                                    } else null,
                                )
                                if (index < labels.lastIndex) com.jobeen.hime.ui.theme.prism.PrismHairline()
                            }
                            if (choice is FontChoice.Bundled) {
                                com.jobeen.hime.ui.theme.prism.PrismHairline()
                                NavRow(
                                    title = BundledThemeFonts.displayName(choice.fontId),
                                    onClick = { fontDetail = null; fontTarget = null },
                                    trailing = { Text("✓", color = MaterialTheme.colorScheme.primary) },
                                )
                            }
                        }
                    }
                }
            }
        } else {
            // 外部皮肤「键盘字体」页：三段页签（字体文件／键盘字体／设置），
            // 页签轨道样式与主题编辑页同一套（轨道 14dp 圆角 + 选中段强调色 18%）。
            Spacer(Modifier.height(12.dp))
            val tabTitles = listOf(
                stringResource(R.string.keyboard_font_tab_files),
                stringResource(R.string.keyboard_font_tab_fonts),
                stringResource(R.string.keyboard_font_tab_settings),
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
                    val selected = index == fontTab
                    val accent = MaterialTheme.colorScheme.primary
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 44.dp)
                            .clip(RoundedCornerShape(11.dp))
                            .background(
                                if (selected) accent.copy(alpha = 0.18f)
                                else androidx.compose.ui.graphics.Color.Transparent,
                            )
                            .clickable { fontTab = index }
                            .padding(horizontal = 2.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = title,
                            style = prismType.subheadline,
                            fontWeight = if (selected) {
                                androidx.compose.ui.text.font.FontWeight.SemiBold
                            } else {
                                androidx.compose.ui.text.font.FontWeight.Normal
                            },
                            color = if (selected) accent else prismColors.secondaryLabel,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            when (fontTab) {
                // 字体文件：已导入字体列表（外部皮肤空态：圆形图标＋暂无数据＋提示；右下「导入」）。
                0 -> {
                    fontImportError?.let { reason ->
                        Text(
                            text = stringResource(fontImportErrorRes(reason)),
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(start = 4.dp, bottom = 8.dp),
                        )
                    }
                    if (managedFonts.isEmpty()) {
                        FontEmptyState(
                            icon = Icons.Outlined.Description,
                            title = stringResource(R.string.font_files_empty),
                            hint = stringResource(R.string.font_files_empty_hint),
                        )
                    } else {
                        HcCard {
                            managedFonts.forEachIndexed { index, font ->
                                val usedByLabels = mutableListOf<String>()
                                for (role in font.usedBy) usedByLabels.add(fontRoleLabel(role))
                                FontCardRow(
                                    icon = Icons.Outlined.Description,
                                    title = font.fileId,
                                    subtitle = Formatter.formatFileSize(context, font.sizeBytes) + " · " +
                                        if (usedByLabels.isEmpty()) stringResource(R.string.font_manage_unused)
                                        else stringResource(R.string.font_manage_used_by, usedByLabels.joinToString("、")),
                                    onClick = { fontDeleteTarget = font },
                                    trailing = {
                                        Box(
                                            Modifier
                                                .size(40.dp)
                                                .clickable { fontDeleteTarget = font },
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(
                                                Icons.Filled.Delete,
                                                stringResource(R.string.font_delete),
                                                tint = prismColors.secondaryLabel,
                                                modifier = Modifier.size(20.dp),
                                            )
                                        }
                                    },
                                )
                                if (index < managedFonts.lastIndex) {
                                    PrismHairline()
                                }
                            }
                        }
                    }
                }
                // 键盘字体：已添加的字体（按角色指派）；外部皮肤空态＋右上角「+」添加。
                1 -> {
                    fontImportError?.let { reason ->
                        Text(
                            text = stringResource(fontImportErrorRes(reason)),
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(start = 4.dp, bottom = 8.dp),
                        )
                    }
                    val assignedRoles = FontRole.entries.filter { fontChoices[it] != FontChoice.Follow }
                    if (assignedRoles.isEmpty()) {
                        FontEmptyState(
                            icon = Icons.Outlined.TextFields,
                            title = stringResource(R.string.font_files_empty),
                            hint = stringResource(R.string.keyboard_fonts_empty_hint),
                        )
                    } else {
                        HcCard {
                            assignedRoles.forEachIndexed { index, role ->
                                val choice = fontChoices[role]
                                FontCardRow(
                                    icon = Icons.Outlined.TextFields,
                                    title = if (choice is FontChoice.Imported) choice.fileId else fontChoiceLabel(choice),
                                    subtitle = fontRoleLabel(role),
                                    onClick = { fontTarget = role; fontDetail = "role" },
                                    trailing = {
                                        Box(
                                            Modifier
                                                .size(40.dp)
                                                .clickable {
                                                    GlobalFonts.setChoice(context, role, FontChoice.Follow)
                                                    fontChoices = FontRole.entries.associateWith { GlobalFonts.getChoice(context, it) }
                                                },
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(
                                                Icons.Filled.Delete,
                                                stringResource(R.string.font_delete),
                                                tint = prismColors.secondaryLabel,
                                                modifier = Modifier.size(20.dp),
                                            )
                                        }
                                    },
                                )
                                if (index < assignedRoles.lastIndex) {
                                    PrismHairline()
                                }
                            }
                        }
                    }
                }
                // 设置：外部皮肤单行卡「启用键盘字体」开关；下方保留 Hime 命名字体集。
                else -> {
                    HcCard {
                        HcSwitchRow(
                            title = stringResource(R.string.keyboard_font_toggle),
                            checked = fontEnabled,
                            onCheckedChange = { enabled ->
                                fontEnabled = enabled
                                GlobalFonts.setKeyboardFontEnabled(context, enabled)
                                fontChoices = FontRole.entries.associateWith { GlobalFonts.getChoice(context, it) }
                            },
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    HcCard {
                        FontCardRow(
                            icon = Icons.Outlined.Save,
                            title = stringResource(R.string.font_set_save_current),
                            subtitle = null,
                            onClick = { fontSetName = ""; fontDetail = "save_set" },
                            trailing = { PrismChevron() },
                        )
                        fontSets.forEach { (setName, setChoices) ->
                            PrismHairline()
                            FontCardRow(
                                icon = Icons.Outlined.Folder,
                                title = setName,
                                subtitle = null,
                                onClick = {
                                    GlobalFonts.setChoices(context, setChoices)
                                    fontChoices = FontRole.entries.associateWith { GlobalFonts.getChoice(context, it) }
                                },
                                trailing = {
                                    Box(
                                        Modifier
                                            .size(40.dp)
                                            .clickable {
                                                NamedSets.deleteFontSet(context, setName)
                                                fontSets = NamedSets.fontSets(context)
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            Icons.Filled.Delete,
                                            stringResource(R.string.named_set_delete),
                                            tint = prismColors.secondaryLabel,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }
    val deleteTarget = fontDeleteTarget
    if (deleteTarget != null) {
        val usedByLabels = mutableListOf<String>()
        for (role in deleteTarget.usedBy) usedByLabels.add(fontRoleLabel(role))
        SettingsConfirmDialog(
            onDismissRequest = { fontDeleteTarget = null },
            title = deleteTarget.fileId,
            text = stringResource(R.string.font_delete_confirm, deleteTarget.fileId) +
                if (usedByLabels.isEmpty()) "" else "\n" + stringResource(R.string.font_delete_used_by, usedByLabels.joinToString("、")),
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
    val pendingChoice = addRoleChoice
    if (pendingChoice != null) {
        val roleLabels = ArrayList<String>()
        for (role in FontRole.entries) roleLabels.add(fontRoleLabel(role))
        SingleChoiceDialog(
            title = stringResource(R.string.font_add_role_title),
            options = roleLabels,
            selectedIndex = -1,
            onSelect = { index ->
                val role = FontRole.entries[index]
                GlobalFonts.setChoice(context, role, pendingChoice)
                fontChoices = FontRole.entries.associateWith { GlobalFonts.getChoice(context, it) }
                addRoleChoice = null
                fontDetail = null
            },
            onDismiss = { addRoleChoice = null },
        )
    }
}

/** 外部皮肤式字体空态：圆形底图标＋「暂无数据」＋灰色提示。 */
@Composable
private fun FontEmptyState(
    icon: ImageVector,
    title: String,
    hint: String,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 56.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(88.dp)
                .clip(CircleShape)
                .background(prismColors.fill),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = prismColors.secondaryLabel,
                modifier = Modifier.size(36.dp),
            )
        }
        Spacer(Modifier.height(18.dp))
        Text(
            text = title,
            style = prismType.subheadline,
            color = prismColors.label,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = hint,
            style = prismType.footnote,
            color = prismColors.secondaryLabel,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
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

/** 字体页卡内一行：强调色图标＋标题（＋副标题）＋尾随控件（›／删除）。 */
@Composable
private fun FontCardRow(
    icon: ImageVector,
    title: String,
    subtitle: String?,
    onClick: () -> Unit,
    trailing: @Composable () -> Unit = {},
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .rowAnchor(title)
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = prismType.callout,
                color = prismColors.label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = prismType.footnote,
                    color = prismColors.secondaryLabel,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        trailing()
    }
}
