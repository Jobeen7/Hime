package com.jobeen.hime.data

import com.jobeen.hime.base.util.appContext
import com.jobeen.hime.engine.rime.data.DataManager
import java.io.File

object App {
    private fun extDir(name: String): File =
        File(appContext.getExternalFilesDir(null) ?: appContext.filesDir, name).also { it.mkdirs() }

    var themesDir = extDir(UserFiles.THEMES_DIR_NAME)
    var logDir = extDir(UserFiles.LOG_DIR_NAME)
    // 诊断日志目录（详设十三.4：应用私有 logs/，滚动保留；与旧 log/ 区分）
    val logsDir = extDir(UserFiles.LOGS_DIR_NAME)
    // 皮肤 v3 库根目录（详设 §2.1，裁定根目录名 skin_library）。
    // F21：与方案根同进退——外部根可用时为 外部根/skin_library，否则内置
    // extFiles/skin_library（见 DataManager.skinLibraryRoot）；切换后皮肤
    // 与词库/方案同从新目录读取。
    val skinLibraryDir: File
        get() = DataManager.skinLibraryRoot
    var downloadDir = extDir(UserFiles.DOWNLOAD_DIR_NAME)
    val modelDir = extDir(UserFiles.MODEL_DIR_NAME)
    val speechModelDir = File(modelDir, UserFiles.SPEECH_MODEL_DIR_NAME).also { it.mkdirs() }
    val punctModelDir = File(modelDir, UserFiles.PUNCT_MODEL_DIR_NAME).also { it.mkdirs() }
    // F12b 离线翻译语言包根（model/translation/；Foxlet 包落盘处）。
    val translationPackDir = File(modelDir, UserFiles.TRANSLATION_PACK_DIR_NAME).also { it.mkdirs() }
}
