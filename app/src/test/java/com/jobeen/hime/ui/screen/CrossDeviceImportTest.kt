// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.ui.screen

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** G11：跨端导入纯决策 + wire schemaID 口径。 */
class CrossDeviceImportTest {

    private fun resource(name: String): String =
        javaClass.classLoader!!.getResourceAsStream(name)!!
            .bufferedReader(Charsets.UTF_8).readText()

    @Test fun decide_wireLayout_isCrossDevice() {
        val decision = CrossDeviceImport.decide(resource("cross-device-layout-phone9.json"))
        assertTrue(decision is CrossDeviceImport.Decision.CrossDevice)
        val layout = (decision as CrossDeviceImport.Decision.CrossDevice).layout
        assertEquals("phone9", layout.id)
        assertEquals("9 键", layout.name)
    }

    @Test fun decide_appearance_isMismatch() {
        val decision = CrossDeviceImport.decide(resource("appearance-paper.json"))
        assertEquals(CrossDeviceImport.Decision.AppearanceMismatch, decision)
    }

    @Test fun decide_yamlText_isLegacy() {
        val decision = CrossDeviceImport.decide(
            "layouts:\n  layout-abc:\n    name: 测试\n",
        )
        assertEquals(CrossDeviceImport.Decision.Legacy, decision)
    }

    @Test fun decide_garbage_isLegacy() {
        assertEquals(
            CrossDeviceImport.Decision.Legacy,
            CrossDeviceImport.decide("not json at all"),
        )
        assertEquals(
            CrossDeviceImport.Decision.Legacy,
            CrossDeviceImport.decide(""),
        )
    }

    @Test fun wireSchemaIdForScheme_builtinExternalPassthrough() {
        // 内置：万象取 builtinSchemaId；外置：雾凇取 externalSchemaId。
        assertEquals("wanxiang_lite", CrossDeviceImport.wireSchemaIdForScheme("wanxiang"))
        assertEquals("rime-ice", CrossDeviceImport.wireSchemaIdForScheme("wusong"))
        assertEquals("xiaohe", CrossDeviceImport.wireSchemaIdForScheme("xiaohe"))
        // 不在预设目录里的方案 id 原样直通，不编造。
        assertEquals(
            "some-custom-scheme",
            CrossDeviceImport.wireSchemaIdForScheme("some-custom-scheme"),
        )
    }
}
