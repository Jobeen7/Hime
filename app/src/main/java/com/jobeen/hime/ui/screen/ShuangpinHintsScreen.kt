// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.ui.screen

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import com.jobeen.hime.ui.theme.prism.PrismRadio
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.jobeen.hime.R
import com.jobeen.hime.base.net.HttpClientFactory
import com.jobeen.hime.data.merge.MergeWiring
import com.jobeen.hime.skin.layout.ShuangpinHintException
import com.jobeen.hime.skin.layout.ShuangpinHintPreset
import com.jobeen.hime.skin.layout.ShuangpinHintPresets
import com.jobeen.hime.skin.layout.ShuangpinHintProblem
import com.jobeen.hime.skin.layout.ShuangpinHintSnapshot
import com.jobeen.hime.skin.layout.ShuangpinHints
import com.jobeen.hime.ui.theme.prism.PrismGlassMenu
import com.jobeen.hime.ui.theme.prism.PrismGlassMenuItem
import com.jobeen.hime.ui.theme.prism.PrismMoreButton
import com.jobeen.hime.ui.theme.prism.PrismRow
import com.jobeen.hime.ui.theme.prism.PrismSwitch
import com.jobeen.hime.ui.theme.prism.prismColors
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.URL
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/** 导入文件／链接的读取上限（字节，与 ShuangpinHintCodec 同口径）。 */
private const val MAX_IMPORT_BYTES = 256 * 1024

/** 带上限的流读取：超限即按文档过大拒绝，不把整流读进内存。 */
@Throws(ShuangpinHintException::class)
private fun readCappedBytes(stream: InputStream, cap: Int): ByteArray {
    val out = ByteArrayOutputStream()
    val buf = ByteArray(8192)
    var total = 0
    while (true) {
        val n = stream.read(buf)
        if (n < 0) break
        total += n
        if (total > cap) throw ShuangpinHintException(ShuangpinHintProblem.TOO_LARGE)
        out.write(buf, 0, n)
    }
    return out.toByteArray()
}

/** 双拼提示导入链接的 OkHttp 客户端：禁一切自动跟随，重定向手动跟（见 [fetchCappedBytes]）。 */
private val shuangpinHttpClient = HttpClientFactory.noRedirects()
    .connectTimeout(10, TimeUnit.SECONDS)
    .readTimeout(10, TimeUnit.SECONDS)
    .build()

@Throws(IOException::class)
internal fun fetchCappedBytes(
    url: String,
    cap: Int,
    client: OkHttpClient = shuangpinHttpClient,
): ByteArray {
    // 仅 HTTPS：手填链接不接受 http 首跳（与方案下载手填 URL 同口径）；
    // 只接受 2xx：404 错误页也会被当提示文档读入。重定向手动跟（最多 5 跳），
    // https→http 跳变直接拒绝；每跳重验目标 host 与初始 host 一致、只接受 http(s) 目标。
    val initial = runCatching { URL(url) }.getOrNull()
        ?: throw IOException("Only https:// URLs are accepted")
    if (!initial.protocol.equals("https", ignoreCase = true)) {
        throw IOException("Only https:// URLs are accepted")
    }
    var current = initial
    var remainingRedirects = 5
    while (true) {
        val request = Request.Builder().url(current).get().build()
        val bytes = client.newCall(request).execute().use { response ->
            val code = response.code
            if (code in 300..399) {
                val location = response.header("Location")
                if (remainingRedirects-- <= 0 || location.isNullOrBlank()) {
                    throw IOException("Too many redirects or missing Location")
                }
                val next = URL(current, location)
                if (!next.protocol.equals("https", ignoreCase = true) &&
                    !next.protocol.equals("http", ignoreCase = true)
                ) {
                    throw IOException("Only http(s) redirect targets are accepted")
                }
                if (current.protocol == "https" && next.protocol == "http") {
                    throw IOException("Refusing an HTTPS to HTTP redirect")
                }
                if (!next.host.equals(initial.host, ignoreCase = true)) {
                    throw IOException("Refusing a cross-host redirect")
                }
                current = next
                return@use null
            }
            if (code !in 200..299) {
                throw IOException("HTTP $code")
            }
            response.body?.byteStream()?.use { readCappedBytes(it, cap) } ?: ByteArray(0)
        }
        if (bytes != null) return bytes
    }
}

/**
 * 双拼提示设置页（C19，G01，Hime 原生 Compose 屏，独立页）。
 *
 * - 总开关：读写 MergeWiring 快照的开关位（关即清空键面提示，
 *   下次切方案／刷新时即隐；开关切换本身不重建键盘）。
 * - 预设列表：点行即选即显；每预设 ⋮ 菜单（复制／编辑／导出／
 *   删除，内置预设禁删改）；新建走逐字母编辑器。
 * - 自定义编辑器：名称栏＋按键盘行排的逐字母输入框，逐框给
 *   字节上限错（16 字节），保存按钮置灰至合法且有改动，
 *   弃改二次确认；不要大 JSON 文本框。
 * - 导入文件／导入链接／导出全部／重置行；损坏态顶部错误行。
 * - 校验按 ShuangpinHintProblem 逐项提示，不只写“无效”。
 */
@Composable
fun ShuangpinHintsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var snapshot by remember { mutableStateOf(MergeWiring.shuangpinSnapshot(context)) }
    var corrupt by remember { mutableStateOf(MergeWiring.shuangpinDocumentError(context)) }
    var notice by remember { mutableStateOf<String?>(null) }
    var noticeIsError by remember { mutableStateOf(false) }
    var menuPreset by remember { mutableStateOf<ShuangpinHintPreset?>(null) }
    // 行内 ⋯ 玻璃菜单锚点（被点行右缘／下沿＋上沿），菜单跟行打开；
    // lastMenuPreset 让退场 200ms 内菜单项不消失（expanded 已关）。
    var lastMenuPreset by remember { mutableStateOf<ShuangpinHintPreset?>(null) }
    var menuAnchorAt by remember { mutableStateOf<DpOffset?>(null) }
    var menuAnchorTop by remember { mutableStateOf<Dp?>(null) }
    val menuDensity = LocalDensity.current
    var deleteTarget by remember { mutableStateOf<ShuangpinHintPreset?>(null) }
    var showResetConfirm by remember { mutableStateOf(false) }
    var showImportLink by remember { mutableStateOf(false) }
    var importLinkUrl by remember { mutableStateOf("") }
    var importingLink by remember { mutableStateOf(false) }
    var editorOpen by remember { mutableStateOf(false) }
    var editorTarget by remember { mutableStateOf<ShuangpinHintPreset?>(null) }
    var editorName by remember { mutableStateOf("") }
    var editorHints by remember { mutableStateOf<Map<Char, String>>(emptyMap()) }
    var showDiscardConfirm by remember { mutableStateOf(false) }
    var exportPreset by remember { mutableStateOf<ShuangpinHintPreset?>(null) }
    var exportAllPending by remember { mutableStateOf(false) }

    BackHandler { onBack() }

    // 预取文案：回调里只取用，不调 context.getString。
    val cancelText = stringResource(R.string.cancel)
    val saveText = stringResource(R.string.save)
    val copyText = stringResource(R.string.copy)
    val editText = stringResource(R.string.edit)
    val deleteText = stringResource(R.string.delete)
    val moreText = stringResource(R.string.more)
    val newPresetText = stringResource(R.string.shuangpin_hints_new_preset)
    val editPresetText = stringResource(R.string.shuangpin_hints_editor_title_edit)
    val exportText = stringResource(R.string.shuangpin_hints_export)
    val exportedText = stringResource(R.string.shuangpin_hints_exported)
    val importActionText = stringResource(R.string.shuangpin_hints_import_action)
    val importedFormat = stringResource(R.string.shuangpin_hints_imported)
    val importFailedFormat = stringResource(R.string.shuangpin_hints_import_failed)
    val exportFailedFormat = stringResource(R.string.shuangpin_hints_export_failed)
    val copiedFormat = stringResource(R.string.shuangpin_hints_copied)
    val deletedFormat = stringResource(R.string.shuangpin_hints_deleted)
    val copyNameFormat = stringResource(R.string.shuangpin_hints_copy_name)
    val presetCountFormat = stringResource(R.string.shuangpin_hints_preset_count)
    val builtinTagText = stringResource(R.string.shuangpin_hints_builtin_tag)
    val corruptFormat = stringResource(R.string.shuangpin_hints_corrupt)
    val resetDoneText = stringResource(R.string.shuangpin_hints_reset_done)
    val readFailedText = stringResource(R.string.shuangpin_hints_read_failed)
    val writeFailedText = stringResource(R.string.shuangpin_hints_write_failed)
    val nameLabelText = stringResource(R.string.shuangpin_hints_editor_name)
    val nameErrorText = stringResource(R.string.shuangpin_hints_editor_name_error)
    val errTooLarge = stringResource(R.string.shuangpin_error_too_large)
    val errMalformed = stringResource(R.string.shuangpin_error_malformed)
    val errUnknownField = stringResource(R.string.shuangpin_error_unknown_field)
    val errMissingField = stringResource(R.string.shuangpin_error_missing_field)
    val errWrongType = stringResource(R.string.shuangpin_error_wrong_type)
    val errUnsupportedVersion = stringResource(R.string.shuangpin_error_unsupported_version)
    val errInvalidId = stringResource(R.string.shuangpin_error_invalid_id)
    val errInvalidName = stringResource(R.string.shuangpin_error_invalid_name)
    val errTooManyHints = stringResource(R.string.shuangpin_error_too_many_hints)
    val errInvalidLetter = stringResource(R.string.shuangpin_error_invalid_letter)
    val errDuplicateLetter = stringResource(R.string.shuangpin_error_duplicate_letter)
    val errHintTooLong = stringResource(R.string.shuangpin_error_hint_too_long)
    val errHintHasLineBreak = stringResource(R.string.shuangpin_error_hint_has_line_break)
    val errTooManyPresets = stringResource(R.string.shuangpin_error_too_many_presets)
    val errDuplicatePreset = stringResource(R.string.shuangpin_error_duplicate_preset)
    val errMissingSelection = stringResource(R.string.shuangpin_error_missing_selection)

    fun showNotice(text: String, isError: Boolean = false) {
        notice = text
        noticeIsError = isError
    }

    /** 校验拒绝逐项成文：问题＋字段，不只写“无效”。 */
    fun problemText(problem: ShuangpinHintProblem, field: String?): String {
        val f = field.orEmpty()
        return when (problem) {
            ShuangpinHintProblem.TOO_LARGE -> errTooLarge
            ShuangpinHintProblem.MALFORMED -> errMalformed
            ShuangpinHintProblem.UNKNOWN_FIELD -> errUnknownField.format(f)
            ShuangpinHintProblem.MISSING_FIELD -> errMissingField.format(f)
            ShuangpinHintProblem.WRONG_TYPE -> errWrongType.format(f)
            ShuangpinHintProblem.UNSUPPORTED_VERSION -> errUnsupportedVersion.format(f)
            ShuangpinHintProblem.INVALID_ID -> errInvalidId.format(f)
            ShuangpinHintProblem.INVALID_NAME -> errInvalidName
            ShuangpinHintProblem.TOO_MANY_HINTS -> errTooManyHints
            ShuangpinHintProblem.INVALID_LETTER -> errInvalidLetter.format(f)
            ShuangpinHintProblem.DUPLICATE_LETTER -> errDuplicateLetter.format(f)
            ShuangpinHintProblem.HINT_TOO_LONG -> errHintTooLong.format(f)
            ShuangpinHintProblem.HINT_HAS_LINE_BREAK -> errHintHasLineBreak.format(f)
            ShuangpinHintProblem.TOO_MANY_PRESETS -> errTooManyPresets
            ShuangpinHintProblem.DUPLICATE_PRESET -> errDuplicatePreset.format(f)
            ShuangpinHintProblem.MISSING_SELECTION -> errMissingSelection.format(f)
        }
    }

    fun exceptionText(e: Throwable): String = when (e) {
        is ShuangpinHintException -> problemText(e.problem, e.field)
        else -> e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
    }

    /** 快照落盘：校验失败不落盘、给具体原因；成功清损坏态。 */
    fun saveSnapshot(next: ShuangpinHintSnapshot): Boolean {
        val encoded = runCatching { next.encoded() }.getOrElse { e ->
            showNotice(importFailedFormat.format(exceptionText(e)), true)
            return false
        }
        MergeWiring.setShuangpinHintDocument(context, encoded)
        snapshot = next
        corrupt = null
        return true
    }

    fun presetSubtitle(preset: ShuangpinHintPreset): String {
        val base = presetCountFormat.format(preset.name, preset.hints.size)
        return if (preset.id == ShuangpinHintPresets.BUILTIN_ID) "$base · $builtinTagText" else base
    }

    fun selectPreset(preset: ShuangpinHintPreset) {
        if (preset.id == snapshot.selectedPresetId) return
        saveSnapshot(snapshot.copy(selectedPresetId = preset.id))
    }

    /** 复制名超 128 字节时从原名末尾截短，副本后缀恒保留。 */
    fun duplicatePresetName(base: String): String {
        val suffix = copyNameFormat.format("")
        var trimmed = base
        while ((trimmed + suffix).encodeToByteArray().size >
            ShuangpinHintPreset.MAXIMUM_NAME_BYTES && trimmed.isNotEmpty()
        ) {
            trimmed = trimmed.dropLast(1)
        }
        return trimmed + suffix
    }

    fun duplicatePreset(preset: ShuangpinHintPreset) {
        if (snapshot.presets.size >= ShuangpinHintSnapshot.MAXIMUM_PRESETS) {
            showNotice(importFailedFormat.format(errTooManyPresets), true)
            return
        }
        val copy = preset.duplicate(duplicatePresetName(preset.name))
        val next = snapshot.copy(presets = snapshot.presets + copy, selectedPresetId = copy.id)
        if (saveSnapshot(next)) showNotice(copiedFormat.format(copy.name))
    }

    /** 导入的预设：id 撞车换新 id（不改名），超 64 个拒绝。 */
    fun addImported(preset: ShuangpinHintPreset) {
        if (snapshot.presets.size >= ShuangpinHintSnapshot.MAXIMUM_PRESETS) {
            showNotice(importFailedFormat.format(errTooManyPresets), true)
            return
        }
        val fixed = if (snapshot.preset(preset.id) != null) {
            preset.copy(id = UUID.randomUUID().toString().lowercase())
        } else {
            preset
        }
        val next = snapshot.copy(presets = snapshot.presets + fixed, selectedPresetId = fixed.id)
        if (saveSnapshot(next)) showNotice(importedFormat.format(fixed.name))
    }

    fun openEditor(target: ShuangpinHintPreset?) {
        editorTarget = target
        editorName = target?.name ?: ""
        editorHints = target?.hints ?: emptyMap()
        editorOpen = true
    }

    fun saveEditor() {
        val draft = (editorTarget?.copy(name = editorName.trim(), hints = editorHints)
            ?: ShuangpinHintPreset(
                id = UUID.randomUUID().toString().lowercase(),
                name = editorName.trim(),
                hints = editorHints,
            )).normalized()
        runCatching { draft.validate() }.onFailure { e ->
            showNotice(importFailedFormat.format(exceptionText(e)), true)
            return
        }
        val isNew = editorTarget == null
        if (isNew && snapshot.presets.size >= ShuangpinHintSnapshot.MAXIMUM_PRESETS) {
            showNotice(importFailedFormat.format(errTooManyPresets), true)
            return
        }
        val presets = if (isNew) {
            snapshot.presets + draft
        } else {
            snapshot.presets.map { if (it.id == draft.id) draft else it }
        }
        val next = snapshot.copy(
            presets = presets,
            selectedPresetId = if (isNew) draft.id else snapshot.selectedPresetId,
        )
        if (saveSnapshot(next)) editorOpen = false
    }

    fun importFromLink() {
        val url = importLinkUrl.trim()
        if (url.isEmpty()) return
        showImportLink = false
        importingLink = true
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = fetchCappedBytes(url, MAX_IMPORT_BYTES)
                    ShuangpinHintSnapshot.decodePresetFile(String(bytes, Charsets.UTF_8))
                }
            }
            importingLink = false
            outcome.onSuccess { addImported(it) }
                .onFailure { e -> showNotice(importFailedFormat.format(exceptionText(e)), true) }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = context.contentResolver.openInputStream(uri)?.use {
                        readCappedBytes(it, MAX_IMPORT_BYTES)
                    } ?: throw IOException(readFailedText)
                    ShuangpinHintSnapshot.decodePresetFile(String(bytes, Charsets.UTF_8))
                }
            }
            outcome.onSuccess { addImported(it) }
                .onFailure { e -> showNotice(importFailedFormat.format(exceptionText(e)), true) }
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        val target = exportPreset
        val all = exportAllPending
        exportPreset = null
        exportAllPending = false
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val error = withContext(Dispatchers.IO) {
                runCatching {
                    val text = if (all) {
                        snapshot.encoded()
                    } else {
                        target?.encoded() ?: throw IOException(writeFailedText)
                    }
                    context.contentResolver.openOutputStream(uri, "wt")?.use {
                        it.write(text.toByteArray(Charsets.UTF_8))
                    } ?: throw IOException(writeFailedText)
                }.exceptionOrNull()
            }
            if (error == null) {
                showNotice(exportedText)
            } else {
                showNotice(exportFailedFormat.format(exceptionText(error)), true)
            }
        }
    }

    // 编辑器校验（组合内算，供保存按钮置灰与逐框报错）：
    // 名称空或超 128 字节错；单字母提示超 16 字节逐框错。
    val editorNameError = editorName.isBlank() ||
        editorName.encodeToByteArray().size > ShuangpinHintPreset.MAXIMUM_NAME_BYTES
    val editorLetterTooLong: Set<Char> = editorHints
        .filter { (_, v) -> v.encodeToByteArray().size > ShuangpinHintPreset.MAXIMUM_HINT_BYTES }
        .keys
    val editorChanged = editorName != (editorTarget?.name ?: "") ||
        editorHints != (editorTarget?.hints ?: emptyMap<Char, String>())
    val editorValid = !editorNameError && editorLetterTooLong.isEmpty()

    SettingsPageScaffold(
        title = stringResource(R.string.shuangpin_hints_title),
        onBack = onBack,
        // 行内 ⋯ 菜单挂页根浮层：横三点＋PrismGlassMenu（文字不
        // 淡入），旧竖三点＋Material DropdownMenu 删除（组 D 续）。
        overlay = {
            val preset = lastMenuPreset
            PrismGlassMenu(
                expanded = menuPreset != null,
                onDismiss = { menuPreset = null },
                anchor = menuAnchorAt,
                anchorTopY = menuAnchorTop,
                items = if (preset == null) {
                    emptyList()
                } else {
                    listOf(
                        PrismGlassMenuItem(copyText) { duplicatePreset(preset) },
                        PrismGlassMenuItem(
                            editText,
                            enabled = preset.id != ShuangpinHintPresets.BUILTIN_ID,
                        ) { openEditor(preset) },
                        PrismGlassMenuItem(exportText) {
                            exportPreset = preset
                            exportAllPending = false
                            exportLauncher.launch(preset.name + ".json")
                        },
                        PrismGlassMenuItem(
                            deleteText,
                            enabled = preset.id != ShuangpinHintPresets.BUILTIN_ID,
                        ) { deleteTarget = preset },
                    )
                },
            )
        },
    ) {
        corrupt?.let { error ->
            ScreenComponent.WarningCard {
                Text(
                    text = corruptFormat.format(problemText(error.problem, error.field)),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Spacer(Modifier.height(12.dp))
        }
        notice?.let { text ->
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = if (noticeIsError) {
                    MaterialTheme.colorScheme.error
                } else {
                    prismColors.secondaryLabel
                },
            )
        }
        ScreenComponent.SettingsGroup(title = stringResource(R.string.shuangpin_hints_title)) {
            val shuangpinHintsSwitchChange: (Boolean) -> Unit = { saveSnapshot(snapshot.copy(enabled = it)) }
            PrismRow(
                horizontalPadding = 0.dp,
                title = stringResource(R.string.shuangpin_hints_enable),
                subtitle = stringResource(R.string.shuangpin_hints_enable_desc),
                modifier = Modifier.rowAnchor(stringResource(R.string.shuangpin_hints_enable)),
                onClick = { shuangpinHintsSwitchChange(!snapshot.enabled) },
                showChevron = false,
                trailing = {
                    PrismSwitch(checked = snapshot.enabled, onCheckedChange = shuangpinHintsSwitchChange)
                },
            )
            snapshot.presets.forEach { preset ->
                PrismRow(
                    horizontalPadding = 0.dp,
                    title = preset.name,
                    subtitle = presetSubtitle(preset),
                    leading = {
                        PrismRadio(
                            selected = preset.id == snapshot.selectedPresetId,
                            onClick = { selectPreset(preset) },
                        )
                    },
                    onClick = { selectPreset(preset) },
                    showChevron = false,
                    trailing = {
                        // 锚点行内自存：每行布局都写同一状态会被末行
                        // 覆写，点击时才把本行坐标交给菜单。
                        var rowAnchor by remember(preset.id) {
                            mutableStateOf<Pair<DpOffset, Dp>?>(null)
                        }
                        PrismMoreButton(
                            contentDescription = moreText,
                            modifier = Modifier.onGloballyPositioned { c ->
                                val pos = c.positionInRoot()
                                with(menuDensity) {
                                    rowAnchor = DpOffset(
                                        (pos.x + c.size.width).toDp(),
                                        (pos.y + c.size.height).toDp(),
                                    ) to pos.y.toDp()
                                }
                            },
                            onClick = {
                                rowAnchor?.let { (at, top) ->
                                    menuAnchorAt = at
                                    menuAnchorTop = top
                                }
                                lastMenuPreset = preset
                                menuPreset = preset
                            },
                        )
                    },
                )
            }
            PrismRow(
                horizontalPadding = 0.dp,
                title = newPresetText,
                modifier = Modifier.rowAnchor(newPresetText),
                onClick = { openEditor(null) },
            )
        }
        ScreenComponent.SettingsGroup(title = stringResource(R.string.shuangpin_hints_group_manage)) {
            PrismRow(
                horizontalPadding = 0.dp,
                title = stringResource(R.string.shuangpin_hints_import_file),
                subtitle = stringResource(R.string.shuangpin_hints_import_file_desc),
                modifier = Modifier.rowAnchor(stringResource(R.string.shuangpin_hints_import_file)),
                onClick = { importLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) },
            )
            PrismRow(
                horizontalPadding = 0.dp,
                title = stringResource(R.string.shuangpin_hints_import_link),
                subtitle = stringResource(R.string.shuangpin_hints_import_link_desc),
                modifier = Modifier.rowAnchor(stringResource(R.string.shuangpin_hints_import_link)),
                onClick = { showImportLink = true },
            )
            PrismRow(
                horizontalPadding = 0.dp,
                title = stringResource(R.string.shuangpin_hints_export_all),
                subtitle = stringResource(R.string.shuangpin_hints_export_all_desc),
                modifier = Modifier.rowAnchor(stringResource(R.string.shuangpin_hints_export_all)),
                onClick = {
                    exportPreset = null
                    exportAllPending = true
                    exportLauncher.launch("shuangpin-hints.json")
                },
            )
            PrismRow(
                horizontalPadding = 0.dp,
                title = stringResource(R.string.shuangpin_hints_reset),
                subtitle = stringResource(R.string.shuangpin_hints_reset_desc),
                modifier = Modifier.rowAnchor(stringResource(R.string.shuangpin_hints_reset)),
                onClick = { showResetConfirm = true },
            )
        }
    }

    deleteTarget?.let { target ->
        SettingsConfirmDialog(
            onDismissRequest = { deleteTarget = null },
            title = stringResource(R.string.shuangpin_hints_delete_title),
            text = stringResource(R.string.shuangpin_hints_delete_text, target.name),
            confirmText = stringResource(R.string.shuangpin_hints_delete_confirm),
            onConfirm = {
                val next = snapshot.copy(
                    presets = snapshot.presets.filter { it.id != target.id },
                    selectedPresetId = if (snapshot.selectedPresetId == target.id) {
                        ShuangpinHintPresets.BUILTIN_ID
                    } else {
                        snapshot.selectedPresetId
                    },
                )
                deleteTarget = null
                if (saveSnapshot(next)) showNotice(deletedFormat.format(target.name))
            },
            dismissText = cancelText,
            confirmColor = MaterialTheme.colorScheme.error,
        )
    }

    if (showResetConfirm) {
        SettingsConfirmDialog(
            onDismissRequest = { showResetConfirm = false },
            title = stringResource(R.string.shuangpin_hints_reset_title),
            text = stringResource(R.string.shuangpin_hints_reset_text),
            confirmText = stringResource(R.string.shuangpin_hints_reset),
            onConfirm = {
                showResetConfirm = false
                MergeWiring.setShuangpinHintDocument(context, null)
                snapshot = ShuangpinHints.defaultSnapshot
                corrupt = null
                showNotice(resetDoneText)
            },
            dismissText = cancelText,
            confirmColor = MaterialTheme.colorScheme.error,
        )
    }

    if (showImportLink) {
        SettingsDialog(
            onDismissRequest = { showImportLink = false },
            title = stringResource(R.string.shuangpin_hints_import_link),
            body = {
                OutlinedTextField(
                    value = importLinkUrl,
                    onValueChange = { importLinkUrl = it },
                    label = { Text(stringResource(R.string.shuangpin_hints_import_link_hint)) },
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            actions = listOf(
                SettingsDialogAction(text = cancelText, onClick = { showImportLink = false }),
                SettingsDialogAction(
                    text = importActionText,
                    enabled = importLinkUrl.isNotBlank() && !importingLink,
                    onClick = { importFromLink() },
                ),
            ),
        )
    }

    if (editorOpen) {
        SettingsDialog(
            onDismissRequest = {
                if (editorChanged) showDiscardConfirm = true else editorOpen = false
            },
            title = if (editorTarget == null) newPresetText else editPresetText,
            body = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = editorName,
                        onValueChange = { editorName = it },
                        label = { Text(nameLabelText) },
                        singleLine = true,
                        isError = editorNameError,
                        supportingText = if (editorNameError) {
                            { Text(nameErrorText) }
                        } else {
                            null
                        },
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(12.dp))
                    ShuangpinHintPreset.LETTER_ROWS.forEach { row ->
                        Row(modifier = Modifier.fillMaxWidth()) {
                            row.forEach { letter ->
                                val value = editorHints[letter].orEmpty()
                                val tooLong = letter in editorLetterTooLong
                                OutlinedTextField(
                                    value = value,
                                    onValueChange = { v ->
                                        editorHints = if (v.isEmpty()) {
                                            editorHints - letter
                                        } else {
                                            editorHints + (letter to v)
                                        }
                                    },
                                    label = { Text(letter.toString()) },
                                    singleLine = true,
                                    isError = tooLong,
                                    supportingText = if (tooLong) {
                                        { Text(errHintTooLong.format(letter.toString())) }
                                    } else {
                                        null
                                    },
                                    shape = MaterialTheme.shapes.medium,
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(horizontal = 2.dp),
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                }
            },
            actions = listOf(
                SettingsDialogAction(
                    text = cancelText,
                    onClick = {
                        if (editorChanged) showDiscardConfirm = true else editorOpen = false
                    },
                ),
                SettingsDialogAction(
                    text = saveText,
                    enabled = editorValid && editorChanged,
                    onClick = { saveEditor() },
                ),
            ),
        )
    }

    if (showDiscardConfirm) {
        SettingsConfirmDialog(
            onDismissRequest = { showDiscardConfirm = false },
            title = stringResource(R.string.shuangpin_hints_editor_discard_title),
            text = stringResource(R.string.shuangpin_hints_editor_discard_text),
            confirmText = stringResource(R.string.shuangpin_hints_editor_discard_confirm),
            onConfirm = {
                showDiscardConfirm = false
                editorOpen = false
            },
            dismissText = cancelText,
        )
    }
}
