// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.ui.theme

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * 皮肤页闪退回归（v0.0.1.4，Lee 2026-12-07 02:16 点“键盘皮肤”闪退）：
 * Compose painterResource 只认矢量 drawable 与光栅图（PNG/JPG/WEBP），
 * mipmap 图标在 API 26+ 解析为 adaptive-icon XML，传进去必抛
 * IllegalArgumentException（Only VectorDrawables and rasterized asset
 * types are supported）。本测试只用主机 JVM 读源码树与资源文件，
 * 不触 Android 运行时；断言全仓每个 painterResource 入参都是可证明
 * 支持的类型（静态 R.drawable/R.mipmap 须落到矢量 XML 或光栅文件；
 * 动态取值的入参一律不通过）。
 */
class LauncherIconPainterTest {

    /** 源码树根（Gradle 工作目录两种可能，与知识库资产测试同口径）。 */
    private fun moduleRoot(): File {
        val candidates = listOf(File("app/src/main"), File("src/main"))
        return candidates.firstOrNull {
            File(it, "java/com/jobeen/hime/ui/screen/BuiltinThemeScreen.kt").isFile
        } ?: throw AssertionError("module src/main missing (tried $candidates)")
    }

    /** 取 painterResource( 左括号起配对闭括号内的入参原文；返回入参＋行号。 */
    private fun painterArgs(source: String): List<Pair<String, Int>> {
        val out = mutableListOf<Pair<String, Int>>()
        var searchFrom = 0
        while (true) {
            val call = source.indexOf("painterResource(", searchFrom)
            if (call < 0) break
            val line = source.substring(0, call).count { it == '\n' } + 1
            var depth = 0
            var i = call + "painterResource".length
            var end = -1
            while (i < source.length) {
                when (source[i]) {
                    '(' -> depth++
                    ')' -> {
                        depth--
                        if (depth == 0) {
                            end = i
                            break
                        }
                    }
                }
                i++
            }
            check(end > 0) { "unbalanced painterResource( at line $line" }
            out += source.substring(call + "painterResource(".length, end) to line
            searchFrom = end + 1
        }
        return out
    }

    /** 静态资源引用的落地文件：R.drawable.X / R.mipmap.X → res/<限定符>/X.<后缀>。 */
    private fun resourceFiles(root: File, kind: String, name: String): List<File> {
        val resDir = File(root, "res")
        return resDir.walkTopDown()
            .filter { it.isFile && (it.parentFile?.name ?: "").startsWith(kind) && it.nameWithoutExtension == name }
            .toList()
    }

    /** XML 资源根标签（去声明行后第一个标签名）。 */
    private fun xmlRootTag(file: File): String {
        val text = file.readText(Charsets.UTF_8)
        val match = Regex("<([A-Za-z][\\w.-]*)").find(text.substringAfter("?>", text))
            ?: return ""
        return match.groupValues[1]
    }

    @Test
    fun painterResourceArgsAreSupportedTypes() {        val root = moduleRoot()
        val javaDir = File(root, "java")
        val violations = mutableListOf<String>()
        javaDir.walkTopDown().filter { it.isFile && it.extension == "kt" }.forEach { file ->
            val source = file.readText(Charsets.UTF_8)
            val rel = file.relativeTo(root).path
            for ((arg, line) in painterArgs(source)) {
                val argSingle = arg.replace("\n", " ").trim()
                if ("mipmap" in arg ||
                    ("iconRes" in arg && "KeyboardMenuEntries.iconRes" !in arg)
                ) {
                    violations += "$rel:$line: dynamic mipmap lookup reaches painterResource " +
                        "(adaptive-icon XML on API 26+): $argSingle"
                    continue
                }
                // KeyboardMenuEntries.iconRes 的全部返回值在此逐个验矢量，
                // 不凭函数名放行。
                val argSource = if ("KeyboardMenuEntries.iconRes" in arg) {
                    File(
                        root,
                        "java/com/jobeen/hime/input/panel/menu/KeyboardMenuEntries.kt",
                    ).readText(Charsets.UTF_8)
                } else {
                    arg
                }
                val refs = Regex("R\\.(drawable|mipmap)\\.([A-Za-z0-9_]+)")
                    .findAll(argSource).map { it.groupValues[1] to it.groupValues[2] }.toList()
                if (refs.isEmpty()) {
                    violations += "$rel:$line: unresolvable painterResource arg " +
                        "(cannot prove VectorDrawable/raster): $argSingle"
                    continue
                }
                for ((kind, name) in refs) {
                    val files = resourceFiles(root, kind, name)
                    if (files.isEmpty()) {
                        violations += "$rel:$line: resource $kind/$name has no file"
                        continue
                    }
                    for (f in files) {
                        when (f.extension.lowercase()) {
                            "png", "jpg", "jpeg", "webp" -> Unit // 光栅，支持
                            "xml" -> {
                                val tag = xmlRootTag(f)
                                if (tag != "vector") {
                                    violations += "$rel:$line: $kind/$name is <$tag> XML " +
                                        "(${f.relativeTo(root).path}), painterResource rejects it"
                                }
                            }
                            else -> violations += "$rel:$line: $kind/$name has unsupported " +
                                "extension .${f.extension}"
                        }
                    }
                }
            }
        }
        if (violations.isNotEmpty()) {
            fail("painterResource got unsupported drawable types:\n" + violations.joinToString("\n"))
        }
    }

    /**
     * G3-P3-3：手写光栅化（setBounds＋Canvas.draw）须改走 androidx core-ktx
     * 官方 Drawable.toBitmap()（app 模块已直接依赖 core-ktx，
     * app/build.gradle.kts:368）。加载路径不变，painter 类型仍是 BitmapPainter。
     */
    @Test
    fun rasterizesViaOfficialDrawableToBitmap() {
        val root = moduleRoot()
        val file = File(root, "java/com/jobeen/hime/ui/theme/LauncherIconPainter.kt")
        assertTrue("找不到 LauncherIconPainter.kt", file.isFile)
        val source = file.readText(Charsets.UTF_8)
        assertTrue("须用 core-ktx 官方 Drawable.toBitmap()", source.contains("toBitmap("))
        assertTrue(
            "须 import core-ktx 的 toBitmap 扩展",
            source.contains("androidx.core.graphics.drawable.toBitmap"),
        )
        assertFalse("手写 setBounds＋Canvas.draw 须删", source.contains("setBounds"))
    }
}
