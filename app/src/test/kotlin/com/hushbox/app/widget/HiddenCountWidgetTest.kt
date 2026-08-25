package com.hushbox.app.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HiddenCountWidgetTest {

    @Test
    fun `border is 10 percent of the given dimension`() {
        assertEquals(4f, computeWidgetBorderDp(40f), 0.001f)
        assertEquals(10f, computeWidgetBorderDp(100f), 0.001f)
    }

    @Test
    fun `border is zero for zero dimension`() {
        assertEquals(0f, computeWidgetBorderDp(0f), 0.001f)
    }

    @Test
    fun `font size fits three digits within the available width`() {
        val availableWidthDp = 90f
        val availableHeightDp = 90f

        val fontSize = computeWidgetFontSizeSp(availableWidthDp, availableHeightDp)

        assertTrue("font size $fontSize must fit three digits in $availableWidthDp dp", fontSize * 3f <= availableWidthDp + 0.001f)
    }

    @Test
    fun `width-based limit wins when width is the tightest constraint`() {
        val fontSize = computeWidgetFontSizeSp(availableWidthDp = 30f, availableHeightDp = 100f)

        assertEquals(10f, fontSize, 0.001f)
    }

    @Test
    fun `height-based limit wins when height is the tightest constraint`() {
        val fontSize = computeWidgetFontSizeSp(availableWidthDp = 200f, availableHeightDp = 40f)

        assertEquals(12f, fontSize, 0.001f)
    }

    @Test
    fun `font size never exceeds max cap`() {
        val fontSize = computeWidgetFontSizeSp(availableWidthDp = 1000f, availableHeightDp = 1000f)

        assertEquals(34f, fontSize, 0.001f)
    }

    @Test
    fun `font size never drops below min floor on tiny sizes`() {
        val fontSize = computeWidgetFontSizeSp(availableWidthDp = 1f, availableHeightDp = 1f)

        assertEquals(8f, fontSize, 0.001f)
    }

    @Test
    fun `shield side leaves 10 percent margin top and bottom when width is not the limit`() {
        val shieldSideDp = computeWidgetShieldSideDp(availableWidthDp = 100f, availableHeightDp = 50f)

        assertEquals(40f, shieldSideDp, 0.001f)
    }

    @Test
    fun `shield side is clamped to available width on wide shapes`() {
        val shieldSideDp = computeWidgetShieldSideDp(availableWidthDp = 30f, availableHeightDp = 50f)

        assertEquals(30f, shieldSideDp, 0.001f)
    }

    @Test
    fun `text bottom padding raises digit by 2point5 percent of height`() {
        val availableHeightDp = 50f
        val paddingDp = computeWidgetTextBottomPaddingDp(availableHeightDp)

        assertEquals(2.5f, paddingDp, 0.001f)
    }

    @Test
    fun `unread dot padding sits 30 percent above the midpoint of background and digit bottom edges`() {
        // Нижняя граница фона на availableHeightDp=50: -50/2 = -25 dp от центра.
        // Нижняя граница цифры при shieldSideDp=40, fontSize=12: 40*0.025 - 12/2 = -5 dp от центра.
        // Отрезок: -5 - (-25) = 20 dp. Позиция: -25 + 0.8*20 = -9 dp, padding = удвоенное значение
        // с обратным знаком.
        val paddingDp = computeUnreadDotTopPaddingDp(availableHeightDp = 50f, shieldSideDp = 40f, digitFontSizeSp = 12f)

        assertEquals(18f, paddingDp, 0.01f)
    }

    @Test
    fun `unread dot padding scales up with the background, shield and font size`() {
        val smallPaddingDp = computeUnreadDotTopPaddingDp(availableHeightDp = 50f, shieldSideDp = 40f, digitFontSizeSp = 12f)
        val largePaddingDp = computeUnreadDotTopPaddingDp(availableHeightDp = 100f, shieldSideDp = 80f, digitFontSizeSp = 24f)

        assertTrue(largePaddingDp > smallPaddingDp)
    }
}
