// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

/**
 * 多语言引擎路由（纯函数）：按字符类别把文本路由到对应引擎 ID，
 * 引擎实例由调用方懒加载，本表只存 ID 与语言映射。
 * 无文本/全空白返回默认引擎；总映射上限 32 项，避免无界增长。
 *
 * 路由为多数决：哪类字符占多判哪种语言（汉字多判 zh，假名多
 * 判 ja，韩文多判 ko，拉丁字母多判 en），不再因出现一个假名
 * 就整句判 ja。平局的固定优先顺序为 ko > ja > zh > en
 * （与历史刻画一致：韩文对平汉字仍判 ko，汉字对平拉丁仍判 zh）。
 * 注音/粤拼不在字符类别路由范围内：它们的输入仍是拉丁字母，
 * 无法也不应靠字符类别区分——zhuyin/jyutping 只是各有布局
 * 提示的方案目录（见 [MultilangSchemes]），route() 永不返回
 * 它们；这两项保留在注册表中只为布局提示与已安装方案的命名
 * 寻址，不代表 route 的可达目标。
 */
object MultilangEngine {

    const val DEFAULT_ENGINE = "pinyin"

    private val registry = linkedMapOf(
        "zh" to "pinyin",
        "en" to "latin",
        "ja" to "kana",
        "ko" to "hangul",
        "zhuyin" to "zhuyin",
        "jyutping" to "jyutping"
    )

    fun registered(): Map<String, String> = registry.toMap()

    fun register(lang: String, engine: String): Boolean {
        val l = lang.trim().lowercase()
        val e = engine.trim()
        if (l.isEmpty() || e.isEmpty() || registry.size >= 32) return false
        registry[l] = e
        return true
    }

    /** 按字符类别多数决路由到引擎 ID；平局按 ko > ja > zh > en 截断。 */
    fun route(text: String): String {
        if (text.isBlank()) return DEFAULT_ENGINE
        var cjk = 0; var latin = 0; var kana = 0; var hangul = 0
        for (ch in text) {
            when {
                ch in '\u3040'..'\u30FF' -> kana++
                ch in '\uAC00'..'\uD7AF' -> hangul++
                ch in '\u4E00'..'\u9FFF' -> cjk++
                ch.isLetter() -> latin++
            }
        }
        val max = maxOf(cjk, kana, hangul, latin)
        return when {
            max == 0 -> DEFAULT_ENGINE
            hangul == max -> registry.getValue("ko")
            kana == max -> registry.getValue("ja")
            cjk == max -> registry.getValue("zh")
            else -> registry.getValue("en")
        }
    }
}
