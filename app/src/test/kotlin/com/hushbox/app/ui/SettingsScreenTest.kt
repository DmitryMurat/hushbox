package com.hushbox.app.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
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
 * [SettingsScreen] — теперь только список из трёх категорий (Общие/Уведомления/Безопасность),
 * каждая строка — push на свой подэкран. Содержимое подэкранов проверяется в
 * [SettingsGeneralScreenTest], [SettingsNotificationsScreenTest], [SettingsSecurityScreenTest].
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class)
class SettingsScreenTest {

    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val composeRule = createAndroidComposeRule<HiltTestActivity>()

    private var openGeneralCount = 0
    private var openNotificationsCount = 0
    private var openSecurityCount = 0

    @Before
    fun setUp() {
        hiltRule.inject()
    }

    private fun setContent() {
        composeRule.setContent {
            HushboxTheme {
                SettingsScreen(
                    onOpenGeneral = { openGeneralCount++ },
                    onOpenNotifications = { openNotificationsCount++ },
                    onOpenSecurity = { openSecurityCount++ },
                    onMenuClick = {},
                )
            }
        }
    }

    private fun string(resId: Int): String = composeRule.activity.getString(resId)

    @Test
    fun `shows all three category rows`() {
        setContent()

        composeRule.onNodeWithText(string(R.string.settings_general_title)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.settings_notifications_title)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.settings_security_title)).assertIsDisplayed()
    }

    @Test
    fun `tapping the general row invokes onOpenGeneral`() {
        setContent()

        composeRule.onNodeWithText(string(R.string.settings_general_title)).performClick()

        assert(openGeneralCount == 1)
    }

    @Test
    fun `tapping the notifications row invokes onOpenNotifications`() {
        setContent()

        composeRule.onNodeWithText(string(R.string.settings_notifications_title)).performClick()

        assert(openNotificationsCount == 1)
    }

    @Test
    fun `tapping the security row invokes onOpenSecurity`() {
        setContent()

        composeRule.onNodeWithText(string(R.string.settings_security_title)).performClick()

        assert(openSecurityCount == 1)
    }
}
