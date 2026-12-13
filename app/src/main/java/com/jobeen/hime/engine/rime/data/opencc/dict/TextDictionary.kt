package com.jobeen.hime.engine.rime.data.opencc.dict

import com.jobeen.hime.engine.rime.data.opencc.OpenCCDictManager
import java.io.File

class TextDictionary(
    file: File,
) : Dictionary() {
    override var file: File = file
        private set

    override val type: Type = Type.Text

    init {
        ensureFileExists()
        if (file.extension != type.ext) {
            throw IllegalArgumentException("Not a text dict ${file.name}")
        }
    }

    override fun toTextDictionary(dest: File): TextDictionary {
        ensureTxt(dest)
        file.copyTo(dest)
        return TextDictionary(dest)
    }

    override fun toOpenCCDictionary(dest: File): OpenCCDictionary {
        ensureBin(dest)
        if ((java.io.File(file.absoluteFile.parentFile?.canonicalFile, file.name).path != file.canonicalPath)) {
            throw IllegalStateException("拒绝符号链接词典源")
        }
        val parent = dest.parentFile ?: throw IllegalStateException("词典目录缺失")
        val tmp = File.createTempFile(dest.name + ".", ".tmp", parent)
        if (tmp.canonicalFile.parentFile != parent.canonicalFile) {
            tmp.delete()
            throw IllegalStateException("临时文件越界")
        }
        OpenCCDictManager.openCCDictConv(
            file.absolutePath,
            tmp.absolutePath,
            OpenCCDictManager.MODE_TXT_TO_BIN,
        )
        if (!tmp.renameTo(dest)) {
            tmp.delete()
            throw IllegalStateException("Failed to move ${tmp.absolutePath} to ${dest.absolutePath}")
        }
        return OpenCCDictionary(dest)
    }
}
