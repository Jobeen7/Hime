// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.ui.theme

import android.graphics.Bitmap
import androidx.appcompat.content.res.AppCompatResources
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.core.graphics.drawable.toBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 桌面图标 painter：mipmap 图标在 API 26+ 是 adaptive-icon XML，
 * painterResource 只认矢量与光栅图，传它必崩（v0.0.1.4 点“键盘皮肤”
 * 闪退）；这里把 drawable 光栅化成位图再画。G3-P3-3：手写光栅化
 * 改 androidx core-ktx 官方 Drawable.toBitmap()（等价光栅化，内置
 * 空 drawable 兜底），不再自己画。图取不到时画空白位图，不抛错。
 */
@Composable
fun rememberLauncherIconPainter(slug: String, size: Dp = 32.dp): Painter {
    val context = LocalContext.current
    val density = LocalDensity.current
    val sizePx = with(density) { size.roundToPx() }.coerceAtLeast(1)
    val bitmap = remember(slug, sizePx) {
        AppCompatResources.getDrawable(context, LauncherIcon.iconRes(context, slug))
            ?.toBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
            ?: Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    }
    return remember(bitmap) { BitmapPainter(bitmap.asImageBitmap()) }
}
