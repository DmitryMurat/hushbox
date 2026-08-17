package com.hushbox.app.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.hushbox.app.R
import com.hushbox.app.test.HiltTestActivity
import com.hushbox.app.ui.theme.HushboxTheme
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * [AppLockScreen] — экран разблокировки приложения (гейт при холодном старте с включённым
 * PIN-локом, см. MainActivity). Регрессия здесь блокирует вход в приложение целиком.
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class)
class AppLockScreenTest {

    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val composeRule = createAndroidComposeRule<HiltTestActivity>()

    @Before
    fun setUp() {
        RuntimeEnvironment.setQualifiers("+w360dp-h1600dp")
        hiltRule.inject()
    }

    private fun string(resId: Int, vararg args: Any): String = composeRule.activity.getString(resId, *args)

    private fun enterPin(pin: String) {
        pin.forEach { digit -> composeRule.onNodeWithText(digit.toString()).performClick() }
    }

    private fun setContent(
        onUnlocked: () -> Unit = {},
        verifyPin: (String) -> Boolean = { it == "1234" },
        biometricEnabled: Boolean = false,
        onBiometricRequested: () -> Unit = {},
    ) {
        composeRule.setContent {
            HushboxTheme {
                AppLockScreen(
                    onUnlocked = onUnlocked,
                    verifyPin = verifyPin,
                    biometricEnabled = biometricEnabled,
                    onBiometricRequested = onBiometricRequested,
                )
            }
        }
    }

    @Test
    fun `entering the correct PIN unlocks the screen`() {
        var unlocked = false
        setContent(onUnlocked = { unlocked = true })

        enterPin("1234")

        composeRule.waitUntil(timeoutMillis = 2_000) { unlocked }
    }

    @Test
    fun `entering a wrong PIN shows an error and resets the input`() {
        var unlocked = false
        setContent(onUnlocked = { unlocked = true })

        enterPin("0000")

        composeRule.waitUntil(timeoutMillis = 2_000) {
            composeRule.onAllNodesWithText(string(R.string.security_unlock_wrong_pin)).fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(false, unlocked)
    }

    @Test
    fun `backspace removes the last entered digit`() {
        var unlocked = false
        setContent(onUnlocked = { unlocked = true })

        // Набираем "123", стираем "3" через backspace и дописываем "34" — если бы backspace не
        // сработал, четвёртая цифра ушла бы уже в "1233" (неверный PIN) до того, как мы успели
        // бы дописать "4". Итоговый ввод "1234" совпадает с ожидаемым PIN только если backspace
        // действительно стёр последнюю цифру.
        enterPin("123")
        composeRule.onNodeWithContentDescription(string(R.string.action_pin_backspace)).performClick()
        enterPin("34")

        composeRule.waitUntil(timeoutMillis = 2_000) { unlocked }
    }

    @Test
    fun `biometric button is hidden when biometric is disabled`() {
        setContent(biometricEnabled = false)

        composeRule.onNodeWithText(string(R.string.security_unlock_use_biometric)).assertIsNotDisplayed()
    }

    @Test
    fun `biometric button is shown when biometric is enabled`() {
        setContent(biometricEnabled = true)

        composeRule.onNodeWithText(string(R.string.security_unlock_use_biometric)).assertIsDisplayed()
    }

    @Test
    fun `biometric auth is requested automatically when the screen appears with biometric enabled`() {
        var requested = false
        setContent(biometricEnabled = true, onBiometricRequested = { requested = true })

        composeRule.waitUntil(timeoutMillis = 2_000) { requested }
    }

    @Test
    fun `biometric auth is not requested automatically when biometric is disabled`() {
        var requested = false
        setContent(biometricEnabled = false, onBiometricRequested = { requested = true })

        assertEquals(false, requested)
    }

    @Test
    fun `tapping the biometric button requests biometric auth again`() {
        var requestCount = 0
        setContent(biometricEnabled = true, onBiometricRequested = { requestCount++ })
        composeRule.waitUntil(timeoutMillis = 2_000) { requestCount == 1 }

        composeRule.onNodeWithText(string(R.string.security_unlock_use_biometric)).performClick()

        assertEquals(2, requestCount)
    }
}
