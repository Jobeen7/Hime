package com.jobeen.hime.skin.frontend

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class FrontendLayoutTest {
    private val doc = """
        {"type":"hime.keyboard-layout",
         "keys":{"qwerty.q":{"ref":"rime.q","keyType":"LETTER",
           "swipe":{"up":{"ref":"rime.Q"}}}},
         "layouts":{"default":{"sections":[{"type":"rows","rows":[[{"ref":"qwerty.q"}]]}]},
                    "numpad":{"sections":[{"type":"grid","columns":1,"rows":1,
                      "keys":[{"column":0,"row":0,"ref":"rime.KP_1"}]}]}}}
    """.trimIndent()

    @Test fun parsesAndResolvesRefChain() {
        val d = LayoutDocument.parse(doc)
        assertNotNull(d)
        val key = d!!.resolveKey(org.json.JSONObject("""{"ref":"qwerty.q","weight":2}"""))
        assertEquals("rime.q", key.optString("ref"))
        assertEquals(2, key.optInt("weight"))
        assertEquals("default", d.selectLayout(null, null))
        assertEquals("numpad", d.selectLayout("numpad", null))
    }

    @Test fun rejectsForeignType() {
        assertNull(LayoutDocument.parse("""{"type":"other","layouts":{}}"""))
    }

    @Test fun popupProfileParses() {
        val p = PopupProfile.parse(
            """{"type":"hime.popup-profile","schemas":{"default":{"q":{"normal":["1","q"],"shifted":["1","Q"]}}}}""",
        )
        assertEquals(listOf("1", "Q"), p!!.popupFor("q", shifted = true))
    }

    @Test fun themeColorsParseAlphaFirst() {
        assertEquals(0x80FF0000.toInt(), ThemeOverrides.parseColor("#80FF0000"))
    }
}
