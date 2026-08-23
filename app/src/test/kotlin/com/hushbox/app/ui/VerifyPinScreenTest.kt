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
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/**
 * Регрессия: VerifyPinScreen (экран «Введите текущий PIN» при смене PIN/отключении блокировки)
 * раньше рисовал заголовок без обёртки Surface — LocalContentColor оставался жёстким
 * Color.Black. Фон под экраном красим вручную через Modifier.background (не Surface — она сама
 * выставляет LocalContentColor и замаскировала бы регрессию), имитируя android:windowBackground
 * реальной активности. См. SetupPinScreenTest для того же паттерна проверки.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class VerifyPinScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun luminanceRange(text: String): Float {
        val pixelMap = composeRule.onNodeWithText(text).captureToImage().toPixelMap()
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
                    VerifyPinScreen(
                        title = "Enter current PIN",
                        verifyPin = { true },
                        onVerified = {},
                        onCancel = {},
                    )
                }
            }
        }

        val range = luminanceRange("Enter current PIN")
        assertTrue(
            "заголовок должен контрастировать с тёмным фоном окна, а не сливаться с ним (luminance range = $range)",
            range > 0.15f,
        )
    }

    @Test
    fun `title has visible contrast against a light windowBackground`() {
        composeRule.setContent {
            Box(modifier = Modifier.fillMaxSize().background(Color.White)) {
                HushboxTheme(darkTheme = false) {
                    VerifyPinScreen(
                        title = "Enter current PIN",
                        verifyPin = { true },
                        onVerified = {},
                        onCancel = {},
                    )
                }
            }
        }

        val range = luminanceRange("Enter current PIN")
        assertTrue(
            "заголовок должен контрастировать со светлым фоном окна, а не сливаться с ним (luminance range = $range)",
            range > 0.15f,
        )
    }

    @Test
    fun `correct pin calls onVerified`() {
        var verified = false
        composeRule.setContent {
            HushboxTheme(darkTheme = true) {
                VerifyPinScreen(
                    title = "Enter current PIN",
                    verifyPin = { it == "1111" },
                    onVerified = { verified = true },
                    onCancel = {},
                )
            }
        }

        repeat(4) { composeRule.onNodeWithText("1").performClick() }
        composeRule.mainClock.advanceTimeBy(200)

        assertTrue(verified)
    }
}
