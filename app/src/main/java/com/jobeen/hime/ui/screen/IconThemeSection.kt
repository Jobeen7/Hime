// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import android.graphics.Bitmap
import android.graphics.Canvas
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jobeen.hime.R
import com.jobeen.hime.skin.diag.DiagLog
import com.jobeen.hime.skin.icon.AndroidSvgRenderer
import com.jobeen.hime.skin.icon.HimeIconTheme
import com.jobeen.hime.skin.icon.IconThemeManager
import com.jobeen.hime.skin.icon.IconThemeStore
import com.jobeen.hime.skin.library.SkinLibraryPrefs
import com.jobeen.hime.skin.pack.IconThemePack
import com.jobeen.hime.skin.pack.ThemePackStore
import com.jobeen.hime.ui.screen.ScreenComponent.NavRow
import com.jobeen.hime.ui.screen.ScreenComponent.SettingsGroup
import com.jobeen.hime.ui.theme.LauncherIcon
import com.jobeen.hime.ui.theme.rememberLauncherIconPainter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 图标主题组（2026-12-12 Jobeen 定：从键盘皮肤页挪到工具栏设置页）：
 * 点行即选即应用（按包名建成编辑器侧主题，经 IconThemeManager.applyTheme
 * 走应用入口）；每行带主题预览图（previewSvg 渲染）；选中态圆环＋对勾；
 * 损坏套数如实展示。首行“系统默认”是不选入口（清活动主题）。
 * 编辑入口在组末，子页由宿主页（工具栏设置）打开。
 */
@Composable
fun IconThemeSection(onOpenEditor: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(!ThemePackStore.isIconLoaded()) }
    var iconThemes by remember { mutableStateOf<List<IconThemePack>>(emptyList()) }
    var iconFailures by remember { mutableStateOf(ThemePackStore.iconFailures()) }
    var activeIconTheme by remember {
        mutableStateOf(SkinLibraryPrefs.getActiveIconTheme(context))
    }
    val applyFailedText = stringResource(R.string.icon_theme_apply_failed)

    LaunchedEffect(Unit) {
        val icons = withContext(Dispatchers.IO) { ThemePackStore.loadIconThemes(context) }
        iconThemes = icons.iconThemes
        iconFailures = icons.failures
        loading = false
        // 升级对齐：编辑器侧活动名与已选包名不一致时，该选择从未真正
        // 应用，清掉包 id，避免行上挂着未生效的选中态。
        val selectedPack = icons.iconThemes.firstOrNull { it.iconThemeId == activeIconTheme }
        if (activeIconTheme != null &&
            selectedPack?.name != IconThemeStore.getActiveName(context)
        ) {
            SkinLibraryPrefs.setActiveIconTheme(context, null)
            activeIconTheme = null
        }
    }

    fun applyPackIconTheme(pack: IconThemePack) {
        scope.launch {
            val ok = runCatching {
                withContext(Dispatchers.IO) {
                    IconThemeManager.applyTheme(
                        context,
                        HimeIconTheme(
                            name = pack.name,
                            author = pack.author,
                            version = pack.version,
                        ),
                    )
                }
            }.isSuccess
            if (ok) {
                SkinLibraryPrefs.setActiveIconTheme(context, pack.iconThemeId)
                activeIconTheme = pack.iconThemeId
            } else {
                DiagLog.e("icon-theme", "pack_apply_failed", mapOf("id" to pack.iconThemeId))
                Toast.makeText(context, applyFailedText, Toast.LENGTH_SHORT).show()
            }
        }
    }

    if (!loading && iconThemes.isEmpty() && iconFailures.isEmpty()) return
    SettingsGroup(title = stringResource(R.string.icon_theme_section)) {
        if (loading) {
            Text(
                text = stringResource(R.string.layout_editor_loading),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(vertical = 12.dp),
            )
        }
        if (iconFailures.isNotEmpty()) {
            Text(
                text = String.format(
                    stringResource(R.string.icon_theme_failed),
                    iconFailures.size,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
            Text(
                text = String.format(
                    stringResource(R.string.icon_theme_failed_names),
                    iconFailures.joinToString(", ") { it.assetPath.substringAfterLast('/') },
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconThemeRow(
            title = stringResource(R.string.icon_theme_system_default),
            subtitle = stringResource(R.string.icon_theme_default_icon),
            isActive = activeIconTheme == null,
            onClick = {
                IconThemeManager.clearActive(context)
                SkinLibraryPrefs.setActiveIconTheme(context, null)
                activeIconTheme = null
            },
            leading = {
                Image(
                    painter = rememberLauncherIconPainter(LauncherIcon.DEFAULT_SLUG),
                    contentDescription = null,
                    modifier = Modifier.size(32.dp),
                )
            },
        )
        for (iconTheme in iconThemes) {
            IconThemeRow(
                title = iconTheme.name,
                subtitle = String.format(
                    stringResource(R.string.icon_theme_count),
                    iconTheme.iconCount,
                ),
                isActive = activeIconTheme == iconTheme.iconThemeId,
                onClick = { applyPackIconTheme(iconTheme) },
                leading = {
                    IconThemePreview(
                        pack = iconTheme,
                        isActive = activeIconTheme == iconTheme.iconThemeId,
                    )
                },
            )
        }
        NavRow(
            title = stringResource(R.string.icon_theme_edit),
            onClick = onOpenEditor,
        )
    }
}

/** 预览渲染边长（px）：32dp 图块在高密度屏上不糊。 */
private const val ICON_PREVIEW_PX = 96

/**
 * 图标主题预览图块：渲染包的 previewSvg（thumbnail_svg 或代表图标，
 * 复用键盘键面同一 AndroidSvgRenderer），IO 线程出图；渲染失败回落
 * 首字块，不拿默认图标冒充。选中态加主色圆环（行尾另有对勾）。
 */
@Composable
private fun IconThemePreview(pack: IconThemePack, isActive: Boolean) {
    val context = LocalContext.current
    val bitmap by produceState<Bitmap?>(null, pack.iconThemeId, pack.previewSvg) {
        value = withContext(Dispatchers.IO) {
            val svg = pack.previewSvg ?: return@withContext null
            runCatching {
                val drawable = AndroidSvgRenderer(context.resources)
                    .render(svg, ICON_PREVIEW_PX, ICON_PREVIEW_PX, null)
                    ?: return@runCatching null
                val bmp = Bitmap.createBitmap(
                    ICON_PREVIEW_PX, ICON_PREVIEW_PX, Bitmap.Config.ARGB_8888,
                )
                drawable.setBounds(0, 0, ICON_PREVIEW_PX, ICON_PREVIEW_PX)
                drawable.draw(Canvas(bmp))
                bmp
            }.getOrNull()
        }
    }
    Box(
        modifier = Modifier
            .size(32.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .then(
                if (isActive) {
                    Modifier.border(2.dp, MaterialTheme.colorScheme.primary, CircleShape)
                } else {
                    Modifier
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        val bmp = bitmap
        if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.size(28.dp),
                contentScale = ContentScale.Fit,
            )
        } else {
            Text(
                text = pack.name.firstOrNull()?.toString().orEmpty(),
                fontSize = 17.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/**
 * 图标主题行：NavRow 同形（纵向 14dp、标题 16sp 加粗、副标题 13sp、
 * 行尾选中对勾），leading 为 32dp 图块（调用方给内容：包行是主题
 * 预览图，“系统默认”行是默认桌面图标真图）。行高与其它带副标题行一致。
 */
@Composable
private fun IconThemeRow(
    title: String,
    subtitle: String,
    isActive: Boolean,
    onClick: () -> Unit,
    leading: @Composable () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier.size(32.dp),
            contentAlignment = Alignment.Center,
        ) {
            leading()
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 17.sp,
                lineHeight = 22.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                fontSize = 13.sp,
                lineHeight = 18.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (isActive) {
            Spacer(Modifier.width(12.dp))
            ScreenComponent.SelectedCheckBadge()
        }
    }
}

