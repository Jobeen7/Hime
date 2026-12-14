// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.image

import android.content.Context
import android.util.AtomicFile
import com.jobeen.hime.data.App
import java.io.File
import java.util.zip.ZipInputStream

/**
 * 风景主题包整套（7 套 × 每套 15 页）：底图 + 逐键键帽图 + 工具栏条
 * + 工具栏图标，共 256 张 PNG 随包（assets/skin/scenery/materials.zip
 * + materials_manifest.txt 清单），首次取图时懒安装到皮肤库
 * assets/ 下，只补缺失、不覆盖用户改动（与来源仓安装口径一致：
 * 单文件 ≤4 MiB、总量 ≤48 MiB、路径穿越拒绝、原子写、标记文件）。
 *
 * 15 页口径（来源仓测试坐实）：根页 + _9/_14/_18/_num/_en/_symbols/
 * _symbols_cn/_symbols_math/_symbols_more/_themes/_layouts/_7_1/_7_2/
 * _hub，页 id = custom_scenic_<slug><后缀>，共 105 页。页的布局几何
 * 由 Hime 自有布局承担，素材经 [materialAssetId] 以
 * scenery/<素材目录>/<名>.png 供给 SkinImageStore（皮肤库目录优先）。
 * 素材文件内容与来源仓逐字节一致，仅目录/图标文件名前缀脱敏改名。
 */
object SceneryPack {

    data class Family(val slug: String, val materialDir: String, val displayName: String)

    val FAMILIES: List<Family> = listOf(
        Family("black_gold", "black-gold", "墨金流纹"),
        Family("ink_lotus", "ink-lotus", "水墨荷烟"),
        Family("moon_sea", "moon-sea", "月海星澜"),
        Family("cherry_creek", "cherry-creek", "樱溪春影"),
        Family("koi_pond", "koi-pond", "碧池锦鲤"),
        Family("spring_steed", "spring-steed", "春野白驹"),
        Family("crimson_wall", "crimson-wall", "赤焰长城"),
    )

    /** 每套 15 页后缀（顺序与来源仓一致）。 */
    val PAGE_SUFFIXES: List<String> = listOf(
        "", "_9", "_14", "_18", "_num", "_en", "_symbols", "_symbols_cn",
        "_symbols_math", "_symbols_more", "_themes", "_layouts", "_7_1", "_7_2", "_hub",
    )

    /** 每套 35 张素材名：26 字母键帽 + 底图/工具栏条/空格/退格/回车/换档/模式/逗号/句号。 */
    val FAMILY_MATERIALS: List<String> =
        ('a'..'z').map { "$it.png" } + listOf(
            "background.png", "toolbar.png", "space.png", "delete.png",
            "enter.png", "shift.png", "mode.png", "comma.png", "period.png",
        )

    /** 共享工具栏/功能图标 11 张。 */
    val SHARED_ICONS: List<String> = listOf(
        "enter_w.png", "pink_delete.png", "pink_shift.png",
        "tb_clipboard.png", "tb_emoji.png", "tb_float.png", "tb_hide.png",
        "tb_lang.png", "tb_layout.png", "tb_menu.png", "tb_theme.png",
    )

    const val ASSET_ZIP = "skin/scenery/materials.zip"
    const val ASSET_MANIFEST = "skin/scenery/materials_manifest.txt"
    private const val MARKER = "scenery/.installed-v1"
    private const val MAX_FILE_BYTES = 4L * 1024 * 1024
    private const val MAX_TOTAL_BYTES = 48L * 1024 * 1024

    fun pageIds(family: Family): List<String> =
        PAGE_SUFFIXES.map { "custom_scenic_${family.slug}$it" }

    fun allPageIds(): List<String> = FAMILIES.flatMap { pageIds(it) }

    fun familyBySlug(slug: String): Family? = FAMILIES.find { it.slug == slug }

    /** 素材的 SkinImageStore 资产 id（安装后落皮肤库 assets/ 下同路径）。 */
    fun materialAssetId(family: Family, materialName: String): String =
        "scenery/${family.materialDir}/$materialName"

    fun sharedIconAssetId(iconName: String): String = "scenery/icons/$iconName"

    /** 清单应有全集（7×35 + 11 = 256），与随包 manifest 逐项核对。 */
    fun expectedMaterialPaths(): Set<String> =
        (FAMILIES.flatMap { family ->
            FAMILY_MATERIALS.map { "scenery/${family.materialDir}/$it" }
        } + SHARED_ICONS.map { "scenery/icons/$it" }).toSet()

    /**
     * 懒安装：标记在且素材齐全直接返回 false；否则解包只补缺失
     * （用户改过的图保留），清单外条目/超限/穿越一律拒绝。
     * 只在后台解码线程调用（SkinImageStore 供给链），不在热路径。
     */
    @Synchronized
    fun installIfNeeded(context: Context): Boolean {
        val library = runCatching { App.skinLibraryDir }.getOrNull() ?: return false
        val root = File(library, "assets").canonicalFile
        val names = context.assets.open(ASSET_MANIFEST).bufferedReader()
            .use { it.readLines().filter(String::isNotBlank).toSet() }
        require(names == expectedMaterialPaths()) { "风景素材清单与登记不一致" }
        fun file(name: String): File = File(root, name).canonicalFile.also {
            require(it.path.startsWith(root.path + File.separator)) { "风景素材路径无效" }
        }
        val marker = File(root, MARKER)
        if (marker.isFile && names.all { file(it).isFile }) return false
        val seen = mutableSetOf<String>()
        var installed = false
        var total = 0L
        context.assets.open(ASSET_ZIP).use { input ->
            ZipInputStream(input.buffered()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    require(!entry.isDirectory && entry.name in names && seen.add(entry.name)) {
                        "风景素材条目无效"
                    }
                    val target = file(entry.name)
                    if (!target.isFile) {
                        check(target.parentFile?.isDirectory == true || target.parentFile?.mkdirs() == true) {
                            "无法创建风景素材目录"
                        }
                        val atomic = AtomicFile(target)
                        val output = atomic.startWrite()
                        try {
                            val bytes = zip.copyTo(output)
                            total += bytes
                            require(bytes <= MAX_FILE_BYTES && total <= MAX_TOTAL_BYTES) {
                                "风景素材超出大小限制"
                            }
                            atomic.finishWrite(output)
                            installed = true
                        } catch (error: Exception) {
                            atomic.failWrite(output)
                            throw error
                        }
                    }
                    zip.closeEntry()
                }
            }
        }
        check(seen == names && names.all { file(it).isFile }) { "风景素材不完整" }
        marker.parentFile?.mkdirs()
        val atomic = AtomicFile(marker)
        val output = atomic.startWrite()
        try {
            output.write("1\n".toByteArray())
            atomic.finishWrite(output)
        } catch (error: Exception) {
            atomic.failWrite(output)
            throw error
        }
        return installed
    }
}
