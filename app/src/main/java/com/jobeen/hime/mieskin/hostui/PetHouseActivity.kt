package com.jobeen.hime.mieskin.hostui

import android.app.Activity
import android.content.Context
import android.os.Bundle
import com.jobeen.hime.mieskin.host.SkinHost

/** Host stub: source settings activity; Hime opens its own settings. */
class PetHouseActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SkinHost.onOpenSettings?.invoke("PetHouseActivity")
        finish()
    }

    companion object {
        fun start(context: Context) {
            SkinHost.onOpenSettings?.invoke("PetHouseActivity")
        }
    }
}
