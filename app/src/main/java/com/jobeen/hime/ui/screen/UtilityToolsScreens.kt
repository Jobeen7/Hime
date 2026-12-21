// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import android.content.Intent
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.jobeen.hime.R
import com.jobeen.hime.ui.AiActivity
import com.jobeen.hime.ui.KeyboardMenuSettingsActivity
import com.jobeen.hime.ui.PredictionSettingsActivity
import com.jobeen.hime.ui.screen.ScreenComponent.NavRow
import com.jobeen.hime.ui.theme.prism.PrismHairline
import com.jobeen.hime.ui.theme.prism.prismColors
import com.jobeen.hime.ui.theme.prism.prismType

/**
 * 工具页的外部皮肤对齐页面：
 * - 命令面板：Hime 无「子模式前缀」概念，如实说明；「动作列表」接键盘菜单设置，
 *   「智能助手」接 AI 辅助与模型设置（均为真实入口）。
 */

@Composable
fun CommandPanelScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    SettingsPageScaffold(
        title = stringResource(R.string.command_panel_title),
        onBack = onBack,
    ) {
        HcCard {
            Text(
                text = stringResource(R.string.command_panel_prefix_title),
                style = prismType.callout,
                color = prismColors.label,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.command_panel_prefix_note),
                style = prismType.footnote,
                color = prismColors.secondaryLabel,
            )
        }
        Spacer(Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.command_panel_actions_group),
            style = prismType.footnote,
            color = prismColors.secondaryLabel,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
        )
        HcCard {
            NavRow(
                title = stringResource(R.string.command_panel_actions_title),
                subtitle = stringResource(R.string.command_panel_actions_sub),
                onClick = {
                    context.startActivity(Intent(context, KeyboardMenuSettingsActivity::class.java))
                },
            )
        }
        Spacer(Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.command_panel_assistant_group),
            style = prismType.footnote,
            color = prismColors.secondaryLabel,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
        )
        HcCard {
            NavRow(
                title = stringResource(R.string.ai_title),
                subtitle = stringResource(R.string.command_panel_ai_sub),
                onClick = {
                    context.startActivity(Intent(context, AiActivity::class.java))
                },
            )
            PrismHairline()
            NavRow(
                title = stringResource(R.string.command_panel_model_title),
                subtitle = stringResource(R.string.command_panel_model_sub),
                onClick = {
                    context.startActivity(Intent(context, PredictionSettingsActivity::class.java))
                },
            )
        }
    }
}
