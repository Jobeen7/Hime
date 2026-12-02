// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.input.neural

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/** 长句重排上下文桥单测：上文截尾、状态记录、清空口径。 */
class NeuralRerankContextTest {

    @Before fun reset() {
        NeuralRerankContext.resetForTest()
    }

    @Test fun pushEditorText_keepsLast64Chars() {
        NeuralRerankContext.pushEditorText("x".repeat(100))
        assertEquals(64, NeuralRerankContext.editorText().length)
        assertEquals("x".repeat(64), NeuralRerankContext.editorText())
        NeuralRerankContext.pushEditorText("上文")
        assertEquals("上文", NeuralRerankContext.editorText())
    }

    @Test fun set_storesInputAndContextWithoutStatus() {
        NeuralRerankContext.set("nihao", "你好世界")
        assertEquals("nihao", NeuralRerankContext.lastInput())
        assertEquals("你好世界", NeuralRerankContext.lastContext())
        assertNull(NeuralRerankContext.recentStatus())
    }

    @Test fun recordStatus_onlyKeepsLatest() {
        assertNull(NeuralRerankContext.recentStatus())
        NeuralRerankContext.recordStatus("skip=l0<need(3)")
        assertEquals("skip=l0<need(3)", NeuralRerankContext.recentStatus())
        NeuralRerankContext.recordStatus("moved=1 from=2")
        assertEquals("moved=1 from=2", NeuralRerankContext.recentStatus())
    }

    @Test fun clear_dropsContextButKeepsStatus() {
        NeuralRerankContext.set("nihao", "你好世界")
        NeuralRerankContext.pushEditorText("你好世界")
        NeuralRerankContext.recordStatus("moved=1 from=2")
        NeuralRerankContext.clear()
        assertEquals("", NeuralRerankContext.editorText())
        assertEquals("", NeuralRerankContext.lastInput())
        assertEquals("", NeuralRerankContext.lastContext())
        assertEquals("moved=1 from=2", NeuralRerankContext.recentStatus())
    }
}
