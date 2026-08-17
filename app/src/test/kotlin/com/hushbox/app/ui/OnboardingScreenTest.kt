package com.hushbox.app.ui

import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.hushbox.app.R
import com.hushbox.app.test.HiltTestActivity
import com.hushbox.app.ui.theme.HushboxTheme
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * [OnboardingScreen] — единственный флоу первого запуска: пока он не пройден, пользователь не
 * попадает ни в PermissionScreen, ни в MainScreen (см. MainActivity), поэтому регрессия здесь
 * блокирует использование приложения целиком, а не одну функцию.
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class)
class OnboardingScreenTest {

    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val composeRule = createAndroidComposeRule<HiltTestActivity>()

    @Before
    fun setUp() {
        hiltRule.inject()
    }

    private fun string(resId: Int, vararg args: Any): String = composeRule.activity.getString(resId, *args)

    private fun setContent(
        isNotificationAccessGranted: Boolean = false,
        isPostNotificationsGranted: Boolean = false,
        manufacturerAutostartTarget: ManufacturerAutostartTarget? = null,
        onOpenManufacturerAutostart: (android.content.Intent) -> Unit = {},
        onSetPin: (String) -> Unit = {},
        isBiometricAvailable: Boolean = false,
        onEnableBiometric: () -> Unit = {},
        initialIsPinAlreadySet: Boolean = false,
        onFinished: () -> Unit = {},
    ) {
        composeRule.setContent {
            HushboxTheme {
                // В реальном приложении isPinAlreadySet приходит из AppLockViewModel.lockEnabled
                // (см. MainActivity) и становится true сразу после AppLockStore.setPin — здесь
                // воспроизводим ту же реактивность локальным состоянием. initialIsPinAlreadySet
                // моделирует случай, когда PIN был установлен ещё до захода в онбординг (например,
                // в предыдущей сессии) — см. тест про регрессию с преждевременным диалогом биометрии.
                var isPinAlreadySet by remember { mutableStateOf(initialIsPinAlreadySet) }
                OnboardingScreen(
                    isNotificationAccessGranted = isNotificationAccessGranted,
                    onRequestNotificationAccess = {},
                    isPostNotificationsGranted = isPostNotificationsGranted,
                    onRequestPostNotifications = {},
                    onOpenBatteryOptimizationSettings = {},
                    manufacturerAutostartTarget = manufacturerAutostartTarget,
                    onOpenManufacturerAutostart = onOpenManufacturerAutostart,
                    onSetPin = { pin ->
                        onSetPin(pin)
                        isPinAlreadySet = true
                    },
                    isPinAlreadySet = isPinAlreadySet,
                    isBiometricAvailable = isBiometricAvailable,
                    onEnableBiometric = onEnableBiometric,
                    onFinished = onFinished,
                )
            }
        }
    }

    @Test
    fun `does not offer biometric setup on the welcome page when a PIN was already set before onboarding started`() {
        var biometricEnabled = false
        setContent(
            initialIsPinAlreadySet = true,
            isBiometricAvailable = true,
            onEnableBiometric = { biometricEnabled = true },
        )

        composeRule.onNodeWithText(string(R.string.onboarding_welcome_title)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.onboarding_biometric_offer_title)).assertIsNotDisplayed()
        assert(!biometricEnabled) { "onEnableBiometric should not be invoked just from starting onboarding with a PIN already set" }
    }

    @Test
    fun `starts on the welcome page without a back button`() {
        setContent()

        composeRule.onNodeWithText(string(R.string.onboarding_welcome_title)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.action_back)).assertIsNotDisplayed()
    }

    @Test
    fun `next advances through pages in order`() {
        setContent()

        composeRule.onNodeWithText(string(R.string.action_next)).performClick()
        composeRule.onNodeWithText(string(R.string.onboarding_notification_access_title)).assertIsDisplayed()

        composeRule.onNodeWithText(string(R.string.action_next)).performClick()
        composeRule.onNodeWithText(string(R.string.onboarding_post_notifications_title)).assertIsDisplayed()
    }

    @Test
    fun `back returns to the previous page`() {
        setContent()

        composeRule.onNodeWithText(string(R.string.action_next)).performClick()
        composeRule.onNodeWithText(string(R.string.action_back)).performClick()

        composeRule.onNodeWithText(string(R.string.onboarding_welcome_title)).assertIsDisplayed()
    }

    @Test
    fun `notification access page shows the request button when access is not granted`() {
        setContent(isNotificationAccessGranted = false)

        composeRule.onNodeWithText(string(R.string.action_next)).performClick()

        composeRule.onNodeWithText(string(R.string.onboarding_notification_access_body)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.action_open_access_settings)).assertIsDisplayed()
    }

    @Test
    fun `notification access page hides the request button once access is granted`() {
        setContent(isNotificationAccessGranted = true)

        composeRule.onNodeWithText(string(R.string.action_next)).performClick()

        composeRule.onNodeWithText(string(R.string.permission_granted_text)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.action_open_access_settings)).assertIsNotDisplayed()
    }

    @Test
    fun `battery page hides the manufacturer autostart button when no target is resolved`() {
        setContent(manufacturerAutostartTarget = null)

        repeat(3) { composeRule.onNodeWithText(string(R.string.action_next)).performClick() }

        composeRule.onNodeWithText(string(R.string.action_open_battery_settings)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.action_open_autostart_xiaomi)).assertIsNotDisplayed()
    }

    @Test
    fun `battery page shows the manufacturer autostart button and forwards its intent when clicked`() {
        val target = ManufacturerAutostartTarget(
            intent = Intent().setClassName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
            labelRes = R.string.action_open_autostart_xiaomi,
        )
        var openedIntent: Intent? = null
        setContent(
            manufacturerAutostartTarget = target,
            onOpenManufacturerAutostart = { openedIntent = it },
        )

        repeat(3) { composeRule.onNodeWithText(string(R.string.action_next)).performClick() }
        composeRule.onNodeWithText(string(R.string.action_open_autostart_xiaomi)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.action_open_autostart_xiaomi)).performClick()

        assert(openedIntent === target.intent) { "onOpenManufacturerAutostart was not invoked with the target intent" }
    }

    @Test
    fun `finish button on the last page is shown instead of next and invokes the callback`() {
        var finished = false
        setContent(onFinished = { finished = true })

        repeat(5) { composeRule.onNodeWithText(string(R.string.action_next)).performClick() }

        composeRule.onNodeWithText(string(R.string.onboarding_done_title)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.action_next)).assertIsNotDisplayed()

        composeRule.onNodeWithText(string(R.string.action_finish_onboarding)).performClick()

        assert(finished) { "onFinished was not invoked" }
    }

    @Test
    fun `lock setup page can be skipped with next without setting a PIN`() {
        var setPinCalled = false
        setContent(onSetPin = { setPinCalled = true })

        repeat(4) { composeRule.onNodeWithText(string(R.string.action_next)).performClick() }
        composeRule.onNodeWithText(string(R.string.security_setup_pin_title_enter)).assertIsDisplayed()

        composeRule.onNodeWithText(string(R.string.action_next)).performClick()

        composeRule.onNodeWithText(string(R.string.onboarding_done_title)).assertIsDisplayed()
        assert(!setPinCalled) { "onSetPin should not be invoked when the step is skipped" }
    }

    // Вводит совпадающий PIN дважды (1133), начиная со страницы ввода — вызывающий тест должен
    // сначала долистать до неё через action_next нужное число раз.
    private fun enterMatchingPinTwice() {
        repeat(2) { composeRule.onNodeWithText("1").performClick() }
        repeat(2) { composeRule.onNodeWithText("3").performClick() }
        // Обработка четвёртой цифры отложена на кадр (см. SetupPinScreen) — ждём перехода к шагу
        // подтверждения, а не проверяем сразу же после клика.
        composeRule.waitUntil(timeoutMillis = 2_000) {
            composeRule.onAllNodesWithText(string(R.string.security_setup_pin_title_confirm)).fetchSemanticsNodes().isNotEmpty()
        }
        repeat(2) { composeRule.onNodeWithText("1").performClick() }
        repeat(2) { composeRule.onNodeWithText("3").performClick() }
    }

    @Test
    fun `entering a matching PIN twice shows a success message instead of the entry form`() {
        var confirmedPin: String? = null
        setContent(onSetPin = { confirmedPin = it })

        repeat(4) { composeRule.onNodeWithText(string(R.string.action_next)).performClick() }
        enterMatchingPinTwice()

        composeRule.waitUntil(timeoutMillis = 2_000) {
            composeRule.onAllNodesWithText(string(R.string.onboarding_pin_already_set_title)).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText(string(R.string.security_setup_pin_title_enter)).assertIsNotDisplayed()
        assert(confirmedPin == "1133") { "onSetPin was not invoked with the confirmed PIN, got $confirmedPin" }
    }

    @Test
    fun `returning to the lock setup page after it was set shows the success message again, not the entry form`() {
        setContent()

        repeat(4) { composeRule.onNodeWithText(string(R.string.action_next)).performClick() }
        enterMatchingPinTwice()
        composeRule.waitUntil(timeoutMillis = 2_000) {
            composeRule.onAllNodesWithText(string(R.string.onboarding_pin_already_set_title)).fetchSemanticsNodes().isNotEmpty()
        }

        // Уходим вперёд и возвращаемся назад на ту же страницу — именно этот сценарий раньше
        // заново предлагал установить PIN, как будто он ещё не задан.
        composeRule.onNodeWithText(string(R.string.action_next)).performClick()
        composeRule.onNodeWithText(string(R.string.onboarding_done_title)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.action_back)).performClick()

        composeRule.onNodeWithText(string(R.string.onboarding_pin_already_set_title)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.security_setup_pin_title_enter)).assertIsNotDisplayed()
    }

    @Test
    fun `confirming a PIN offers biometric setup when the device supports it`() {
        var biometricEnabled = false
        setContent(isBiometricAvailable = true, onEnableBiometric = { biometricEnabled = true })

        repeat(4) { composeRule.onNodeWithText(string(R.string.action_next)).performClick() }
        enterMatchingPinTwice()
        composeRule.waitUntil(timeoutMillis = 2_000) {
            composeRule.onAllNodesWithText(string(R.string.onboarding_biometric_offer_title)).fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithText(string(R.string.action_enable)).performClick()

        // Диалог закрылся, но переход дальше — как и на остальных шагах онбординга — только по
        // явному нажатию «Далее», а не автоматически.
        composeRule.onNodeWithText(string(R.string.onboarding_pin_already_set_title)).assertIsDisplayed()
        assert(biometricEnabled) { "onEnableBiometric was not invoked" }
    }

    @Test
    fun `declining the biometric offer leaves it disabled`() {
        var biometricEnabled = false
        setContent(isBiometricAvailable = true, onEnableBiometric = { biometricEnabled = true })

        repeat(4) { composeRule.onNodeWithText(string(R.string.action_next)).performClick() }
        enterMatchingPinTwice()
        composeRule.waitUntil(timeoutMillis = 2_000) {
            composeRule.onAllNodesWithText(string(R.string.onboarding_biometric_offer_title)).fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithText(string(R.string.action_not_now)).performClick()

        composeRule.onNodeWithText(string(R.string.onboarding_pin_already_set_title)).assertIsDisplayed()
        assert(!biometricEnabled) { "onEnableBiometric should not be invoked when declined" }
    }

    @Test
    fun `confirming a PIN skips the biometric offer when unavailable`() {
        var biometricEnabled = false
        setContent(isBiometricAvailable = false, onEnableBiometric = { biometricEnabled = true })

        repeat(4) { composeRule.onNodeWithText(string(R.string.action_next)).performClick() }
        enterMatchingPinTwice()

        composeRule.waitUntil(timeoutMillis = 2_000) {
            composeRule.onAllNodesWithText(string(R.string.onboarding_pin_already_set_title)).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText(string(R.string.onboarding_biometric_offer_title)).assertIsNotDisplayed()
        assert(!biometricEnabled) { "onEnableBiometric should not be invoked when biometrics are unavailable" }
    }
}
