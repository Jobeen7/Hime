// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.ui.screen

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.jobeen.hime.R
import com.jobeen.hime.data.merge.ContactSuggestions
import com.jobeen.hime.data.merge.ContactsPermissionGate
import com.jobeen.hime.data.merge.ContactsPrefs
import com.jobeen.hime.ui.theme.prism.PrismSwitch
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 联系人联想设置页（C07，Hime 原生 Compose 屏）。
 *
 * - 独立开关：启用/停用联系人联想（默认关；不打开就不读通讯录、也不问权限）。
 *   开关状态走合并门控（merge_prefs），见 [ContactsPrefs]。
 * - 授权说明：只读进手机内存，不学习、不备份、不同步、不联网，关闭开关即清除。
 * - 子开关：人名／手机号（默认都开）。
 * - 权限状态：未授权／已授权／已拒绝；拒绝时诚实提示原因，不静默失败：
 *   还能再问时给“重新申请”，选了“不再询问”时给“去系统设置开启”；
 *   从系统设置回来时恢复即刷新状态。
 * - 读入状态：已读入 N 位联系人（后台读入完成后刷新显示）。
 *
 * 注意：字符串资源见 strings.xml；候选栏接线（打满人名拼音或九键数字
 * 时插到首选后面）在 RimeEngine.restoreCandidates（contactPrefixCandidates
 * 前缀注入 + withContactsInsert）。
 */
@Composable
fun ContactsSettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val activity = context as? ComponentActivity
    val scope = rememberCoroutineScope()
    var enabled by remember { mutableStateOf(ContactsPrefs.isEnabled(context)) }
    var showNames by remember { mutableStateOf(ContactsPrefs.showNames(context)) }
    var showPhones by remember { mutableStateOf(ContactsPrefs.showPhones(context)) }
    var granted by remember { mutableStateOf(ContactSuggestions.hasPermission(context)) }
    var permanentlyDenied by remember { mutableStateOf(false) }
    var decision by remember { mutableStateOf<ContactsPermissionGate.Decision?>(null) }
    var refresh by remember { mutableIntStateOf(0) }

    // 读入数快照：null 表示未读入（开关未开／未授权／后台读入中）。
    val loadedCount: Int? = remember(refresh, enabled, granted) {
        if (ContactSuggestions.isActive) ContactSuggestions.loadedCount else null
    }

    // Lint LocalContextGetResourceValueCall：回调里禁 context.getString，
    // 格式串与文案一律在组合顶层用 stringResource 预取，回调里只做取用。
    val stateGrantedText = stringResource(R.string.contacts_permission_granted)
    val stateNotGrantedText = stringResource(R.string.contacts_permission_not_granted)
    val stateDeniedText = stringResource(R.string.contacts_permission_denied)
    val stateFormat = stringResource(R.string.contacts_permission_state)
    val deniedText = stringResource(R.string.contacts_denied_toast)
    val loadedFormat = stringResource(R.string.contacts_loaded)
    val notLoadedText = stringResource(R.string.contacts_not_loaded)

    val stateText = when {
        granted -> stateGrantedText
        decision == ContactsPermissionGate.Decision.SHOW_DENIED_SETTINGS -> stateDeniedText
        else -> stateNotGrantedText
    }
    val statusText = if (loadedCount != null) loadedFormat.format(loadedCount) else notLoadedText

    // 从系统设置回来时恢复即刷新授权状态与读入数。
    DisposableEffect(activity) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                granted = ContactSuggestions.hasPermission(context)
                refresh++
            }
        }
        activity?.lifecycle?.addObserver(observer)
        onDispose { activity?.lifecycle?.removeObserver(observer) }
    }

    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { isGranted ->
        if (isGranted) {
            granted = true
            permanentlyDenied = false
            decision = null
            enabled = true
            ContactsPrefs.setEnabled(context, true)
            ContactSuggestions.sync(context)
            scope.launch {
                delay(500)
                refresh++
            }
        } else {
            granted = false
            permanentlyDenied = activity?.let {
                !ActivityCompat.shouldShowRequestPermissionRationale(
                    it, Manifest.permission.READ_CONTACTS,
                )
            } ?: false
            decision = if (permanentlyDenied) {
                ContactsPermissionGate.Decision.SHOW_DENIED_SETTINGS
            } else {
                ContactsPermissionGate.Decision.SHOW_RATIONALE
            }
        }
    }

    fun requestPermission() {
        ContactsPrefs.setPermissionAsked(context)
        launcher.launch(Manifest.permission.READ_CONTACTS)
    }

    fun openSystemSettings() {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null),
        )
        context.startActivity(intent)
    }

    SettingsPageScaffold(
        title = stringResource(R.string.contacts_title),
        onBack = onBack,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.contacts_enable),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text(
                        text = stringResource(R.string.contacts_enable_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                PrismSwitch(
                    checked = enabled,
                    onCheckedChange = { want ->
                        if (!want) {
                            enabled = false
                            decision = null
                            ContactsPrefs.setEnabled(context, false)
                            ContactSuggestions.clear()
                        } else {
                            when (ContactsPermissionGate.decide(
                                granted,
                                ContactsPrefs.permissionAsked(context),
                                permanentlyDenied,
                            )) {
                                ContactsPermissionGate.Decision.ALLOW -> {
                                    enabled = true
                                    decision = null
                                    ContactsPrefs.setEnabled(context, true)
                                    ContactSuggestions.sync(context)
                                    scope.launch {
                                        delay(500)
                                        refresh++
                                    }
                                }
                                ContactsPermissionGate.Decision.REQUEST_PERMISSION -> {
                                    requestPermission()
                                }
                                ContactsPermissionGate.Decision.SHOW_RATIONALE,
                                ContactsPermissionGate.Decision.SHOW_DENIED_SETTINGS -> {
                                    // 拒绝过：先讲清楚用途，再由用户点“重新申请”
                                    // 或“去系统设置开启”，不再直接弹系统框。
                                    decision = ContactsPermissionGate.decide(
                                        granted,
                                        ContactsPrefs.permissionAsked(context),
                                        permanentlyDenied,
                                    )
                                }
                            }
                        }
                    },
                )
            }

            Text(
                text = stringResource(R.string.contacts_permission_explain),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.contacts_show_names),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
                PrismSwitch(
                    checked = showNames,
                    onCheckedChange = {
                        showNames = it
                        ContactsPrefs.setShowNames(context, it)
                        ContactSuggestions.sync(context)
                    },
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.contacts_show_phones),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
                PrismSwitch(
                    checked = showPhones,
                    onCheckedChange = {
                        showPhones = it
                        ContactsPrefs.setShowPhones(context, it)
                        ContactSuggestions.sync(context)
                    },
                )
            }

            Text(
                text = stateFormat.format(stateText),
                style = MaterialTheme.typography.bodyMedium,
            )

            Text(
                text = statusText,
                style = MaterialTheme.typography.bodyMedium,
            )

            if (decision == ContactsPermissionGate.Decision.SHOW_RATIONALE ||
                decision == ContactsPermissionGate.Decision.SHOW_DENIED_SETTINGS
            ) {
                Text(
                    text = deniedText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!granted &&
                    decision != ContactsPermissionGate.Decision.SHOW_DENIED_SETTINGS
                ) {
                    Button(onClick = { requestPermission() }) {
                        Text(text = stringResource(R.string.contacts_request_permission))
                    }
                }
                if (decision == ContactsPermissionGate.Decision.SHOW_DENIED_SETTINGS) {
                    OutlinedButton(onClick = { openSystemSettings() }) {
                        Text(text = stringResource(R.string.contacts_open_settings))
                    }
                }
            }
        }
    }
}
