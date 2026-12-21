// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jobeen.hime.R
import com.jobeen.hime.base.feedback.InputFeedbacks
import com.jobeen.hime.data.UserFiles
import com.jobeen.hime.data.keyboard.theme.NamedSets
import com.jobeen.hime.data.manager.KeyboardManager
import com.jobeen.hime.ui.theme.prism.PrismHairline
import com.jobeen.hime.ui.theme.prism.PrismTextField
import com.jobeen.hime.ui.theme.prism.PrismWideButton
import com.jobeen.hime.ui.theme.prism.prismColors
import com.jobeen.hime.ui.theme.prism.prismType
import java.io.ByteArrayOutputStream
import java.io.File

/** 自定义按键音体积上限（与旧设置页一致：≤5MB）。 */
private const val MAX_CUSTOM_SOUND_BYTES = 5 * 1024 * 1024

/**
 * 自定义按键音路径是否指向应用自建音效文件（filesDir/custom_key_sound.*）。
 * 删除前用它把关：只删应用自己复制进来的文件，不碰任意路径。
 */
internal fun isAppCustomSoundFile(dir: File, path: String): Boolean {
    if (path.isBlank()) return false
    val canonicalDir = runCatching { dir.canonicalFile }.getOrNull() ?: return false
    val canonicalFile = runCatching { File(path).canonicalFile }.getOrNull() ?: return false
    if (canonicalFile.parentFile != canonicalDir) return false
    return canonicalFile.name.startsWith(UserFiles.CUSTOM_KEY_SOUND_PREFIX)
}

/** 把选中的音效复制到应用私有目录（custom_key_sound.<ext>），失败或超限返回 null。 */
private fun importCustomSound(context: Context, dir: File, uri: Uri): String? {
    return runCatching {
        val resolver = context.contentResolver
        val bytes: ByteArray = resolver.openInputStream(uri)?.use { input ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            var total = 0
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                if (n == 0) continue
                total += n
                if (total > MAX_CUSTOM_SOUND_BYTES) return@use null
                out.write(buf, 0, n)
            }
            out.toByteArray()
        } ?: return null
        val mime = resolver.getType(uri).orEmpty()
        val ext = when {
            mime.contains("mpeg") || mime.contains("mp3") -> "mp3"
            mime.contains("ogg") -> "ogg"
            mime.contains("wav") -> "wav"
            mime.contains("mp4") || mime.contains("m4a") -> "m4a"
            mime.contains("flac") -> "flac"
            else -> "mp3"
        }
        dir.listFiles()
            ?.filter { it.name.startsWith(UserFiles.CUSTOM_KEY_SOUND_PREFIX) }
            ?.forEach { it.delete() }
        val target = File(dir, UserFiles.CUSTOM_KEY_SOUND_PREFIX + ext)
        target.writeBytes(bytes)
        target.absolutePath
    }.getOrNull()
}

/**
 * 「按键音与震动」独立页（按外部皮肤屏重画）：
 * 按键音卡（开关＋按键音量＋自定义音效：选文件/清除/试听）与说明；
 * 按键震动卡（开关＋跟随系统/强度/时长/松开振动）与说明；
 * 卡下另附 Hime 的音效集卡（保存当前为音效集／套用／删除）。
 */
@Composable
fun SoundHapticsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val filesDir = remember { context.filesDir }
    val fb = KeyboardManager.Keyboard.Feedback

    var keySoundEnabled by remember { mutableStateOf(fb.getSoundEnabled(context)) }
    var keyVibrationEnabled by remember { mutableStateOf(fb.getVibrationEnabled(context)) }
    var soundVolume by remember { mutableFloatStateOf(fb.getSoundVolume(context).toFloat()) }
    var customEnabled by remember { mutableStateOf(fb.isCustomSoundEnabled(context)) }
    var customPath by remember { mutableStateOf(fb.getCustomSoundPath(context)) }
    var customError by remember { mutableStateOf(false) }
    var vibrationFollowSystem by remember { mutableStateOf(fb.getVibrationFollowSystem(context)) }
    var vibrationAmplitude by remember { mutableFloatStateOf(fb.getVibrationAmplitude(context).toFloat()) }
    var vibrationDuration by remember { mutableFloatStateOf(fb.getVibrationDurationMs(context).toFloat()) }
    var releaseVibration by remember { mutableStateOf(fb.isReleaseVibrationEnabled(context)) }
    var soundSets by remember { mutableStateOf(NamedSets.soundSets(context)) }
    var showSaveSet by remember { mutableStateOf(false) }
    var setSaveName by remember { mutableStateOf("") }

    val pickSoundLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            val saved = importCustomSound(context, filesDir, uri)
            if (saved == null) {
                customError = true
            } else {
                customError = false
                customPath = saved
                fb.setCustomSoundPath(context, saved)
                fb.setCustomSoundEnabled(context, true)
                customEnabled = true
            }
        }
    }

    fun clearCustomSound() {
        if (isAppCustomSoundFile(filesDir, customPath)) {
            runCatching { File(customPath).delete() }
        }
        fb.setCustomSoundPath(context, "")
        fb.setCustomSoundEnabled(context, false)
        customPath = ""
        customEnabled = false
        customError = false
    }

    if (showSaveSet) {
        SettingsPageScaffold(
            title = stringResource(R.string.sound_set_save_current),
            onBack = { showSaveSet = false },
        ) {
            HcCard {
                PrismTextField(
                    value = setSaveName,
                    onValueChange = { setSaveName = it },
                    label = { Text(stringResource(R.string.sound_set_name)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                Spacer(Modifier.height(12.dp))
                PrismWideButton(
                    text = stringResource(R.string.save),
                    enabled = setSaveName.isNotBlank(),
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        val set = NamedSets.SoundSet(
                            enabled = fb.getSoundEnabled(context),
                            volume = fb.getSoundVolume(context),
                            customEnabled = fb.isCustomSoundEnabled(context),
                            customPath = fb.getCustomSoundPath(context),
                        )
                        if (NamedSets.saveSoundSet(context, setSaveName, set)) {
                            soundSets = NamedSets.soundSets(context)
                        }
                        showSaveSet = false
                    },
                )
            }
        }
        return
    }

    SettingsPageScaffold(
        title = stringResource(R.string.settings_sound_haptics),
        onBack = onBack,
    ) {
        // ---- 按键音 ----
        HcCard {
            HcSwitchRow(
                title = stringResource(R.string.key_sound),
                checked = keySoundEnabled,
                onCheckedChange = {
                    keySoundEnabled = it
                    fb.setSoundEnabled(context, it)
                },
            )
            PrismHairline()
            HcSliderBlock(
                title = "${stringResource(R.string.key_sound_volume)} · ${soundVolume.toInt()}%",
                value = soundVolume,
                range = 0f..100f,
                steps = 19,
                startLabel = "",
                endLabel = "",
                onValueChange = {
                    soundVolume = it
                    fb.setSoundVolume(context, it.toInt())
                },
            )
            PrismHairline()
            HcSwitchRow(
                title = stringResource(R.string.key_custom_sound),
                checked = customEnabled,
                onCheckedChange = {
                    customEnabled = it
                    fb.setCustomSoundEnabled(context, it)
                },
            )
            PrismHairline()
            SoundOptionRow(
                title = stringResource(R.string.key_custom_sound_pick),
                value = customPath.takeIf { it.isNotBlank() }?.let { File(it).name }
                    ?: stringResource(R.string.key_custom_sound_none),
                valueColor = if (customPath.isNotBlank()) {
                    prismColors.secondaryLabel
                } else {
                    prismColors.tertiaryLabel
                },
                onClick = { pickSoundLauncher.launch(arrayOf("audio/*")) },
            )
            if (customPath.isNotBlank()) {
                PrismHairline()
                SoundOptionRow(
                    title = stringResource(R.string.key_custom_sound_clear),
                    value = "",
                    valueColor = MaterialTheme.colorScheme.error,
                    onClick = { clearCustomSound() },
                )
            }
            PrismHairline()
            SoundOptionRow(
                title = stringResource(R.string.key_sound_preview),
                value = "",
                valueColor = prismColors.secondaryLabel,
                onClick = { InputFeedbacks.previewSoundEffect(context) },
            )
            if (customError) {
                Text(
                    text = stringResource(R.string.key_custom_sound_error),
                    style = prismType.footnote,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
        Text(
            text = stringResource(R.string.sound_haptics_sound_note),
            style = prismType.footnote,
            color = prismColors.secondaryLabel,
            modifier = Modifier.padding(start = 4.dp, top = 8.dp, bottom = 14.dp),
        )

        // ---- 按键震动 ----
        HcCard {
            HcSwitchRow(
                title = stringResource(R.string.key_vibration),
                checked = keyVibrationEnabled,
                onCheckedChange = {
                    keyVibrationEnabled = it
                    fb.setVibrationEnabled(context, it)
                },
            )
            PrismHairline()
            HcSwitchRow(
                title = stringResource(R.string.key_vibration_follow_system),
                checked = vibrationFollowSystem,
                onCheckedChange = {
                    vibrationFollowSystem = it
                    fb.setVibrationFollowSystem(context, it)
                },
            )
            PrismHairline()
            HcSliderBlock(
                title = "${stringResource(R.string.key_vibration_amplitude)} · ${vibrationAmplitude.toInt()}%",
                value = vibrationAmplitude,
                range = 0f..100f,
                steps = 19,
                startLabel = "",
                endLabel = "",
                onValueChange = {
                    vibrationAmplitude = it
                    fb.setVibrationAmplitude(context, it.toInt())
                },
            )
            PrismHairline()
            HcSliderBlock(
                title = "${stringResource(R.string.key_vibration_duration)} · ${vibrationDuration.toInt()} ms",
                value = vibrationDuration,
                range = 5f..100f,
                steps = 18,
                startLabel = "",
                endLabel = "",
                onValueChange = {
                    vibrationDuration = it
                    fb.setVibrationDurationMs(context, it.toInt())
                },
            )
            PrismHairline()
            HcSwitchRow(
                title = stringResource(R.string.key_release_vibration),
                checked = releaseVibration,
                onCheckedChange = {
                    releaseVibration = it
                    fb.setReleaseVibrationEnabled(context, it)
                },
            )
        }
        Text(
            text = stringResource(R.string.sound_haptics_vibration_note),
            style = prismType.footnote,
            color = prismColors.secondaryLabel,
            modifier = Modifier.padding(start = 4.dp, top = 8.dp, bottom = 14.dp),
        )

        // ---- 音效集（Hime 独有：保存当前音效设置，点行套用） ----
        HcCard {
            HcHeaderRow(title = stringResource(R.string.sound_set_title))
            SoundOptionRow(
                title = stringResource(R.string.sound_set_save_current),
                value = "",
                valueColor = MaterialTheme.colorScheme.primary,
                onClick = {
                    setSaveName = ""
                    showSaveSet = true
                },
            )
            soundSets.forEach { (setName, set) ->
                PrismHairline()
                SoundOptionRow(
                    title = setName,
                    value = "",
                    valueColor = prismColors.secondaryLabel,
                    onClick = {
                        fb.setSoundEnabled(context, set.enabled)
                        fb.setSoundVolume(context, set.volume)
                        fb.setCustomSoundEnabled(context, set.customEnabled)
                        fb.setCustomSoundPath(context, set.customPath)
                        keySoundEnabled = set.enabled
                        soundVolume = set.volume.toFloat()
                        customEnabled = set.customEnabled
                        customPath = set.customPath
                    },
                    trailing = {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clickable {
                                    NamedSets.deleteSoundSet(context, setName)
                                    soundSets = NamedSets.soundSets(context)
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Filled.Delete,
                                contentDescription = stringResource(R.string.common_delete),
                                tint = prismColors.secondaryLabel,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    },
                )
            }
        }
        Spacer(Modifier.height(20.dp))
    }
}

/** 卡内选项行：标题＋右侧当前值/动作字（可带尾随控件）。 */
@Composable
private fun SoundOptionRow(
    title: String,
    value: String,
    valueColor: Color,
    onClick: () -> Unit,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .rowAnchor(title)
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = prismType.callout,
            color = prismColors.label,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (value.isNotBlank()) {
            Text(
                text = value,
                style = prismType.subheadline,
                color = valueColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (trailing != null) {
            trailing()
        }
    }
}
