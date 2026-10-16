package com.hushbox.app.widget

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import org.junit.Assert.assertEquals
import org.junit.Test

class WidgetAppearanceTest {

    @Test
    fun `missing values keep the current blue background and white text`() {
        val appearance = resolveWidgetAppearance(
            fontFamily = null,
            fontColorArgb = null,
            iconColorArgb = null,
            backgroundColorArgb = null,
            transparencyPercent = null,
        )

        assertEquals(WidgetFont.SANS.family, appearance.fontFamily)
        assertEquals(Color.White.toArgb(), appearance.fontColorArgb)
        assertEquals(Color.White.toArgb(), appearance.iconColorArgb)
        assertEquals(DEFAULT_WIDGET_BACKGROUND_ARGB, appearance.backgroundColorArgb)
        assertEquals(DEFAULT_WIDGET_TRANSPARENCY_PERCENT, appearance.transparencyPercent)
        assertEquals(0.4f, widgetBackgroundAlpha(appearance.transparencyPercent), 0.001f)
    }

    @Test
    fun `unknown font falls back to sans-serif`() {
        val appearance = resolveWidgetAppearance(
            fontFamily = "not-a-font",
            fontColorArgb = Color.Black.toArgb(),
            iconColorArgb = NOISY_COLOR.toArgb(),
            backgroundColorArgb = NOISY_COLOR.toArgb(),
            transparencyPercent = 40,
        )

        assertEquals(WidgetFont.SANS.family, appearance.fontFamily)
        assertEquals(Color.Black.toArgb(), appearance.fontColorArgb)
        assertEquals(NOISY_COLOR.toArgb(), appearance.iconColorArgb)
        assertEquals(NOISY_COLOR.toArgb(), appearance.backgroundColorArgb)
        assertEquals(0.6f, appearance.backgroundColor().alpha, 0.001f)
    }

    @Test
    fun `transparency is clamped and only the background fades`() {
        assertEquals(0f, widgetBackgroundAlpha(140), 0.001f)
        assertEquals(1f, widgetBackgroundAlpha(-10), 0.001f)

        val appearance = resolveWidgetAppearance(
            fontFamily = WidgetFont.SERIF.family,
            fontColorArgb = Color.White.toArgb(),
            iconColorArgb = Color.White.toArgb(),
            backgroundColorArgb = CALM_COLOR.toArgb(),
            transparencyPercent = 140,
        )

        assertEquals(100, appearance.transparencyPercent)
        assertEquals(0f, appearance.backgroundColor().alpha, 0.001f)
        assertEquals(1f, appearance.contentColor().alpha, 0.001f)
    }
}
