// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.ui.screen

import android.widget.Toast
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.jobeen.hime.data.ai.AiRepository
import com.jobeen.hime.data.ai.EngineAvailability
import com.jobeen.hime.data.keyboard.theme.KeyboardColors
import com.jobeen.hime.data.manager.KeyboardManager
import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.skin.ai.AiThemeApplier
import com.jobeen.hime.skin.ai.AiThemeAssist
import com.jobeen.hime.skin.ai.AiThemeService
import com.jobeen.hime.skin.appearance.AppearanceStore
import com.jobeen.hime.skin.editor.EditorKeyboards
import com.jobeen.hime.skin.editor.ThemeDraft
import com.jobeen.hime.skin.editor.ThemeEditorPreview
import com.jobeen.hime.skin.editor.ThemeEditorState
import com.jobeen.hime.skin.library.BuiltinPreviewLayout
import com.jobeen.hime.skin.library.SkinLibraryPrefs
import com.jobeen.hime.skin.store.SkinSnapshotStore
import com.jobeen.hime.ui.theme.prism.PrismSmallButton
import com.jobeen.hime.ui.theme.prism.PrismTextButton
import com.jobeen.hime.ui.theme.prism.PrismTextField
import com.jobeen.hime.ui.theme.prism.PrismWideButton
import kotlinx.coroutines.launch

/**
 * §3.2-2 AI 主题助手页（新独立页面）：
 * 输入一句话需求 → 在线大模型生成主题补丁 → 内存预览确认 → 点「应用」才写盘。
 *
 * 只发送当前外观参数与需求，不上传输入内容、候选词与剪贴板。
 * Key 走用户自填的 BYOK（与 F12 文本助手同一套配置），缺失时不可用、不发请求。
 * 生成结果只进 AI 覆盖层（`skins/<themeId>/overrides/<themeId>.ai.json`），
 * 不改主题包文件、不改 v2.1 格式；清除 AI 修改不碰手动编辑。
 *
 * E3 已挂接：AiActivity 分段 "ai_theme_assistant"（目录行 +
 * rowClicks + 深链键，见 MainSettingsCatalog）；宿主脚手架提供
 * 顶栏标题与返回，本页只出正文（玻璃批：页内重复的“返回”按钮与
 * 标题已删，onBack 参数保留供宿主签名不变）。LM 无此页参照，
 * 按脚手架/GroupCard/prism 行口径机械转换。
 */
@Composable
fun AiThemeAssistantPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val systemDark = isSystemInDarkTheme()
    val scope = rememberCoroutineScope()
    val themeId = remember {
        KeyboardColors.effectiveBuiltinThemeId(
            SkinLibraryPrefs.getColorMode(context),
            KeyboardManager.Keyboard.getThemeId(context),
            KeyboardManager.Keyboard.getLightThemeId(context),
            KeyboardManager.Keyboard.getDarkThemeId(context),
            systemDark,
        )
    }
    val baseScheme = remember { KeyboardColors.resolve(context) }
    // M-U1：AI 预览与编辑器同款分叉——同样按真机顺序叠外观层。
    val appearanceStyle = remember { AppearanceStore.resolveActiveStyle(context) }
    val snapshot = remember {
        SkinSnapshotStore.ensureLoaded(context, themeId)
            ?: SkinSnapshotStore.builtinSnapshot(context, themeId)
    }
    val service = remember { AiThemeService(AiRepository.get(context)) }
    var request by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var missingKey by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<AiThemeAssist.ParsedPatch?>(null) }
    var aiActive by remember { mutableStateOf(false) }
    var undoAvailable by remember { mutableStateOf(false) }
    var undoRaw by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(themeId) {
        missingKey = service.availability() !is EngineAvailability.Available
        aiActive = AiThemeApplier.isActiveForTheme(context, themeId)
    }

    val previewState = remember(result, snapshot) {
        val state = ThemeEditorState(snapshot)
        result?.let { state.draft.applyPatchJson(it.patch) }
        state
    }

    fun snapshotKeys(): List<AiThemeAssist.SnapshotKey> {
        // 快照只覆盖一个布局（QWERTY 预览布局）：单键补丁按 (布局，行，列)
        // 寻址，模型只能改快照里列出的键；切布局改键另行处理。
        val (layoutId, rows) = EditorKeyboards.defs(BuiltinPreviewLayout.QWERTY)
        val out = mutableListOf<AiThemeAssist.SnapshotKey>()
        for ((r, row) in rows.withIndex()) {
            for ((c, key) in row.withIndex()) {
                val label = (key.appearance as? KeyDef.Appearance.Text)?.displayText ?: ""
                val binding = key.behaviors.filterIsInstance<KeyDef.Behavior.Press>()
                    .firstOrNull()?.action?.let { it::class.simpleName.orEmpty() } ?: ""
                if (label.isEmpty() && binding.isEmpty()) continue
                out += AiThemeAssist.SnapshotKey(layoutId, r, c, label, binding)
            }
        }
        return out
    }

    fun generate() {
        scope.launch {
            busy = true
            error = null
            val snapshotJson = AiThemeAssist.buildSnapshotJson(
                themeId = themeId,
                schemeId = if (systemDark) ThemeDraft.DARK else ThemeDraft.LIGHT,
                style = snapshot.style,
                keys = snapshotKeys(),
            )
            when (val r = service.generate(request, snapshotJson)) {
                is AiThemeService.GenerateResult.Ok -> result = r.parsed
                is AiThemeService.GenerateResult.Fail -> {
                    error = r.message + if (r.warnings.isNotEmpty()) {
                        "\n" + r.warnings.take(AiThemeAssist.MAX_WARNINGS).joinToString("\n")
                    } else {
                        ""
                    }
                }
            }
            busy = false
        }
    }

    // 正文直接挂宿主脚手架的滚动列（横向 16dp 页边距由脚手架提供）。
    if (aiActive || undoAvailable) {
        Row(modifier = Modifier.fillMaxWidth()) {
            Spacer(modifier = Modifier.weight(1f))
            if (aiActive) {
                PrismSmallButton(
                    text = "清除 AI 修改",
                    onClick = {
                        scope.launch {
                            if (AiThemeApplier.clearForTheme(context, themeId)) {
                                aiActive = false
                                undoAvailable = false
                                Toast.makeText(context, "已清除 AI 主题修改", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                )
            }
            if (undoAvailable) {
                PrismSmallButton(
                    text = "撤销",
                    onClick = {
                        scope.launch {
                            if (AiThemeApplier.undoForTheme(context, themeId, undoRaw)) {
                                undoAvailable = false
                                aiActive = AiThemeApplier.isActiveForTheme(context, themeId)
                                Toast.makeText(context, "已撤销", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                )
            }
        }
        Spacer(modifier = Modifier.height(12.dp))
    }
    ScreenComponent.GroupCard {
        Text(
            text = "只发送当前外观参数与你的需求，不上传输入内容、候选词与剪贴板。",
            modifier = Modifier.padding(top = 12.dp, bottom = if (missingKey) 8.dp else 12.dp),
        )
        if (missingKey) {
            Text(
                text = "还没有配置 AI 服务：请先在 AI 服务设置里填写服务商、模型与 Key，再回来生成主题。",
                modifier = Modifier.padding(bottom = 12.dp),
            )
        }
    }
    Spacer(modifier = Modifier.height(12.dp))
    ScreenComponent.GroupCard {
        PrismTextField(
            value = request,
            onValueChange = { if (it.length <= AiThemeService.MAX_REQUEST) request = it },
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            label = { Text("想要的主题效果（一句话）") },
            placeholder = { Text("例如：改成深海蓝，圆角大一点") },
            minLines = 3,
        )
        Text(
            text = "${request.length}/${AiThemeService.MAX_REQUEST}",
            modifier = Modifier.padding(vertical = 8.dp),
        )
    }
    Spacer(modifier = Modifier.height(12.dp))
    PrismWideButton(
        text = "生成主题",
        onClick = ::generate,
        enabled = !busy && request.isNotBlank(),
        modifier = Modifier.fillMaxWidth(),
    )
    if (busy) {
        Spacer(modifier = Modifier.height(8.dp))
        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
    }
    error?.let {
        Spacer(modifier = Modifier.height(12.dp))
        ScreenComponent.ErrorCard {
            Text(it)
        }
    }

    val currentResult = result
    if (currentResult != null) {
        GlassAlertDialog(
            onDismissRequest = { result = null },
            confirmButton = {
                PrismTextButton(
                    text = "应用",
                    contentColor = MaterialTheme.colorScheme.primary,
                    onClick = {
                    scope.launch {
                        val outcome = AiThemeApplier.applyForTheme(context, themeId, currentResult.patch)
                        if (outcome.ok) {
                            undoRaw = outcome.previousRaw
                            undoAvailable = true
                            aiActive = true
                            result = null
                            Toast.makeText(context, "已应用", Toast.LENGTH_SHORT).show()
                        } else {
                            error = "写盘失败，请重试"
                            result = null
                        }
                    }
                    },
                )
            },
            dismissButton = {
                PrismTextButton(text = "重新生成", onClick = { result = null })
            },
            title = { Text(currentResult.summary.ifBlank { "生成结果" }) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    // M-U3：对话框内预览须有实尺寸——Canvas 无内在尺寸，
                    // 缺尺寸修饰即量为 0×0。包固定高 Box + fillMaxSize
                    //（与编辑器页同款）。
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(240.dp),
                    ) {
                        ThemeEditorPreview(
                            state = previewState,
                            baseScheme = baseScheme,
                            appearanceStyle = appearanceStyle,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Row {
                        PrismSmallButton(
                            text = "浅色",
                            onClick = { previewState.switchScheme(ThemeDraft.LIGHT) },
                        )
                        PrismSmallButton(
                            text = "深色",
                            onClick = { previewState.switchScheme(ThemeDraft.DARK) },
                        )
                    }
                    if (currentResult.changes.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("变更：")
                        for (change in currentResult.changes) Text("· $change")
                    }
                    if (currentResult.warnings.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("提醒：")
                        for (warning in currentResult.warnings.take(AiThemeAssist.MAX_WARNINGS)) {
                            Text("· $warning")
                        }
                    }
                }
            },
        )
    }
}
