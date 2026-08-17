package com.hushbox.app.ui

import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import com.hushbox.app.ui.theme.HushboxTheme
import dagger.hilt.android.testing.HiltAndroidTest
import org.junit.Test

/** [rememberAppIcon]/[AppIconImage] — общий хук асинхронной подгрузки иконки/лейбла приложения,
 * вынесенный из RuleRow/SelectedRow/SelectableAppRow/AppFilterRow/NotificationCard. */
@HiltAndroidTest
class AppIconTest : HiltComposeScreenTest() {

    @Test
    fun `unresolvable package falls back to the package name as label`() {
        composeRule.setContent {
            HushboxTheme {
                val state = rememberAppIcon("com.does.not.exist")
                Text(state.label)
            }
        }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("com.does.not.exist").fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun `null package name skips loading and keeps an empty label`() {
        composeRule.setContent {
            HushboxTheme {
                val state = rememberAppIcon(null)
                Text(state.label.ifEmpty { "<empty>" })
            }
        }

        composeRule.onNodeWithText("<empty>").assertIsDisplayed()
    }

    @Test
    fun `AppIconImage falls back to the placeholder icon when no bitmap is available`() {
        composeRule.setContent {
            HushboxTheme {
                AppIconImage(icon = null, size = 24.dp, modifier = Modifier.testTag("app_icon"))
            }
        }

        composeRule.onNodeWithTag("app_icon").assertIsDisplayed()
    }
}
