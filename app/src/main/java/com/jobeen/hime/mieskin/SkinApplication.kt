package com.jobeen.hime.mieskin

import android.content.Context
import com.jobeen.hime.mieskin.host.SkinHost
import java.io.File

/** Host bridge for the source Application object. */
class SkinApplication private constructor() {
    val directBootAwareContext: Context
        get() = requireNotNull(SkinHost.appContext) { "SkinHost not initialized" }
    val externalFilesDir: File
        get() = directBootAwareContext.getExternalFilesDir(null) ?: directBootAwareContext.filesDir
    val isDirectBootMode: Boolean = false

    companion object {
        private val instance = SkinApplication()
        fun getInstance(): SkinApplication = instance
    }
}
