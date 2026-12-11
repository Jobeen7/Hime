// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.engine.rime.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * G4-M1：open 失败 peer=0 时 getter 必须降级为 null/空表，
 * 不得把空指针喂给 native（JVM 单测无 native 库：若守卫失效
 * 调到 external，这里会以 UnsatisfiedLinkError 红）。
 */
class RimeConfigPeerGuardTest {

    @Test
    fun `zero peer getters return null and empty without native call`() {
        val config = RimeConfig(0L)
        assertNull(config.getInt("key"))
        assertNull(config.getString("key"))
        assertNull(config.getBool("key"))
        assertEquals(
            emptyList<String>(),
            config.getList("key") { path -> getString(path) },
        )
    }

    @Test
    fun `zero peer close is idempotent without native call`() {
        val config = RimeConfig(0L)
        config.close()
        config.close()
        assertNull(config.getString("key"))
    }
}
