package com.hushbox.app.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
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
        onFinished: () -> Unit = {},
    ) {
        composeRule.setContent {
            HushboxTheme {
                OnboardingScreen(
                    isNotificationAccessGranted = isNotificationAccessGranted,
                    onRequestNotificationAccess = {},
                    isPostNotificationsGranted = isPostNotificationsGranted,
                    onRequestPostNotifications = {},
                    onOpenBatteryOptimizationSettings = {},
                    onFinished = onFinished,
                )
            }
        }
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
    fun `finish button on the last page is shown instead of next and invokes the callback`() {
        var finished = false
        setContent(onFinished = { finished = true })

        repeat(4) { composeRule.onNodeWithText(string(R.string.action_next)).performClick() }

        composeRule.onNodeWithText(string(R.string.onboarding_done_title)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.action_next)).assertIsNotDisplayed()

        composeRule.onNodeWithText(string(R.string.action_finish_onboarding)).performClick()

        assert(finished) { "onFinished was not invoked" }
    }
}
