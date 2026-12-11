// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.store

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test
import java.io.File

/**
 * P-05 守门（性能组）：快照缓存无源文件校验。
 * 现状：`SkinSnapshotFactory.peek()` 命中即直接返回缓存，不校验源文件
 * mtime/hash；`rebuild()` 用的 `sourceHash` 是登记表里的导入时 hash，
 * 不重算文件 hash。盘上文件被备份恢复／外部改写等外路改动时，快照永久
 * stale，直到下次导入／重启。修法（与 `SkinCatalog.load` 同口径）：
 * `peek()` 时对源文件做一次 stat（mtime + length），stat 变则失效重建；
 * 不做全文件 hash（热路径只读内存的承诺，stat 是唯一可接受的校验成本）。
 */
class SkinSnapshotSourceStatTest {

    private fun tempRoot(): File =
        File(System.getProperty("java.io.tmpdir"), "hime-factory-stat-${System.nanoTime()}").apply { mkdirs() }

    private fun resource(name: String): ByteArray =
        javaClass.classLoader!!.getResourceAsStream(name)!!.readBytes()

    @Test fun peekRebuildsWhenLayoutFileChanges() {
        val root = tempRoot()
        try {
            SkinSnapshotFactory.configure(root)
            val layout = SkinImporter.import(
                root, resource("layout-qwerty26.json"), "layout.json", "stat-skin",
            )
            assertNotNull(layout.snapshot)
            val first = SkinSnapshotFactory.peek("stat-skin")
            assertNotNull(first)
            // 未改动时命中同一实例。
            assertSame(first, SkinSnapshotFactory.peek("stat-skin"))
            // 外路改写源文件（只改长度，不改语义）：下一次 peek 即重建。
            val layoutFile = File(File(root, "skins/stat-skin"), "layout.json")
            layoutFile.appendText("\n")
            val second = SkinSnapshotFactory.peek("stat-skin")
            assertNotNull(second)
            assertNotSame(first, second)
            assertEquals(first!!.layout.keyCount, second!!.layout.keyCount)
        } finally {
            root.deleteRecursively()
        }
    }
}
