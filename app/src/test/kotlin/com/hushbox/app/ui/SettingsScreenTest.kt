package com.hushbox.app.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.hushbox.app.R
import com.hushbox.app.ui.theme.HushboxTheme
import dagger.hilt.android.testing.HiltAndroidTest
import org.junit.Test

/**
 * [SettingsScreen] — список категорий, каждая строка — push на свой подэкран.
 */
@HiltAndroidTest
class SettingsScreenTest : HiltComposeScreenTest() {

    private var openGeneralCount = 0
    private var openNotificationsCount = 0
    private var openQuietModeCount = 0
    private var openWidgetsCount = 0
    private var openSecurityCount = 0

    private fun setContent() {
        composeRule.setContent {
            HushboxTheme {
                SettingsScreen(
                    onOpenGeneral = { openGeneralCount++ },
                    onOpenNotifications = { openNotificationsCount++ },
                    onOpenQuietMode = { openQuietModeCount++ },
                    onOpenWidgets = { openWidgetsCount++ },
                    onOpenSecurity = { openSecurityCount++ },
                    onMenuClick = {},
                )
            }
        }
    }

    @Test
    fun `shows all category rows`() {
        setContent()

        composeRule.onNodeWithText(string(R.string.settings_general_title)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.settings_notifications_title)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.settings_quiet_mode_title)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.settings_widgets_title)).assertIsDisplayed()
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
    fun `tapping the quiet mode row invokes onOpenQuietMode`() {
        setContent()

        composeRule.onNodeWithText(string(R.string.settings_quiet_mode_title)).performClick()

        assert(openQuietModeCount == 1)
    }

    @Test
    fun `tapping the widgets row invokes onOpenWidgets`() {
        setContent()

        composeRule.onNodeWithText(string(R.string.settings_widgets_title)).performClick()

        assert(openWidgetsCount == 1)
    }

    @Test
    fun `tapping the security row invokes onOpenSecurity`() {
        setContent()

        composeRule.onNodeWithText(string(R.string.settings_security_title)).performClick()

        assert(openSecurityCount == 1)
    }
}
