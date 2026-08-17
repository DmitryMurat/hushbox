package com.hushbox.app.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.hushbox.app.R
import com.hushbox.app.security.AppLockStore
import com.hushbox.app.security.AppLockViewModel
import com.hushbox.app.test.HiltTestActivity
import com.hushbox.app.ui.theme.HushboxTheme
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * [SettingsSecurityScreen] — PIN-код, вход по отпечатку и время повторной блокировки
 * (перенесено из бывшего монолитного [SettingsScreenTest]).
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class)
class SettingsSecurityScreenTest {

    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val composeRule = createAndroidComposeRule<HiltTestActivity>()

    private lateinit var lockStore: AppLockStore
    private lateinit var lockViewModel: AppLockViewModel

    @Before
    fun setUp() {
        RuntimeEnvironment.setQualifiers("+w360dp-h1600dp")
        hiltRule.inject()
        val context = composeRule.activity.applicationContext
        context.getSharedPreferences("hushbox_app_lock", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        lockStore = AppLockStore(context)
        lockViewModel = AppLockViewModel(lockStore, context)
    }

    private fun setContent(
        biometricAvailable: Boolean = false,
        onRequestBiometricConfirmation: (onSuccess: () -> Unit) -> Unit = { onSuccess -> onSuccess() },
    ) {
        composeRule.setContent {
            HushboxTheme {
                SettingsSecurityScreen(
                    lockViewModel = lockViewModel,
                    onRequestBiometricConfirmation = onRequestBiometricConfirmation,
                    onBackClick = {},
                    biometricAvailable = biometricAvailable,
                )
            }
        }
    }

    private fun string(resId: Int, vararg args: Any): String = composeRule.activity.getString(resId, *args)

    private fun enterPin(pin: String) {
        pin.forEach { digit -> composeRule.onNodeWithText(digit.toString()).performClick() }
    }

    @Test
    fun `PIN toggle is off and change PIN row is hidden by default`() {
        setContent()

        composeRule.onNodeWithTag(SETTINGS_PIN_LOCK_SWITCH_TEST_TAG).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.settings_security_change_pin_title)).assertIsNotDisplayed()
    }

    @Test
    fun `enabling the PIN toggle opens the setup PIN screen`() {
        setContent()

        composeRule.onNodeWithTag(SETTINGS_PIN_LOCK_SWITCH_TEST_TAG).performClick()

        composeRule.onNodeWithText(string(R.string.security_setup_pin_title_enter)).assertIsDisplayed()
    }

    @Test
    fun `completing PIN setup enables the lock and shows the change PIN row`() {
        setContent()

        composeRule.onNodeWithTag(SETTINGS_PIN_LOCK_SWITCH_TEST_TAG).performClick()
        repeat(2) { composeRule.onNodeWithText("1").performClick() }
        repeat(2) { composeRule.onNodeWithText("3").performClick() }
        // Обработка четвёртой цифры отложена на кадр (см. SetupPinScreen) — ждём перехода к шагу
        // подтверждения, иначе клики второго набора цифр уйдут в тот же (ещё не сброшенный) ввод.
        composeRule.waitUntil(timeoutMillis = 2_000) {
            composeRule.onAllNodesWithText(string(R.string.security_setup_pin_title_confirm)).fetchSemanticsNodes().isNotEmpty()
        }
        repeat(2) { composeRule.onNodeWithText("1").performClick() }
        repeat(2) { composeRule.onNodeWithText("3").performClick() }

        composeRule.waitUntil(timeoutMillis = 2_000) {
            composeRule.onAllNodesWithText(string(R.string.settings_security_change_pin_title)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun `cancelling PIN setup leaves the lock disabled`() {
        setContent()

        composeRule.onNodeWithTag(SETTINGS_PIN_LOCK_SWITCH_TEST_TAG).performClick()
        composeRule.onNodeWithText(string(R.string.action_cancel)).performClick()

        composeRule.onNodeWithTag(SETTINGS_PIN_LOCK_SWITCH_TEST_TAG).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.settings_security_change_pin_title)).assertIsNotDisplayed()
    }

    @Test
    fun `disabling an already set PIN asks for the current PIN before turning it off`() {
        lockStore.setPin("1234")
        setContent()

        composeRule.onNodeWithTag(SETTINGS_PIN_LOCK_SWITCH_TEST_TAG).performClick()

        composeRule.onNodeWithText(string(R.string.security_verify_pin_title)).assertIsDisplayed()
    }

    @Test
    fun `entering the wrong PIN when disabling shows an error and keeps the lock enabled`() {
        lockStore.setPin("1234")
        setContent()

        composeRule.onNodeWithTag(SETTINGS_PIN_LOCK_SWITCH_TEST_TAG).performClick()
        enterPin("0000")

        composeRule.waitUntil(timeoutMillis = 2_000) {
            composeRule.onAllNodesWithText(string(R.string.security_unlock_wrong_pin)).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText(string(R.string.security_verify_pin_title)).assertIsDisplayed()
    }

    @Test
    fun `entering the correct PIN when disabling hides the change PIN row again`() {
        lockStore.setPin("1234")
        setContent()

        composeRule.onNodeWithTag(SETTINGS_PIN_LOCK_SWITCH_TEST_TAG).performClick()
        enterPin("1234")

        composeRule.waitUntil(timeoutMillis = 2_000) {
            composeRule.onAllNodesWithText(string(R.string.settings_security_change_pin_title)).fetchSemanticsNodes().isEmpty()
        }
    }

    @Test
    fun `cancelling the disable verification leaves the lock enabled`() {
        lockStore.setPin("1234")
        setContent()

        composeRule.onNodeWithTag(SETTINGS_PIN_LOCK_SWITCH_TEST_TAG).performClick()
        composeRule.onNodeWithText(string(R.string.action_cancel)).performClick()

        composeRule.onNodeWithText(string(R.string.settings_security_change_pin_title)).assertIsDisplayed()
    }

    @Test
    fun `changing PIN asks for the current PIN before opening the setup screen`() {
        lockStore.setPin("1234")
        setContent()

        composeRule.onNodeWithText(string(R.string.settings_security_change_pin_title)).performClick()

        composeRule.onNodeWithText(string(R.string.security_verify_pin_title)).assertIsDisplayed()
    }

    @Test
    fun `entering the correct PIN when changing opens the setup PIN screen`() {
        lockStore.setPin("1234")
        setContent()

        composeRule.onNodeWithText(string(R.string.settings_security_change_pin_title)).performClick()
        enterPin("1234")

        composeRule.waitUntil(timeoutMillis = 2_000) {
            composeRule.onAllNodesWithText(string(R.string.security_setup_pin_title_enter)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun `cancelling the change PIN verification leaves the original PIN intact`() {
        lockStore.setPin("1234")
        setContent()

        composeRule.onNodeWithText(string(R.string.settings_security_change_pin_title)).performClick()
        composeRule.onNodeWithText(string(R.string.action_cancel)).performClick()

        composeRule.onNodeWithText(string(R.string.settings_security_change_pin_title)).assertIsDisplayed()
        composeRule.waitUntil(timeoutMillis = 2_000) { lockStore.verifyPin("1234") }
    }

    @Test
    fun `completing the change PIN flow replaces the old PIN with the new one`() {
        lockStore.setPin("1234")
        setContent()

        composeRule.onNodeWithText(string(R.string.settings_security_change_pin_title)).performClick()
        enterPin("1234")
        composeRule.waitUntil(timeoutMillis = 2_000) {
            composeRule.onAllNodesWithText(string(R.string.security_setup_pin_title_enter)).fetchSemanticsNodes().isNotEmpty()
        }

        enterPin("5678")
        composeRule.waitUntil(timeoutMillis = 2_000) {
            composeRule.onAllNodesWithText(string(R.string.security_setup_pin_title_confirm)).fetchSemanticsNodes().isNotEmpty()
        }
        enterPin("5678")

        composeRule.waitUntil(timeoutMillis = 2_000) {
            composeRule.onAllNodesWithText(string(R.string.settings_security_change_pin_title)).fetchSemanticsNodes().isNotEmpty()
        }
        assertFalse(lockStore.verifyPin("1234"))
        assertTrue(lockStore.verifyPin("5678"))
    }

    @Test
    fun `biometric switch is hidden when biometric auth is not available`() {
        lockStore.setPin("1234")
        setContent(biometricAvailable = false)

        composeRule.onNodeWithTag(SETTINGS_BIOMETRIC_SWITCH_TEST_TAG).assertIsNotDisplayed()
    }

    @Test
    fun `biometric switch is shown when a PIN is set and biometric auth is available`() {
        lockStore.setPin("1234")
        setContent(biometricAvailable = true)

        composeRule.onNodeWithTag(SETTINGS_BIOMETRIC_SWITCH_TEST_TAG).assertIsDisplayed()
    }

    @Test
    fun `enabling the biometric switch requests confirmation before persisting it`() {
        lockStore.setPin("1234")
        var confirmationRequested = false
        setContent(
            biometricAvailable = true,
            onRequestBiometricConfirmation = { confirmationRequested = true },
        )

        composeRule.onNodeWithTag(SETTINGS_BIOMETRIC_SWITCH_TEST_TAG).performClick()

        assertTrue(confirmationRequested)
        assertFalse(lockStore.biometricEnabled.value)
    }

    @Test
    fun `enabling the biometric switch persists it once confirmation succeeds`() {
        lockStore.setPin("1234")
        setContent(biometricAvailable = true)

        composeRule.onNodeWithTag(SETTINGS_BIOMETRIC_SWITCH_TEST_TAG).performClick()

        composeRule.waitUntil(timeoutMillis = 2_000) { lockStore.biometricEnabled.value }
    }

    @Test
    fun `disabling the biometric switch does not request confirmation`() {
        lockStore.setPin("1234")
        lockStore.setBiometricEnabled(true)
        var confirmationRequested = false
        setContent(
            biometricAvailable = true,
            onRequestBiometricConfirmation = { confirmationRequested = true },
        )

        composeRule.onNodeWithTag(SETTINGS_BIOMETRIC_SWITCH_TEST_TAG).performClick()

        assertFalse(confirmationRequested)
        composeRule.waitUntil(timeoutMillis = 2_000) { !lockStore.biometricEnabled.value }
    }

    private fun lockTimeoutRowText(labelResId: Int): String =
        string(R.string.settings_security_timeout_row, string(labelResId).replaceFirstChar { it.lowercase() })

    @Test
    fun `lock timeout row shows 1 hour by default`() {
        lockStore.setPin("1234")
        setContent()

        composeRule.onNodeWithText(lockTimeoutRowText(R.string.settings_security_timeout_1h)).assertIsDisplayed()
    }

    @Test
    fun `opening the lock timeout dialog shows all available options`() {
        lockStore.setPin("1234")
        setContent()

        composeRule.onNodeWithText(lockTimeoutRowText(R.string.settings_security_timeout_1h)).performClick()

        composeRule.onNodeWithText(string(R.string.settings_security_timeout_immediately)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.settings_security_timeout_30m)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.settings_security_timeout_24h)).assertIsDisplayed()
    }

    @Test
    fun `selecting a lock timeout option updates the row text and the store`() {
        lockStore.setPin("1234")
        setContent()

        composeRule.onNodeWithText(lockTimeoutRowText(R.string.settings_security_timeout_1h)).performClick()
        composeRule.onNodeWithText(string(R.string.settings_security_timeout_30m)).performClick()

        composeRule.onNodeWithText(lockTimeoutRowText(R.string.settings_security_timeout_30m)).assertIsDisplayed()
        composeRule.waitUntil(timeoutMillis = 5_000) { lockStore.lockTimeoutMinutes.value == 30 }
    }
}
