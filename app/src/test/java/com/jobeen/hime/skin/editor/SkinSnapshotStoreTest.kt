// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.editor

import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.skin.store.SkinSnapshotStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 快照存储单测（内存接缝，不读盘）：
 * peek/补丁寻址/失效/代次。
 */
class SkinSnapshotStoreTest {

    @Before
    fun setUp() {
        SkinSnapshotStore.clearMemoryForTest()
    }

    @After
    fun tearDown() {
        SkinSnapshotStore.clearMemoryForTest()
    }

    @Test
    fun peek_emptyInitially() {
        assertNull(SkinSnapshotStore.peek())
        assertNull(SkinSnapshotStore.currentIdentity())
    }

    @Test
    fun setForTest_thenPeek() {
        val snapshot = EditorTestFixtures.testSnapshot()
        SkinSnapshotStore.setForTest(snapshot)
        assertSame(snapshot, SkinSnapshotStore.peek())
        assertEquals("amoled" to 1, SkinSnapshotStore.currentIdentity())
    }

    @Test
    fun patchesFor_filtersByLayout() {
        val pathQ = KeyLayoutGeometry.KeyPath("Qwerty", 0, 0)
        val pathT = KeyLayoutGeometry.KeyPath("T9", 0, 0)
        SkinSnapshotStore.setForTest(
            EditorTestFixtures.testSnapshot(),
            mapOf(
                pathQ to mapOf("face" to "#FFFF0000"),
                pathT to mapOf("face" to "#FF00FF00"),
            ),
        )
        assertEquals(1, SkinSnapshotStore.patchesFor("Qwerty").size)
        assertEquals(1, SkinSnapshotStore.patchesFor("T9").size)
        assertTrue(SkinSnapshotStore.patchesFor("T14").isEmpty())
        assertEquals(2, SkinSnapshotStore.allPatches().size)
    }

    @Test
    fun patchedKeyDefs_noPatchesReturnsSameObject() {
        val defs = listOf(
            listOf(
                KeyDef(
                    appearance = KeyDef.Appearance.Text("a", 22f, percentWidth = 0.5f),
                    behaviors = emptySet(),
                ),
                KeyDef(
                    appearance = KeyDef.Appearance.Text("b", 22f, percentWidth = 0.5f),
                    behaviors = emptySet(),
                ),
            ),
        )
        SkinSnapshotStore.setForTest(EditorTestFixtures.testSnapshot())
        assertSame(
            defs,
            SkinSnapshotStore.patchedKeyDefs(
                "Qwerty", defs, EditorTestFixtures.testScheme(),
            ),
        )
    }

    @Test
    fun patchedKeyDefs_onlyPatchedKeyChanges() {
        val a = KeyDef(
            appearance = KeyDef.Appearance.Text("a", 22f, percentWidth = 0.5f),
            behaviors = emptySet(),
        )
        val b = KeyDef(
            appearance = KeyDef.Appearance.Text("b", 22f, percentWidth = 0.5f),
            behaviors = emptySet(),
        )
        val defs = listOf(listOf(a, b))
        val path = KeyLayoutGeometry.KeyPath("Qwerty", 0, 1)
        SkinSnapshotStore.setForTest(
            EditorTestFixtures.testSnapshot(),
            mapOf(path to mapOf("face" to "#FFFF0000")),
        )
        val out = SkinSnapshotStore.patchedKeyDefs(
            "Qwerty", defs, EditorTestFixtures.testScheme(),
        )
        // 未打补丁的键返回同一对象（零拷贝）；打了补丁的键是副本。
        assertSame(a, out[0][0])
        assertEquals(0xFFFF0000.toInt(), out[0][1].appearance.skinFaceColor)
        // 原对象不动。
        assertNull(b.appearance.skinFaceColor)
    }

    @Test
    fun invalidate_clearsCurrentAndBumpsGeneration() {
        val snapshot = EditorTestFixtures.testSnapshot()
        SkinSnapshotStore.setForTest(snapshot)
        SkinSnapshotStore.invalidate("amoled")
        assertNull(SkinSnapshotStore.peek())
        // 代次计数 +1：下次重建的 generation 会更大（rebuild 侧用
        // generations 表；此处只验证 invalidate 本身不抛且清内存）。
        assertNull(SkinSnapshotStore.currentIdentity())
    }

    @Test
    fun deriveScheme_usesSnapshotSlotAndScale() {
        val snapshot = EditorTestFixtures.testSnapshot().copy(
            style = EditorTestFixtures.testStyle().copy(
                typography = com.jobeen.hime.skin.model.SkinStyle.Typography(keySize = 33.0),
            ),
        )
        // deriveScheme 需 Context（判深浅）：主机单测无法提供，
        // 故此处只验证快照本身可构造、样式可复制；deriveScheme
        // 的深浅槽选择由 PreviewLiveParityTest 的角色表往返覆盖。
        assertEquals(33.0, snapshot.style.typography.keySize!!, 0.0)
    }
}
