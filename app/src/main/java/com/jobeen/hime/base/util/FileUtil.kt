package com.jobeen.hime.base.util

import android.content.Context
import android.os.Environment
import java.io.File
import java.io.IOException

// S3：Rime 助手恢复/清理路径需要“删不掉就抛错”的语义（recover() 删不掉
// 恢复目录必须失败而不能静默留下；stdlib deleteRecursively() 只回 false，
// 表达不了这个失败），故只恢复 delete；rename 仍无调用方，不恢复。
object FileUtil {
    fun delete(file: File) = runCatching {
        if (!file.exists()) return@runCatching
        val res = if (file.isDirectory) {
            file.walkBottomUp().fold(true) { acc, file ->
                if (file.exists()) file.delete() else acc
            }
        } else {
            file.delete()
        }
        if (!res) {
            throw IOException("Cannot delete ${file.path}")
        }
    }
}

@Suppress("NOTHING_TO_INLINE")
inline fun Context.isStorageAvailable(): Boolean {
    return Environment.MEDIA_MOUNTED == Environment.getExternalStorageState()
}
