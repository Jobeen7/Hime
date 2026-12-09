// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.scheme

/**
 * 快照噪音过滤（远端与本地同一过滤器）：
 *
 * - 黑名单目录：构建/文档/测试/同步/截图等非方案内容；
 * - 黑名单文件：图片、压缩包、Markdown、许可证、shell 脚本、userdb；
 *   脚本指 shell 类脚本，lua 属方案代码，不排除；
 * - 隐藏路径（任一段以 . 开头）一律排除；
 * - `others/` 下只留 *.yaml；
 * - 应用自有文件（default.custom.yaml、清单/历史、暂存、备份）永远排除。
 *
 * 每方案 `exclude` 在全局规则后生效：`*` 单层、`**` 跨层、无 `/` 按 basename。
 */
object SchemeFilter {

    private val blockedDirs = setOf(
        "build", "sync", "docs", "doc", "md", "readmeimg", "images", "img",
        "screenshots", "program", "scripts", "tools", "test", "tests", "recipes",
    )

    private val blockedExtensions = setOf(
        "png", "jpg", "jpeg", "gif", "webp", "bmp", "ico",
        "zip", "tar", "gz", "7z", "rar",
        "md", "sh", "bat", "ps1",
    )

    fun keep(path: String): Boolean = keep(path, emptyList())

    fun keep(path: String, exclude: List<String>): Boolean {
        val segments = path.split('/')
        if (segments.any { it.startsWith(".") }) return false
        if (segments.dropLast(1).any { it in blockedDirs }) return false
        val name = segments.last()
        if (name == "default.custom.yaml") return false
        if (name == "LICENSE") return false
        if (name.endsWith(".userdb")) return false
        val ext = name.substringAfterLast('.', "").lowercase()
        if (ext in blockedExtensions) return false
        if (segments.first() == "others" && !name.endsWith(".yaml")) return false
        if (exclude.any { globMatches(it, path) }) return false
        return true
    }

    /** glob 匹配：`*` 不跨 `/`，`**` 跨层，`?` 单字符；无 `/` 时按 basename。 */
    fun globMatches(glob: String, path: String): Boolean {
        val target = if ('/' !in glob) path.substringAfterLast('/') else path
        return globToRegex(glob).matches(target)
    }

    fun globToRegex(glob: String): Regex {
        val sb = StringBuilder("^")
        var i = 0
        while (i < glob.length) {
            when {
                glob.startsWith("**", i) -> {
                    sb.append(".*")
                    i += 2
                }
                glob[i] == '*' -> {
                    sb.append("[^/]*")
                    i++
                }
                glob[i] == '?' -> {
                    sb.append("[^/]")
                    i++
                }
                else -> {
                    sb.append(Regex.escape(glob[i].toString()))
                    i++
                }
            }
        }
        sb.append('$')
        return Regex(sb.toString())
    }
}
