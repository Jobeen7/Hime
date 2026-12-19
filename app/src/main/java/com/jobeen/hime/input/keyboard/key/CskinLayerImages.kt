// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.input.keyboard.key

import com.jobeen.hime.skin.model.ImageContentMode
import com.jobeen.hime.skin.model.SkinImageRef
import com.jobeen.hime.skin.model.CskinSkinLayer

/** A drawable includes its image fit; sharing only by asset/frame loses that fit. */
internal data class CskinLayerImageKey(val ref: SkinImageRef, val mode: ImageContentMode)

internal fun cskinLayerImageKey(ref: SkinImageRef?, layer: CskinSkinLayer): CskinLayerImageKey? =
    ref?.let { CskinLayerImageKey(it, layer.contentMode ?: ImageContentMode.SCALE_TO_FILL) }
