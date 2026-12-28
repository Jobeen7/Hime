// SPDX-License-Identifier: GPL-3.0-or-later
package com.jobeen.hime.ui.screen

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jobeen.hime.R
import com.jobeen.hime.mieskin.host.SkinHost
import com.jobeen.hime.mieskin.keymap.CustomKeyboards
import com.jobeen.hime.mieskin.theme.ThemeManager
import com.jobeen.hime.ui.screen.ScreenComponent.GroupCard
import com.jobeen.hime.ui.screen.ScreenComponent.NavRow
import com.jobeen.hime.ui.screen.ScreenComponent.SettingsGroup
import com.jobeen.hime.ui.theme.prism.prismColors

/**
 * 键盘皮肤页：只剩 mie 皮肤系统支持的项。
 * 使用中预览（当前键盘真实行列）→ 键盘列表（点选生效）→ 导入 / 恢复内置。
 * 旧内置主题、背景图、图标主题、自定义主题、随机轮换已删除。
 */
@Composable
fun BuiltinThemeScreen(
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    var refresh by remember { mutableIntStateOf(0) }
    remember {
        SkinHost.appContext = context.applicationContext
        runCatching { CustomKeyboards.init(context) }
        true
    }
    val entries = remember(refresh) {
        CustomKeyboards.list().filter { it.secondaryOf.isEmpty() }
    }
    val activeId = remember(refresh) { CustomKeyboards.runtimeActiveId() }
    val active = remember(refresh, activeId) { CustomKeyboards.get(activeId) }

    fun select(id: String) {
        CustomKeyboards.setMode(CustomKeyboards.MODE_CUSTOM)
        CustomKeyboards.activeId = id
        ThemeManager.requestLayoutSwitch()
        refresh++
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val result = runCatching {
            val text = context.contentResolver.openInputStream(uri)
                ?.bufferedReader()?.use { it.readText() }
                ?: error("无法读取文件")
            CustomKeyboards.importDocument(text, replace = false)
            CustomKeyboards.setMode(CustomKeyboards.MODE_CUSTOM)
            ThemeManager.requestLayoutSwitch()
        }
        Toast.makeText(
            context,
            if (result.isSuccess) "导入成功" else "导入失败：${result.exceptionOrNull()?.message}",
            Toast.LENGTH_SHORT,
        ).show()
        refresh++
    }

    SettingsPageScaffold(
        title = stringResource(R.string.keyboard_theme),
        onBack = onBack,
    ) {
        SettingsGroup(title = "使用中") {
            Text(
                text = active?.name ?: "默认键盘",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(vertical = 8.dp),
            )
            if (active != null) {
                KeyboardPreview(active)
                Spacer(Modifier.height(8.dp))
            }
        }
        SettingsGroup(title = "键盘") {
            entries.forEachIndexed { index, entry ->
                if (index > 0) ScreenComponent.GroupDivider()
                NavRow(
                    title = entry.name.ifBlank { entry.id },
                    onClick = { select(entry.id) },
                    trailing = if (entry.id == activeId) {
                        {
                            Text(
                                text = "✓",
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    } else {
                        null
                    },
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        GroupCard {
            NavRow(
                title = stringResource(R.string.merged_skin_import),
                onClick = { importLauncher.launch(arrayOf("*/*")) },
            )
            ScreenComponent.GroupDivider()
            NavRow(
                title = "恢复内置键盘",
                onClick = {
                    runCatching { CustomKeyboards.restoreBuiltins(reset = false) }
                    ThemeManager.requestLayoutSwitch()
                    refresh++
                },
            )
        }
    }
}

@Composable
private fun KeyboardPreview(keyboard: CustomKeyboards.CustomKeyboard) {
    val palette = CustomKeyboards.activePalette()
    val background = parseColor(palette?.background) ?: prismColors.fill
    val keyText = parseColor(palette?.text) ?: prismColors.label
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(background)
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        keyboard.rows.forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                row.keys.forEach { key ->
                    Box(
                        modifier = Modifier
                            .weight(key.width.coerceAtLeast(1f))
                            .height(40.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color.White.copy(alpha = 0.55f))
                            .border(0.5.dp, Color.Black.copy(alpha = 0.08f), RoundedCornerShape(8.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = key.label,
                            color = keyText,
                            fontSize = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}

private fun parseColor(value: String?): Color? {
    if (value.isNullOrBlank()) return null
    return runCatching {
        val hex = value.removePrefix("#")
        val argb = when (hex.length) {
            6 -> "FF$hex"
            8 -> hex
            else -> return null
        }
        Color(argb.toLong(16))
    }.getOrNull()
}
