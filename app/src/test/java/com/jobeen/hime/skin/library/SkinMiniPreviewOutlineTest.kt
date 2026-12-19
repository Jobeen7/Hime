package com.jobeen.hime.skin.library

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Test

class SkinMiniPreviewOutlineTest {
    @Test
    fun darkKeycapsReceiveLightThumbnailEdges() {
        val outline = miniPreviewOutlineColor(Color(0xFF181A1D))

        assertEquals(Color.White, outline.copy(alpha = 1f))
        assertEquals(0.40f, outline.alpha, 0.0001f)
    }

    @Test
    fun lightKeycapsReceiveDarkThumbnailEdges() {
        val outline = miniPreviewOutlineColor(Color(0xFFF5F4EF))

        assertEquals(Color.Black, outline.copy(alpha = 1f))
        // Compose Color quantizes alpha to 8 bits: 0.28 * 255 = 71 -> 71/255.
        assertEquals(0.28f, outline.alpha, 0.01f)
    }
}
