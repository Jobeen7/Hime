package com.jobeen.hime.data.keyboard.theme

import com.jobeen.hime.skin.image.SceneryBackgrounds

object KeyboardThemePresets {

    @Volatile
    var customThemes: List<KeyboardTheme> = emptyList()
        private set

    fun setCustomThemes(themes: List<KeyboardTheme>) {
        customThemes = themes
    }

    val Amoled = KeyboardTheme(
        id = "amoled",
        name = "暗夜",
        colors = KeyboardColors.ColorScheme(
            keyBackground = 0xFF3A3A3C.toInt(),
            keyPressed = 0xFF48484A.toInt(),
            // 皮肤深色按键无描边（键面纯色＋间距分隔），描边清零。
            keyBorderStroke = 0x00000000.toInt(),
            specialKeyBackground = 0xFF3A3A3C.toInt(),
            specialKeyPressed = 0xFF48484A.toInt(),
            specialKeyBorderStroke = 0x00000000.toInt(),
            accentKeyBackground = 0xFF9C824A.toInt(),
            accentKeyPressed = 0xFF48484A.toInt(),
            // 2026-11-05：内置描边全部去掉，回车强调键描边亦清零。
            accentKeyBorderStroke = 0x00000000.toInt(),
            keyText = 0xFFFFFFFF.toInt(),
            specialKeyText = 0xFFFFFFFF.toInt(),
            accentKeyText = 0xFFFFFFFF.toInt(),
            // 皮肤深色次要文字（九键数字角标）#FFFFFF66。
            altText = 0x66FFFFFF.toInt(),
            // 皮肤深色键盘底 #00000003，近纯黑。
            background = 0xFF000000.toInt(),
            panel = KeyboardColors.ColorScheme.PanelColors(
                // 与键盘底同黑，否则候选条与键区之间出一道深灰接缝；
                // 皮肤工具栏/候选面板底同样是 #00000003。
                background = 0xFF000000.toInt(),
                toolbarText = 0xFFFFFFFF.toInt(),
                toolbarActived = 0xFF0A84FF.toInt(), // #0A84FF，与长按弹窗高亮同值（BaseKeyboard 的 LONG_PRESS_HIGHLIGHT_BLUE）
                toolbarIcon = 0xFFFFFFFF.toInt(),
                // 工具栏按压是半透明涟漪（峰值 alpha 160，见
                // KawaiiPanelView.startPressAnimation）叠在面板底 22 灰上，
                // 取键面 pressed 的 72 灰混合后对比仅 1.33、肉眼不可辨；
                // 取 specialKeyText 纯白，混合后约 7.6:1
                toolbarPressed = 0xFFFFFFFF.toInt(),
                candidateBackground = 0xDC161616.toInt(),
                candidateText = 0xFFFFFFFF.toInt(),
                candidateIndex = 0xFF828282.toInt(),
                candidateDivider = 0x78828282.toInt(),
                selectedCandidateText = 0xFF23C891.toInt(),
            ),
            pinner = KeyboardColors.ColorScheme.PinnerColors(
                background = 0xFF161616.toInt(),
                textColor = 0xFFFFFFFF.toInt(),
                secondaryTextColor = 0xFF787878.toInt(),
            ),
            toastBackground = 0xFF242426.toInt(),
            toastText = 0xFFF5F5F7.toInt(),
        ),
    )

    val Light = KeyboardTheme(
        id = "light",
        name = "素白",
        colors = KeyboardColors.ColorScheme(
            keyBackground = 0xFFFFFFFF.toInt(),
            keyPressed = 0xFFE6E6E6.toInt(),
            // 2026-11-05：内置描边全部去掉（含回车强调键），三项描边透明。
            keyBorderStroke = 0x00000000.toInt(),
            specialKeyText = 0xFF3C3C41.toInt(),
            specialKeyBackground = 0xFFFFFFFF.toInt(),
            specialKeyPressed = 0xFFE6E6E6.toInt(),
            specialKeyBorderStroke = 0x00000000.toInt(),
            accentKeyBackground = 0xFF9C824A.toInt(),
            accentKeyPressed = 0xFF8C723E.toInt(),
            accentKeyBorderStroke = 0x00000000.toInt(),
            keyText = 0xFF000000.toInt(),
            accentKeyText = 0xFFFFFFFF.toInt(),
            altText = 0xFF78787D.toInt(),
            background = 0xFFE1E2E7.toInt(),
            surfaceStyle = KeyboardColors.SurfaceStyle.Raised,
            panel = KeyboardColors.ColorScheme.PanelColors(
                background = 0xFFE1E2E7.toInt(),
                toolbarText = 0xFF141414.toInt(),
                toolbarActived = 0xFF0A84FF.toInt(), // #0A84FF，与长按弹窗高亮同值（BaseKeyboard 的 LONG_PRESS_HIGHLIGHT_BLUE）
                toolbarIcon = 0xFF505055.toInt(),
                candidateBackground = 0xFFFFFFFF.toInt(),
                candidateText = 0xFF141414.toInt(),
                candidateIndex = 0xFF78787D.toInt(),
                candidateDivider = 0x648C8C91.toInt(),
                selectedCandidateText = 0xFF23C891.toInt(),
                // 同暗夜：涟漪叠在面板底 225 灰上，230 与底几乎同色
                // （混合后约 1.0:1、不可见）；墨色取正文 keyText 纯黑、
                // 峰值 alpha 160，混合后约 5.8:1（alpha 120 时用深灰
                // 60,60,65 只有约 2.3:1，低于 3:1）
                toolbarPressed = 0xFF000000.toInt(),
            ),
            pinner = KeyboardColors.ColorScheme.PinnerColors(
                background = 0xFFFFFFFF.toInt(),
                textColor = 0xFF141414.toInt(),
                secondaryTextColor = 0xFF828287.toInt(),
            ),
            toastBackground = 0xFF2D2D30.toInt(),
            toastText = 0xFFFFFFFF.toInt(),
        ),
    )

    // 键盘莫奈色：与应用外观的“莫奈色”同名但不是同一东西——
    // 这边是键盘调色板（随壁纸取色，只管键盘），那边是设置页
    // 动态取色模式（只管设置页）；名字加“（键盘）”限定以区分。
    // id 仍为 "monet"，不改行为、不动存量。
    val Monet = KeyboardTheme(
        id = MonetPalette.ID,
        name = "莫奈色（键盘）",
        colors = MonetPalette.LightFallback,
    )

    // ---- 原生皮肤（对照输入法效果原生实现，不含任何第三方资产）----

    /** 风景图片风：整键盘背景图 + 半透明键面，图片走内置资产 scenic。 */
    val Scenic = KeyboardTheme(
        id = "native_scenic",
        name = "风景图片",
        colors = KeyboardColors.ColorScheme(
            keyBackground = 0xD2FFFFFF.toInt(),
            keyPressed = 0xE6D2E1F5.toInt(),
            keyBorderStroke = 0x00000000.toInt(),
            specialKeyBackground = 0xD2F0F5FF.toInt(),
            specialKeyPressed = 0xE6C8D7F0.toInt(),
            specialKeyBorderStroke = 0x00000000.toInt(),
            accentKeyBackground = 0xFF4682C8.toInt(),
            accentKeyPressed = 0xFF376EB4.toInt(),
            accentKeyBorderStroke = 0x00000000.toInt(),
            keyText = 0xFF192D50.toInt(),
            specialKeyText = 0xFF1E3250.toInt(),
            accentKeyText = 0xFFFFFFFF.toInt(),
            altText = 0xFF6482AA.toInt(),
            background = 0xFF78A0D2.toInt(),
            backgroundImageAsset = "scenic",
            backgroundImageMode = "fill",
            panel = KeyboardColors.ColorScheme.PanelColors(
                background = 0xAAE6F0FF.toInt(),
                toolbarText = 0xFF192D50.toInt(),
                toolbarActived = 0xFF4682C8.toInt(),
                toolbarIcon = 0xFF3C5A82.toInt(),
                candidateBackground = 0xD2FFFFFF.toInt(),
                candidateText = 0xFF192D50.toInt(),
                candidateIndex = 0xFF6482AA.toInt(),
                candidateDivider = 0x78A0BEDC.toInt(),
                selectedCandidateText = 0xFF4682C8.toInt(),
                toolbarPressed = 0xFF192D50.toInt(),
            ),
            pinner = KeyboardColors.ColorScheme.PinnerColors(
                background = 0xDCFFFFFF.toInt(),
                textColor = 0xFF192D50.toInt(),
                secondaryTextColor = 0xFF6482AA.toInt(),
            ),
            toastBackground = 0xFF324B6E.toInt(),
            toastText = 0xFFFFFFFF.toInt(),
        ),
    )

    // ---- 风景背景主题（F10b / §3.2-3）：与 Scenic 同一套半透明键面配色，只换
    // 背景图，每张内置风景背景各一。背景图资产 id 以 SceneryBackgrounds
    // 登记为准（`scenery/<file>.png`，经 SkinImageStore 的 `skin/`
    // 前缀解析）；图缺失时窗口回落纯色底，7 张齐全由单测核对。----


    /**
     * 深色风景调色（v0.0.1.32 真机：赤焰长城键帽/底图为深红，
     * 旧口径 7 套共用浅色 Scenic，深蓝字压深红底看不清）。
     * 素材实测中位亮度：black_gold 0.05、crimson_wall 0.04、
     * moon_sea 0.12（浅色四套 0.75–0.85，仍用 Scenic 浅调）。
     * 深色三套：白字、深半透键面（无键帽键与键帽键一致，不再
     * 出白键）、深半透面板（透出底图/玻璃，不整块实色）、
     * 工具栏/候选白字。accent/background 按套取色。
     */
    private fun darkSceneryColors(
        accent: Int,
        accentPressed: Int,
        background: Int,
    ): KeyboardColors.ColorScheme = Scenic.colors.copy(
        keyBackground = 0xB31C1418.toInt(),
        keyPressed = 0xCC3A2A30.toInt(),
        specialKeyBackground = 0xB3281E24.toInt(),
        specialKeyPressed = 0xCC46363E.toInt(),
        accentKeyBackground = accent,
        accentKeyPressed = accentPressed,
        keyText = 0xFFFFFFFF.toInt(),
        specialKeyText = 0xFFF2F5FA.toInt(),
        accentKeyText = 0xFFFFFFFF.toInt(),
        altText = 0xFFD6DEEC.toInt(),
        background = background,
        panel = Scenic.colors.panel.copy(
            background = 0xB3141016.toInt(),
            toolbarText = 0xFFFFFFFF.toInt(),
            toolbarActived = 0xFFFFC46B.toInt(),
            toolbarIcon = 0xFFFFFFFF.toInt(),
            candidateBackground = 0xCC1C1418.toInt(),
            candidateText = 0xFFFFFFFF.toInt(),
            candidateIndex = 0xFFD6DEEC.toInt(),
            candidateDivider = 0x78FFFFFF.toInt(),
            selectedCandidateText = 0xFFFFC46B.toInt(),
            toolbarPressed = 0xFFFFFFFF.toInt(),
        ),
        pinner = Scenic.colors.pinner.copy(
            background = 0xE61C1418.toInt(),
            textColor = 0xFFFFFFFF.toInt(),
            secondaryTextColor = 0xFFD6DEEC.toInt(),
        ),
        toastBackground = 0xFF241A20.toInt(),
        toastText = 0xFFFFFFFF.toInt(),
    )

    /** 风景背景：墨金流纹（深色套）。 */
    val SceneryBlackGold = KeyboardTheme(
        id = "scenery_black_gold",
        name = "墨金流纹",
        colors = darkSceneryColors(
            accent = 0xFF9C824A.toInt(),
            accentPressed = 0xFF7E683A.toInt(),
            background = 0xFF14100A.toInt(),
        ).copy(
            backgroundImageAsset = requireNotNull(SceneryBackgrounds.byId("black_gold")) { "Scenery background missing for preset: black_gold" }.assetId,
            backgroundImageMode = "fill",
        ),
    )

    /** 风景背景：水墨荷烟。 */
    val SceneryInkLotus = KeyboardTheme(
        id = "scenery_ink_lotus",
        name = "水墨荷烟",
        colors = Scenic.colors.copy(
            backgroundImageAsset = requireNotNull(SceneryBackgrounds.byId("ink_lotus")) { "Scenery background missing for preset: ink_lotus" }.assetId,
            backgroundImageMode = "fill",
        ),
    )

    /** 风景背景：月海星澜（深色套）。 */
    val SceneryMoonSea = KeyboardTheme(
        id = "scenery_moon_sea",
        name = "月海星澜",
        colors = darkSceneryColors(
            accent = 0xFF2E5A8C.toInt(),
            accentPressed = 0xFF23476E.toInt(),
            background = 0xFF0E1A2A.toInt(),
        ).copy(
            backgroundImageAsset = requireNotNull(SceneryBackgrounds.byId("moon_sea")) { "Scenery background missing for preset: moon_sea" }.assetId,
            backgroundImageMode = "fill",
        ),
    )

    /** 风景背景：樱溪春影。 */
    val SceneryCherryCreek = KeyboardTheme(
        id = "scenery_cherry_creek",
        name = "樱溪春影",
        colors = Scenic.colors.copy(
            backgroundImageAsset = requireNotNull(SceneryBackgrounds.byId("cherry_creek")) { "Scenery background missing for preset: cherry_creek" }.assetId,
            backgroundImageMode = "fill",
        ),
    )

    /** 风景背景：碧池锦鲤。 */
    val SceneryKoiPond = KeyboardTheme(
        id = "scenery_koi_pond",
        name = "碧池锦鲤",
        colors = Scenic.colors.copy(
            backgroundImageAsset = requireNotNull(SceneryBackgrounds.byId("koi_pond")) { "Scenery background missing for preset: koi_pond" }.assetId,
            backgroundImageMode = "fill",
        ),
    )

    /** 风景背景：春野白驹。 */
    val ScenerySpringSteed = KeyboardTheme(
        id = "scenery_spring_steed",
        name = "春野白驹",
        colors = Scenic.colors.copy(
            backgroundImageAsset = requireNotNull(SceneryBackgrounds.byId("spring_steed")) { "Scenery background missing for preset: spring_steed" }.assetId,
            backgroundImageMode = "fill",
        ),
    )

    /** 风景背景：赤焰长城（深色套）。 */
    val SceneryCrimsonWall = KeyboardTheme(
        id = "scenery_crimson_wall",
        name = "赤焰长城",
        colors = darkSceneryColors(
            accent = 0xFFA83226.toInt(),
            accentPressed = 0xFF8C281E.toInt(),
            background = 0xFF1E0E0C.toInt(),
        ).copy(
            backgroundImageAsset = requireNotNull(SceneryBackgrounds.byId("crimson_wall")) { "Scenery background missing for preset: crimson_wall" }.assetId,
            backgroundImageMode = "fill",
        ),
    )

    /** 7 个风景背景主题（与 SceneryBackgrounds 登记一一对应）。 */
    val SceneryThemes: List<KeyboardTheme>
        get() = listOf(
            SceneryBlackGold,
            SceneryInkLotus,
            SceneryMoonSea,
            SceneryCherryCreek,
            SceneryKoiPond,
            ScenerySpringSteed,
            SceneryCrimsonWall,
        )

    /** 玻璃拟态：半透明底 + 系统背景模糊（低版本回落半透明）。 */
    val Glass = KeyboardTheme(
        id = "native_glass",
        name = "玻璃拟态",
        colors = KeyboardColors.ColorScheme(
            keyBackground = 0x8CFFFFFF.toInt(),
            keyPressed = 0xB4DCEBFF.toInt(),
            keyBorderStroke = 0x3CFFFFFF.toInt(),
            specialKeyBackground = 0x78F0F8FF.toInt(),
            specialKeyPressed = 0xAAD2E6FF.toInt(),
            specialKeyBorderStroke = 0x3CFFFFFF.toInt(),
            accentKeyBackground = 0xDC5AA0E6.toInt(),
            accentKeyPressed = 0xEB468CD7.toInt(),
            accentKeyBorderStroke = 0x00000000.toInt(),
            // 玻璃键面为半透明白叠深底，合成后偏亮，白字对比不足，取深蓝字。
            keyText = 0xFF1E3250.toInt(),
            specialKeyText = 0xFF1E3250.toInt(),
            accentKeyText = 0xFFFFFFFF.toInt(),
            altText = 0xAA3C5A82.toInt(),
            background = 0xFF233755.toInt(),
            glassEnabled = true,
            panel = KeyboardColors.ColorScheme.PanelColors(
                background = 0x78233755.toInt(),
                toolbarText = 0xFFF5FAFF.toInt(),
                toolbarActived = 0xFF8CC8FA.toInt(),
                toolbarIcon = 0xFFDCEBFF.toInt(),
                candidateBackground = 0x96FFFFFF.toInt(),
                candidateText = 0xFF1E3250.toInt(),
                candidateIndex = 0xFFA0BEE1.toInt(),
                candidateDivider = 0x64FFFFFF.toInt(),
                selectedCandidateText = 0xFF5AA0E6.toInt(),
                toolbarPressed = 0xFFFFFFFF.toInt(),
            ),
            pinner = KeyboardColors.ColorScheme.PinnerColors(
                background = 0xBE2D415F.toInt(),
                textColor = 0xFFF5FAFF.toInt(),
                secondaryTextColor = 0xFFAAC8E6.toInt(),
            ),
            toastBackground = 0xFF2D415F.toInt(),
            toastText = 0xFFF5FAFF.toInt(),
        ),
    )

    /** 简约风：素色扁平、低圆角、无图片与模糊。 */
    val Minimal = KeyboardTheme(
        id = "native_minimal",
        name = "简约",
        colors = KeyboardColors.ColorScheme(
            keyBackground = 0xFFFAFAFA.toInt(),
            keyPressed = 0xFFEBEBEB.toInt(),
            keyBorderStroke = 0x00000000.toInt(),
            specialKeyBackground = 0xFFF5F5F5.toInt(),
            specialKeyPressed = 0xFFE6E6E6.toInt(),
            specialKeyBorderStroke = 0x00000000.toInt(),
            accentKeyBackground = 0xFF326ED2.toInt(),
            accentKeyPressed = 0xFF285FBE.toInt(),
            accentKeyBorderStroke = 0x00000000.toInt(),
            keyText = 0xFF232328.toInt(),
            specialKeyText = 0xFF5A5A64.toInt(),
            accentKeyText = 0xFFFFFFFF.toInt(),
            altText = 0xFF82828C.toInt(),
            background = 0xFFF2F2F5.toInt(),
            surfaceStyle = KeyboardColors.SurfaceStyle.Flat,
            cornerRadius = 2f,
            panel = KeyboardColors.ColorScheme.PanelColors(
                background = 0xFFF2F2F5.toInt(),
                toolbarText = 0xFF232328.toInt(),
                toolbarActived = 0xFF326ED2.toInt(),
                toolbarIcon = 0xFF6E6E78.toInt(),
                candidateBackground = 0xFFFFFFFF.toInt(),
                candidateText = 0xFF232328.toInt(),
                candidateIndex = 0xFF82828C.toInt(),
                candidateDivider = 0x64B4B4BE.toInt(),
                selectedCandidateText = 0xFF326ED2.toInt(),
                toolbarPressed = 0xFF232328.toInt(),
            ),
            pinner = KeyboardColors.ColorScheme.PinnerColors(
                background = 0xFFFFFFFF.toInt(),
                textColor = 0xFF232328.toInt(),
                secondaryTextColor = 0xFF82828C.toInt(),
            ),
            toastBackground = 0xFF3C3C44.toInt(),
            toastText = 0xFFFFFFFF.toInt(),
        ),
    )

    val ALL: List<KeyboardTheme>
        get() = listOf(
            Amoled,
            Light,
            Monet,
            Scenic,
            Glass,
            Minimal,
        ) + SceneryThemes + customThemes
}