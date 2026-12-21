// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.model

import kotlinx.serialization.Serializable

/** Ordered, serializable artwork layers imported from Cskin-style skins. */
@Serializable
data class CskinSkinLayer(
    val type: String,
    /** Surface order; old documents remain foreground by default. */
    val phase: String = "foreground",
    /** Android #AARRGGBB string after source RGBA conversion. */
    val normalColor: String? = null,
    val highlightColor: String? = null,
    val normalImage: SkinImageRef? = null,
    val highlightImage: SkinImageRef? = null,
    val contentMode: ImageContentMode? = null,
    val text: String? = null,
    val fontSize: Double? = null,
    /** Skin-owned font family alias; null leaves the caller's font unchanged. */
    val fontFamily: String? = null,
    val fontWeight: Int? = null,
    val cornerRadius: Double = 0.0,
    val borderWidth: Double = 0.0,
    val borderColor: String? = null,
    val highlightBorderColor: String? = null,
    val lowerEdgeColor: String? = null,
    val highlightLowerEdgeColor: String? = null,
    val shadowColor: String? = null,
    val shadowRadius: Double = 0.0,
    val shadowOffsetX: Double = 0.0,
    val shadowOffsetY: Double = 0.0,
    val insetLeft: Double = 0.0,
    val insetRight: Double = 0.0,
    val insetTop: Double = 0.0,
    val insetBottom: Double = 0.0,
    val biasX: Double = 0.5,
    val biasY: Double = 0.5,
    val offsetX: Double = 0.0,
    val offsetY: Double = 0.0,
    val width: Double? = null,
    val height: Double? = null,
    val z: Double = 0.0,
    val pressedZ: Double? = null,
    val gradientColors: List<String> = emptyList(),
    val highlightGradientColors: List<String> = emptyList(),
    val gradientStops: List<Double> = emptyList(),
    val gradientKind: String = "linear",
    val gradientStartX: Double = 0.0,
    val gradientStartY: Double = 0.0,
    val gradientEndX: Double = 1.0,
    val gradientEndY: Double = 1.0,
)
