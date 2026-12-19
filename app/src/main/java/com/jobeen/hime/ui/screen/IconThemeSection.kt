// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import android.content.SharedPreferences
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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.ui.res.painterResource
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.jobeen.hime.R
import com.jobeen.hime.base.log.DiagLog
import com.jobeen.hime.data.keyboard.theme.BoundThemeOverrides
import com.jobeen.hime.skin.icon.KeyIconLoadOptions
import com.jobeen.hime.skin.icon.KeyIconLoader
import com.jobeen.hime.skin.icon.HimeIconTheme
import com.jobeen.hime.skin.icon.IconThemeManager
import com.jobeen.hime.skin.icon.IconThemeStore
import com.jobeen.hime.skin.icon.iconThemeSelectionStale
import com.jobeen.hime.skin.library.SkinLibraryPrefs
import com.jobeen.hime.skin.pack.IconThemePack
import com.jobeen.hime.skin.pack.IconThemeParser
import com.jobeen.hime.skin.pack.ThemePackStore
import com.jobeen.hime.ui.screen.ScreenComponent.NavRow
import com.jobeen.hime.ui.screen.ScreenComponent.SliderRow
import com.jobeen.hime.ui.screen.ScreenComponent.SettingsGroup
import com.jobeen.hime.ui.theme.prism.prismColors
import com.jobeen.hime.ui.theme.prism.prismType
import com.jobeen.hime.ui.theme.prism.PrismWideButton
import com.jobeen.hime.ui.theme.prism.PrismHairline
import com.jobeen.hime.ui.screen.ScreenComponent.GroupCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 图标主题组（工具栏设置页内）：
 * 点行先打开预览（代表图标网格），在预览里点“使用此主题”才应用；
 * 应用走全文解析（图标映射原样带入，经 IconThemeManager.applyTheme
 * 落盘并记活动名，键面与工具栏同源生效）；每行带主题预览图
 * （previewSvg 渲染）；选中态圆环＋对勾；损坏套数如实展示。
 * 首行“系统默认”＝不使用图标主题，键盘与工具栏用内置默认图标，
 * 点开预览确认后清除活动主题。编辑入口在组末，子页由宿主页打开。
 */
@Composable
fun IconThemeSection(onOpenEditor: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(!ThemePackStore.isIconLoaded()) }
    var iconThemes by remember { mutableStateOf<List<IconThemePack>>(emptyList()) }
    var iconFailures by remember { mutableStateOf(ThemePackStore.iconFailures()) }
    var selectionRevision by remember { mutableStateOf(0) }
    DisposableEffect(context) {
        val prefs = listOf(
            IconThemeStore.PREFS_NAME,
            SkinLibraryPrefs.PREFS_NAME,
            BoundThemeOverrides.PREFS_NAME,
        ).map { context.getSharedPreferences(it, android.content.Context.MODE_PRIVATE) }
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            selectionRevision++
        }
        prefs.forEach { it.registerOnSharedPreferenceChangeListener(listener) }
        onDispose { prefs.forEach { it.unregisterOnSharedPreferenceChangeListener(listener) } }
    }
    val activeIconTheme = remember(selectionRevision) {
        SkinLibraryPrefs.getActiveIconTheme(context)
    }
    val manualSelection = remember(selectionRevision) {
        IconThemeStore.hasManualSelection(context)
    }
    val boundThemeName = remember(selectionRevision) {
        BoundThemeOverrides.iconThemeName(context)?.takeIf { it.isNotBlank() }
    }
    val boundIconActive = !manualSelection && boundThemeName != null
    val activeThemeName = remember(selectionRevision) {
        if (boundIconActive) boundThemeName else IconThemeStore.getActiveName(context)
    }
    val systemDefaultActive = activeThemeName == null
    val applyFailedText = stringResource(R.string.icon_theme_apply_failed)

    LaunchedEffect(Unit) {
        val icons = withContext(Dispatchers.IO) { ThemePackStore.loadIconThemes(context) }
        iconThemes = icons.iconThemes
        iconFailures = icons.failures
        loading = false
        // 升级对齐：用户所选包与用户活动主题不一致、或活动主题
        // 图标为空时，该选择没有真正生效，清掉包 id，避免行上
        // 挂着“已使用”却无法重应用的选中态。比对对象是用户
        // 选择而非绑定生效主题——绑定生效时拿生效主题比对会
        // 把用户包 id 误抹，三处状态互相不一致。
        val selectedPack = icons.iconThemes.firstOrNull { it.iconThemeId == activeIconTheme }
        val userTheme = withContext(Dispatchers.IO) {
            IconThemeStore.getActiveName(context)?.let { name ->
                runCatching { IconThemeStore.load(context, name) }.getOrNull()
            }
        }
        if (activeIconTheme != null &&
            iconThemeSelectionStale(
                selectedPack?.name,
                userTheme ?: HimeIconTheme.default(),
            )
        ) {
            // 三修：失效自检名/id 同清——只清 id 时工具栏仍读
            // 活动名主题图、键面回默认，三处状态互不一致。
            SkinLibraryPrefs.setActiveIconTheme(context, null)
            IconThemeStore.setActiveName(context, null)
            IconThemeManager.invalidate()
            SkinLibraryPrefs.bumpIconThemeRevision(context)
        }
    }

    // 预览态：点行只打开预览，确认使用才应用（不点选即生效）。
    var previewPack by remember { mutableStateOf<IconThemePack?>(null) }
    var previewTheme by remember { mutableStateOf<HimeIconTheme?>(null) }
    var previewSystemDefault by remember { mutableStateOf(false) }

    fun openPreview(pack: IconThemePack) {
        previewPack = pack
        previewTheme = null
        scope.launch {
            previewTheme = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = context.assets.open(pack.assetPath).use { it.readBytes() }
                    IconThemeParser.parseFullTheme(bytes)
                }.getOrNull()
            }
        }
    }

    fun applyPackIconTheme(pack: IconThemePack, theme: HimeIconTheme?) {
        scope.launch {
            val ok = runCatching {
                withContext(Dispatchers.IO) {
                    // 全文应用：图标映射必须原样带入，只带名称／作者／
                    // 版本的空主题应用后键面与工具栏都不会变。
                    val full = theme ?: run {
                        val bytes = context.assets.open(pack.assetPath)
                            .use { it.readBytes() }
                        IconThemeParser.parseFullTheme(bytes)
                            ?: error("icon theme parse failed: ${pack.iconThemeId}")
                    }
                    // 显式自选立即生效，绑定保留供“跟随皮肤”恢复。
                    IconThemeManager.applyTheme(context, full, bundled = true)
                }
            }
            if (ok.isSuccess) {
                SkinLibraryPrefs.setActiveIconTheme(context, pack.iconThemeId)
            } else {
                DiagLog.e("icon-theme", "pack_apply_failed", mapOf("id" to pack.iconThemeId))
                Toast.makeText(context, applyFailedText, Toast.LENGTH_SHORT).show()
            }
        }
    }

    if (!loading && iconThemes.isEmpty() && iconFailures.isEmpty()) return
    SettingsGroup(title = stringResource(R.string.icon_theme_active)) {
        Text(
            text = activeThemeName ?: stringResource(R.string.icon_theme_system_default),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(vertical = 12.dp),
        )
        if (loading) {
            Text(
                text = stringResource(R.string.layout_editor_loading),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(vertical = 12.dp),
            )
        }
        if (boundIconActive) {
            Text(
                text = stringResource(R.string.icon_theme_bound_active),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(vertical = 12.dp),
            )
        }
        IconThemeRow(
            title = stringResource(R.string.icon_theme_follow_skin),
            subtitle = stringResource(R.string.icon_theme_follow_skin_desc),
            isActive = !manualSelection,
            onClick = { IconThemeManager.followSkinBinding(context) },
            leading = {
                Image(
                    painter = painterResource(R.drawable.ic_toolbar_emoji),
                    contentDescription = null,
                    modifier = Modifier.size(32.dp),
                )
            },
        )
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
            isActive = systemDefaultActive,
            onClick = { previewSystemDefault = true },
            leading = {
                // 系统默认＝内置默认键盘／工具栏图标，行首图用默认工具栏
                // 图标示意，不用桌面图标冒充。
                Image(
                    painter = painterResource(R.drawable.ic_toolbar_emoji),
                    contentDescription = null,
                    modifier = Modifier.size(32.dp),
                )
            },
        )
    }
    // 页顶栏已是「图标主题」，卡内不再重复同名组头，直接展示主题网格。
    GroupCard {
        iconThemes.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { pack ->
                    Column(
                        Modifier.weight(1f).clip(MaterialTheme.shapes.medium)
                            .background(prismColors.fill).clickable { openPreview(pack) }
                            .padding(12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        IconThemePreview(pack = pack, isActive = activeThemeName == pack.name)
                        Text(pack.name, style = prismType.subheadline, fontWeight = FontWeight.Medium, maxLines = 2, textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis)
                        Text(
                            text = if (activeThemeName == pack.name) stringResource(R.string.icon_theme_active)
                                else stringResource(R.string.icon_theme_count, pack.iconCount),
                            style = prismType.footnote,
                            color = prismColors.secondaryLabel,
                        )
                    }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
            Spacer(Modifier.height(12.dp))
        }
    }
    SettingsGroup(title = stringResource(R.string.icon_theme_edit)) {
        // 用户图标倍率（70–160%，与主题缩放双 clamp）：全局唯一入口，
        // 与单钮图标大小（dp）是不同功能，不重复。写偏好即 bump
        // 代次，已建键盘按新倍率重读工具栏/键面图标。
        var iconScalePercent by remember {
            mutableStateOf(SkinLibraryPrefs.getIconScalePercent(context).toFloat())
        }
        SliderRow(
            title = stringResource(R.string.icon_scale_percent),
            value = iconScalePercent,
            defaultValue = 100f,
            valueLabel = stringResource(
                R.string.icon_scale_percent_value,
                iconScalePercent.toInt(),
            ),
            range = 70f..160f,
            steps = 8,
            onValueChange = {
                iconScalePercent = it
                SkinLibraryPrefs.setIconScalePercent(context, it.toInt())
            },
        )
        NavRow(
            title = stringResource(R.string.icon_theme_edit),
            onClick = onOpenEditor,
        )
    }
    previewPack?.let { pack ->
        IconThemePreviewDialog(
            title = pack.name,
            theme = previewTheme,
            isActive = activeThemeName == pack.name,
            onDismiss = { previewPack = null },
            onUse = {
                applyPackIconTheme(pack, previewTheme)
                previewPack = null
            },
        )
    }
    if (previewSystemDefault) {
        SystemDefaultPreviewDialog(
            isActive = systemDefaultActive,
            onDismiss = { previewSystemDefault = false },
            onUse = {
                // 系统默认也是显式选择，立即生效。
                IconThemeManager.clearActive(context)
                SkinLibraryPrefs.setActiveIconTheme(context, null)
                previewSystemDefault = false
            },
        )
    }
}

/** 预览代表槽位：键面功能键 + 工具栏常用钮，一眼看清整套风格。 */
private val PREVIEW_SLOTS = listOf(
    "keys.capslock.none", "keys.backspace", "keys.return.default",
    "keys.language", "keys.space", "keys.emoji",
    "toolbar.clipboard", "toolbar.undo", "toolbar.redo",
    "toolbar.cursor_move", "toolbar.theme", "system.hide_keyboard",
)

/** 图标主题预览：代表图标网格 + 使用／取消；未确认不应用。 */
@Composable
private fun IconThemePreviewDialog(
    title: String,
    theme: HimeIconTheme?,
    isActive: Boolean,
    onDismiss: () -> Unit,
    onUse: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        SettingsPageScaffold(title = title, onBack = onDismiss) {
        GroupCard {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (theme == null) {
                    Text(
                        text = stringResource(R.string.layout_editor_loading),
                        style = MaterialTheme.typography.bodySmall,
                    )
                } else {
                    val slots = PREVIEW_SLOTS.filter { theme.icons.containsKey(it) }
                    for (row in slots.chunked(6)) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            for (slot in row) {
                                IconValuePreview(theme.icons.getValue(slot))
                            }
                        }
                    }
                    Text(
                        text = String.format(
                            stringResource(R.string.icon_theme_count),
                            theme.icons.size,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            PrismWideButton(
                text = stringResource(
                        if (isActive) {
                            R.string.icon_theme_active
                        } else {
                            R.string.icon_theme_preview_use
                        },
                    ),
                onClick = onUse,
                enabled = theme != null && !isActive,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        }
    }
}

/** 系统默认预览：内置默认工具栏图标 + 含义说明，确认后清除图标主题。 */
@Composable
private fun SystemDefaultPreviewDialog(
    isActive: Boolean,
    onDismiss: () -> Unit,
    onUse: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        SettingsPageScaffold(title = stringResource(R.string.icon_theme_system_default), onBack = onDismiss) {
        GroupCard {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (painter in listOf(
                        painterResource(R.drawable.ic_toolbar_emoji),
                        painterResource(R.drawable.ic_toolbar_select_all),
                        painterResource(R.drawable.ic_toolbar_copy),
                        painterResource(R.drawable.ic_toolbar_paste),
                        painterResource(R.drawable.ic_keyboard_clipboard),
                        painterResource(R.drawable.ic_keyboard_voice),
                    )) {
                        Image(
                            painter = painter,
                            contentDescription = null,
                            modifier = Modifier.size(32.dp),
                        )
                    }
                }
                Text(
                    text = stringResource(R.string.icon_theme_system_default_desc),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Spacer(Modifier.height(12.dp))
            PrismWideButton(
                text = stringResource(
                        if (isActive) {
                            R.string.icon_theme_active
                        } else {
                            R.string.icon_theme_preview_use
                        },
                    ),
                onClick = onUse,
                enabled = !isActive,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        }
    }
}

/**
 * 图标值 → 预览位图（唯一解码口）：与键面/工具栏同一 [KeyIconLoader]，
 * SVG/Vector/PNG data URI/svg: 前缀全走值解析——旧预览直连 SVG
 * 渲染器，PNG 套预览全空白。失败返回 null，调用方留空块不冒充。
 */
private fun decodeIconPreview(
    context: android.content.Context,
    value: String,
): Bitmap? = runCatching {
    val drawable = KeyIconLoader(context.resources).load(
        value,
        "preview",
        KeyIconLoadOptions(
            baseWidthPx = ICON_PREVIEW_PX,
            baseHeightPx = ICON_PREVIEW_PX,
        ),
    ) ?: return@runCatching null
    val bmp = Bitmap.createBitmap(
        ICON_PREVIEW_PX, ICON_PREVIEW_PX, Bitmap.Config.ARGB_8888,
    )
    drawable.setBounds(0, 0, ICON_PREVIEW_PX, ICON_PREVIEW_PX)
    drawable.draw(Canvas(bmp))
    bmp
}.getOrNull()

/** 单个图标值预览块（统一加载器渲染，失败留空块不冒充）。 */
@Composable
private fun IconValuePreview(svgValue: String) {
    val context = LocalContext.current
    val bitmap by produceState<Bitmap?>(null, svgValue) {
        value = withContext(Dispatchers.IO) {
            decodeIconPreview(context, svgValue)
        }
    }
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(prismColors.fill),
        contentAlignment = Alignment.Center,
    ) {
        bitmap?.let { bmp ->
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.size(32.dp),
                contentScale = ContentScale.Fit,
            )
        }
    }
}

/** 预览渲染边长（px）：32dp 图块在高密度屏上不糊。 */
private const val ICON_PREVIEW_PX = 96

/**
 * 图标主题预览图块：渲染包的 previewSvg（thumbnail_svg 或代表图标，
 * 复用键盘键面同一 KeyIconLoader），IO 线程出图；渲染失败回落
 * 首字块，不拿默认图标冒充。选中态加主色圆环（行尾另有对勾）。
 */
@Composable
private fun IconThemePreview(pack: IconThemePack, isActive: Boolean) {
    val context = LocalContext.current
    val bitmap by produceState<Bitmap?>(null, pack.iconThemeId, pack.previewSvg) {
        value = withContext(Dispatchers.IO) {
            val svg = pack.previewSvg ?: return@withContext null
            decodeIconPreview(context, svg)
        }
    }
    Box(
        modifier = Modifier
            .size(64.dp)
            .clip(CircleShape)
            .background(prismColors.fill)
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
                modifier = Modifier.size(56.dp),
                contentScale = ContentScale.Fit,
            )
        } else {
            Text(
                text = pack.name.firstOrNull()?.toString().orEmpty(),
                style = prismType.body,
                fontWeight = FontWeight.Medium,
                color = prismColors.secondaryLabel,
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
                style = prismType.body,
                fontWeight = FontWeight.Bold,
                color = prismColors.label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = prismType.footnote,
                color = prismColors.secondaryLabel,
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

