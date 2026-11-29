// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

/**
 * 备份编解码宿主（纯函数）：把统一备份的清单组装、打包与校验串成一条调用链。
 * [packEntries] 先做 [UnifiedBackup.build]，通过后经 [BackupIo.pack] 写入 Store；
 * [unpackVerified] 先经 [BackupIo.unpack] 再做 [UnifiedBackup.verify] 二次确认。
 * 任意一步不合（含脏路径、超限、重复条目、摘要不符）返回 false/null，不抛异常。
 * 文件层（真实目录 Store）仍由调用方在设备侧承载，本对象只管清单与校验；
 * 此处不称端到端完成。
 *
 * 还原两阶段：[unpackVerified]/[unpackForRestore] 完整解析+校验后才返回，
 * 解析失败零写入；[unpackForRestore] 额外按 [UnifiedBackup.restoreEntries]
 * 去掉设备本地条目，调用方只写返回清单的条目。
 */
object BackupCodec {

    fun packEntries(entries: List<UnifiedBackup.Entry>, store: BackupIo.Store): Boolean {
        val manifest = UnifiedBackup.build(entries) ?: return false
        return BackupIo.pack(manifest, store)
    }

    fun unpackVerified(store: BackupIo.Store): UnifiedBackup.Manifest? {
        val manifest = BackupIo.unpack(store) ?: return null
        return if (UnifiedBackup.verify(manifest)) manifest else null
    }

    /** 还原专用：先完整校验，再过滤设备本地条目（写入段只写返回的条目）。 */
    fun unpackForRestore(store: BackupIo.Store): UnifiedBackup.Manifest? {
        val manifest = unpackVerified(store) ?: return null
        return UnifiedBackup.Manifest(manifest.schema, UnifiedBackup.restoreEntries(manifest))
    }
}
