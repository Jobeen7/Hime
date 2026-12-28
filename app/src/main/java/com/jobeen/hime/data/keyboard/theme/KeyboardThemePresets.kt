package com.jobeen.hime.data.keyboard.theme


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
            Glass,
            Minimal,
        ) + customThemes
}