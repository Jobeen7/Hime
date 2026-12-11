// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jobeen.hime.R
import com.jobeen.hime.data.App
import com.jobeen.hime.skin.appearance.AppearancePresets
import com.jobeen.hime.skin.appearance.AppearanceStore
import com.jobeen.hime.skin.appearance.SkinOverlayStore
import com.jobeen.hime.skin.appearance.WallpaperPalette
import com.jobeen.hime.skin.diag.DiagLog
import com.jobeen.hime.skin.compat.CrossDeviceJson
import com.jobeen.hime.skin.model.SkinStyle
import com.jobeen.hime.ui.screen.ScreenComponent.SettingsGroup
import com.jobeen.hime.ui.screen.ScreenComponent.WarningCard
import com.jobeen.hime.ui.theme.prism.PrismRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 外观编辑页（C26）：外观预设 + 壁纸取色。
 *
 * 导航：首页 -> 外观组页 -> 本页（≤3 层）。只用统一方案清单里的组件
 * （SettingsGroup / PrismRow / WarningCard）；预览与预设色板
 * 是内容区自绘的色块，不是新行样式。
 *
 * 行为口径：
 * - 预设点按即时生效：写激活 id，输入法服务监听到偏好变化即刷新键盘配色。
 * - 壁纸取色分两步：取色 -> 草稿（只改预览，不动键盘）-> 应用（草稿经
 *   覆盖层落盘 + 写激活 id，键盘同步）。取色失败诚实提示，不静默回落。
 * - 恢复默认：清激活 id，回到内置主题；壁纸覆盖层文件保留，再取色时覆盖。
 *
 * 本页是外观组页的子页（与字体 / 应用外观子页同构）：共用外层 Scaffold，
 * 不自带顶栏；返回由外层 BackHandler / 顶栏返回键回到分类列表。
 */
@Composable
fun AppearanceEditorScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var activeId by remember { mutableStateOf(AppearanceStore.getActiveId(context)) }
    var activeStyle by remember { mutableStateOf<SkinStyle?>(null) }
    var draft by remember { mutableStateOf<SkinStyle?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    // G11：跨端导出成功提示（失败走 error 的 WarningCard）。
    var exportNotice by remember { mutableStateOf<String?>(null) }
    // 组合期预取的文案（lint 禁 LocalContext 读资源；协程里只用此 val）。
    val msgWallpaperSaveFailed = stringResource(R.string.appearance_wallpaper_save_failed)
    val msgExportFailed = stringResource(R.string.appearance_export_cross_device_failed)
    val msgExported = stringResource(R.string.appearance_export_cross_device_exported)

    // 激活样式在 IO 线程读（覆盖层文件约 1KB，只在激活变化时读一次）。
    LaunchedEffect(activeId) {
        activeStyle = withContext(Dispatchers.IO) {
            runCatching { AppearanceStore.resolveActiveStyle(context) }.getOrNull()
        }
    }

    val previewStyle = draft ?: activeStyle

    // G11：导出名（壁纸取色用行标题，预设用预设显示名；未激活时为 null）。
    val exportName = when (val id = activeId) {
        null -> null
        AppearancePresets.WALLPAPER_ID -> stringResource(R.string.appearance_wallpaper_title)
        else -> presetDisplayName(id)
    }

    fun applyPreset(id: String) {
        error = null
        draft = null
        AppearanceStore.setActiveId(context, id)
        activeId = id
        // m-10：外观编辑器激活点位进诊断日志（只记预设 id 元数据）。
        DiagLog.i("appearance-editor", "preset_apply", mapOf("id" to id))
    }

    fun pickWallpaper() {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            val result = withContext(Dispatchers.IO) { WallpaperPalette.extract(context) }
            busy = false
            when (result) {
                is WallpaperPalette.WallpaperResult.Ok -> {
                    draft = result.style
                }
                is WallpaperPalette.WallpaperResult.Failed -> {
                    error = result.text(context.resources)
                    // m-10：取色失败进诊断日志（只记失败原因元数据）。
                    DiagLog.w(
                        "appearance-editor",
                        "wallpaper_pick_failed",
                        mapOf("reason" to result.text(context.resources)),
                    )
                }
            }
        }
    }

    fun applyWallpaperDraft() {
        val style = draft ?: return
        scope.launch {
            val saved = withContext(Dispatchers.IO) {
                runCatching {
                    val libraryDir = App.skinLibraryDir
                    SkinOverlayStore.writeOverlay(
                        libraryDir,
                        AppearancePresets.WALLPAPER_ID,
                        AppearancePresets.WALLPAPER_ID,
                        style,
                    ).isSuccess
                }.getOrDefault(false)
            }
            if (saved) {
                AppearanceStore.setActiveId(context, AppearancePresets.WALLPAPER_ID)
                activeId = AppearancePresets.WALLPAPER_ID
                draft = null
                error = null
                // m-10：壁纸应用成功进诊断日志。
                DiagLog.i("appearance-editor", "wallpaper_apply")
            } else {
                error = msgWallpaperSaveFailed
                // m-10：壁纸保存失败进诊断日志。
                DiagLog.w("appearance-editor", "wallpaper_apply_failed")
            }
        }
    }

    fun resetDefault() {
        AppearanceStore.setActiveId(context, null)
        activeId = null
        draft = null
        error = null
        // m-10：恢复默认进诊断日志。
        DiagLog.i("appearance-editor", "reset_default")
    }

    // G11：导出跨端 JSON（CreateDocument 启动器，内容调 CrossDeviceJson
    // 编码；无激活样式时按钮禁用，不写空外观）。
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri: Uri? ->
        val style = activeStyle ?: return@rememberLauncherForActivityResult
        val id = activeId ?: return@rememberLauncherForActivityResult
        val name = exportName ?: return@rememberLauncherForActivityResult
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val text = CrossDeviceJson.appearanceFromStyle(style, id, name).encode()
                    context.contentResolver.openOutputStream(uri, "wt")?.use {
                        it.write(text.toByteArray(Charsets.UTF_8))
                    } ?: throw IllegalStateException("无法写入所选文件")
                    null
                }.getOrElse { it.message ?: "导出失败" }
            }
            if (result == null) {
                exportNotice = String.format(msgExported, name)
                error = null
            } else {
                error = String.format(msgExportFailed, result)
                exportNotice = null
            }
        }
    }

    SettingsGroup(title = stringResource(R.string.appearance_preview_group)) {
        val style = previewStyle
        if (style == null) {
            Text(
                text = stringResource(R.string.appearance_preview_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            AppearancePreview(style = style)
        }
    }

        SettingsGroup(title = stringResource(R.string.appearance_preset_group)) {
            for (preset in AppearancePresets.ALL) {
                PrismRow(
                    title = presetDisplayName(preset.id),
                    subtitle = if (activeId == preset.id) {
                        stringResource(R.string.appearance_preset_applied)
                    } else {
                        null
                    },
                    modifier = Modifier.rowAnchor(presetDisplayName(preset.id)),
                    onClick = { applyPreset(preset.id) },
                )
                PresetSwatch(style = preset.style)
                Spacer(Modifier.height(8.dp))
            }
            PrismRow(
                title = stringResource(R.string.appearance_reset_default),
                subtitle = stringResource(R.string.appearance_reset_default_sub),
                modifier = Modifier.rowAnchor(stringResource(R.string.appearance_reset_default)),
                onClick = { resetDefault() },
            )
        }

        SettingsGroup(title = stringResource(R.string.appearance_wallpaper_group)) {
            val wallpaperActive = activeId == AppearancePresets.WALLPAPER_ID
            PrismRow(
                title = stringResource(R.string.appearance_wallpaper_title),
                subtitle = when {
                    busy -> stringResource(R.string.appearance_wallpaper_picking)
                    wallpaperActive -> stringResource(R.string.appearance_wallpaper_applied)
                    else -> stringResource(R.string.appearance_wallpaper_desc)
                },
                modifier = Modifier.rowAnchor(stringResource(R.string.appearance_wallpaper_title)),
                showChevron = false,
                trailing = {
                    Button(
                        onClick = { pickWallpaper() },
                        enabled = !busy,
                    ) {
                        Text(
                            text = stringResource(
                                if (wallpaperActive) {
                                    R.string.appearance_wallpaper_retake
                                } else {
                                    R.string.appearance_wallpaper_pick
                                },
                            ),
                        )
                    }
                },
            )
            if (draft != null) {
                PrismRow(
                    title = stringResource(R.string.appearance_wallpaper_apply_title),
                    subtitle = stringResource(R.string.appearance_wallpaper_draft),
                    modifier = Modifier.rowAnchor(stringResource(R.string.appearance_wallpaper_apply_title)),
                    showChevron = false,
                    trailing = {
                        Button(onClick = { applyWallpaperDraft() }) {
                            Text(text = stringResource(R.string.appearance_wallpaper_apply))
                        }
                    },
                )
            }
        }

        // G11：导出跨端 JSON（一行 PrismRow；与壁纸组同款“组标题＝行标题”）。
        SettingsGroup(title = stringResource(R.string.appearance_export_cross_device)) {
            val style = activeStyle
            PrismRow(
                title = stringResource(R.string.appearance_export_cross_device),
                subtitle = if (style == null) {
                    stringResource(R.string.appearance_export_cross_device_empty)
                } else {
                    stringResource(R.string.appearance_export_cross_device_sub)
                },
                modifier = Modifier.rowAnchor(stringResource(R.string.appearance_export_cross_device)),
                showChevron = false,
                trailing = {
                    Button(
                        onClick = { exportLauncher.launch("${exportName ?: ""}.json") },
                        enabled = style != null && exportName != null,
                    ) {
                        Text(text = stringResource(R.string.appearance_export_cross_device_action))
                    }
                },
            )
            val exported = exportNotice
            if (exported != null) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = exported,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        val failure = error
        if (failure != null) {
            WarningCard {
                Text(
                    text = failure,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            Spacer(Modifier.height(20.dp))
        }
}

/**
 * 预设显示名资源（id -> 字符串资源；纯函数，JVM 可单测）。
 * m-15：未知 id 返回 null，调用方显示 id 本身——不得回落到
 * 墨云名（旧 else 分支把未知预设错标为“墨云”，导出名与列表
 * 标题都会误导；列表固定时未知 id 仍可能经旧激活 id 走到这里）。
 */
internal fun presetNameRes(id: String): Int? = when (id) {
    "preset-moyun" -> R.string.appearance_preset_moyun
    "preset-sumo" -> R.string.appearance_preset_sumo
    "preset-zhuqing" -> R.string.appearance_preset_zhuqing
    "preset-nuanzhi" -> R.string.appearance_preset_nuanzhi
    "preset-xingkong" -> R.string.appearance_preset_xingkong
    "preset-muzi" -> R.string.appearance_preset_muzi
    else -> null
}

/** 预设显示名：已知 id 取字符串资源，未知 id 显示 id 本身。 */
@Composable
private fun presetDisplayName(id: String): String =
    presetNameRes(id)?.let { stringResource(it) } ?: id

/**
 * 预设色带（m-06：浅深双变体并排——旧口径只画浅色变体，深色变体
 * 的键面在列表里永远看不到；每半仍按 key/control/accent 三段画）。
 */
@Composable
private fun PresetSwatch(style: SkinStyle) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(20.dp)
            .clip(RoundedCornerShape(4.dp)),
    ) {
        PresetSwatchStrip(colors = style.colorsFor(dark = false), modifier = Modifier.weight(1f))
        PresetSwatchStrip(colors = style.colorsFor(dark = true), modifier = Modifier.weight(1f))
    }
}

@Composable
private fun PresetSwatchStrip(colors: Map<String, String>, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .height(20.dp)
            .background(roleColor(colors, "panel")),
    ) {
        Box(
            modifier = Modifier
                .weight(3f)
                .height(20.dp)
                .background(roleColor(colors, "key")),
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .height(20.dp)
                .background(roleColor(colors, "control")),
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .height(20.dp)
                .background(roleColor(colors, "accent")),
        )
    }
}

/** 深浅双列迷你键盘预览：候选条 + 两排键帽（键 / 功能键 / 强调键）。 */
@Composable
private fun AppearancePreview(style: SkinStyle) {
    Row(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.appearance_preview_light),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(4.dp))
            MiniKeyboard(style = style, dark = false)
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.appearance_preview_dark),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(4.dp))
            MiniKeyboard(style = style, dark = true)
        }
    }
}

@Composable
private fun MiniKeyboard(style: SkinStyle, dark: Boolean) {
    val colors = style.colorsFor(dark)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(roleColor(colors, "panel"))
            .padding(6.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(10.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(roleColor(colors, "selected")),
        )
        Spacer(Modifier.height(4.dp))
        Row(modifier = Modifier.fillMaxWidth()) {
            KeyCap(
                modifier = Modifier.weight(1f),
                fill = roleColor(colors, "key"),
                label = "A",
                labelColor = roleColor(colors, "text"),
            )
            Spacer(Modifier.width(3.dp))
            KeyCap(
                modifier = Modifier.weight(1f),
                fill = roleColor(colors, "key"),
                label = null,
                labelColor = roleColor(colors, "text"),
            )
            Spacer(Modifier.width(3.dp))
            KeyCap(
                modifier = Modifier.weight(1f),
                fill = roleColor(colors, "control"),
                label = null,
                labelColor = roleColor(colors, "text"),
            )
        }
        Spacer(Modifier.height(4.dp))
        Row(modifier = Modifier.fillMaxWidth()) {
            KeyCap(
                modifier = Modifier.weight(1f),
                fill = roleColor(colors, "key"),
                label = null,
                labelColor = roleColor(colors, "text"),
            )
            Spacer(Modifier.width(3.dp))
            KeyCap(
                modifier = Modifier.weight(1f),
                fill = roleColor(colors, "accent"),
                label = null,
                labelColor = roleColor(colors, "accentText"),
            )
            Spacer(Modifier.width(3.dp))
            KeyCap(
                modifier = Modifier.weight(1f),
                fill = roleColor(colors, "key"),
                label = null,
                labelColor = roleColor(colors, "text"),
            )
        }
    }
}

@Composable
private fun KeyCap(
    modifier: Modifier,
    fill: Color,
    label: String?,
    labelColor: Color,
) {
    Box(
        modifier = modifier
            .height(18.dp)
            .clip(RoundedCornerShape(3.dp))
            .background(fill),
        contentAlignment = Alignment.Center,
    ) {
        if (label != null) {
            Text(
                text = label,
                fontSize = 10.sp,
                color = labelColor,
            )
        }
    }
}

private fun roleColor(colors: Map<String, String>, role: String): Color {
    val argb = colors[role]?.let { SkinStyle.parseHex(it) } ?: return Color.Transparent
    return Color(argb)
}
