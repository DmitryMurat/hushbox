package com.hushbox.app.widget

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
    fun `background is calm when the day is not noisy or history is insufficient`() {
        assertEquals(CALM_COLOR, selectBackgroundColor(isNoisyDay = false))
        assertEquals(CALM_COLOR, selectBackgroundColor(isNoisyDay = null))
    }

    @Test
    fun `background is noisy only when the day is explicitly marked noisy`() {
        assertEquals(NOISY_COLOR, selectBackgroundColor(isNoisyDay = true))
    }

    @Test
    fun `hidden label has no marker when there is no unread hidden notification today`() {
        assertEquals("Скрыто", formatHiddenLabelText("Скрыто", hasUnreadToday = false))
    }

    @Test
    fun `hidden label is prefixed with a dot marker when there is an unread hidden notification today`() {
        assertEquals("● Скрыто", formatHiddenLabelText("Скрыто", hasUnreadToday = true))
    }
}
