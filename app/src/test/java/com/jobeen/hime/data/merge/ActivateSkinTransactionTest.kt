// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 皮肤激活事务顺序：布局不可用（无快照/0 行）或登记激活失败时
 * 零副作用返回 false；两关都过才按序执行副作用。
 */
class ActivateSkinTransactionTest {

    @Test fun unusableLayout_noSideEffects() {
        val calls = mutableListOf<String>()
        val result = MergeWiring.activateSkinTransaction(
            hasUsableLayout = false,
            setActivated = { calls += "setActivated"; true },
        ) { calls += "sideEffects" }
        assertFalse(result)
        assertEquals(emptyList<String>(), calls)
    }

    @Test fun setActivatedFails_noSideEffects() {
        val calls = mutableListOf<String>()
        val result = MergeWiring.activateSkinTransaction(
            hasUsableLayout = true,
            setActivated = { calls += "setActivated"; false },
        ) { calls += "sideEffects" }
        assertFalse(result)
        assertEquals(listOf("setActivated"), calls)
    }

    @Test fun usableLayout_activatesThenSideEffects() {
        val calls = mutableListOf<String>()
        val result = MergeWiring.activateSkinTransaction(
            hasUsableLayout = true,
            setActivated = { calls += "setActivated"; true },
        ) { calls += "sideEffects" }
        assertTrue(result)
        assertEquals(listOf("setActivated", "sideEffects"), calls)
    }
}
