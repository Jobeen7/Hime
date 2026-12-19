package com.jobeen.hime.data.theme

import com.jobeen.hime.data.keyboard.theme.FontChoice
import com.jobeen.hime.data.keyboard.theme.KeyboardColors
import com.jobeen.hime.data.keyboard.theme.KeyboardTheme
import com.jobeen.hime.skin.pack.toKeyboardTheme
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class CompactTheme(
    @SerialName("i") val id: String,
    @SerialName("n") val name: String,
    @SerialName("c") val colors: CompactColors,
    /** 每皮按键音（M-I6，可选；空 = 无每皮音）。 */
    @SerialName("ks") val keySounds: CompactKeySounds? = null,
    /** 主题绑定（M-I6，可选；空 = 无绑定）。 */
    @SerialName("bd") val binding: CompactBinding? = null,
) {
    fun toKeyboardTheme(): KeyboardTheme = KeyboardTheme(
        id = sanitizeId(id),
        name = name.trim().take(64).ifBlank { sanitizeId(id) },
        colors = colors.toColorScheme(),
    )

    /** 每皮按键音还原（空 = 无每皮音）。 */
    fun toThemeKeySounds(): com.jobeen.hime.skin.pack.ThemeKeySounds =
        keySounds?.let {
            com.jobeen.hime.skin.pack.ThemeKeySounds(
                click = it.click?.take(256), delete = it.delete?.take(256),
                modifier = it.modifier?.take(256),
                actions = it.actions.entries.take(com.jobeen.hime.base.feedback.ThemeSoundActions.MAX_ACTIONS)
                    .filter { entry -> com.jobeen.hime.base.feedback.ThemeSoundActions.isValid(entry.key) }
                    .associate { entry -> entry.key to entry.value.take(256) },
            )
        } ?: com.jobeen.hime.skin.pack.ThemeKeySounds()

    /** 主题绑定还原（空 = 无绑定）。 */
    fun toThemeBinding(): com.jobeen.hime.skin.pack.ThemeBinding =
        binding?.let {
            com.jobeen.hime.skin.pack.ThemeBinding(
                font = it.font?.let { raw -> FontChoice.parse(raw) },
                fontSet = it.fontSet?.trim()?.take(128)?.takeIf { v -> v.isNotEmpty() },
                iconThemeId = it.iconThemeId?.take(128),
                layoutId = it.layoutId?.take(128),
                sound = if (it.soundEnabled == null && it.soundVolume == null &&
                    it.soundCustomPath == null && it.soundSet == null
                ) {
                    null
                } else {
                    com.jobeen.hime.skin.pack.ThemeSoundBinding(
                        enabled = it.soundEnabled,
                        volume = it.soundVolume,
                        customSoundPath = it.soundCustomPath
                            ?.takeIf { p -> com.jobeen.hime.skin.pack.isSafeRelativeSoundPath(p) },
                        setName = it.soundSet?.trim()?.take(128)
                            ?.takeIf { v -> v.isNotEmpty() },
                    )
                },
            )
        } ?: com.jobeen.hime.skin.pack.ThemeBinding()

    companion object {
        /** 外部主题 id 只留安全字符并限长，防超长/路径形 id 进入存储。 */
        fun sanitizeId(raw: String): String =
            raw.filter { it.isLetterOrDigit() || it == '-' || it == '_' || it == ':' }
                .take(64).trim('-', '_', ':').ifBlank { "imported-theme" }

        /** 背景资产 id 只认安全相对名，非法一律丢弃（回落无背景图）。 */
        fun sanitizeAssetId(raw: String?): String? =
            raw?.trim()?.takeIf {
                it.length in 1..128 && !it.contains("..") &&
                    it.all { c -> c.isLetterOrDigit() || c in "._/-" } &&
                    !it.startsWith("/") && !it.startsWith(".")
            }

        fun from(theme: KeyboardTheme): CompactTheme {
            val colors = theme.colors
            return CompactTheme(
                id = theme.id,
                name = theme.name,
                colors = CompactColors(
                    keyBackground = colors.keyBackground,
                    keyPressed = colors.keyPressed,
                    keyBorderStroke = colors.keyBorderStroke,
                    specialKeyBackground = colors.specialKeyBackground,
                    specialKeyPressed = colors.specialKeyPressed,
                    specialKeyBorderStroke = colors.specialKeyBorderStroke,
                    accentKeyBackground = colors.accentKeyBackground,
                    accentKeyPressed = colors.accentKeyPressed,
                    accentKeyBorderStroke = colors.accentKeyBorderStroke,
                    keyText = colors.keyText,
                    specialKeyText = colors.specialKeyText,
                    accentKeyText = colors.accentKeyText,
                    altText = colors.altText,
                    background = colors.background,
                    surfaceStyle = if (colors.surfaceStyle == KeyboardColors.SurfaceStyle.Flat) {
                        CompactSurfaceStyle.Flat
                    } else {
                        CompactSurfaceStyle.Raised
                    },
                    cornerRadius = colors.cornerRadius,
                    keyHMargin = colors.keyHMargin,
                    keyVMargin = colors.keyVMargin,
                    panel = CompactPanel(
                        background = colors.panel.background,
                        toolbarText = colors.panel.toolbarText,
                        toolbarActived = colors.panel.toolbarActived,
                        toolbarIcon = colors.panel.toolbarIcon,
                        candidateBackground = colors.panel.candidateBackground,
                        candidateText = colors.panel.candidateText,
                        candidateIndex = colors.panel.candidateIndex,
                        candidateDivider = colors.panel.candidateDivider,
                        toolbarPressed = colors.panel.toolbarPressed,
                        selectedCandidateText = colors.panel.selectedCandidateText,
                        candidateComment = colors.panel.candidateComment,
                        candidatePressed = colors.panel.candidatePressed,
                        preferredBackground = colors.panel.preferredBackground,
                        preferredText = colors.panel.preferredText,
                        preferredComment = colors.panel.preferredComment,
                        preferredIndex = colors.panel.preferredIndex,
                        verticalSeparator = colors.panel.verticalSeparator,
                        candidateBarUsesNinePatch = colors.panel.candidateBarUsesNinePatch,
                        floatingCandidatesUseNinePatch = colors.panel.floatingCandidatesUseNinePatch,
                    ),
                    pinner = CompactPinner(
                        background = colors.pinner.background,
                        textColor = colors.pinner.textColor,
                        secondaryTextColor = colors.pinner.secondaryTextColor,
                    ),
                    toastBackground = colors.toastBackground,
                    toastText = colors.toastText,
                    backgroundImageAsset = colors.backgroundImageAsset,
                    backgroundImageMode = colors.backgroundImageMode,
                    glassEnabled = colors.glassEnabled,
                    keyAltText = colors.keyAltText,
                    keyIcon = colors.keyIcon,
                    altKeyIcon = colors.altKeyIcon,
                    accentKeyIcon = colors.accentKeyIcon,
                    spaceKeyText = colors.spaceKeyText,
                    spaceKeyIcon = colors.spaceKeyIcon,
                    backspaceKeyText = colors.backspaceKeyText,
                    backspaceKeyIcon = colors.backspaceKeyIcon,
                    enterKeyNeutralBackground = colors.enterKeyNeutralBackground,
                    enterKeyAccentBackground = colors.enterKeyAccentBackground,
                    enterKeyNeutralText = colors.enterKeyNeutralText,
                    enterKeyAccentText = colors.enterKeyAccentText,
                    candidateTextSizeSp = colors.candidateTextSizeSp,
                    backgroundBlurRadiusDp = colors.backgroundBlurRadiusDp,
                    backgroundBrightness = colors.backgroundBrightness,
                )
            )
        }

        /**
         * M-I6：从主题包构造（配色走 [com.jobeen.hime.skin.pack.toColorScheme]
         * 同一投影；另带每皮按键音与绑定——[KeyboardTheme] 无此两槽，
         * 故只在此入口携带；空包不写字段，旧码 JSON 不变）。
         */
        fun fromPack(pack: com.jobeen.hime.skin.pack.ThemePack): CompactTheme {
            val base = from(pack.toKeyboardTheme())
            return base.copy(
                keySounds = pack.keySounds.takeIf { !it.isEmpty }?.let {
                    CompactKeySounds(
                        click = it.click, delete = it.delete, modifier = it.modifier,
                        actions = it.actions,
                    )
                },
                binding = pack.binding.takeIf { !it.isEmpty }?.let {
                    CompactBinding(
                        font = it.font?.let { choice -> FontChoice.store(choice) },
                        fontSet = it.fontSet,
                        iconThemeId = it.iconThemeId,
                        layoutId = it.layoutId,
                        soundEnabled = it.sound?.enabled,
                        soundVolume = it.sound?.volume,
                        soundCustomPath = it.sound?.customSoundPath,
                        soundSet = it.sound?.setName,
                    )
                },
            )
        }
    }
}

/** 每皮按键音（三档包内相对路径；全空 = 无每皮音）。 */
@Serializable
data class CompactKeySounds(
    @SerialName("c") val click: String? = null,
    @SerialName("d") val delete: String? = null,
    @SerialName("m") val modifier: String? = null,
    @SerialName("a") val actions: Map<String, String> = emptyMap(),
)

/** 主题绑定（字体以 [FontChoice.store] 单串编码；全空 = 无绑定）。 */
@Serializable
data class CompactBinding(
    @SerialName("f") val font: String? = null,
    @SerialName("fs") val fontSet: String? = null,
    @SerialName("i") val iconThemeId: String? = null,
    @SerialName("l") val layoutId: String? = null,
    @SerialName("se") val soundEnabled: Boolean? = null,
    @SerialName("sv") val soundVolume: Int? = null,
    @SerialName("sp") val soundCustomPath: String? = null,
    @SerialName("ss") val soundSet: String? = null,
)

@Serializable
data class CompactColors(
    @SerialName("kb") val keyBackground: Int,
    @SerialName("kp") val keyPressed: Int,
    @SerialName("kbs") val keyBorderStroke: Int,
    @SerialName("skb") val specialKeyBackground: Int,
    @SerialName("skp") val specialKeyPressed: Int,
    @SerialName("skbs") val specialKeyBorderStroke: Int,
    @SerialName("akb") val accentKeyBackground: Int,
    @SerialName("akp") val accentKeyPressed: Int,
    @SerialName("akbs") val accentKeyBorderStroke: Int,
    @SerialName("kt") val keyText: Int,
    @SerialName("skt") val specialKeyText: Int,
    @SerialName("akt") val accentKeyText: Int,
    @SerialName("alt") val altText: Int,
    @SerialName("bg") val background: Int,
    @SerialName("ss") val surfaceStyle: CompactSurfaceStyle = CompactSurfaceStyle.Raised,
    @SerialName("cr") val cornerRadius: Float = 5f,
    @SerialName("hm") val keyHMargin: Float = 3f,
    @SerialName("vm") val keyVMargin: Float = 4f,
    @SerialName("p") val panel: CompactPanel,
    @SerialName("pn") val pinner: CompactPinner,
    @SerialName("tb") val toastBackground: Int? = null,
    @SerialName("tt") val toastText: Int? = null,
    // 原生皮肤字段（旧码缺失时取默认，兼容旧版二维码）
    @SerialName("bi") val backgroundImageAsset: String? = null,
    @SerialName("bm") val backgroundImageMode: String = "fill",
    @SerialName("ge") val glassEnabled: Boolean = false,
    // M-I6：可选角色（8 项）+ 回车两档 + 模糊／亮度（旧码缺失时取默认）。
    @SerialName("kat") val keyAltText: Int? = null,
    @SerialName("kic") val keyIcon: Int? = null,
    @SerialName("aki") val altKeyIcon: Int? = null,
    @SerialName("aci") val accentKeyIcon: Int? = null,
    @SerialName("spt") val spaceKeyText: Int? = null,
    @SerialName("spi") val spaceKeyIcon: Int? = null,
    @SerialName("bst") val backspaceKeyText: Int? = null,
    @SerialName("bsi") val backspaceKeyIcon: Int? = null,
    @SerialName("enb") val enterKeyNeutralBackground: Int? = null,
    @SerialName("eab") val enterKeyAccentBackground: Int? = null,
    @SerialName("ent") val enterKeyNeutralText: Int? = null,
    @SerialName("eat") val enterKeyAccentText: Int? = null,
    @SerialName("bb") val backgroundBlurRadiusDp: Float = 0f,
    /** 候选主文字字号 sp（可选；旧码缺失回基线）。 */
    @SerialName("cts") val candidateTextSizeSp: Float? = null,
    @SerialName("br") val backgroundBrightness: Float = 1f,
) {
    fun toColorScheme(): KeyboardColors.ColorScheme = KeyboardColors.ColorScheme(
        keyBackground = keyBackground,
        keyPressed = keyPressed,
        keyBorderStroke = keyBorderStroke,
        specialKeyBackground = specialKeyBackground,
        specialKeyPressed = specialKeyPressed,
        specialKeyBorderStroke = specialKeyBorderStroke,
        accentKeyBackground = accentKeyBackground,
        accentKeyPressed = accentKeyPressed,
        accentKeyBorderStroke = accentKeyBorderStroke,
        keyText = keyText,
        specialKeyText = specialKeyText,
        accentKeyText = accentKeyText,
        altText = altText,
        background = background,
        surfaceStyle = if (surfaceStyle == CompactSurfaceStyle.Flat) {
            KeyboardColors.SurfaceStyle.Flat
        } else {
            KeyboardColors.SurfaceStyle.Raised
        },
        // 主题可来自二维码/外部文件：数值必须钳制，极端值会让布局计算溢出
        cornerRadius = cornerRadius.coerceIn(0f, 40f),
        keyHMargin = keyHMargin.coerceIn(0f, 20f),
        keyVMargin = keyVMargin.coerceIn(0f, 20f),
        panel = KeyboardColors.ColorScheme.PanelColors(
            background = panel.background,
            toolbarText = panel.toolbarText,
            toolbarActived = panel.toolbarActived,
            toolbarIcon = panel.toolbarIcon,
            candidateBackground = panel.candidateBackground,
            candidateText = panel.candidateText,
            candidateIndex = panel.candidateIndex,
            candidateDivider = panel.candidateDivider,
            toolbarPressed = panel.toolbarPressed,
            selectedCandidateText = panel.selectedCandidateText,
            candidateComment = panel.candidateComment,
            candidatePressed = panel.candidatePressed,
            preferredBackground = panel.preferredBackground,
            preferredText = panel.preferredText,
            preferredComment = panel.preferredComment,
            preferredIndex = panel.preferredIndex,
            verticalSeparator = panel.verticalSeparator,
            candidateBarUsesNinePatch = panel.candidateBarUsesNinePatch,
            floatingCandidatesUseNinePatch = panel.floatingCandidatesUseNinePatch,
        ),
        pinner = KeyboardColors.ColorScheme.PinnerColors(
            background = pinner.background,
            textColor = pinner.textColor,
            secondaryTextColor = pinner.secondaryTextColor,
        ),
        toastBackground = toastBackground ?: specialKeyBackground,
        toastText = toastText ?: keyText,
        backgroundImageAsset = CompactTheme.sanitizeAssetId(backgroundImageAsset),
        backgroundImageMode = backgroundImageMode.trim().lowercase()
            .takeIf { it in setOf("fill", "fit", "crop", "stretch", "center", "tile") } ?: "fill",
        glassEnabled = glassEnabled,
        keyAltText = keyAltText,
        keyIcon = keyIcon,
        altKeyIcon = altKeyIcon,
        accentKeyIcon = accentKeyIcon,
        spaceKeyText = spaceKeyText,
        spaceKeyIcon = spaceKeyIcon,
        backspaceKeyText = backspaceKeyText,
        backspaceKeyIcon = backspaceKeyIcon,
        enterKeyNeutralBackground = enterKeyNeutralBackground,
        enterKeyAccentBackground = enterKeyAccentBackground,
        enterKeyNeutralText = enterKeyNeutralText,
        enterKeyAccentText = enterKeyAccentText,
        candidateTextSizeSp = candidateTextSizeSp?.coerceIn(8f, 28f),
        backgroundBlurRadiusDp = backgroundBlurRadiusDp.coerceIn(0f, 25f),
        backgroundBrightness = backgroundBrightness.coerceIn(0f, 2f),
    )
}

@Serializable
enum class CompactSurfaceStyle {
    Raised,
    Flat,
}

@Serializable
data class CompactPanel(
    @SerialName("bg") val background: Int,
    @SerialName("tt") val toolbarText: Int,
    @SerialName("ta") val toolbarActived: Int,
    @SerialName("ti") val toolbarIcon: Int,
    @SerialName("cb") val candidateBackground: Int,
    @SerialName("ct") val candidateText: Int,
    @SerialName("ci") val candidateIndex: Int,
    @SerialName("cd") val candidateDivider: Int,
    @SerialName("tp") val toolbarPressed: Int,
    @SerialName("sct") val selectedCandidateText: Int = candidateText,
    // 候选细色（旧码缺失回落 null，兼容旧版二维码）。
    @SerialName("cc") val candidateComment: Int? = null,
    @SerialName("cp") val candidatePressed: Int? = null,
    @SerialName("pb") val preferredBackground: Int? = null,
    @SerialName("pt") val preferredText: Int? = null,
    @SerialName("pc") val preferredComment: Int? = null,
    @SerialName("pi") val preferredIndex: Int? = null,
    @SerialName("vs") val verticalSeparator: Int? = null,
    /** §3.2-12 候选栏用点九贴图（缺失 = 关，兼容旧码）。 */
    @SerialName("cb9") val candidateBarUsesNinePatch: Boolean = false,
    /** §3.2-12 悬浮候选窗用点九贴图（缺失 = 关，兼容旧码）。 */
    @SerialName("fc9") val floatingCandidatesUseNinePatch: Boolean = false,
)

@Serializable
data class CompactPinner(
    @SerialName("bg") val background: Int,
    @SerialName("tc") val textColor: Int,
    @SerialName("stc") val secondaryTextColor: Int,
)
