// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.ui.screen

import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.jobeen.hime.R
import com.jobeen.hime.data.keyboard.theme.MonetMappingPrefs
import com.jobeen.hime.data.keyboard.theme.MonetRole
import com.jobeen.hime.data.keyboard.theme.MonetSystemColors
import com.jobeen.hime.skin.library.ThemeRotation
import com.jobeen.hime.skin.library.ThemeRotationPrefs
import com.jobeen.hime.skin.pack.ThemePackFamily
import com.jobeen.hime.skin.random.RandomThemeGenerator
import com.jobeen.hime.ui.screen.ScreenComponent.NavRow
import com.jobeen.hime.ui.screen.ScreenComponent.GroupCard
import com.jobeen.hime.ui.screen.ScreenComponent.SettingsGroup
import com.jobeen.hime.ui.theme.prism.PrismCheckbox
import com.jobeen.hime.ui.theme.prism.PrismTextButton
import com.jobeen.hime.ui.theme.prism.prismColors

/**
 * 皮肤页「随机与轮换」组 + Monet 映射入口（皮肤第二三批 E 组）。
 *
 * 入口核查：随机生成／随机选／轮换池／Monet 映射在皮肤页各一个
 * 入口，设置页无同功能第二入口；生成与激活走父页既有漏斗
 * （用户主题包落盘 + 家族激活），本文件只管池与映射的编辑态。
 */
@Composable
fun SkinRandomRotationSection(
    families: List<ThemePackFamily>,
    currentFamilyId: String?,
    effectiveDark: Boolean,
    onGenerateRandom: () -> Unit,
    onActivateFamily: (ThemePackFamily) -> Unit,
) {
    val context = LocalContext.current
    var lightPool by remember { mutableStateOf(ThemeRotationPrefs.getPool(context, false)) }
    var darkPool by remember { mutableStateOf(ThemeRotationPrefs.getPool(context, true)) }
    var editingPoolDark by remember { mutableStateOf<Boolean?>(null) }
    var showMonetEditor by remember { mutableStateOf(false) }
    var randomOnShow by remember {
        mutableStateOf(ThemeRotationPrefs.isRandomOnShow(context))
    }
    val orderedIds = families.map { it.familyId }
    val pickNoneText = stringResource(R.string.skin_random_pick_none)
    val rotationEmptyText = stringResource(R.string.skin_rotation_empty)
    val monetUnsupportedText = stringResource(R.string.skin_monet_mapping_unsupported)

    GroupCard {
        NavRow(
            title = stringResource(R.string.skin_random_generate),
            subtitle = stringResource(R.string.skin_random_generate_sub),
            onClick = onGenerateRandom,
        )
        NavRow(
            title = stringResource(R.string.skin_random_pick),
            subtitle = stringResource(R.string.skin_random_pick_sub),
            onClick = {
                val picked = RandomThemeGenerator.pickFromLibrary(orderedIds, currentFamilyId)
                val family = families.firstOrNull { it.familyId == picked }
                if (family == null) {
                    Toast.makeText(context, pickNoneText, Toast.LENGTH_SHORT).show()
                } else {
                    onActivateFamily(family)
                }
            },
        )
        NavRow(
            title = stringResource(R.string.skin_random_on_show),
            subtitle = stringResource(
                if (randomOnShow) R.string.skin_random_on_show_on
                else R.string.skin_random_on_show_off,
            ),
            onClick = {
                randomOnShow = !randomOnShow
                ThemeRotationPrefs.setRandomOnShow(context, randomOnShow)
            },
        )
        NavRow(
            title = stringResource(R.string.skin_rotation_light_pool),
            subtitle = String.format(
                stringResource(R.string.skin_rotation_pool_sub),
                ThemeRotation.liveIds(lightPool, orderedIds).size,
            ),
            onClick = { editingPoolDark = false },
        )
        NavRow(
            title = stringResource(R.string.skin_rotation_dark_pool),
            subtitle = String.format(
                stringResource(R.string.skin_rotation_pool_sub),
                ThemeRotation.liveIds(darkPool, orderedIds).size,
            ),
            onClick = { editingPoolDark = true },
        )
        NavRow(
            title = stringResource(R.string.skin_rotation_next),
            onClick = {
                val pool = if (effectiveDark) darkPool else lightPool
                val (nextPool, nextId) = ThemeRotation.cycle(pool, orderedIds)
                val family = families.firstOrNull { it.familyId == nextId }
                if (family == null) {
                    Toast.makeText(context, rotationEmptyText, Toast.LENGTH_SHORT).show()
                } else {
                    ThemeRotationPrefs.setPool(context, effectiveDark, nextPool)
                    if (effectiveDark) darkPool = nextPool else lightPool = nextPool
                    onActivateFamily(family)
                }
            },
        )
        NavRow(
            title = stringResource(R.string.skin_monet_mapping),
            subtitle = stringResource(R.string.skin_monet_mapping_sub),
            onClick = {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                    Toast.makeText(context, monetUnsupportedText, Toast.LENGTH_SHORT).show()
                } else {
                    showMonetEditor = true
                }
            },
        )
    }

    editingPoolDark?.let { dark ->
        val pool = if (dark) darkPool else lightPool
        SettingsDialog(
            onDismissRequest = { editingPoolDark = null },
            title = stringResource(R.string.skin_rotation_pick_title),
            body = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    for (family in families) {
                        val checked = family.familyId in pool.ids
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    val updated = ThemeRotation.toggle(
                                        pool, family.familyId, orderedIds,
                                    )
                                    ThemeRotationPrefs.setPool(context, dark, updated)
                                    if (dark) darkPool = updated else lightPool = updated
                                }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = family.displayName,
                                style = MaterialTheme.typography.bodyLarge,
                                color = prismColors.label,
                                modifier = Modifier.weight(1f),
                            )
                            PrismCheckbox(checked = checked, onCheckedChange = null)
                        }
                    }
                }
            },
            actions = listOf(
                SettingsDialogAction(
                    text = stringResource(R.string.close),
                    onClick = { editingPoolDark = null },
                ),
            ),
        )
    }

    if (showMonetEditor) {
        MonetMappingEditorDialog(onDismiss = { showMonetEditor = false })
    }
}

private fun monetRoleLabelRes(role: MonetRole): Int = when (role) {
    MonetRole.BACKGROUND -> R.string.skin_monet_role_background
    MonetRole.KEY_BACKGROUND -> R.string.skin_monet_role_key_background
    MonetRole.KEY_PRESSED -> R.string.skin_monet_role_key_pressed
    MonetRole.SPECIAL_KEY_BACKGROUND -> R.string.skin_monet_role_special_background
    MonetRole.SPECIAL_KEY_PRESSED -> R.string.skin_monet_role_special_pressed
    MonetRole.ACCENT_KEY_BACKGROUND -> R.string.skin_monet_role_accent_background
    MonetRole.ACCENT_KEY_PRESSED -> R.string.skin_monet_role_accent_pressed
    MonetRole.KEY_TEXT -> R.string.skin_monet_role_key_text
    MonetRole.SPECIAL_KEY_TEXT -> R.string.skin_monet_role_special_text
    MonetRole.ACCENT_KEY_TEXT -> R.string.skin_monet_role_accent_text
    MonetRole.ALT_TEXT -> R.string.skin_monet_role_alt_text
    MonetRole.PANEL_BACKGROUND -> R.string.skin_monet_role_panel_background
    MonetRole.TOOLBAR_TEXT -> R.string.skin_monet_role_toolbar_text
    MonetRole.TOOLBAR_ACTIVED -> R.string.skin_monet_role_toolbar_actived
    MonetRole.CANDIDATE_TEXT -> R.string.skin_monet_role_candidate_text
    MonetRole.CANDIDATE_INDEX -> R.string.skin_monet_role_candidate_index
}

/**
 * Monet 映射编辑器：浅／深两份覆盖表，逐角色选系统动态颜色
 * 资源（色点为该资源当前实际色）；改动即落盘并 bump 修订号，
 * 已建键盘经偏好监听刷新。恢复默认 = 清空当前深浅的覆盖表。
 */
@Composable
private fun MonetMappingEditorDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    var dark by remember { mutableStateOf(false) }
    var mapping by remember {
        mutableStateOf(MonetMappingPrefs.getMapping(context, false))
    }
    var pickingRole by remember { mutableStateOf<MonetRole?>(null) }
    val defaultText = stringResource(R.string.skin_monet_mapping_default)

    fun switchDark(value: Boolean) {
        dark = value
        mapping = MonetMappingPrefs.getMapping(context, value)
    }

    SettingsDialog(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.skin_monet_mapping),
        body = {
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PrismTextButton(
                        text = stringResource(R.string.skin_monet_mapping_light),
                        onClick = { switchDark(false) },
                        modifier = Modifier.weight(1f),
                    )
                    PrismTextButton(
                        text = stringResource(R.string.skin_monet_mapping_dark),
                        onClick = { switchDark(true) },
                        modifier = Modifier.weight(1f),
                    )
                }
                Column(
                    modifier = Modifier
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    for (role in MonetRole.entries) {
                        val resource = mapping[role]
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { pickingRole = role }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val swatch = resource?.let {
                                MonetSystemColors.resolve(context, it)
                            }
                            Box(
                                modifier = Modifier
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (swatch != null) Color(swatch)
                                        else prismColors.fill,
                                    )
                                    .border(1.dp, prismColors.separator, CircleShape),
                            )
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(start = 12.dp),
                            ) {
                                Text(
                                    text = stringResource(monetRoleLabelRes(role)),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = prismColors.label,
                                )
                                Text(
                                    text = resource ?: defaultText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = prismColors.secondaryLabel,
                                )
                            }
                        }
                    }
                }
                PrismTextButton(
                    text = stringResource(R.string.skin_monet_mapping_reset),
                    onClick = {
                        mapping = emptyMap()
                        MonetMappingPrefs.setMapping(context, dark, emptyMap())
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        actions = listOf(
            SettingsDialogAction(
                text = stringResource(R.string.close),
                onClick = onDismiss,
            ),
        ),
    )

    pickingRole?.let { role ->
        val resources = remember {
            MonetSystemColors.resourceNames(Build.VERSION.SDK_INT)
        }
        SettingsDialog(
            onDismissRequest = { pickingRole = null },
            title = stringResource(monetRoleLabelRes(role)),
            body = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 460.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                val updated = mapping - role
                                mapping = updated
                                MonetMappingPrefs.setMapping(context, dark, updated)
                                pickingRole = null
                            }
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = defaultText,
                            style = MaterialTheme.typography.bodyLarge,
                            color = prismColors.label,
                        )
                    }
                    for (resource in resources) {
                        val color = MonetSystemColors.resolve(context, resource)
                            ?: continue
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    val updated = mapping + (role to resource)
                                    mapping = updated
                                    MonetMappingPrefs.setMapping(context, dark, updated)
                                    pickingRole = null
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(Color(color))
                                    .border(1.dp, prismColors.separator, CircleShape),
                            )
                            Text(
                                text = resource,
                                style = MaterialTheme.typography.bodyMedium,
                                color = prismColors.label,
                                modifier = Modifier.padding(start = 12.dp),
                            )
                        }
                    }
                }
            },
            actions = listOf(
                SettingsDialogAction(
                    text = stringResource(R.string.cancel),
                    onClick = { pickingRole = null },
                ),
            ),
        )
    }
}
