// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.compat

import android.content.Context
import android.content.ContextWrapper
import com.jobeen.hime.testsupport.runWithTempDir
import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * SK-N6 守门测试：自定义布局背景图 `.bg` 读侧保留（回退口径）。
 *
 * 决定书 SK-N6 附回退条件：装配侧无图片条目来源时退回保留现状
 * （读侧保留、写侧仍死），绝不因此删读侧。核实结论：
 * - LAYOUT_JSON 装配（CustomLayoutReader.parse）是纯 JSON 解析，
 *   `background` 只是裸串（无基目录定义、无字节）；
 * - F06 编辑器格式（LayoutModelJson）根本无背景字段；
 * - SkinImporter 对布局无图片处理；快照分支背景走 SkinImageStore
 *   资产 id，不走 `.bg` 文件。
 * 故本批零代码改动；本测试钉住保留的读侧契约（`.bg` 文件在，
 * KeyboardWindowView 读侧即能读到同一图）。
 *
 * 注意：测试直接放 `.bg` 文件，不经过 saveBackground——写侧仍死，
 * SK-D3（删 saveBackground）可另行决定，不受本测试牵连。
 */
class CustomLayoutBackgroundTest {

    /** filesDir 指临时目录的 Context（JVM 单测无 Robolectric）。 */
    private class TempDirContext(private val root: File) : ContextWrapper(null) {
        override fun getFilesDir(): File = root
    }

    private fun bgFile(root: File, id: String): File =
        File(File(root, "hime-layouts"), "$id.bg").apply { parentFile?.mkdirs() }

    @Test
    fun loadBackground_readsPlacedBgFile() {
        runWithTempDir { root ->
            val ctx: Context = TempDirContext(root)
            val bytes = byteArrayOf(1, 2, 3, 4, 5)
            bgFile(root, "my-layout").writeBytes(bytes)
            assertArrayEquals(bytes, CustomLayoutStore.loadBackground(ctx, "my-layout"))
        }
    }

    @Test
    fun loadBackground_missingFile_returnsNull() {
        runWithTempDir { root ->
            val ctx: Context = TempDirContext(root)
            assertNull(CustomLayoutStore.loadBackground(ctx, "no-such-layout"))
        }
    }

    @Test
    fun loadBackground_oversizeFile_returnsNull() {
        runWithTempDir { root ->
            val ctx: Context = TempDirContext(root)
            bgFile(root, "big").writeBytes(ByteArray(1024 * 1024 + 1))
            assertNull(CustomLayoutStore.loadBackground(ctx, "big"))
        }
    }

    @Test
    fun loadBackground_invalidId_returnsNull() {
        runWithTempDir { root ->
            val ctx: Context = TempDirContext(root)
            bgFile(root, "bad/id").writeBytes(byteArrayOf(1))
            assertNull(CustomLayoutStore.loadBackground(ctx, "bad/id"))
        }
    }

    @Test
    fun delete_removesBgFile() {
        runWithTempDir { root ->
            val ctx: Context = TempDirContext(root)
            bgFile(root, "gone").writeBytes(byteArrayOf(9))
            File(File(root, "hime-layouts"), "gone.json")
                .apply { parentFile?.mkdirs() }.writeText("{}")
            assertTrue(CustomLayoutStore.delete(ctx, "gone"))
            assertFalse(bgFile(root, "gone").exists())
            assertNull(CustomLayoutStore.loadBackground(ctx, "gone"))
        }
    }

    @Test
    fun layoutJson_backgroundIsNameOnly_noBytePayload() {
        // 回退前提的证据钉：布局 JSON 的 background 只是名，
        // 解析产物不带任何图片字节——装配侧无写盘来源。
        val tree = kotlinx.serialization.json.Json.parseToJsonElement(
            """{"name":"L","background":"bg.png","rows":[{"keys":[{"label":"a"}]}]}""",
        ) as kotlinx.serialization.json.JsonObject
        val layout = CustomLayoutReader.parse(tree, "l1")!!
        assertTrue(layout.style.backgroundPath == "bg.png")
    }
}
