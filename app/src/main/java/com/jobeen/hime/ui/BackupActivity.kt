package com.jobeen.hime.ui

import android.net.Uri
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.lifecycle.lifecycleScope
import com.jobeen.hime.R
import com.jobeen.hime.base.util.FileStamp
import com.jobeen.hime.base.util.ToastUtil
import com.jobeen.hime.data.backup.BackupListF14
import com.jobeen.hime.data.backup.BackupManager
import com.jobeen.hime.error.DeepErrorMapper
import com.jobeen.hime.data.backup.readBackupBytes
import com.jobeen.hime.ui.screen.BackupScreen
import com.jobeen.hime.ui.screen.BackupUiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.util.Locale

/**
 * 备份与还原：口令在对话框收集，本类负责 SAF 文件读写与加解密调用。
 * 还原成功后杀掉主进程重启——各设置管理器有内存缓存、键盘服务也在本
 * 进程，重启是让覆盖后的设置整体生效的最可靠方式（系统会自动拉起键盘）。
 */
class BackupActivity : ImeActivity() {
    private val uiState = BackupUiState()
    // U-S4：备份口令／还原 URI 是 SAF 回调的待办输入，必须随实例状态保存——
    // 原先只是 Activity 普通字段，旋转或外观 recreate() 时丢失，SAF 回调
    // 随后静默丢单（备份什么都没写、还原不弹口令框）。
    private var pendingBackupPassword: CharArray? = null
    private var pendingRestoreUri: Uri? = null

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        // 安全：备份口令不进系统持有的 saved instance state Bundle；
        // 只存进程内静态位（旋转可恢复，进程死后须重新输入）。
        pendingPasswordHolder = pendingBackupPassword
        pendingRestoreUri?.let { outState.putParcelable(KEY_PENDING_RESTORE_URI, it) }
    }

    private val createDocumentLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri: Uri? ->
        val password = pendingBackupPassword
        pendingBackupPassword = null
        pendingPasswordHolder = null
        if (uri != null && password != null) {
            doCreateBackup(uri, password)
        } else {
            password?.fill(' ')
        }
    }

    private val openDocumentLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            pendingRestoreUri = uri
            uiState.showRestorePasswordDialog = true
        }
    }


    override fun onCreateBeforeContent(savedInstanceState: Bundle?) {
        // U-S4：重建时恢复 SAF 待办输入；还原 URI 在则重弹口令框，
        // 否则用户选好文件后无处输口令。
        pendingBackupPassword = pendingPasswordHolder
        pendingPasswordHolder = null
        @Suppress("DEPRECATION")
        pendingRestoreUri = savedInstanceState?.getParcelable(KEY_PENDING_RESTORE_URI)
        if (pendingRestoreUri != null) {
            uiState.showRestorePasswordDialog = true
        }
        observeRestoreState()
        observeInterruptedRestore()
    }

    @Composable
    override fun Content() {
        BackupScreen(
            state = uiState,
            onBack = { finish() },
            onCreateBackup = { password ->
                pendingBackupPassword = password.toCharArray()
                val stamp = FileStamp.exportStamp(System.currentTimeMillis())
                createDocumentLauncher.launch("hime-backup-$stamp.${BackupManager.FILE_EXTENSION}")
            },
            onPickRestoreFile = {
                openDocumentLauncher.launch(arrayOf("*/*"))
            },
            onRestoreWithPassword = { password ->
                val uri = pendingRestoreUri
                pendingRestoreUri = null
                if (uri != null) doRestore(uri, password.toCharArray())
            },
            onRollbackInterruptedRestore = {
                BackupManager.startRollbackInterruptedRestore()
            },
            onDismissInterruptedRestore = {
                BackupManager.dismissInterruptedRestore()
            },
        )
    }

    private fun doCreateBackup(uri: Uri, password: CharArray) {
        uiState.busyText = getString(R.string.backup_working_create)
        uiState.backupReportLines = null
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val backup = BackupManager.createBackup(password)
                password.fill(' ')
                val written = contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(backup.bytes)
                    true
                } ?: false
                withContext(Dispatchers.Main) {
                    uiState.busyText = null
                    if (written) {
                        uiState.backupReportLines =
                            formatBackupReport(this@BackupActivity, backup.report)
                    }
                    ToastUtil.showToast(
                        if (!written) getString(R.string.backup_write_failed)
                        else getString(R.string.backup_done)
                    )
                }
            } catch (e: Exception) {
                password.fill(' ')
                // 取消重抛（S-M1）：不吞取消、不报失败 toast（口令已清）。
                if (e is CancellationException) throw e
                Timber.w(e, "Create backup failed")
                withContext(Dispatchers.Main) {
                    uiState.busyText = null
                    ToastUtil.showToast(getString(R.string.backup_failed, DeepErrorMapper.userMessage(this@BackupActivity, e)))
                }
            }
        }
    }

    private fun doRestore(uri: Uri, password: CharArray) {
        uiState.busyText = getString(R.string.backup_working_restore)
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                // 流式读取并在读入过程中执行 64MB 硬上限：超大文件在超限
                // 当刻即中止，不会先全量读入内存才被大小检查拦下
                val bytes = contentResolver.openInputStream(uri)?.use { readBackupBytes(it) }
                    ?: throw BackupManager.BackupException("无法读取备份文件")
                // 还原本体交给应用级作用域执行：旋转/退出本页不再取消
                // 还原（旧实现挂在本页作用域上，旋转会把还原与回滚一并
                // 腰斩，留下半还原状态）。结果经 restoreState 回报，
                // 由 onCreate 的收集器统一处理。
                BackupManager.startRestore(bytes, password)
            } catch (e: Exception) {
                password.fill(' ')
                // 取消重抛（S-M1）：不吞取消、不报失败 toast（口令已清）。
                if (e is CancellationException) throw e
                Timber.w(e, "Read backup file failed")
                withContext(Dispatchers.Main) {
                    uiState.busyText = null
                    ToastUtil.showToast(getString(R.string.backup_restore_failed, DeepErrorMapper.userMessage(this@BackupActivity, e)))
                }
            }
        }
    }

    companion object {
                // 进程内口令暂存（不进 Bundle，见 onSaveInstanceState）。
        private var pendingPasswordHolder: CharArray? = null
        private const val KEY_PENDING_RESTORE_URI = "pending_restore_uri"
    }

/**
 * S24：把完成报告格式化为备份页展示行（每行一段名＋是否在内／
 * 超限原因与数值）。超限段明示实际字节与上限，不静默丢段。
 */
internal fun formatBackupReport(
    context: android.content.Context,
    report: BackupListF14.BackupSectionReport,
): List<String> {
    fun mb(bytes: Long): String =
        String.format(Locale.US, "%.1f MB", bytes / 1048576.0)

    fun name(resId: Int): String = context.getString(resId)
    fun included(resId: Int): String =
        context.getString(R.string.backup_report_included, name(resId))
    fun notPresent(resId: Int): String =
        context.getString(R.string.backup_report_not_present, name(resId))
    fun sectionLine(
        resId: Int,
        isIncluded: Boolean,
        skip: BackupListF14.SectionSkip?,
    ): String {
        if (isIncluded) return included(resId)
        val reason = skip?.reason
        if (reason == BackupListF14.SectionSkipReason.OVER_LIMIT &&
            skip.actualBytes != null && skip.limitBytes != null
        ) {
            return context.getString(
                R.string.backup_report_skipped_limit,
                name(resId), mb(skip.actualBytes), mb(skip.limitBytes),
            )
        }
        if (reason == BackupListF14.SectionSkipReason.EXPORT_FAILED) {
            return context.getString(R.string.backup_report_skipped_failed, name(resId))
        }
        return notPresent(resId)
    }

    /** M-I12：皮肤段单根跳过行（带根名；无根名时回落到整段口径）。 */
    fun themesSkipLine(skip: BackupListF14.SectionSkip): String {
        val reason = skip.reason
        if (reason == BackupListF14.SectionSkipReason.OVER_LIMIT &&
            skip.actualBytes != null && skip.limitBytes != null
        ) {
            val root = skip.section
            return if (root != null) {
                context.getString(
                    R.string.backup_report_skipped_limit_root,
                    name(R.string.backup_section_themes), root,
                    mb(skip.actualBytes), mb(skip.limitBytes),
                )
            } else {
                context.getString(
                    R.string.backup_report_skipped_limit,
                    name(R.string.backup_section_themes),
                    mb(skip.actualBytes), mb(skip.limitBytes),
                )
            }
        }
        if (reason == BackupListF14.SectionSkipReason.EXPORT_FAILED) {
            return context.getString(
                R.string.backup_report_skipped_failed,
                name(R.string.backup_section_themes),
            )
        }
        return notPresent(R.string.backup_section_themes)
    }

    val lines = ArrayList<String>()
    lines += if (report.clipSyncConfigIncluded) {
        included(R.string.backup_section_clip_sync)
    } else {
        notPresent(R.string.backup_section_clip_sync)
    }
    lines += if (report.voicePresetsIncluded) {
        included(R.string.backup_section_voice_presets)
    } else {
        notPresent(R.string.backup_section_voice_presets)
    }
    lines += sectionLine(
        R.string.backup_section_input_stats,
        report.inputStatsIncluded,
        report.inputStatsSkip,
    )
    // M-I12：皮肤段逐根跳过明细另起行（分段；段含任一根即“已包含”，
    // 被跳过的根逐行明示根名与数值）。
    if (report.themesIncluded) {
        lines += included(R.string.backup_section_themes)
        for (skip in report.themesSkips) lines += themesSkipLine(skip)
    } else if (report.themesSkips.isEmpty()) {
        lines += notPresent(R.string.backup_section_themes)
    } else {
        for (skip in report.themesSkips) lines += themesSkipLine(skip)
    }
    if (report.userDbEngineUnavailable) {
        lines += context.getString(
            R.string.backup_report_userdb_engine,
            name(R.string.backup_section_userdb),
        )
    } else if (report.userDbSkips.isEmpty()) {
        lines += if (report.userDbIncludedCount > 0) {
            context.getString(
                R.string.backup_report_userdb_included,
                name(R.string.backup_section_userdb),
                report.userDbIncludedCount,
            )
        } else {
            notPresent(R.string.backup_section_userdb)
        }
    } else {
        val summary = BackupListF14.userDbSkipSummary(report.userDbSkips)
            .entries.sortedBy { it.key.ordinal }
            .joinToString("、") { (reason, count) ->
                when (reason) {
                    BackupListF14.SectionSkipReason.OVER_LIMIT ->
                        context.getString(R.string.backup_report_skip_over_limit, count)
                    BackupListF14.SectionSkipReason.EXPORT_FAILED ->
                        context.getString(R.string.backup_report_skip_export_failed, count)
                    BackupListF14.SectionSkipReason.ENGINE_UNAVAILABLE ->
                        context.getString(R.string.backup_report_skip_export_failed, count)
                }
            }
        lines += context.getString(
            R.string.backup_report_userdb_partial,
            name(R.string.backup_section_userdb),
            report.userDbIncludedCount,
            report.userDbSkips.size,
            summary,
        )
    }
    return lines
}

    /** 观察应用级还原状态：终态统一在这里提示/重启并消费掉。 */
    private fun observeRestoreState() {
        lifecycleScope.launch {
            BackupManager.restoreState.collect { state ->
                when (state) {
                    BackupManager.RestoreState.Running ->
                        uiState.busyText = getString(R.string.backup_working_restore)
                    is BackupManager.RestoreState.Done -> {
                        BackupManager.consumeRestoreState()
                        uiState.busyText = null
                        val doneText = if (state.skippedAiMessages > 0) {
                            getString(R.string.backup_restore_done_skipped, state.skippedAiMessages)
                        } else {
                            getString(R.string.backup_restore_done)
                        }
                        // 还原报告：剪贴板截断／去重不再静默，有数即追加到同一条提示里。
                        val clipboardNote =
                            if (state.truncatedClipboard > 0 || state.dedupedClipboard > 0) {
                                getString(
                                    R.string.backup_restore_done_clipboard_note,
                                    state.truncatedClipboard, state.dedupedClipboard,
                                )
                            } else null
                        ToastUtil.showToast(
                            if (clipboardNote != null) "$clipboardNote；$doneText" else doneText,
                        )
                        // 进程重启由 BackupManager 在置 Done 时自行安排：
                        // 离开本页的用户收不到这条观察，重启不能只挂在这里
                    }
                    is BackupManager.RestoreState.Failed -> {
                        BackupManager.consumeRestoreState()
                        uiState.busyText = null
                        ToastUtil.showToast(getString(R.string.backup_restore_failed, DeepErrorMapper.userMessageForMessage(this@BackupActivity, state.message)))
                    }
                    BackupManager.RestoreState.Idle -> Unit
                }
            }
        }
    }

    /** 观察中断还原提示（D-S2）：启动对账检出 REPLACING journal 时置位，本页顶部显示横幅。 */
    private fun observeInterruptedRestore() {
        lifecycleScope.launch {
            BackupManager.interruptedRestore.collect { info ->
                uiState.interruptedRestore = info
            }
        }
    }
}
