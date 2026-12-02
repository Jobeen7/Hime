// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.ui.screen

import android.content.ComponentName
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.jobeen.hime.R
import com.jobeen.hime.addon.AddonConnectResult
import com.jobeen.hime.addon.AddonFailure
import com.jobeen.hime.addon.AddonHostClient
import com.jobeen.hime.addon.AddonManager
import com.jobeen.hime.addon.AddonToolDescriptor
import com.jobeen.hime.ui.screen.ScreenComponent.SettingsGroup
import com.jobeen.hime.ui.screen.ScreenComponent.SwitchRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 扩展设置页（C09）：
 *
 * - 发现已安装的扩展服务（声明了扩展服务动作的 App），逐个开关；
 *   新扩展默认关闭，用户点头前宿主不绑定、不运行；
 * - 已启用的扩展可点“连接测试”：协商、开会话、列出工具；点工具
 *   以“你好”试运行，结果只显示、不上屏；
 * - 键盘内的调用入口（工具栏按钮、面板宿主）不在本批：本页只做
 *   发现、开关与连通测试，输入法服务侧的接线是后续项。
 *
 * 隐私说明（写死在页内，不由扩展决定）：扩展看不到候选词、按键事件、
 * 剪贴板历史、学习数据、词典与宿主应用包名；文本工具只拿到用户明确
 * 点工具时给出的文本；面板只读选区或光标前文本，密码框一律拒绝。
 */
@Composable
fun AddonSettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val manager = remember { AddonManager(context) }

    var discovered by remember { mutableStateOf<List<ComponentName>>(emptyList()) }
    var enabled by remember { mutableStateOf<Map<String, Boolean>>(emptyMap()) }
    var status by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var tools by remember { mutableStateOf<Map<String, List<AddonToolDescriptor>>>(emptyMap()) }
    var busy by remember { mutableStateOf<String?>(null) }

    val disabledText = stringResource(R.string.addon_disabled)
    val incompatibleText = stringResource(R.string.addon_incompatible)
    val unavailableText = stringResource(R.string.addon_unavailable)
    val connectedText = stringResource(R.string.addon_connected)
    val testInput = stringResource(R.string.addon_test_input)
    val runFailedText = stringResource(R.string.addon_run_failed)

    fun keyOf(component: ComponentName): String = component.flattenToString()

    fun refresh() {
        scope.launch(Dispatchers.IO) {
            val found = manager.discover()
            withContext(Dispatchers.Main) {
                discovered = found
                enabled = found.associate { keyOf(it) to manager.isEnabled(it) }
            }
        }
    }

    LaunchedEffect(Unit) { refresh() }

    SettingsPageScaffold(
        title = stringResource(R.string.addon_title),
        onBack = onBack,
    ) {
        Text(
            text = stringResource(R.string.addon_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp),
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.addon_privacy_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp),
        )
        Spacer(Modifier.height(12.dp))

        if (discovered.isEmpty()) {
            SettingsGroup(title = stringResource(R.string.addon_list_title)) {
                Text(
                    text = stringResource(R.string.addon_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(vertical = 12.dp),
                )
            }
            return@SettingsPageScaffold
        }

        SettingsGroup(title = stringResource(R.string.addon_list_title)) {
            for (component in discovered) {
                val key = keyOf(component)
                val isEnabled = enabled[key] ?: false
                val addonStatus = status[key]
                val addonTools = tools[key].orEmpty()
                val isBusy = busy == key
                SwitchRow(
                    title = component.packageName,
                    checked = isEnabled,
                    onCheckedChange = { checked ->
                        manager.setEnabled(component, checked)
                        enabled = enabled + (key to checked)
                        if (!checked) {
                            status = status - key
                            tools = tools - key
                        }
                    },
                    subtitle = component.className,
                )
                if (isEnabled) {
                    if (addonStatus != null) {
                        Text(
                            text = addonStatus,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 4.dp, bottom = 4.dp),
                        )
                    }
                    for (tool in addonTools) {
                        TextButton(
                            onClick = {
                                if (busy != null) return@TextButton
                                busy = key
                                val requestId = "settings-" + System.currentTimeMillis()
                                scope.launch(Dispatchers.IO) {
                                    // 结果经连接时注册的 listener 回写 status；这里只处理
                                    // “根本没连上”（runTextTool 返回 false）的情况。
                                    val ok = manager.runTextTool(requestId, tool.id, testInput)
                                    withContext(Dispatchers.Main) {
                                        busy = null
                                        if (!ok) status = status + (key to runFailedText)
                                    }
                                }
                            },
                            enabled = !isBusy,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(text = stringResource(R.string.addon_run_tool, tool.title))
                        }
                    }
                    TextButton(
                        onClick = {
                            if (busy != null) return@TextButton
                            busy = key
                            scope.launch(Dispatchers.IO) {
                                val listener =
                                    object : AddonHostClient.Listener {
                                        override fun onToolResults(
                                            requestId: String,
                                            results: List<String>,
                                        ) {
                                            val text = results.firstOrNull() ?: ""
                                            scope.launch(Dispatchers.Main) {
                                                status = status + (key to text)
                                            }
                                        }

                                        override fun onToolFailed(
                                            requestId: String,
                                            failure: AddonFailure,
                                        ) {
                                            val text = runFailedText + "：" + (failure.message ?: failure.code.wireName)
                                            scope.launch(Dispatchers.Main) {
                                                status = status + (key to text)
                                            }
                                        }
                                    }
                                val result = manager.connect(component, listener)
                                val outcome =
                                    when (result) {
                                        is AddonConnectResult.Connected -> connectedText
                                        is AddonConnectResult.Incompatible -> incompatibleText
                                        is AddonConnectResult.Unavailable -> unavailableText + "：" + result.reason
                                    }
                                val foundTools =
                                    if (result is AddonConnectResult.Connected) manager.tools() else emptyList()
                                // 连接测试只验握手与工具表：不断开，留着给试运行用；
                                // 离开本页时断开（见下方的 DisposableEffect）。
                                withContext(Dispatchers.Main) {
                                    busy = null
                                    status = status + (key to outcome)
                                    tools = tools + (key to foundTools)
                                }
                            }
                        },
                        enabled = !isBusy,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(text = stringResource(R.string.addon_connect_test))
                    }
                } else {
                    Text(
                        text = disabledText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 4.dp, bottom = 4.dp),
                    )
                }
            }
        }
    }

    // 离开本页即断开测试连接，不留后台会话。
    DisposableEffect(Unit) {
        onDispose { manager.disconnect() }
    }
}
