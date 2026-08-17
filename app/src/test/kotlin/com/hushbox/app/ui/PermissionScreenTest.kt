package com.hushbox.app.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.hushbox.app.R
import com.hushbox.app.ui.theme.HushboxTheme
import dagger.hilt.android.testing.HiltAndroidTest
import org.junit.Test

/**
 * [PermissionScreen] — гейт после онбординга: пока доступ к уведомлениям не выдан, пользователь
 * не попадает в MainScreen (см. MainActivity), поэтому регрессия здесь тоже блокирует
 * приложение целиком.
 */
@HiltAndroidTest
class PermissionScreenTest : HiltComposeScreenTest() {

    @Test
    fun `shows rationale and request button when access is not granted`() {
        composeRule.setContent {
            HushboxTheme {
                PermissionScreen(isAccessGranted = false, onRequestAccess = {})
            }
        }

        composeRule.onNodeWithText(string(R.string.permission_rationale_text)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.action_open_access_settings)).assertIsDisplayed()
    }

    @Test
    fun `shows granted text and hides the request button when access is granted`() {
        composeRule.setContent {
            HushboxTheme {
                PermissionScreen(isAccessGranted = true, onRequestAccess = {})
            }
        }

        composeRule.onNodeWithText(string(R.string.permission_granted_text)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.action_open_access_settings)).assertIsNotDisplayed()
    }

    @Test
    fun `clicking the request button invokes the callback`() {
        var clicked = false
        composeRule.setContent {
            HushboxTheme {
                PermissionScreen(isAccessGranted = false, onRequestAccess = { clicked = true })
            }
        }

        composeRule.onNodeWithText(string(R.string.action_open_access_settings)).performClick()

        assert(clicked) { "onRequestAccess was not invoked" }
    }
}
