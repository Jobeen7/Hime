// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import android.content.Context
import android.os.PowerManager
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jobeen.hime.R
import com.jobeen.hime.base.speech.SpeechIdlePrefs
import com.jobeen.hime.data.merge.CpuBenchmark
import com.jobeen.hime.data.merge.CpuMeasurement
import com.jobeen.hime.data.merge.DeviceCapabilities
import com.jobeen.hime.data.merge.PerformanceCosts
import com.jobeen.hime.data.merge.PerformancePrefs
import com.jobeen.hime.data.merge.PerformanceProfile
import com.jobeen.hime.data.merge.PerformanceSettings
import com.jobeen.hime.data.merge.PerformanceTier
import com.jobeen.hime.data.merge.PerformanceTiers
import com.jobeen.hime.ui.screen.ScreenComponent.SettingsGroup
import com.jobeen.hime.ui.screen.ScreenComponent.SliderRow
import com.jobeen.hime.ui.theme.prism.PrismRow
import com.jobeen.hime.ui.theme.prism.PrismSwitch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@Composable
private fun tierName(tier: PerformanceTier): String = stringResource(
    when (tier) {
        PerformanceTier.HIGH -> R.string.perf_tier_high
        PerformanceTier.MEDIUM -> R.string.perf_tier_medium
        PerformanceTier.LOW -> R.string.perf_tier_low
    },
)

/** 每档说明：先写核心三项，再写这档关掉的 extras（与预设值逐字一致）。 */
@Composable
private fun tierHint(tier: PerformanceTier): String = stringResource(
    when (tier) {
        PerformanceTier.HIGH -> R.string.perf_tier_hint_high
        PerformanceTier.MEDIUM -> R.string.perf_tier_hint_medium
        PerformanceTier.LOW -> R.string.perf_tier_hint_low
    },
)

@Composable
private fun idleLabel(minutes: Int): String =
    if (minutes == 0) stringResource(R.string.perf_idle_never)
    else stringResource(R.string.perf_idle_minutes, minutes)

/** 「自动」那一行：选哪档，卡在内存或还没测时括号里写一句。 */
@Composable
internal fun perfAutoLine(verdict: PerformanceTiers.Verdict, memoryBytes: Long?): String {
    val reason = when (verdict.limit) {
        PerformanceTiers.Limit.UNMEASURED -> stringResource(R.string.perf_limit_cpu_unmeasured)
        PerformanceTiers.Limit.MEMORY -> memoryBytes?.let {
            if (it < PerformanceTiers.LOW_MEMORY_BYTES) stringResource(R.string.perf_limit_memory_4gb)
            else stringResource(R.string.perf_limit_memory_8gb)
        }
        PerformanceTiers.Limit.CPU, PerformanceTiers.Limit.UNKNOWN -> null
    }
    return stringResource(
        R.string.perf_auto_line,
        tierName(verdict.tier),
        reason?.let { stringResource(R.string.perf_auto_reason, it) }.orEmpty(),
    )
}

private fun msText(ns: Long) = "%.1f ms".format(ns / 1_000_000.0)

/**
 * 「CPU 实测」那一行的说明：测出来的耗时；没测成写原因；
 * 以前测过、这次重测没测成，保留上次的数，后面写这次为什么没测。
 */
@Composable
internal fun perfCpuLine(
    measurement: CpuMeasurement?,
    skipped: String?,
    running: Boolean,
    retested: Boolean = false,
): String = when {
    running -> stringResource(R.string.perf_cpu_running)
    measurement != null -> listOfNotNull(
        stringResource(R.string.perf_cpu_single, msText(measurement.singleNs)),
        stringResource(R.string.perf_cpu_dual, msText(measurement.dualNs)),
        stringResource(R.string.perf_cpu_retested).takeIf { retested },
        skipped?.let { stringResource(R.string.perf_cpu_not_retested, it) },
    ).joinToString(" · ")
    else -> skipped?.let { stringResource(R.string.perf_cpu_unmeasured_with_reason, it) }
        ?: stringResource(R.string.perf_cpu_unmeasured)
}

@Composable
private fun describeDevice(device: DeviceCapabilities): String {
    val parts = mutableListOf<String>()
    device.totalMemoryBytes?.takeIf { it > 0 }?.let {
        parts += stringResource(R.string.perf_device_memory, Math.round(it.toDouble() / PerformanceTiers.GIB))
    }
    device.processors?.let { parts += stringResource(R.string.perf_device_cores, it) }
    device.maxCpuKHz?.takeIf { it >= 500_000 }?.let {
        parts += stringResource(R.string.perf_device_max_ghz, "%.1f".format(it / 1_000_000.0))
    }
    return parts.ifEmpty { listOf(stringResource(R.string.perf_device_unknown)) }.joinToString(" · ")
}

/**
 * 性能与省电（C15）：一键选档；改任何一项自动变成“自定义”。
 * 档位只是一组已有设置的值，改档就是改那些设置本身（与各自设置页
 * 写同一个值），改完立即生效；本页不存第二份。
 * 开销数字全部是估算（未经本机实测，仅供参考），见页底说明。
 */
@Composable
fun PerformanceSettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var settings by remember { mutableStateOf(PerformancePrefs.ensureFirstRun(context)) }
    var auto by remember { mutableStateOf(PerformancePrefs.isAuto(context)) }
    var device by remember { mutableStateOf(PerformancePrefs.readDeviceCapabilities(context)) }
    var cpuRunning by remember { mutableStateOf(false) }
    var cpuSkipped by remember { mutableStateOf<String?>(null) }
    var cpuRetested by remember { mutableStateOf(false) }

    val verdict = PerformanceTiers.explain(device)
    val current = PerformanceProfile.matching(settings)
    val powerSaveSkipped = stringResource(R.string.perf_cpu_power_save_skipped)

    fun refresh() {
        settings = PerformancePrefs.load(context)
        auto = PerformancePrefs.isAuto(context)
        device = PerformancePrefs.readDeviceCapabilities(context)
    }

    fun measureCpu(force: Boolean) {
        if (cpuRunning) return
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        if (powerManager?.isPowerSaveMode == true) {
            cpuSkipped = powerSaveSkipped
            return
        }
        cpuRunning = true
        cpuRetested = false
        cpuSkipped = null
        scope.launch {
            val measurement = withContext(Dispatchers.Default) { CpuBenchmark.run() }
            PerformancePrefs.saveCpuMeasurement(context, measurement)
            // 还在「自动」且实测定出了新档就改套那档；手动选的档、自定义不动。
            PerformancePrefs.onCpuMeasured(context)
            cpuRetested = force
            cpuRunning = false
            refresh()
        }
    }

    // 等页面先画完再测，免得和打开页面的绘制抢核、把数测高。
    LaunchedEffect(Unit) {
        if (device.cpu == null) {
            delay(600)
            measureCpu(force = false)
        }
    }

    fun custom(next: PerformanceSettings) {
        PerformancePrefs.applyCustom(context, next)
        refresh()
    }

    /** 某组档位值下的总开销：档位管的几项换成这组值，别的开关照现在的算。 */
    fun loadFor(s: PerformanceSettings): PerformanceCosts.Load =
        PerformanceCosts.load(PerformanceCosts.enabledItems(s))

    val currentLoad = loadFor(settings)

    // 第七遍 G3-P2-1：档位名须在组合期预解析——joinToString/let 的 lambda
    // 不是组合上下文，@Composable 的 tierName 不能在里面调用。
    val currentTierText = if (current == null) {
        stringResource(R.string.perf_score_custom)
    } else {
        stringResource(R.string.perf_score_tier, tierName(current))
    }
    val tierNamesText = listOf(
        tierName(PerformanceTier.LOW),
        tierName(PerformanceTier.MEDIUM),
        tierName(PerformanceTier.HIGH),
    ).joinToString(" · ")

    @Composable
    fun tierLine(tier: PerformanceTier): String {
        val load = loadFor(PerformanceProfile.applied(settings, tier))
        val text = PerformanceCosts.describeLoad(load)?.text()
            ?: stringResource(R.string.performance_cost_none)
        return stringResource(R.string.perf_tier_cost_line, tierHint(tier), text)
    }

    // 某一项的开关：和各自设置页写同一个值，改完本页即变“自定义”。
    fun toggle(item: PerformanceCosts.Item, on: Boolean) {
        val next = when (item) {
            PerformanceCosts.Item.DECORATION -> settings.copy(decoration = on)
            PerformanceCosts.Item.RIPPLE -> settings.copy(ripple = on)
            PerformanceCosts.Item.SOUND -> settings.copy(sound = on)
            PerformanceCosts.Item.VIBRATION -> settings.copy(vibration = on)
            PerformanceCosts.Item.PREDICTION -> settings.copy(prediction = on)
            PerformanceCosts.Item.RERANK -> settings.copy(rerank = on)
            PerformanceCosts.Item.TYPING_STATS -> settings.copy(typingStats = on)
            PerformanceCosts.Item.SPEECH_RESIDENT -> settings.copy(
                // 常驻行开关切的是空闲释放：开＝“永不”释放（常驻），
                // 关＝恢复关前的上一个非 0 值（未设过时默认 3 分钟）。
                speechIdleMinutes = if (on) 0 else SpeechIdlePrefs.lastNonZeroMinutes(context),
            )
        }
        custom(next)
    }

    SettingsPageScaffold(
        title = stringResource(R.string.performance_title),
        onBack = onBack,
    ) {
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.performance_device, describeDevice(device)),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp),
        )
        // 整机性能（分类第 10 条）：以下设置按整机配置选档。
        Text(
            text = stringResource(R.string.performance_scope_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp),
        )
        SettingsGroup(title = stringResource(R.string.performance_group_tier)) {
            Column(Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.performance_score),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.perf_score_value, PerformanceProfile.score(settings)) +
                            currentTierText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = tierNamesText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            // 还没测时「自动」保留原来套上的那档（老用户升级不会先被降一档），测完再按实测改。
            val autoShown = if (auto && verdict.limit == PerformanceTiers.Limit.UNMEASURED) {
                current?.let { verdict.copy(tier = it) } ?: verdict
            } else {
                verdict
            }
            TierRow(
                title = stringResource(R.string.performance_auto),
                subtitle = perfAutoLine(autoShown, device.totalMemoryBytes),
                selected = auto,
            ) {
                PerformancePrefs.applyAuto(context)
                refresh()
            }
            listOf(PerformanceTier.HIGH, PerformanceTier.MEDIUM, PerformanceTier.LOW).forEach { tier ->
                TierRow(
                    title = tierName(tier),
                    subtitle = tierLine(tier),
                    selected = !auto && current == tier,
                ) {
                    PerformancePrefs.applyPreset(context, tier)
                    refresh()
                }
            }
            // 「自定义」一直列着但不能点：手动改过明细、值对不上任何一档时自动选中，表示当前状态。
            val isCustom = !auto && current == null
            TierRow(
                title = stringResource(R.string.performance_custom),
                subtitle = stringResource(R.string.performance_custom_desc),
                selected = isCustom,
                enabled = false,
            ) {}
            PrismRow(
                horizontalPadding = 0.dp,
                title = stringResource(R.string.performance_cpu_test),
                subtitle = perfCpuLine(device.cpu, cpuSkipped, cpuRunning, cpuRetested),
                modifier = Modifier.rowAnchor(stringResource(R.string.performance_cpu_test)),
                showChevron = false,
                trailing = {
                    Button(
                        onClick = { if (!cpuRunning) measureCpu(force = true) },
                        enabled = !cpuRunning,
                        shape = MaterialTheme.shapes.large,
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    ) {
                        Text(stringResource(R.string.performance_cpu_retest), fontSize = 13.sp)
                    }
                },
            )
        }
        SettingsGroup(title = stringResource(R.string.performance_group_detail)) {
            val idleLevels = PerformanceProfile.idleLevels
            val index = PerformanceProfile.idleLevelIndex(settings.speechIdleMinutes)
            SliderRow(
                title = stringResource(R.string.performance_speech_idle),
                value = index.toFloat(),
                valueLabel = idleLabel(idleLevels[index]),
                range = 0f..(idleLevels.size - 1).toFloat(),
                steps = idleLevels.size - 2,
                onValueChange = {
                    val chosen = idleLevels[it.roundToInt().coerceIn(idleLevels.indices)]
                    if (chosen != settings.speechIdleMinutes) custom(settings.copy(speechIdleMinutes = chosen))
                },
            )
            Text(
                text = stringResource(R.string.performance_speech_idle_desc),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (settings.speechIdleMinutes == 0) {
                Text(
                    text = stringResource(R.string.performance_speech_idle_never_warning),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
        SettingsGroup(title = stringResource(R.string.performance_group_cost)) {
            val totalText = PerformanceCosts.describeLoad(currentLoad)?.text()
            Text(
                text = totalText ?: stringResource(R.string.performance_cost_none),
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = stringResource(R.string.performance_cost_basis),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // 每项右边就是它的开关（和各自设置页同一个值），在这一页就能关掉最耗的，
            // 也能再打开；8 项全列，不只列开着的。
            // 语音常驻不是开关：开＝空闲释放“永不”（常驻），关＝恢复关前的上一个非 0 值
            // （未设过时默认 3 分钟）。
            val onItems = PerformanceCosts.enabledItems(settings)
            PerformanceCosts.Item.entries.forEach { item ->
                val cost = PerformanceCosts.costs.getValue(item)
                val itemTitle = stringResource(item.titleRes)
                val onItemCheckedChange: (Boolean) -> Unit = { toggle(item, it) }
                PrismRow(
                    horizontalPadding = 0.dp,
                    title = itemTitle,
                    subtitle = PerformanceCosts.describe(cost)?.text(),
                    modifier = Modifier.rowAnchor(itemTitle),
                    onClick = { onItemCheckedChange(!(item in onItems)) },
                    showChevron = false,
                    trailing = {
                        PrismSwitch(
                            checked = item in onItems,
                            onCheckedChange = onItemCheckedChange,
                        )
                    },
                )
            }
        }
        Text(
            text = stringResource(R.string.performance_footer),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
        )
    }
}

@Composable
private fun TierRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    enabled: Boolean = true,
    onSelect: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth()
            .rowAnchor(title)
            .heightIn(min = 56.dp)
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onSelect)
            .padding(horizontal = 4.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null, enabled = enabled || selected)
        Column(Modifier.weight(1f).padding(start = 8.dp, end = 12.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
