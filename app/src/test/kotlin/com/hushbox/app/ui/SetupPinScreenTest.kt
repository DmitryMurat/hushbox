package com.hushbox.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.hushbox.app.ui.theme.HushboxTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/**
 * Регрессия: SetupPinScreen раньше рисовал заголовок без обёртки Surface, из-за чего
 * LocalContentColor оставался жёстким Color.Black (дефолт Material3 вне Surface) — на реальном
 * устройстве это накладывалось на тёмный android:windowBackground активности и заголовок был не
 * виден. Тестовый хост Robolectric не применяет тему активности приложения, поэтому фон под
 * экраном красим вручную через Modifier.background (а не Surface — она сама выставляет
 * LocalContentColor и замаскировала бы регрессию), имитируя именно android:windowBackground.
 * Затем проверяем контраст реально отрисованных пикселей заголовка, а не только структурное
 * assertIsDisplayed (который проходит, даже если текст того же цвета, что и фон).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SetupPinScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun luminanceRange(): Float {
        val pixelMap = composeRule.onNodeWithText("Enter new PIN").captureToImage().toPixelMap()
        var min = 1f
        var max = 0f
        for (x in 0 until pixelMap.width) {
            for (y in 0 until pixelMap.height) {
                val c = pixelMap[x, y]
                val luminance = 0.299f * c.red + 0.587f * c.green + 0.114f * c.blue
                if (luminance < min) min = luminance
                if (luminance > max) max = luminance
            }
        }
        return max - min
    }

    @Test
    fun `title has visible contrast against a dark windowBackground`() {
        composeRule.setContent {
            Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
                HushboxTheme(darkTheme = true) {
                    SetupPinScreen(
                        onPinConfirmed = {},
                        titleEnter = "Enter new PIN",
                    )
                }
            }
        }

        assertTrue(
            "заголовок должен контрастировать с тёмным фоном окна, а не сливаться с ним (luminance range = ${luminanceRange()})",
            luminanceRange() > 0.15f,
        )
    }

    @Test
    fun `title has visible contrast against a light windowBackground`() {
        composeRule.setContent {
            Box(modifier = Modifier.fillMaxSize().background(Color.White)) {
                HushboxTheme(darkTheme = false) {
                    SetupPinScreen(
                        onPinConfirmed = {},
                        titleEnter = "Enter new PIN",
                    )
                }
            }
        }

        assertTrue(
            "заголовок должен контрастировать со светлым фоном окна, а не сливаться с ним (luminance range = ${luminanceRange()})",
            luminanceRange() > 0.15f,
        )
    }

    @Test
    fun `entering matching pins twice confirms it`() {
        var confirmed: String? = null
        composeRule.setContent {
            HushboxTheme(darkTheme = true) {
                SetupPinScreen(onPinConfirmed = { confirmed = it })
            }
        }

        repeat(4) { composeRule.onNodeWithText("1").performClick() }
        composeRule.mainClock.advanceTimeBy(200)
        repeat(4) { composeRule.onNodeWithText("1").performClick() }
        composeRule.mainClock.advanceTimeBy(200)

        assertEquals("1111", confirmed)
    }
}
