// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 止血回归：模糊不改原串、流式布局行解析、布局转换不静默截断/小写、候选跳坏行。 */
class FuzzyConvertStopbloodTest {

    @Test fun zhuangKeptOriginal() {
        assertEquals("zhuang", FuzzySound.normalize("zhuang"))
        assertTrue(FuzzySound.candidatesFor("zhuang").contains("zuang"))
    }

    @Test fun flowLayoutParses() {
        val keys = LayoutImport.parseYaml("- {label: Q, click: q, width: 10, mie: {row: 1}}")
        assertEquals(1, keys.size)
        assertEquals("Q", keys[0].label)
        assertTrue(keys[0].value.startsWith("q"))
    }

    @Test fun convertNoSilentTruncate() {
        val long = "x".repeat(200)
        val yaml = LayoutConvert.toYaml(listOf(LayoutImport.KeyDef("A", long)))
        assertTrue(yaml.contains(long))
        val dv = LayoutConvert.toDvorak(listOf(LayoutImport.KeyDef("A", "B")))
        // Dvorak 单字符映射保持大小写（b -> x，故 B -> X），不静默小写为 x
        assertEquals("X", dv[0].value)
    }

    @Test fun featureCountsHonest() {
        // F10 加皮肤直读三项（skin_bds_direct / skin_yaml_direct / skin_json_direct）后为 17；
        // F09b 加 theme_packs、E11 加 skin_theme_editor 后为 19；F06 加 layout_editor 后为 20；
        // C26 加 appearance_editor 后为 21；C25 加 icon_theme 后为 22；
        // F05 加 auto_layout 后为 23；F05b 加 layout_packs 后为 24；C21 加 extra_layouts 后为 25；F02 加 syllable_strip 后为 26；C19 加 shuangpin_hints 后为 27；C18 加 t9_quick_symbols 后为 28；C20 加 space_cursor_drag 后为 29；F01 加 candidate_cards 后为 30；C11 加 dict_manage 后为 31；E08 加 ids_lookup 后为 32；E01 加 commit_rollback 后为 33；E09 加 symbol_pairing 后为 34；F11 加 voice_list 后为 35；D03 加 asr_vendors、asr_local_models 后为 37；D04 加 asr_failover 后为 38；E06 加 auto_punct 后为 39；F12b 加 foxlet_offline_translation 后为 40；D06 加 ai_edit_panel 后为 41；F13b 加 clipboard_clear_urls 后为 42；F13c 加 clipboard_quick_sync 后为 43；F13d 加 clipboard_suggestion_timeout 后为 44；F21 加 external_rime_dir 后为 45；F04a 加 jyutping_scheme 后为 46；F16 加 js_toolbar_plugins 后为 47；F16b 加 js_app_presets 后为 48；F07 加 split_keyboard 后为 49；F07 加 one_hand_mode 后为 50；F07 加 landscape_keyboard 后为 51；F08 加 floating_candidate 后为 52；C10 加 app_language 后为 53；C15 加 perf_settings 后为 54；C05 加 hardware_keyboard 后为 55；C14 加 update_mirror_hosts 后为 56；D07 加 self_update 后为 57；D05 加 external_voice_aidl 后为 58；C01 加 t9_self_train 后为 59；C02 加 smart_prediction 后为 60；C22 加 cross_device_json 后为 61；E04 加 language_learning 后为 62；E07 加 neural_rerank 后为 63；E03 加 poetry_prompts 后为 64；E02 加 kb_screenshot 后为 65；C07 加 contacts_permission 后为 66；§3.2-4 加 scheme_tools 后为 67；方案工具与部件反查整删后为 64；删 update_mirror_hosts 后为 62；删 t9_quick_symbols 后为 59（现值）。
        assertEquals(58, FeatureRegistry.entries.size)
        assertTrue(FeatureRegistry.entries.any { it.status == FeatureRegistry.Status.OFFLINE })
        assertTrue(FeatureRegistry.entries.any { it.status == FeatureRegistry.Status.PREVIEW })
    }
}
