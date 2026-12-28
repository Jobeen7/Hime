package com.jobeen.hime.mieskin.hostui

import android.app.Activity
import android.content.Context
import android.os.Bundle
import com.jobeen.hime.mieskin.host.SkinHost

/** Host stub: source settings activity; Hime opens its own settings. */
class ClipEditActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SkinHost.onOpenSettings?.invoke("ClipEditActivity")
        finish()
    }

    companion object {
        const val FROM_CLIPBOARD = "clipboard"
        const val FROM_COLLECTION = "collection"
        const val BEAN_ID = "bean_id"
        const val CLIP_TYPE = "clip_type"
        fun start(context: Context) {
            SkinHost.onOpenSettings?.invoke("ClipEditActivity")
        }
    }
}
