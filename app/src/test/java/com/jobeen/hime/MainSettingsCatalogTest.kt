// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime

import com.jobeen.hime.ui.screen.MainSettingEntry
import com.jobeen.hime.ui.screen.MainSettingGroup
import com.jobeen.hime.ui.screen.PendingFocus
import com.jobeen.hime.ui.screen.ResolvedPage
import com.jobeen.hime.ui.screen.ResolvedRow
import com.jobeen.hime.ui.screen.buildSearchPath
import com.jobeen.hime.ui.screen.FOCUS_CONSUMING_PAGE_KEYS
import com.jobeen.hime.ui.screen.catalogPages
import com.jobeen.hime.ui.screen.catalogRows
import com.jobeen.hime.ui.screen.directPageForGroup
import com.jobeen.hime.ui.screen.parentPageKey
import com.jobeen.hime.ui.screen.searchCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 主设置页搜索＋分组纯逻辑：过滤只看行标题／副标题，空组自动隐藏，组顺序固定。 */
class MainSettingsCatalogTest {

    private val entries = listOf(
        MainSettingEntry("schema", "输入方案", "选择与管理输入方案", MainSettingGroup.INPUT_CANDIDATE),
        MainSettingEntry("rime", "RIME", "部署、同步与方案目录", MainSettingGroup.INPUT_CANDIDATE),
        MainSettingEntry("keyboard", "键盘布局", "按键音、振动、高度与手势", MainSettingGroup.KEYBOARD),
        MainSettingEntry("skin", "键盘皮肤", "皮肤库、导入与颜色模式", MainSettingGroup.KEYBOARD),
        MainSettingEntry("appearance", "外观", "视频背景、全局样式、字体与应用外观", MainSettingGroup.APPEARANCE),
        MainSettingEntry("about", "关于我们", "版本、诊断与开发者信息", MainSettingGroup.ADVANCED_ABOUT),
    )



    // ---- 目录整树＋搜索页 ----

    private val pages = listOf(
        ResolvedPage("keyboard", "键盘设置", "按键音、振动、高度与手势", "键盘"),
        ResolvedPage("appearance", "外观", "视频背景、全局样式、字体与应用外观", "外观"),
    )
    private val rows = listOf(
        ResolvedRow("按键音", "keyboard", "键盘设置", "键盘", "声音", "声音"),
        ResolvedRow("按键音量", "keyboard", "键盘设置", "键盘", "声音", "声音"),
        ResolvedRow("按键圆角", "appearance", "外观", "外观", "全局样式", null),
    )

    @Test
    fun searchPath_collapsesEqualSegments() {
        assertEquals("键盘 › 键盘设置 › 声音", buildSearchPath("键盘", "键盘设置", "声音"))
        assertEquals("外观 › 全局样式", buildSearchPath("外观", "外观", "全局样式"))
        assertEquals("关于我们", buildSearchPath("关于我们", "关于我们", null))
        assertEquals("便捷功能 › 剪切板", buildSearchPath("便捷功能", "剪切板", null))
    }

    @Test
    fun searchCatalog_blankQuery_returnsEmpty() {
        assertTrue(searchCatalog("", pages, rows).isEmpty())
        assertTrue(searchCatalog("   ", pages, rows).isEmpty())
    }

    @Test
    fun searchCatalog_pageMatch_firstWithNullFocus() {
        // 页标题命中时页结果在前（无定位），同页行结果随后（页标题命中也算行命中）。
        val got = searchCatalog("键盘设置", pages, rows)
        assertEquals("键盘设置", got[0].title)
        assertEquals("keyboard", got[0].pageKey)
        assertEquals(null, got[0].focusTitle)
        assertEquals(listOf("按键音", "按键音量"), got.drop(1).map { it.title })
    }

    @Test
    fun searchCatalog_rowMatch_pathAndFocus() {
        // 页副标题含“按键音”时页结果在前，行结果随后；行结果带路径与分类定位。
        // “按键圆角”与“按键音”差一字，作为容错结果排在精确结果之后。
        val got = searchCatalog("按键音", pages, rows)
        assertEquals(listOf("键盘设置", "按键音", "按键音量", "按键圆角"), got.map { it.title })
        val row = got[1]
        assertEquals("键盘 › 键盘设置 › 声音", row.path)
        assertEquals("keyboard", row.pageKey)
        // 键盘行定位到所在分类行，不是行本身。
        assertEquals("声音", row.focusTitle)
    }

    @Test
    fun searchCatalog_fuzzyTypoSubstitution_findsRow() {
        // 替错一字（健→键）仍搜到；“按键圆角”与查询差两字（健→键、圆→音），不命中。
        // 容错只看标题，页标题“键盘设置”不命中，故无页结果。
        val got = searchCatalog("按健音", pages, rows)
        assertEquals(listOf("按键音", "按键音量"), got.map { it.title })
    }

    @Test
    fun searchCatalog_fuzzyMissingChar_findsRow() {
        // 少打一字（按音）仍搜到。
        val got = searchCatalog("按音", pages, rows)
        assertEquals(listOf("按键音", "按键音量", "按键圆角"), got.map { it.title })
    }

    @Test
    fun searchCatalog_fuzzyExtraChar_findsRow() {
        // 多打一字（按键音音）仍搜到；“按键圆角”与查询差两字，不命中。
        val got = searchCatalog("按键音音", pages, rows)
        assertEquals(listOf("按键音", "按键音量"), got.map { it.title })
    }

    @Test
    fun searchCatalog_fuzzyExactResults_first() {
        // 精确结果在前、容错结果在后：按键圆角只差一字，不插队。
        val got = searchCatalog("按键音", pages, rows)
        assertEquals("按键音", got[1].title)
        assertEquals("按键音量", got[2].title)
        assertEquals("按键圆角", got[3].title)
    }

    @Test
    fun searchCatalog_fuzzySingleCharQuery_noFuzzy() {
        // 单字查询不做容错：错一字等于任意字，噪声太大。
        assertTrue(searchCatalog("健", pages, rows).isEmpty())
    }

    @Test
    fun searchCatalog_fuzzyTwoErrors_noMatch() {
        // 错两字不命中。
        assertTrue(searchCatalog("按健因", pages, rows).isEmpty())
    }

    @Test
    fun searchCatalog_traditionalQuery_matchesViaSimplify() {
        // 繁体查询经注入的 simplify 折成简体后命中；生产调用方传
        // TraditionalConverter::toSimplified，主机单测用假函数。
        // “按键圆角”与折后查询只差一字，同为容错命中。
        val got = searchCatalog("按鍵音", pages, rows) { it.replace("鍵", "键") }
        assertEquals(listOf("键盘设置", "按键音", "按键音量", "按键圆角"), got.map { it.title })
        // 不传 simplify 时繁体查询仍以“错一字”走容错命中行（无页结果，
        // 页标题不含该词）；simplify 的作用是把它升为精确命中、补上页结果。
        val fuzzyOnly = searchCatalog("按鍵音", pages, rows)
        assertEquals(listOf("按键音", "按键音量"), fuzzyOnly.map { it.title })
    }

    @Test
    fun searchCatalog_rowFocusDefaultsToRowTitle() {
        val got = searchCatalog("按键圆角", pages, rows)
        assertEquals(1, got.size)
        assertEquals("外观 › 全局样式", got[0].path)
        assertEquals("按键圆角", got[0].focusTitle)
    }

    @Test
    fun searchCatalog_sectionMatch_andCaseInsensitive() {
        val got = searchCatalog("声音", pages, rows)
        assertEquals(listOf("按键音", "按键音量"), got.map { it.title })
        val trimmed = searchCatalog("  按键圆角  ", pages, rows)
        assertEquals(1, trimmed.size)
    }

    @Test
    fun searchCatalog_noMatch_returnsEmpty() {
        assertTrue(searchCatalog("不存在的设置", pages, rows).isEmpty())
    }

    @Test
    fun catalogRows_totalCountUnchanged() {
        // NEW-4(a)：目录口径只索引页与重点行（现状），不逐开关补行。
        // 总行数钉死 162：补行须同步改此断言（#329 教训）；24 个活页
        // 开关均可经所属页标题搜到，不单独立行。注：162 是 catalogRows()
        // 的真实行数（163 删 default_to_last_asr 空转开关行 −1，复核关口
        // G7-02）；旧口径 grep `CatalogRow(R.string` 得 152
        // 是漏数——3 行 CatalogRow( 换行写，首参不在同一行。
        assertEquals(162, catalogRows().size)
    }

    @Test
    fun catalogPages_twentyTwoKeysInOrder() {
        // 分类迁移（2026-12-04）：37 页 → 22 父页、6 组 → 7 组。
        // 并掉的子页键不在此列，只作分段别名（见 parentPageKey）：
        // 输入方案页 ← scheme_update／rime／ids_lookup／language_learning／
        // 多语言／方案工具；候选与预测页 ← smart_prediction／contacts／
        // 词库自学习；词库页 ← dict_manage／poetry；工具栏页 ←
        // js_toolbar_plugins；符号栏页 ← t9_quick_symbols；剪贴板页 ←
        // clipboard_sync；命令面板页 ← neural_rerank／助手／AI 主题助手；
        // 文件页 ← external_dir；
        // 合并功能页解散（merged 键删除）。
        // 旧期望随单子改（测试期望与单子相背时按单子改期望）。
        val keys = catalogPages().map { it.key }
        assertEquals(
            listOf(
                "schema", "candidates", "userdict", "skin", "keyboard",
                "keyboardMenu", "layout_editor", "toolbar", "symbol_bar", "performance", "hardware_keyboard", "appearance", "voice", "voice_ai", "ai", "clipboard", "phrase", "stats", "kb_screenshot",
                "backup", "files", "about",
            ),
            keys,
        )
    }

    @Test
    fun catalogPages_sevenGroupsInOrder() {
        // 7 组顺序：输入／键盘／外观／语音与智能／便捷／数据与备份／关于我们。
        assertEquals(
            listOf(
                MainSettingGroup.INPUT_CANDIDATE,
                MainSettingGroup.KEYBOARD,
                MainSettingGroup.APPEARANCE,
                MainSettingGroup.VOICE_SMART,
                MainSettingGroup.CONVENIENCE,
                MainSettingGroup.DATA_BACKUP,
                MainSettingGroup.ADVANCED_ABOUT,
            ),
            catalogPages().map { it.group }.distinct(),
        )
        assertEquals(
            listOf("schema", "candidates", "userdict"),
            catalogPages().filter { it.group == MainSettingGroup.INPUT_CANDIDATE }.map { it.key },
        )
        assertEquals(
            listOf("voice", "voice_ai", "ai"),
            catalogPages().filter { it.group == MainSettingGroup.VOICE_SMART }.map { it.key },
        )
        assertEquals(
            listOf("clipboard", "phrase", "stats", "kb_screenshot"),
            catalogPages().filter { it.group == MainSettingGroup.CONVENIENCE }.map { it.key },
        )
    }

    @Test
    fun parentPageKey_aliasesResolveToParentPages() {
        // 分段别名都指回目录内的父页；父页键本身不变；未知键原样返回。
        val parents = catalogPages().map { it.key }.toSet()
        val aliases = mapOf(
            "scheme_update" to "schema",
            "rime" to "schema",
            "rime_assistant" to "schema",
            "ids_lookup" to "schema",
            "language_learning" to "schema",
            "multilang" to "schema",
            "scheme_tool" to "schema",
            "smart_prediction" to "candidates",
            "contacts" to "candidates",
            "smart_learning" to "candidates",
            "dict_manage" to "userdict",
            "poetry" to "userdict",
            "js_toolbar_plugins" to "toolbar",
            "t9_quick_symbols" to "symbol_bar",
            "clipboard_sync" to "clipboard",
            "neural_rerank" to "ai",
            "assistant" to "ai",
            "ai_theme_assistant" to "ai",
            "external_dir" to "files",
        )
        for ((alias, parent) in aliases) {
            assertEquals(alias, parent, parentPageKey(alias))
            assertTrue(parent, parents.contains(parent))
        }
        assertEquals("schema", parentPageKey("schema"))
        assertEquals("noSuchPage", parentPageKey("noSuchPage"))
        // 全部目录行都能解析到父页（行页键是父页键或别名键）。
        val unresolved = catalogRows().map { it.pageKey }.toSet()
            .filter { !parents.contains(it) && !aliases.containsKey(it) }
        assertTrue(unresolved.isEmpty())
        // merged 键已删除：目录与行里都不再出现。
        assertFalse(catalogPages().any { it.key == "merged" })
        assertFalse(catalogRows().any { it.pageKey == "merged" })
    }

    @Test
    fun catalogRows_rimeAssistantRow_opensSchemaRimeAssistantSection() {
        // S3：Rime 助手入口行进索引；搜索点击走
        // onOpenSection("schema", "rime_assistant") 直达输入方案页助手分段
        // （pageKey 必须是父页键，别名键在 MainActivity 落空）。
        val row = catalogRows().single { it.titleRes == R.string.rime_assistant_title }
        assertEquals("schema", row.pageKey)
        assertEquals("rime_assistant", row.sectionKey)
        assertEquals("schema", parentPageKey(row.pageKey))
    }

    @Test
    fun catalogRows_sectionKeyRows_pageKeyIsOpenSectionTarget() {
        // 落点守门：sectionKey 行搜索点击走 onOpenSection(pageKey, sectionKey)，
        // MainActivity 只认父页键；别名键行点击后静默落空（rime_assistant 曾断链）。
        val targets = setOf(
            "schema", "candidates", "userdict", "toolbar",
            "symbol_bar", "clipboard", "ai", "files",
        )
        val broken = catalogRows().filter { it.sectionKey != null && it.pageKey !in targets }
        assertTrue("sectionKey 行 pageKey 不是 onOpenSection 目标: $broken", broken.isEmpty())
    }

    @Test
    fun catalogRows_aiEditAndSentenceLearningSwitches_uniqueEntries() {
        // AiEdit 两开关（命令面板页 ai 分段）与常用句学习开关（候选页）
        // 各恰一行索引，落点分段与宿主 Activity 的 section 键一致。
        val expected = mapOf(
            R.string.ai_edit_panel_enabled_title to ("ai" to "ai"),
            R.string.ai_edit_auto_select_title to ("ai" to "ai"),
            R.string.sentence_learning_title to ("candidates" to "candidates"),
        )
        // default_to_last_asr 无消费端（语音指令入口未接线），开关行已删，
        // 目录不得再索引它（复核关口 G7-02）。
        assertTrue(
            catalogRows().none {
                it.titleRes == R.string.ai_edit_default_last_asr_title
            },
        )
        for ((titleRes, target) in expected) {
            val rows = catalogRows().filter { it.titleRes == titleRes }
            assertEquals("标题 $titleRes 应恰一行", 1, rows.size)
            assertEquals(target.first, rows.single().pageKey)
            assertEquals(target.second, rows.single().sectionKey)
        }
    }

    @Test
    fun catalogPages_kbScreenshotPage_isConvenienceLast() {
        // E02：截图页在便捷组末位（clipboard／phrase／stats 之后）；
        // 开关行进索引且可定位。
        val page = catalogPages().single { it.key == "kb_screenshot" }
        assertEquals(MainSettingGroup.CONVENIENCE, page.group)
        assertEquals(
            listOf("clipboard", "phrase", "stats", "kb_screenshot"),
            catalogPages().filter { it.group == MainSettingGroup.CONVENIENCE }.map { it.key },
        )
        val row = catalogRows().single { it.titleRes == R.string.kb_screenshot_enable }
        assertEquals("kb_screenshot", row.pageKey)
        assertTrue(FOCUS_CONSUMING_PAGE_KEYS.contains("kb_screenshot"))
    }

    @Test
    fun catalogPages_contactsPage_isInputCandidateAfterPoetry() {
        // C07：联系人页已并入候选与预测父页（分段别名 contacts → candidates）；
        // 开关／人名／手机号三行仍进索引且可定位。
        assertEquals("candidates", parentPageKey("contacts"))
        val page = catalogPages().single { it.key == "candidates" }
        assertEquals(MainSettingGroup.INPUT_CANDIDATE, page.group)
        assertEquals(R.string.catalog_candidates_title, page.titleRes)
        assertEquals(R.string.row_sub_candidates, page.subtitleRes)
        assertEquals(
            listOf(
                R.string.contacts_enable,
                R.string.contacts_show_names,
                R.string.contacts_show_phones,
            ),
            catalogRows().filter { it.pageKey == "contacts" }.map { it.titleRes },
        )
        assertTrue(FOCUS_CONSUMING_PAGE_KEYS.contains("contacts"))
    }

    @Test
    fun catalogRows_clipExtractRulesEntry_isOnClipboardPage() {
        // G02：自定义提取规则入口行在剪贴板页规则分组；定位到该行本身。
        val row = catalogRows().single { it.titleRes == R.string.clip_extract_rules_title }
        assertEquals("clipboard", row.pageKey)
        assertEquals(R.string.clipboard_rules, row.sectionRes)
        assertNull(row.focusTitleRes)
    }

    @Test
    fun catalogRows_fuzzyGroup_isOnCandidatesPage() {
        // G04：邻近键纠错／模糊音／模糊音分组三行进候选页，分段即新分组标题。
        val rows = catalogRows().filter {
            it.pageKey == "candidates" && it.sectionRes == R.string.candidate_fuzzy_group
        }
        assertEquals(
            listOf(
                R.string.candidate_neighbor_correct,
                R.string.candidate_fuzzy_sound,
                R.string.candidate_fuzzy_groups,
            ),
            rows.map { it.titleRes },
        )
        assertTrue(rows.all { it.focusTitleRes == null })
        assertTrue(FOCUS_CONSUMING_PAGE_KEYS.contains("candidates"))
    }

    @Test
    fun catalogPages_toolbarPage_isPageLevelOnly() {
        // P2-2：工具栏页补 4 行静态行（当前栏／自定义栏两组）；
        // 按钮列本身是动态列表，不进索引。行只出页结果，点按只开页。
        val page = catalogPages().single { it.key == "toolbar" }
        assertEquals(MainSettingGroup.KEYBOARD, page.group)
        val rows = catalogRows().filter { it.pageKey == "toolbar" }
        assertEquals(
            listOf(
                R.string.toolbar_edit_buttons,
                R.string.toolbar_hide_toolbar,
                R.string.toolbar_custom_toolbars,
                R.string.toolbar_new_toolbar,
            ),
            rows.map { it.titleRes },
        )
        assertEquals(
            listOf(
                R.string.toolbar_current,
                R.string.toolbar_current,
                R.string.toolbar_custom_toolbars,
                R.string.toolbar_custom_toolbars,
            ),
            rows.map { it.sectionRes },
        )
        assertTrue(rows.all { it.focusTitleRes == null })
    }

    @Test
    fun catalogRows_scenerySection_isSkinRowAndFocusable() {
        // G07：风景背景分组标题行进皮肤页索引，搜得到、定得到位
        // （皮肤页用 SettingsPageScaffold，消费定位请求）。
        val row = catalogRows().single { it.titleRes == R.string.scenery_theme_section }
        assertEquals("skin", row.pageKey)
        assertTrue(FOCUS_CONSUMING_PAGE_KEYS.contains("skin"))
    }

    @Test
    fun catalogPages_jsToolbarPluginsPage_isToolbarSection() {
        // G08：JS 工具栏插件页已并入工具栏父页（分段别名 js_toolbar_plugins → toolbar）。
        assertEquals("toolbar", parentPageKey("js_toolbar_plugins"))
        val page = catalogPages().single { it.key == "toolbar" }
        assertEquals(MainSettingGroup.KEYBOARD, page.group)
        assertEquals(R.string.toolbar_title, page.titleRes)
    }

    @Test
    fun catalogRows_jsToolbarPluginsGateRow_isFocusable() {
        // G08：脚本扩展开关行只剩 JS 插件页一行（合并页同名行已随页解散删除），
        // 搜得到、定得到位（新页用 SettingsPageScaffold，消费定位请求）。
        val rows = catalogRows().filter { it.titleRes == R.string.merged_script_title }
        assertEquals(listOf("js_toolbar_plugins"), rows.map { it.pageKey })
        assertTrue(FOCUS_CONSUMING_PAGE_KEYS.contains("js_toolbar_plugins"))
    }

    @Test
    fun directPageForGroup_singlePage_returnsEntry() {
        assertEquals("appearance", directPageForGroup(entries, MainSettingGroup.APPEARANCE)?.key)
        assertEquals("about", directPageForGroup(entries, MainSettingGroup.ADVANCED_ABOUT)?.key)
    }

    @Test
    fun directPageForGroup_multiPageOrEmpty_returnsNull() {
        assertNull(directPageForGroup(entries, MainSettingGroup.KEYBOARD))
        assertNull(directPageForGroup(entries, MainSettingGroup.INPUT_CANDIDATE))
        assertNull(directPageForGroup(entries, MainSettingGroup.DATA_BACKUP))
    }

    @Test
    fun directPageForGroup_realCatalog_onlyAppearanceAndAboutAreDirect() {
        // 真实目录：外观组与关于组各仅 1 页，其余组均为多页；
        // 单页组点按直达（不经组页），多页组仍进组页，返回落点为主页。
        val real = catalogPages().map { MainSettingEntry(it.key, "", "", it.group) }
        assertEquals("appearance", directPageForGroup(real, MainSettingGroup.APPEARANCE)?.key)
        assertEquals("about", directPageForGroup(real, MainSettingGroup.ADVANCED_ABOUT)?.key)
        assertNull(directPageForGroup(real, MainSettingGroup.INPUT_CANDIDATE))
        assertNull(directPageForGroup(real, MainSettingGroup.KEYBOARD))
        assertNull(directPageForGroup(real, MainSettingGroup.CONVENIENCE))
        assertNull(directPageForGroup(real, MainSettingGroup.DATA_BACKUP))
    }


    @Test
    fun realCatalog_appearanceRows_focusToCategoryRow() {
        // 外观页四行：应用外观行 + 应用语言行（C10 加）+ 字体／外观编辑
        // 两行分类组标题行（P2-2 补）；应用外观行本身就在主页层，对焦默认
        // 行标题即分类行标题，不设显式对焦；应用语言行对焦到自身标题；
        // 两行分类组标题行分段即外观页分类列表分组标题（P2-8）。
        val rows = catalogRows().filter { it.pageKey == "appearance" }
        assertEquals(4, rows.size)
        assertEquals(
            listOf(
                R.string.app_appearance,
                R.string.app_language,
                R.string.fonts_title,
                R.string.appearance_editor_title,
            ),
            rows.map { it.titleRes },
        )
        assertEquals(
            listOf(
                R.string.app_appearance,
                R.string.app_appearance,
                R.string.appearance_title,
                R.string.appearance_title,
            ),
            rows.map { it.sectionRes },
        )
        val app = rows.single { it.titleRes == R.string.app_appearance }
        assertEquals(null, app.focusTitleRes)
        val lang = rows.single { it.titleRes == R.string.app_language }
        assertEquals(R.string.app_language, lang.focusTitleRes)
        assertTrue(
            rows.filter {
                it.titleRes == R.string.fonts_title ||
                    it.titleRes == R.string.appearance_editor_title
            }.all { it.focusTitleRes == null },
        )
    }

    @Test
    fun realCatalog_aboutRows_includeDiagMode() {
        // 诊断模式：关于页开关行进索引，设置目录搜索「诊断模式」可达。
        val rows = catalogRows().filter { it.pageKey == "about" }
        assertTrue(rows.any { it.titleRes == R.string.about_diag_mode })
    }

    @Test
    fun realCatalog_smartPredictionRows_focusToRenderedRows() {
        // 智能预测页（C02）：开关／重训／导出／导入 4 行都进索引；
        // （DUP-2：清除行已删，清除只留自学习页一处。）
        // 定位标题缺省为行标题本身——4 个标题在
        // SmartPredictionSettingsScreen 内均真实渲染（SwitchRow／NavRow
        // 的 rowAnchor 即行标题），U-M3 口径下可达；分段即所在分组标题。
        val rows = catalogRows().filter { it.pageKey == "smart_prediction" }
        assertEquals(
            listOf(
                R.string.smart_prediction_enable,
                R.string.smart_prediction_retrain,
                R.string.smart_prediction_export,
                R.string.smart_prediction_import,
            ),
            rows.map { it.titleRes },
        )
        assertEquals(
            listOf(
                R.string.smart_prediction_group_switch,
                R.string.smart_prediction_group_model,
                R.string.smart_prediction_group_learning,
                R.string.smart_prediction_group_learning,
            ),
            rows.map { it.sectionRes },
        )
        assertTrue(rows.all { it.focusTitleRes == null })
        // 智能预测页已并入候选与预测父页（分段别名 smart_prediction → candidates）。
        assertEquals("candidates", parentPageKey("smart_prediction"))
        val page = catalogPages().single { it.key == "candidates" }
        assertEquals(MainSettingGroup.INPUT_CANDIDATE, page.group)
        assertEquals(R.string.catalog_candidates_title, page.titleRes)
        assertTrue(FOCUS_CONSUMING_PAGE_KEYS.contains("smart_prediction"))
    }

    @Test
    fun catalogRows_mergedGateRows_rehomedToNewPages() {
        // 原合并页 8 个门控／端点行按归属分流（脚本扩展行已删，只留 JS 插件页一行）；
        // 助手与 AI 端点行带 sectionKey＝assistant，点行直达命令面板助手分段。
        val byTitle = catalogRows().associateBy { it.titleRes }
        assertEquals("keyboard", byTitle.getValue(R.string.merged_floating_title).pageKey)
        assertEquals("clipboard_sync", byTitle.getValue(R.string.merged_clipboard_title).pageKey)
        assertEquals("ai", byTitle.getValue(R.string.merged_assistant_title).pageKey)
        assertEquals("assistant", byTitle.getValue(R.string.merged_assistant_title).sectionKey)
        assertEquals("multilang", byTitle.getValue(R.string.merged_multilang_title).pageKey)
        assertEquals("rime", byTitle.getValue(R.string.merged_external_title).pageKey)
        assertEquals("backup", byTitle.getValue(R.string.merged_backup_title).pageKey)
        assertEquals("layout_editor", byTitle.getValue(R.string.merged_layoutconv_title).pageKey)
        assertEquals("ai", byTitle.getValue(R.string.merged_ai_endpoint).pageKey)
        assertEquals("assistant", byTitle.getValue(R.string.merged_ai_endpoint).sectionKey)
        assertEquals("rime", byTitle.getValue(R.string.merged_external_endpoint).pageKey)
        assertTrue(FOCUS_CONSUMING_PAGE_KEYS.contains("multilang"))
        assertTrue(FOCUS_CONSUMING_PAGE_KEYS.contains("assistant"))
        assertTrue(FOCUS_CONSUMING_PAGE_KEYS.contains("layout_editor"))
        assertFalse(FOCUS_CONSUMING_PAGE_KEYS.contains("merged"))
    }

    @Test
    fun catalogRows_calculatorGateRow_searchable() {
        // MISSING-9：计算器门控开关在候选页内容组有渲染行
        // （CandidateSettingsScreen 的 MergedGateRow(CALCULATOR)，标题 calculator_title“计算器”），
        // 目录里却无对应行，搜“计算器”搜不到；补行后搜得到、定得到位。
        // 落点照同组其余行（model_prediction_enable 等）：candidates 页 + candidate_content 分段，
        // focusTitleRes 缺省＝行标题本身“计算器”，是页内真实渲染的行标题（U-M3）。
        val row = catalogRows().single { it.titleRes == R.string.calculator_title }
        assertEquals("candidates", row.pageKey)
        assertEquals(R.string.candidate_content, row.sectionRes)
        assertNull(row.focusTitleRes)
        assertTrue(FOCUS_CONSUMING_PAGE_KEYS.contains("candidates"))
        // 搜索路径：解析后的行标题即“计算器”，搜“计算器”精确命中该行。
        val got = searchCatalog(
            "计算器",
            listOf(ResolvedPage("candidates", "候选与预测", null, "输入")),
            listOf(ResolvedRow("计算器", "candidates", "候选与预测", "输入", "候选内容", "计算器")),
        )
        assertEquals(listOf("计算器"), got.map { it.title })
        assertEquals("candidates", got[0].pageKey)
        assertEquals("计算器", got[0].focusTitle)
    }

    // ── U-M3：语音行定位标题须是页内真实渲染的行 ──

    @Test
    fun realCatalog_voiceModelRow_focusesRenderedLocalModelRow() {
        // “识别模型”在语音页不存在（模型行标题是“本地语音模型”），
        // 旧值永不到达、3 秒超时后静默放弃；搜索结果标题仍为行标题本身。
        val row = catalogRows().single { it.titleRes == R.string.voice_recognition_model }
        assertEquals("voice", row.pageKey)
        assertEquals(R.string.voice_local_model, row.focusTitleRes)
    }

    // ── U-M4：定位标题只写给消费页 ──

    // ── S16：自定义行锚点＋隐藏回退 ──

    @Test
    fun realCatalog_cloudVoicePluginsRow_focusesRenderedJsPluginsRow() {
        // 语音页打开插件入口的实渲染行标题是“JS语音插件”，
        // “云端语音插件”只是该行的副标题词；搜索结果标题仍为行标题本身。
        val row = catalogRows().single { it.titleRes == R.string.cloud_voice_plugins }
        assertEquals("voice", row.pageKey)
        assertEquals(R.string.voice_js_plugins, row.focusTitleRes)
    }

    @Test
    fun realCatalog_performanceTitleRow_focusesTierGroup() {
        // 性能页没有标题为“性能与省电”的行，定位到首个分组（档位组）；
        // 分组标题已登记锚点（SettingsGroup），搜得到、定得到位。
        val row = catalogRows().single { it.titleRes == R.string.performance_title }
        assertEquals("performance", row.pageKey)
        assertEquals(R.string.performance_group_tier, row.focusTitleRes)
    }

    @Test
    fun searchCatalog_rowResult_carriesSectionTitleForFallback() {
        // 行结果带所在分段：目标行被条件隐藏时脚手架退而定位到分段。
        val rows = listOf(
            ResolvedRow("云端语音插件", "voice", "语音设置", "便捷", "云端语音插件", "JS语音插件"),
        )
        val got = searchCatalog("云端语音", pages, rows)
        assertEquals(1, got.size)
        assertEquals("JS语音插件", got[0].focusTitle)
        assertEquals("云端语音插件", got[0].sectionTitle)
    }

    @Test
    fun pendingFocus_consume_clearsTitleAndSectionTogether() {
        // 隐藏项的键要消费掉：标题与分段一起取走，不残留到下一页。
        PendingFocus.title = "某行"
        PendingFocus.sectionTitle = "某组"
        assertEquals("某行" to "某组", PendingFocus.consume())
        assertEquals(null to null, PendingFocus.consume())
        assertNull(PendingFocus.title)
        assertNull(PendingFocus.sectionTitle)
    }

    @Test
    fun focusConsumingPages_coverEveryRowTarget() {
        // 全部目录行的目标页都消费定位请求；否则标题残留到下一个设置页。
        // 例外（P2-2）：schema／files／stats 三页按设计不消费定位——
        // 无脚手架（schema／files）或 Lazy 脚手架不消费（stats），
        // 其行只出页结果，点按只开页；见 focusConsumingPages_excludeNonScaffoldPages。
        val uncovered = catalogRows().map { it.pageKey }.toSet() - FOCUS_CONSUMING_PAGE_KEYS
        assertEquals(setOf("schema", "files", "stats"), uncovered)
    }

    @Test
    fun focusConsumingPages_excludeNonScaffoldPages() {
        // 无脚手架的页（方案管理、系统文件、
        // 输入统计）不消费标题，写给它们即泄漏。
        for (key in listOf("schema", "files", "stats")) {
            assertFalse(FOCUS_CONSUMING_PAGE_KEYS.contains(key))
        }
    }

}
