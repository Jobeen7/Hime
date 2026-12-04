// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.engine.rime.data

import com.jobeen.hime.data.UserFiles
import com.jobeen.hime.skin.diag.DiagLog
import java.io.File

/**
 * F21 外部 Rime 工作目录（纯校验 + 事务切换）：
 * 用户可选外部目录作 Rime 工作目录；切换前验目录可写/可读，
 * 备份当前偏好值，写入新值后验目标可达，失败回滚。
 * 本类不做 SAF/存储授权 UI，权限校验是纯文件检查，调用方负责弹框。
 */
object ExternalRimeDir {
    /** 目录是否可作 Rime 顶目录：存在且可写，或可创建。 */
    fun isUsableRoot(dir: File): Boolean {
        val d = dir.canonicalFile
        return d.exists() && d.isDirectory && d.canWrite()
    }

    /** 事务切换：[readCurrent] 读现值，[writeNext] 写新值。成功 true；失败回滚并返回 false。 */
    fun switchTransactional(dir: File, readCurrent: () -> String?, writeNext: (String?) -> Unit): Boolean {
        if (!isUsableRoot(dir)) return false
        val prev = try { readCurrent() } catch (e: Exception) { return false }
        return try {
            writeNext(dir.canonicalPath)
            // 写后复验目标仍可用
            if (!isUsableRoot(File(readCurrent() ?: ""))) throw IllegalStateException("verify")
            true
        } catch (e: Exception) {
            try {
                writeNext(prev)
            } catch (rollbackError: Exception) {
                // P1-6：回滚失败也落盘（不再空 catch）；调用方仍按 false 处理。
                DiagLog.w("rime-dir", "switch_rollback_failed", mapOf("error" to rollbackError.javaClass.simpleName), rollbackError)
            }
            false
        }
    }

    /**
     * S27 显性回落判定（纯函数）：已配外部根但当前不可用 → 生效根
     * 回落内置。调用方（[ExternalRimeDirStore.effectiveRootFile]、
     * 皮肤库根）据此记日志与提示，不再静默回落。
     */
    fun isFallbackToBuiltin(configuredRoot: File?, usable: Boolean): Boolean =
        configuredRoot != null && !usable

    /** 目录名合法性：非空、非相对穿越。 */
    fun isNameValid(name: String): Boolean =
        name.isNotBlank() && !name.startsWith("/") && !name.contains("..")

    /**
     * F21 皮肤库根解析（纯函数）：外部根可用时皮肤库为 外部根/skin_library，
     * 与方案根同一外部根、同进退（外部根不可用时两处一起回落内置，判定
     * 与 [isUsableRoot] 同口径）；否则为内置皮肤库。调用方只传已解析的
     * 外部根，不在此读偏好；[UserFiles.SKIN_LIBRARY_DIR_NAME] 是皮肤库
     * 目录名，方案根枚举（[com.jobeen.hime.data.manager.SchemeDirs]）
     * 须把它排除在方案目录之外。
     */
    fun skinLibraryRootFor(builtinSkinDir: File, externalRoot: File?): File =
        if (externalRoot != null && isUsableRoot(externalRoot)) {
            File(externalRoot, UserFiles.SKIN_LIBRARY_DIR_NAME)
        } else {
            builtinSkinDir
        }
}
