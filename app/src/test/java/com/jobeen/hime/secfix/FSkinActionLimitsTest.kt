// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.secfix

import com.jobeen.hime.input.keyboard.key.KeyboardAction
import com.jobeen.hime.skin.compat.LayoutActionJson
import com.jobeen.hime.skin.model.SkinAction
import com.jobeen.hime.skin.model.WhitelistAction
import com.jobeen.hime.skin.model.sensitiveActionNames
import com.jobeen.hime.skin.notify.NotificationActionNames
import com.jobeen.hime.skin.runtime.KeyActionMapping
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FSkinActionLimitsTest {

    private fun decode(text: String) =
        LayoutActionJson.decode(Json.parseToJsonElement(text))

    @Test fun combineBreadthCapped() {
        val items = (1..40).joinToString(",") { """{"kind":"text","value":"a"}""" }
        assertNull(decode("""{"kind":"combine","actions":[$items]}"""))
        val ok = (1..8).joinToString(",") { """{"kind":"text","value":"a"}""" }
        assertNotNull(decode("""{"kind":"combine","actions":[$ok]}"""))
    }

    @Test fun sendKeysCountCapped() {
        val keys = (1..40).joinToString(",") { """{"code":30}""" }
        assertNull(decode("""{"kind":"send_keys","keys":[$keys]}"""))
    }

    @Test fun cumulativeDelayCapped() {
        val items = (1..8).joinToString(",") { """{"kind":"delay","ms":1000}""" }
        assertNull(decode("""{"kind":"combine","actions":[$items]}"""))
    }

    @Test fun delayCommandClampedAndValidated() {
        assertNull(
            decode("""{"kind":"command","action":"delay","value":"2147483647"}"""),
        )
        val runtime = KeyActionMapping.toRuntime(
            SkinAction.Command(WhitelistAction.DELAY, "2147483647"),
        ) as KeyboardAction.DelayAction
        assertEquals(1000, runtime.ms)
    }

    @Test fun parseSendKeysValueCapped() {
        assertNull(NotificationActionNames.parseSendKeysValue((1..40).joinToString(",") { "a" }))
        assertEquals(2, NotificationActionNames.parseSendKeysValue("ctrl+a,b")?.size)
    }

    @Test fun sensitiveActionsCollectedRecursively() {
        val action = SkinAction.Combine(
            listOf(
                SkinAction.Text("a"),
                SkinAction.Command(WhitelistAction.VOICE_TO_AI),
                SkinAction.Combine(
                    listOf(SkinAction.Command(WhitelistAction.HASH_CLEAR_CLIPBOARD)),
                ),
            ),
        )
        assertEquals(
            listOf("voice_to_ai", "#clearSystemPasteboard"),
            sensitiveActionNames(action),
        )
        assertTrue(sensitiveActionNames(SkinAction.Text("x")).isEmpty())
    }
}
