// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.compat

import com.jobeen.hime.base.util.AtomicFiles
import com.jobeen.hime.skin.image.SkinImageStoreLogic
import com.jobeen.hime.skin.store.SkinCatalog
import java.io.File

/** Installs only image bytes that AppearanceJsonReader already validated as 外观 data URLs. */
internal object AppearanceBackgroundAssets {
    fun install(
        root: File,
        skinId: String,
        decoded: AppearanceJsonReader.Decoded,
        publish: () -> Boolean = { true },
    ): Boolean {
        val assetDir = SkinCatalog.assetDir(root, skinId)
        val installed = mutableListOf<File>()
        return try {
            val canonicalDir = assetDir.canonicalFile
            for ((assetId, bytes) in decoded.embeddedAssets) {
                if (!SkinImageStoreLogic.isSafeAssetId(assetId)) throw IllegalArgumentException("unsafe image id")
                val target = File(assetDir, assetId).canonicalFile
                if (!target.path.startsWith(canonicalDir.path + File.separator)) throw IllegalArgumentException("image escaped asset dir")
                // Content-addressed files may already be referenced by an installed
                // snapshot. Never overwrite/delete those files during a failed import.
                if (target.exists()) {
                    if (!target.isFile || !target.readBytes().contentEquals(bytes)) {
                        throw IllegalStateException("existing background asset differs")
                    }
                    continue
                }
                target.parentFile?.mkdirs()
                AtomicFiles.write(target, bytes)
                installed += target
            }
            check(publish()) { "appearance source/catalog could not be published" }
            true
        } catch (_: Exception) {
            installed.forEach { runCatching { it.delete() } }
            false
        }
    }
}
