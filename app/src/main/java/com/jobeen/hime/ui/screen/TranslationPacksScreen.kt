// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.jobeen.hime.R
import com.jobeen.hime.data.ai.AssistantPrefs
import com.jobeen.hime.data.ai.FoxletGate
import com.jobeen.hime.data.ai.FoxletModelRegistry
import com.jobeen.hime.data.ai.FoxletPackBackend
import com.jobeen.hime.data.ai.InstalledPack
import com.jobeen.hime.data.ai.OfflineTranslationCatalog
import com.jobeen.hime.data.ai.OfflineTranslator
import com.jobeen.hime.data.ai.PackDownloadResult
import com.jobeen.hime.data.ai.TranslationLanguages
import com.jobeen.hime.data.ai.TranslationPackManager
import com.jobeen.hime.ui.theme.prism.PrismRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * F12b 离线翻译语言包管理页（Hime 原生 Compose 实现）：
 * 门控说明 → 当前方向与大小 → 下载带进度 → 已安装列表与删除确认。
 * 方向取翻译面板的原文／目标语言偏好（[AssistantPrefs]），本页可切换；
 * 方向切换时按路由选包（直达 1 个／经英文中转 2 个）。
 * 下载走 Mozilla 官方 CDN（注册表地址），下载后按 sha256 校验，
 * 损坏包诚实报错、不静默装机。下载是用户主动触发的包安装，不是热路径联网。
 */
@Composable
fun TranslationPacksScreen(
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val backend = remember { FoxletPackBackend(context) }
    val supported = remember { FoxletGate.supported() }
    // 回调里不能调 stringResource()（lint：LocalContextGetResourceValueCall，
    // 新实例不进基线）：组合时预取文案供回调使用。
    val downloadFailedText = stringResource(R.string.translation_packs_download_failed)
    val deleteFailedText = stringResource(R.string.translation_packs_delete_failed)

    var source by rememberSaveable { mutableStateOf(AssistantPrefs.getTranslateSource(context)) }
    var target by rememberSaveable { mutableStateOf(AssistantPrefs.getTranslateTarget(context)) }
    var registry by remember { mutableStateOf<List<FoxletModelRegistry.Model>>(emptyList()) }
    var installed by remember { mutableStateOf<List<InstalledPack>>(emptyList()) }
    var loadFailed by remember { mutableStateOf(false) }
    var refreshTick by remember { mutableStateOf(0) }
    var downloading by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(0f) }
    var progressLabel by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var picking by remember { mutableStateOf<String?>(null) }
    var confirmDeleteKey by rememberSaveable { mutableStateOf<String?>(null) }
    val confirmDelete = confirmDeleteKey?.let { key ->
        installed.firstOrNull { "${it.source}|${it.target}" == key }
    }

    LaunchedEffect(refreshTick) {
        val loaded = runCatching {
            withContext(Dispatchers.IO) {
                FoxletModelRegistry.load(context) to backend.installed()
            }
        }.getOrNull()
        if (loaded == null) {
            loadFailed = true
        } else {
            registry = loaded.first
            installed = loaded.second
            loadFailed = false
        }
    }

    /** 注册表内的方向（直达／中转）——路由选包只认注册表有的方向。 */
    val registryPacks = remember(registry) {
        registry.map { OfflineTranslationCatalog.Pack(it.from, it.to) }
    }
    val requiredRoute = remember(registryPacks, source, target) {
        if (source == "auto" || source == target) emptyList()
        else OfflineTranslationCatalog.route(registryPacks, source, target)
    }
    val missingRoute = remember(requiredRoute, installed) {
        requiredRoute.filter { pack ->
            installed.none { it.source == pack.source && it.target == pack.target }
        }
    }
    val routeSizeMb = remember(requiredRoute, registry) {
        val models = FoxletModelRegistry.modelsForRoute(registry, requiredRoute)
        models?.sumOf { it.sizeBytes }?.let { it / 1024 / 1024 } ?: 0L
    }

    fun languageName(tag: String): String =
        TranslationLanguages.nameOrNull(tag)
            ?: Locale.forLanguageTag(tag).getDisplayName(Locale.SIMPLIFIED_CHINESE)

    fun startDownload() {
        if (downloading || missingRoute.isEmpty()) return
        downloading = true
        progress = 0f
        progressLabel = ""
        error = null
        scope.launch {
            val manager = TranslationPackManager(backend, registry)
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    manager.downloadRoute(missingRoute) { downloaded, total ->
                        scope.launch(Dispatchers.Main.immediate) {
                            progress = if (total > 0) downloaded.toFloat() / total.toFloat() else 0f
                            progressLabel = "${downloaded / 1024 / 1024} / ${total / 1024 / 1024} MB"
                        }
                    }
                }
            }.getOrElse { e: Throwable ->
                PackDownloadResult.Failed("pack_download_failed", e.message.orEmpty())
            }
            downloading = false
            progress = 0f
            when (result) {
                is PackDownloadResult.Success -> {
                    refreshTick++
                    // 装好的包立即预热（失败静默，翻译时按需加载）。
                    scope.launch {
                        OfflineTranslator.warmUpFoxletPacks(context, source, target)
                    }
                }
                is PackDownloadResult.Failed -> {
                    error = when (result.code) {
                        "pack_corrupt" -> result.message
                        "pack_not_found" -> result.message
                        else -> downloadFailedText
                    }
                }
            }
        }
    }

    fun deletePack(pack: InstalledPack) {
        confirmDeleteKey = null
        scope.launch {
            val ok = runCatching { withContext(Dispatchers.IO) { backend.delete(pack) } }.getOrDefault(false)
            if (ok) refreshTick++ else error = deleteFailedText
        }
    }

    SettingsPageScaffold(
        title = stringResource(R.string.translation_packs_title),
        onBack = onBack,
    ) {
        if (!supported) {
            ScreenComponent.GroupCard {
                Text(
                    text = stringResource(R.string.translation_packs_unsupported),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            }
            return@SettingsPageScaffold
        }
        ScreenComponent.GroupCard {
            Text(
                text = stringResource(R.string.translation_packs_note),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(vertical = 8.dp),
            )
        }
        Spacer(Modifier.height(12.dp))
        ScreenComponent.GroupCard {
            val sourceTitle = stringResource(R.string.translation_packs_source)
            PrismRow(
                horizontalPadding = 0.dp,
                title = sourceTitle,
                subtitle = languageName(source),
                modifier = Modifier.rowAnchor(sourceTitle),
                onClick = { picking = "source" },
            )
            val targetTitle = stringResource(R.string.translation_packs_target)
            PrismRow(
                horizontalPadding = 0.dp,
                title = targetTitle,
                subtitle = languageName(target),
                modifier = Modifier.rowAnchor(targetTitle),
                onClick = { picking = "target" },
            )
            if (requiredRoute.isEmpty()) {
                Text(
                    text = stringResource(R.string.translation_packs_no_direction),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            } else {
                Text(
                    text = "${stringResource(R.string.translation_packs_current_direction)}：" +
                        stringResource(
                            R.string.translation_packs_route_size,
                            languageName(source),
                            languageName(target),
                            routeSizeMb,
                        ) +
                        if (requiredRoute.size > 1) stringResource(R.string.translation_packs_via_english) else "",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
                if (missingRoute.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (downloading) {
                            Column(modifier = Modifier.weight(1f)) {
                                LinearProgressIndicator(
                                    progress = { progress },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Text(
                                    text = "${stringResource(R.string.translation_packs_downloading)} $progressLabel",
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(top = 4.dp),
                                )
                            }
                        } else {
                            TextButton(
                                onClick = { startDownload() },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(stringResource(R.string.translation_packs_download_current))
                            }
                        }
                    }
                }
            }
            error?.let {
                Text(
                    text = it,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        ScreenComponent.GroupCard {
            Text(
                text = stringResource(R.string.translation_packs_installed),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(vertical = 8.dp),
            )
            if (loadFailed) {
                Text(
                    text = stringResource(R.string.translation_packs_load_failed),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            } else if (installed.isEmpty()) {
                Text(
                    text = stringResource(R.string.translation_packs_none_installed),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            } else {
                for (pack in installed) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${languageName(pack.source)} → ${languageName(pack.target)}",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Text(
                                text = "${pack.bytes / 1024 / 1024} MB",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(onClick = { confirmDeleteKey = "${pack.source}|${pack.target}" }) {
                            Text(stringResource(R.string.phrase_delete))
                        }
                    }
                }
            }
        }
    }

    picking?.let { which ->
        val options = TranslationLanguages.ALL.keys.filter { it != "auto" }
        AlertDialog(
            onDismissRequest = { picking = null },
            title = { Text(stringResource(R.string.translation_packs_pick_language)) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                ) {
                    for (code in options) {
                        Text(
                            text = languageName(code),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (which == "source") source = code else target = code
                                    AssistantPrefs.setTranslateLanguages(
                                        context,
                                        if (which == "source") code else source,
                                        if (which == "target") code else target,
                                    )
                                    picking = null
                                }
                                .padding(vertical = 12.dp),
                        )
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { picking = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    confirmDelete?.let { pack ->
        SettingsConfirmDialog(
            onDismissRequest = { confirmDeleteKey = null },
            title = stringResource(R.string.translation_packs_delete_title),
            text = "${languageName(pack.source)} → ${languageName(pack.target)}",
            confirmText = stringResource(R.string.phrase_delete),
            onConfirm = { deletePack(pack) },
            dismissText = stringResource(R.string.cancel),
        )
    }
}
