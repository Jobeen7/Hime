package com.jobeen.hime.base.deeplink

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** WO52 4.2：deep link 路由逐项单测（17 别名＋2 特例＋回落 38 入口＋解析口径）。 */
class DeepLinkRouterTest {

    private fun resolve(uri: String) =
        DeepLinkRouter.resolve(DeepLinkRouter.ACTION_VIEW, uri)

    private fun pageOf(uri: String): String? = resolve(uri)?.pageKey

    // ---- 解析口径 ----

    @Test
    fun `non view action is discarded`() {
        assertNull(DeepLinkRouter.resolve("android.intent.action.SEND", "hime://com.jobeen.hime/rime"))
        assertNull(DeepLinkRouter.resolve(null, "hime://com.jobeen.hime/rime"))
    }

    @Test
    fun `empty data string is discarded`() {
        assertNull(DeepLinkRouter.resolve(DeepLinkRouter.ACTION_VIEW, null))
        assertNull(DeepLinkRouter.resolve(DeepLinkRouter.ACTION_VIEW, ""))
    }

    @Test
    fun `wrong scheme or host is discarded`() {
        assertNull(pageOf("other://com.jobeen.hime/rime"))
        assertNull(pageOf("hime://other.host/rime"))
        assertNull(pageOf("not-a-uri"))
    }

    @Test
    fun `scheme is case-insensitive`() {
        assertEquals("rime", pageOf("HIME://com.jobeen.hime/rime"))
        assertEquals("rime", pageOf("hime://com.jobeen.hime/rime"))
    }

    @Test
    fun `trailing slash is stripped`() {
        assertEquals("rime", pageOf("hime://com.jobeen.hime/rime/"))
        assertEquals("rime", pageOf("hime://com.jobeen.hime/rime///"))
    }

    @Test
    fun `empty path is discarded`() {
        assertNull(pageOf("hime://com.jobeen.hime"))
        assertNull(pageOf("hime://com.jobeen.hime/"))
    }

    @Test
    fun `query values are decoded and unknown keys are dropped`() {
        val target = resolve("hime://com.jobeen.hime/phrase?id=42&name=a+b&x=%26")!!
        assertEquals("42", target.params["id"])
        // 白名单（P2-13）：只透传 action/id，未知键丢弃。
        assertNull(target.params["name"])
        assertNull(target.params["x"])
        // 值先解码再过白名单：%32 解成 2 后 id 仍是数字，透传。
        val target2 = resolve("hime://com.jobeen.hime/phrase?id=4%32")!!
        assertEquals("42", target2.params["id"])
        // 中文 %XX 值在未知键上：键丢弃，不进 params。
        val target3 = resolve(
            "hime://com.jobeen.hime/phrase?title=%E4%B8%AD%E6%96%87%20a",
        )!!
        assertEquals(emptyMap<String, String>(), target3.params)
    }

    @Test
    fun `non-whitelisted keys are dropped`() {
        // 白名单（P2-13）：my+key 不是 action/id，丢弃；%20 解出的
        // 空格键同样不在白名单内。
        val target = resolve("hime://com.jobeen.hime/phrase?my+key=v")!!
        assertEquals(emptyMap<String, String>(), target.params)
        val target2 = resolve("hime://com.jobeen.hime/phrase?my%20key=v")!!
        assertEquals(emptyMap<String, String>(), target2.params)
        // 值里的 + 仍是字面加号（N9 口径）："1+2" 不是数字，id 丢弃。
        val target3 = resolve("hime://com.jobeen.hime/phrase?id=1+2")!!
        assertEquals(emptyMap<String, String>(), target3.params)
    }

    @Test
    fun `empty query gives empty params`() {
        assertEquals(emptyMap<String, String>(), resolve("hime://com.jobeen.hime/rime")!!.params)
    }

    @Test
    fun `key without value gives empty value`() {
        // 白名单（P2-13）：flag 不是 action/id，丢弃。
        assertEquals(emptyMap<String, String>(), resolve("hime://com.jobeen.hime/rime?flag")!!.params)
    }

    // ---- 2 特例 ----

    @Test
    fun `keyboard settings with numeric symbols goes to keyboard page`() {
        assertEquals(
            "keyboard",
            pageOf("hime://com.jobeen.hime/keyboardSettings?action=numericSymbols"),
        )
        assertEquals(
            "keyboard",
            pageOf("hime://com.jobeen.hime/keyboardSettings?action=t9Symbols"),
        )
    }

    @Test
    fun `clipboard with phrase action goes to phrase page`() {
        assertEquals(
            "phrase",
            pageOf("hime://com.jobeen.hime/clipboard?action=phrase"),
        )
    }

    @Test
    fun `clipboard without phrase action stays on clipboard page`() {
        assertEquals("clipboard", pageOf("hime://com.jobeen.hime/clipboard"))
        assertEquals(
            "clipboard",
            pageOf("hime://com.jobeen.hime/clipboard?action=clipboard&id=7"),
        )
    }

    @Test
    fun `clipboard id param is passed through for the entry landing`() {
        val target = resolve("hime://com.jobeen.hime/clipboard?id=7")
        assertEquals("clipboard", target?.pageKey)
        assertEquals("7", target?.params?.get("id"))
    }

    // ---- 15 别名 ----

    @Test
    fun `aliases map to pages`() {
        val expected = mapOf(
            "inputSchema" to "schema",
            "finder" to "files",
            "keyboardSettings" to "keyboard",
            "inputBehavior" to "input_behavior",
            // fonts 落键盘字体直达键，不落 appearance 的 app 分类。
            "fonts" to "fonts",
            "keyboardSkins" to "skin",
            "toolbar" to "toolbar",
            "phrase" to "phrase",
            "clipboard" to "clipboard",
            "rime" to "rime",
            "backup" to "backup",
            "remoteStorage" to "userdict",
        )
        assertEquals(12, expected.size)
        for ((alias, page) in expected) {
            assertEquals(
                "alias $alias",
                page,
                pageOf("hime://com.jobeen.hime/$alias"),
            )
        }
        // 第 15 项 typingPractice 已定不做：不导航。
        assertNull(pageOf("hime://com.jobeen.hime/typingPractice"))
    }

    // ---- 回落 ----

    @Test
    fun `input and feedback links preserve the selected settings category`() {
        assertEquals("input_behavior", pageOf("hime://com.jobeen.hime/inputBehavior"))
        assertEquals("input_behavior", pageOf("hime://com.jobeen.hime/input_behavior"))
        assertEquals("sound_haptics", pageOf("hime://com.jobeen.hime/sound_haptics"))
    }

    @Test
    fun `fallback bx0 ids map to pages`() {
        val expected = mapOf(
            "skins" to "skin",
            "keyboardMenu" to "keyboardMenu",
            "files" to "files",
            "ai" to "ai",
        )
        for ((id, page) in expected) {
            assertEquals("fallback $id", page, pageOf("hime://com.jobeen.hime/$id"))
        }
    }

    @Test
    fun `catalog keys route directly`() {
        val keys = listOf(
            "schema", "scheme_update", "rime", "candidates", "skin",
            "keyboard", "input_behavior", "sound_haptics", "keyboardMenu", "toolbar",
            "appearance", "clipboard", "phrase",
            "ai", "voice", "voice_ai", "stats", "userdict", "backup", "files",
            "about", "assistant",
            "kb_screenshot", "layout_editor",
            // 父页分段键（P2-1）：路由值即自身，MainActivity 交 rowClicks
            // 的同一别名回调进父页分段。
            "language_learning", "smart_prediction", "contacts",
            "dict_manage", "poetry", "js_toolbar_plugins", "clipboard_sync",
            "neural_rerank", "external_dir",
        )
        assertEquals(33, keys.size)
        for (key in keys) {
            assertEquals(key, pageOf("hime://com.jobeen.hime/$key"))
        }
    }

    @Test
    fun `nine section keys resolve to themselves`() {
        // P2-1：分段键此前 resolve() 返回 null（死链），现逐个
        // 可达；落点与内跳一致由 rowClicks 同一回调保证（见 MainScreen）。
        val keys = listOf(
            "clipboard_sync", "contacts", "dict_manage",
            "external_dir", "js_toolbar_plugins",
            "language_learning", "neural_rerank", "poetry", "smart_prediction",
        )
        assertEquals(9, keys.size)
        for (key in keys) {
            assertEquals(key, pageOf("hime://com.jobeen.hime/$key"))
        }
    }

    @Test
    fun `dead router keys do not navigate`() {
        // scripts／skin_editor 在目录页与重定向映射里都没有对应页
        // （行点击映射也无此键）：路由层直接拦下，不进无处可去的导航。
        assertNull(pageOf("hime://com.jobeen.hime/scripts"))
        assertNull(pageOf("hime://com.jobeen.hime/skin_editor"))
    }

    @Test
    fun `catalog pages missing from old router set are now reachable`() {
        // 目录页 21 键中旧路由直配集漏掉的页面：行点击映射本就有
        // 对应回调（截图／布局／语音发 AI），补进
        // 直配集后深链端到端可达。
        val keys = listOf(
            "kb_screenshot", "layout_editor",
            "voice_ai",
        )
        for (key in keys) {
            assertEquals(key, pageOf("hime://com.jobeen.hime/$key"))
        }
    }

    @Test
    fun `dissolved merged page does not navigate`() {
        assertNull(pageOf("hime://com.jobeen.hime/merged"))
    }

    @Test
    fun `settled not-to-do pages do not navigate`() {
        assertNull(pageOf("hime://com.jobeen.hime/pro"))
        assertNull(pageOf("hime://com.jobeen.hime/keyboardPreview"))
        assertNull(pageOf("hime://com.jobeen.hime/appIcon"))
    }

    @Test
    fun `unknown path does not navigate`() {
        assertNull(pageOf("hime://com.jobeen.hime/noSuchPage"))
    }

    @Test
    fun `phrase id param is carried`() {
        val target = resolve("hime://com.jobeen.hime/phrase?id=123")!!
        assertEquals("phrase", target.pageKey)
        assertEquals("123", target.params["id"])
    }

    @Test
    fun `unknown action value is dropped but id survives`() {
        val target = resolve("hime://com.jobeen.hime/clipboard?action=delete&id=7")!!
        assertEquals("clipboard", target.pageKey)
        assertNull(target.params["action"])
        assertEquals("7", target.params["id"])
    }

    @Test
    fun `non-numeric id is dropped`() {
        assertEquals(emptyMap<String, String>(), resolve("hime://com.jobeen.hime/phrase?id=abc")!!.params)
        assertEquals(emptyMap<String, String>(), resolve("hime://com.jobeen.hime/phrase?id=12x")!!.params)
    }
}
