package com.hushbox.app.widget

import androidx.compose.ui.graphics.Color
import com.hushbox.app.R
import org.junit.Assert.assertEquals
import org.junit.Test

class HushboxSummaryWidgetTest {

    @Test
    fun `content height is capped at width divided by 4 when the widget is resized taller`() {
        val heightDp = computeSummaryContentHeightDp(widgetWidthDp = 160f, widgetHeightDp = 120f)

        assertEquals(40f, heightDp, 0.001f)
    }

    @Test
    fun `content height matches the actual widget height when not resized taller than one cell`() {
        val heightDp = computeSummaryContentHeightDp(widgetWidthDp = 160f, widgetHeightDp = 40f)

        assertEquals(40f, heightDp, 0.001f)
    }

    @Test
    fun `content height matches the actual widget height at the exact one-cell boundary`() {
        val heightDp = computeSummaryContentHeightDp(widgetWidthDp = 200f, widgetHeightDp = 50f)

        assertEquals(50f, heightDp, 0.001f)
    }

    @Test
    fun `minutes saved text rounds to the nearest minute and appends the minute mark`() {
        assertEquals("0′", formatMinutesSavedText(timeSavedMs = 20_000L))
        assertEquals("2′", formatMinutesSavedText(timeSavedMs = 90_000L))
        assertEquals("12′", formatMinutesSavedText(timeSavedMs = 720_000L))
    }

    @Test
    fun `streak text is a dash when there is not enough history`() {
        assertEquals("—", formatStreakText(calmStreakDays = null))
    }

    @Test
    fun `streak text is the day count when there is enough history`() {
        assertEquals("5", formatStreakText(calmStreakDays = 5))
    }

    @Test
    fun `change text is a dash when there is not enough history`() {
        assertEquals("—", formatChangeText(changeVsYesterdayPercent = null))
    }

    @Test
    fun `change text is an unsigned percent, direction is carried by the trend icon`() {
        assertEquals("50%", formatChangeText(changeVsYesterdayPercent = 50))
        assertEquals("23%", formatChangeText(changeVsYesterdayPercent = -23))
        assertEquals("0%", formatChangeText(changeVsYesterdayPercent = 0))
        assertEquals("116%", formatChangeText(changeVsYesterdayPercent = 116))
    }

    @Test
    fun `segment width subtracts horizontal padding and splits into four columns`() {
        assertEquals(35f, computeSummarySegmentWidthDp(availableWidthDp = 160f), 0.001f)
        assertEquals(70f, computeSummarySegmentWidthDp(availableWidthDp = 300f), 0.001f)
    }

    @Test
    fun `value font stays at 18sp when the icon and characters fit at full size`() {
        // 20 + 4 + 2*18 = 60, колонка 80dp — запас есть.
        assertEquals(18f, computeSummaryValueFontSizeSp(segmentWidthDp = 80f, valueCharCount = 2), 0.001f)
    }

    @Test
    fun `value font shrinks so a four-character percent fits next to the icon`() {
        // «116%»: бюджет текста = 72 - 20 - 4 = 48, кегль = 48/4 = 12.
        val fontSize = computeSummaryValueFontSizeSp(segmentWidthDp = 72f, valueCharCount = 4)

        assertEquals(12f, fontSize, 0.001f)
        val usedWidthDp = 20f + 4f + 4f * fontSize
        assertEquals(72f, usedWidthDp, 0.001f)
    }

    @Test
    fun `value font never exceeds 18sp even in a very wide column`() {
        assertEquals(18f, computeSummaryValueFontSizeSp(segmentWidthDp = 200f, valueCharCount = 4), 0.001f)
    }

    @Test
    fun `value font never drops below 8sp on a tiny column`() {
        assertEquals(8f, computeSummaryValueFontSizeSp(segmentWidthDp = 20f, valueCharCount = 4), 0.001f)
    }

    @Test
    fun `trend icon is mode standby when there is not enough history`() {
        assertEquals(R.drawable.ic_widget_mode_standby, selectTrendIconRes(changeVsYesterdayPercent = null))
    }

    @Test
    fun `trend icon is mode standby for exactly zero change`() {
        assertEquals(R.drawable.ic_widget_mode_standby, selectTrendIconRes(changeVsYesterdayPercent = 0))
    }

    @Test
    fun `trend icon points up for positive change and down for negative change`() {
        assertEquals(R.drawable.ic_widget_trend_up, selectTrendIconRes(changeVsYesterdayPercent = 1))
        assertEquals(R.drawable.ic_widget_trend_down, selectTrendIconRes(changeVsYesterdayPercent = -1))
    }

    @Test
    fun `trend accent is white when the day is not noisy or history is insufficient`() {
        assertEquals(Color.White, selectTrendAccentColor(isNoisyDay = false))
        assertEquals(Color.White, selectTrendAccentColor(isNoisyDay = null))
    }

    @Test
    fun `trend accent is orange only when the day is explicitly marked noisy`() {
        assertEquals(NOISY_COLOR, selectTrendAccentColor(isNoisyDay = true))
    }

}
