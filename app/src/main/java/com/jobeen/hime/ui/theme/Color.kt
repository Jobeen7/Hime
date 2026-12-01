package com.jobeen.hime.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * M3 配色方案（2026-12-01 token 冻结后值）。
 * 浅色：UI UX Pro Max 配色 No.36 Real Estate/Property 全套（统一方案 §3.1），
 * 次要青取 No.16 Primary #0D9488（其上不许放白字，配黑字 #000000）。
 * 深色：按 quick-reference §6 `color-dark-mode` 规则派生（同色系去饱和/提亮的
 * tonal 变体，不反色），对比度已实算（统一方案 §3.2 + 定案③④）：
 * 深主色取仓库已有值 #2DD4BF（青 400），深信息蓝取 #38BDF8
 *（#0369A1 在深底仅 3.01:1 不达标）；深页底 #121917 / 深卡 #1F2624 /
 * 深正文 #E4EFED / 深错误 #FFB4AB 沿用现有值（全部 ≥8.6:1）。
 * 莫奈卡面色（LocalMonetCardColor）保留：静态回落值即新卡面值
 *（浅 #FFFFFF / 深 #1F2624），见 Theme.kt 定案①。
 */
val PrimaryLight = Color(0xFF0F766E)
val OnPrimaryLight = Color(0xFFFFFFFF)
val PrimaryContainerLight = Color(0xFFA8EFE6)
val OnPrimaryContainerLight = Color(0xFF00312C)
val SecondaryLight = Color(0xFF14B8A6)
val OnSecondaryLight = Color(0xFF0F172A)
val SecondaryContainerLight = Color(0xFFCFE9E4)
val OnSecondaryContainerLight = Color(0xFF06201C)
val TertiaryLight = Color(0xFF0369A1)
val OnTertiaryLight = Color(0xFFFFFFFF)
val TertiaryContainerLight = Color(0xFFD6E5F0)
val OnTertiaryContainerLight = Color(0xFF0B1F2A)
val ErrorLight = Color(0xFFDC2626)
val OnErrorLight = Color(0xFFFFFFFF)
val ErrorContainerLight = Color(0xFFFFDAD6)
val OnErrorContainerLight = Color(0xFF410002)
val BackgroundLight = Color(0xFFF0FDFA)
val OnBackgroundLight = Color(0xFF134E4A)
val SurfaceLight = Color(0xFFFFFFFF)
val OnSurfaceLight = Color(0xFF134E4A)
val SurfaceContainerLight = Color(0xFFFFFFFF)
val SurfaceVariantLight = Color(0xFFE8F0F3)
val OnSurfaceVariantLight = Color(0xFF475569)
val OutlineLight = Color(0xFFBFCECD)
val OutlineVariantLight = Color(0xFF99F6E4)
val PrimaryDark = Color(0xFF2DD4BF)
val OnPrimaryDark = Color(0xFF134E4A)
val PrimaryContainerDark = Color(0xFF005049)
val OnPrimaryContainerDark = Color(0xFFA8EFE6)
val SecondaryDark = Color(0xFF14B8A6)
val OnSecondaryDark = Color(0xFF0F172A)
val SecondaryContainerDark = Color(0xFF354B48)
val OnSecondaryContainerDark = Color(0xFFCFE9E4)
val TertiaryDark = Color(0xFF38BDF8)
val OnTertiaryDark = Color(0xFF0F172A)
val TertiaryContainerDark = Color(0xFF394A57)
val OnTertiaryContainerDark = Color(0xFFD6E5F0)
val ErrorDark = Color(0xFFFFB4AB)
val OnErrorDark = Color(0xFF690005)
val ErrorContainerDark = Color(0xFF93000A)
val OnErrorContainerDark = Color(0xFFFFDAD6)
val BackgroundDark = Color(0xFF121917)
val OnBackgroundDark = Color(0xFFE4EFED)
val SurfaceDark = Color(0xFF1F2624)
val OnSurfaceDark = Color(0xFFE4EFED)
val SurfaceContainerDark = Color(0xFF1F2624)
val SurfaceVariantDark = Color(0xFF2A3331)
val OnSurfaceVariantDark = Color(0xFFB5C5C2)
val OutlineDark = Color(0xFF4E6560)
val OutlineVariantDark = Color(0xFF2A3331)

val SurfaceContainerLowestLight = Color(0xFFFFFFFF)
val SurfaceContainerLowLight = Color(0xFFFFFFFF)
val SurfaceContainerHighLight = Color(0xFFD9EDEA)
val SurfaceContainerHighestLight = Color(0xFFD9EDEA)
val SurfaceContainerLowestDark = Color(0xFF0D1312)
val SurfaceContainerLowDark = Color(0xFF1F2624)
val SurfaceContainerHighDark = Color(0xFF2A3331)
val SurfaceContainerHighestDark = Color(0xFF2A3331)

// 统一方案 §3.1 / §3.2 的非 M3 槽位 token（SettingsMetrics 引用）。
val AccentBlueLight = Color(0xFF0369A1) // 信息/链接蓝（No.36 Accent，白字 5.93:1）
val AccentBlueDark = Color(0xFF38BDF8) // 深信息蓝（提亮变体，深底上 8.33:1）
val RingLight = Color(0xFF0F766E) // 焦点环浅色（No.36 Ring）
val RingDark = Color(0xFF2DD4BF) // 焦点环深色
val SecondaryTeal = Color(0xFF0D9488) // 次要青（No.16 Primary，hover/按下/次要强调）
val OnSecondaryTeal = Color(0xFF000000) // 次要青上文字（白字 3.74:1 不达标，配黑字）
// 警告色（定案②）：仓库无警告色字段；浅色 amber-700 #B45309
//（#F0FDFA 上 4.81:1、卡面 #FFFFFF 上 5.02:1），深色 #FBBF24（深底上 10.69:1）。
val WarningLight = Color(0xFFB45309)
val WarningDark = Color(0xFFFBBF24)
