package com.jobeen.hime.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jobeen.hime.R
import com.jobeen.hime.ui.screen.ExternalRimeDirScreen
import com.jobeen.hime.ui.screen.SettingsPageScaffold
import com.jobeen.hime.ui.screen.HcCard
import com.jobeen.hime.ui.screen.rememberSectionNav
import com.jobeen.hime.ui.screen.rowAnchor
import com.jobeen.hime.ui.settings.RimeFileBrowserContent
import com.jobeen.hime.ui.theme.prism.PrismChevron
import com.jobeen.hime.ui.theme.prism.PrismHairline
import com.jobeen.hime.ui.theme.prism.prismColors
import com.jobeen.hime.ui.theme.prism.prismType

/** 文件页（分类迁移）：父页＋子页（方案文件／外部目录）。 */
class FilesActivity : ImeActivity() {
    @Composable
    override fun Content() {
        val nav = rememberSectionNav(intent.getStringExtra(EXTRA_SECTION)) { finish() }
        val section = nav.current
        when (section) {
            // 方案文件应用内直达文件浏览（根为用户数据目录）。
            // 旧实现以外部 Intent 打开文档根 URI，系统无处理方、
            // 点了打不开，不再外跳。
            "scheme_files" -> RimeFileBrowserContent(onBack = { nav.back { finish() } })
            "external_dir" -> ExternalRimeDirScreen(onBack = { nav.back { finish() } })
            // 按外部皮肤「文件管理」页重画：分组标题「位置」＋一张卡（图标行＋›）
            // ＋底部灰色说明。
            else -> SettingsPageScaffold(
                title = stringResource(R.string.schema_files),
                onBack = { finish() },
            ) {
                Text(
                    text = stringResource(R.string.files_group_location),
                    style = prismType.footnote,
                    color = prismColors.secondaryLabel,
                    modifier = Modifier.padding(start = 4.dp, bottom = 8.dp),
                )
                HcCard {
                    FilesNavRow(
                        icon = Icons.Outlined.Folder,
                        title = stringResource(R.string.files_scheme_title),
                        subtitle = stringResource(R.string.row_sub_files),
                        onClick = { nav.open("scheme_files") },
                    )
                    PrismHairline()
                    FilesNavRow(
                        icon = Icons.Outlined.FolderOpen,
                        title = stringResource(R.string.external_rime_dir_title),
                        subtitle = stringResource(R.string.row_sub_external_rime_dir),
                        onClick = { nav.open("external_dir") },
                    )
                }
                Spacer(Modifier.height(36.dp))
                Text(
                    text = stringResource(R.string.files_location_note),
                    style = prismType.footnote,
                    color = prismColors.secondaryLabel,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
        }
    }

    companion object {
        const val EXTRA_SECTION = "section"
    }
}

/** 文件管理卡内一行：强调色图标＋标题（＋副标题）＋›。 */
@Composable
private fun FilesNavRow(
    icon: ImageVector,
    title: String,
    subtitle: String?,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .rowAnchor(title)
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(22.dp),
        )
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = prismType.callout,
                color = prismColors.label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = prismType.footnote,
                    color = prismColors.secondaryLabel,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        PrismChevron()
    }
}
