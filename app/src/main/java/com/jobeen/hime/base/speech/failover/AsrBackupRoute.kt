// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.base.speech.failover

/**
 * 备用云端引擎选择（纯函数，无 Android 依赖，可单测）。
 *
 * 顺序：用户指定的备用（须在可用候选里）＞ 自动首个可用候选
 * （除主引擎外，按调用方传入顺序取首个）＞ 无（只剩本地兜底）。
 * 用户指定的备用一旦失效（被卸／停用／缺密钥），不静默用它，
 * 回落自动选择——选一个坏的备用比没有备用更糟。
 */
data class BackupCandidate(
    val id: String,
    /** 本轮可用（已安装、未停用、密钥齐全）。 */
    val usable: Boolean,
)

/**
 * 按上述顺序解析备用引擎 id；无可用备用返回 null。
 * [candidates] 须含全部已装云端插件（含主引擎，函数内自行排除）。
 */
fun resolveBackupPluginId(
    primaryId: String,
    storedBackupId: String?,
    candidates: List<BackupCandidate>,
): String? {
    if (storedBackupId != null && storedBackupId != primaryId) {
        val stored = candidates.firstOrNull { it.id == storedBackupId }
        if (stored != null && stored.usable) return stored.id
    }
    return candidates.firstOrNull { it.id != primaryId && it.usable }?.id
}
