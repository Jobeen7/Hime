// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.image

internal fun backgroundGradientEnd(direction: String?, width: Float, height: Float): Pair<Float, Float> =
    when (direction) {
        "horizontal" -> width to 0f
        "diagonal" -> width to height
        else -> 0f to height
    }

internal fun alignedBackgroundImageFrame(
    srcWidth: Float, srcHeight: Float, width: Float, height: Float, align: String?,
): BackgroundStudioLogic.Frame = BackgroundStudioLogic.place(
    srcWidth, srcHeight, width, height,
    BackgroundStudioLogic.Placement(
        fit = "cover", alignY = when (align) { "top" -> 0f; "bottom" -> 1f; else -> .5f },
    ),
)
