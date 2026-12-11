package com.jobeen.hime.ui.theme

import android.annotation.SuppressLint
import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.jobeen.hime.data.manager.KeyboardManager.Theme.MODE_DARK
import com.jobeen.hime.data.manager.KeyboardManager.Theme.MODE_LIGHT
import com.jobeen.hime.ui.theme.prism.LocalPrismAmbient
import com.jobeen.hime.ui.theme.prism.PrismAmbient
import com.jobeen.hime.ui.theme.prism.PrismTheme
import com.jobeen.hime.ui.theme.prism.PrismThemeCrossFade
import com.jobeen.hime.ui.theme.prism.PrismType
import com.jobeen.hime.ui.theme.prism.defaultAmbient
import com.jobeen.hime.ui.theme.prism.prismColorsOf

object ExpressiveShapes {
    val extraSmall = RoundedCornerShape(4.dp)
    val small = RoundedCornerShape(8.dp)
    val medium = RoundedCornerShape(12.dp)
    val large = RoundedCornerShape(20.dp)
    val extraLarge = RoundedCornerShape(28.dp)
}

private val LightColorScheme = lightColorScheme(
    primary = PrimaryLight,
    onPrimary = OnPrimaryLight,
    primaryContainer = PrimaryContainerLight,
    onPrimaryContainer = OnPrimaryContainerLight,

    secondary = SecondaryLight,
    onSecondary = OnSecondaryLight,
    secondaryContainer = SecondaryContainerLight,
    onSecondaryContainer = OnSecondaryContainerLight,

    tertiary = TertiaryLight,
    onTertiary = OnTertiaryLight,
    tertiaryContainer = TertiaryContainerLight,
    onTertiaryContainer = OnTertiaryContainerLight,

    error = ErrorLight,
    onError = OnErrorLight,
    errorContainer = ErrorContainerLight,
    onErrorContainer = OnErrorContainerLight,

    background = BackgroundLight,
    onBackground = OnBackgroundLight,

    surface = SurfaceLight,
    onSurface = OnSurfaceLight,

    surfaceContainer = SurfaceContainerLight,
    surfaceContainerLowest = SurfaceContainerLowestLight,
    surfaceContainerLow = SurfaceContainerLowLight,
    surfaceContainerHigh = SurfaceContainerHighLight,
    surfaceContainerHighest = SurfaceContainerHighestLight,

    surfaceVariant = SurfaceVariantLight,
    onSurfaceVariant = OnSurfaceVariantLight,

    outline = OutlineLight,
    outlineVariant = OutlineVariantLight,
)

private val DarkColorScheme = darkColorScheme(
    primary = PrimaryDark,
    onPrimary = OnPrimaryDark,
    primaryContainer = PrimaryContainerDark,
    onPrimaryContainer = OnPrimaryContainerDark,

    secondary = SecondaryDark,
    onSecondary = OnSecondaryDark,
    secondaryContainer = SecondaryContainerDark,
    onSecondaryContainer = OnSecondaryContainerDark,

    tertiary = TertiaryDark,
    onTertiary = OnTertiaryDark,
    tertiaryContainer = TertiaryContainerDark,
    onTertiaryContainer = OnTertiaryContainerDark,

    error = ErrorDark,
    onError = OnErrorDark,
    errorContainer = ErrorContainerDark,
    onErrorContainer = OnErrorContainerDark,

    background = BackgroundDark,
    onBackground = OnBackgroundDark,

    surface = SurfaceDark,
    onSurface = OnSurfaceDark,

    surfaceContainer = SurfaceContainerDark,
    surfaceContainerLowest = SurfaceContainerLowestDark,
    surfaceContainerLow = SurfaceContainerLowDark,
    surfaceContainerHigh = SurfaceContainerHighDark,
    surfaceContainerHighest = SurfaceContainerHighestDark,

    surfaceVariant = SurfaceVariantDark,
    onSurfaceVariant = OnSurfaceVariantDark,

    outline = OutlineDark,
    outlineVariant = OutlineVariantDark,
)

private val ExpressiveShapesScheme = Shapes(
    extraSmall = ExpressiveShapes.extraSmall,
    small = ExpressiveShapes.small,
    medium = ExpressiveShapes.medium,
    large = ExpressiveShapes.large,
    extraLarge = ExpressiveShapes.extraLarge,
)

/**
 * 分组卡片面：全部设置页的分组卡片用此色（＝colorScheme.surface）。
 * 莫奈模式下 colorScheme 本身是动态配色，卡片面随壁纸变；非莫奈
 * 模式下取静态配色的 surface。未被 ImeTheme 包裹时默认浅色静态色
 * （安全值，永不透明）。弹出卡片（SettingsDialog）不用此色，改用
 * surfaceContainerHigh，与框内分区卡（surface）分两层色阶。
 */
val LocalMonetCardColor = compositionLocalOf { SurfaceContainerLight }

/**
 * primary 上的文字色：黑白取对比度高者。WCAG 相对亮度下黑白交叉点
 * L = √0.0525 − 0.05 ≈ 0.1791（(L+0.05)/0.05 = 1.05/(L+0.05)），
 * 阈值取交叉点保证任一 primary 对比度 ≥4.58。旧阈值 0.55 过高，
 * 深色品牌色 #5FD3C4（L≈0.53）误取白字、对比度只有 1.81
 * （深审 A 组 P1-2）；逐套配色由 PaletteContrastTest 守卫。
 */
internal fun onPrimaryFor(primary: Color): Color =
    if (primary.luminance() > 0.1791f) Color.Black else Color.White

@SuppressLint("ContextCastToActivity")
@Composable
fun ImeTheme(
    themeMode: Int = 0,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val darkTheme = when (themeMode) {
        MODE_LIGHT -> false
        MODE_DARK -> true
        else -> isSystemInDarkTheme()
    }

    // 主题设置（主题色／纯黑／字号）在这里统一进渲染，组件层不用感知。
    val context = LocalContext.current
    HimeThemeSettings.ensureLoaded(context)
    val palette = HimeThemeSettings.palette
    // 莫奈：壁纸取色，不管调用方传没传 dynamicColor 都走动态色。
    val useDynamic = (dynamicColor || palette.dynamic) &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    val baseScheme = when {
        useDynamic -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }
    // 莫奈时强调色本身就是壁纸主色，再覆盖等于把动态色改回固定色。
    // 默认品牌配色的 accent／accentLight 即 Color.kt 的 PrimaryDark／
    // PrimaryLight，primary 不变；onPrimary 按实际 primary（分深浅）
    // 的 WCAG 相对亮度取黑白，见 onPrimaryFor。
    val primary = if (darkTheme) palette.accent else palette.accentLight
    val colorScheme = if (useDynamic) {
        baseScheme
    } else {
        baseScheme.copy(
            primary = primary,
            onPrimary = onPrimaryFor(primary),
        )
    }

    // 纯黑：深色页面底色压到 #000，极光场同时关掉（下方 ambient 全黑）。
    val pureBlack = HimeThemeSettings.pureBlack && darkTheme
    val pageScheme = if (pureBlack) {
        colorScheme.copy(background = Color.Black, surface = Color.Black)
    } else {
        colorScheme
    }

    // 四级表面＋文字色：由当前配色推导，主题色/莫奈切换后自动跟随。
    val prismColors = prismColorsOf(pageScheme)
    val prismAmbient = remember(prismColors, pageScheme.primary, pureBlack) {
        if (pureBlack) {
            PrismAmbient(
                base = Color.Black,
                topWash = Color.Black,
                blobs = emptyList(),
            )
        } else {
            defaultAmbient(prismColors, pageScheme.primary)
        }
    }

    // 字号：只改 fontScale，不动 density —— 布局尺寸不变，只有文字缩放。
    val baseDensity = LocalDensity.current

    // 卡片面：分组卡＝colorScheme.surface（莫奈模式下经动态配色随壁纸变），
    // 弹出卡＝surfaceContainerHigh；页面用 background，靠色阶分层。
    CompositionLocalProvider(
        LocalMonetCardColor provides pageScheme.surface,
        PrismTheme.LocalColors provides prismColors,
        PrismTheme.LocalType provides PrismType.Default,
        LocalPrismAmbient provides prismAmbient,
    ) {
        MaterialTheme(
            colorScheme = pageScheme,
            typography = Typography,
            shapes = ExpressiveShapesScheme,
        ) {
            CompositionLocalProvider(
                LocalDensity provides Density(
                    baseDensity.density,
                    baseDensity.fontScale * HimeThemeSettings.textScale,
                ),
                // 默认文字色统一到 onSurface。PrismCard / GlassSurface 是
                // 自绘的 Box，不是 Material3 的 Surface，不会设置
                // LocalContentColor，于是任何没写 color 的 Text 都退化成
                // 框架默认的近黑色——深色底上黑字。在主题根节点给一次，
                // 所有没显式指定颜色的文字就都对齐了；Surface / Button
                // 这类组件仍会用自己的 contentColorFor 覆盖，不受影响。
                LocalContentColor provides pageScheme.onSurface,
                content = {
                    // 主题／配色切换：旧底色 200ms 淡出，不是硬切一帧。
                    PrismThemeCrossFade(
                        fadeKey = Triple(darkTheme, palette.key, pureBlack),
                        scrimColor = pageScheme.background,
                        content = content,
                    )
                },
            )
        }
    }

    val activity = context as? Activity
    SideEffect {
        activity?.window?.let { window ->
            val bgColor = pageScheme.background.toArgb()
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                @Suppress("DEPRECATION")
                window.statusBarColor = bgColor
                @Suppress("DEPRECATION")
                window.navigationBarColor = bgColor
            }
            WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars =
                !darkTheme
        }
    }
}
