package com.hushbox.app.ui

import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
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

/** [rememberAppIcon]/[AppIconImage] — общий хук асинхронной подгрузки иконки/лейбла приложения,
 * вынесенный из RuleRow/SelectedRow/SelectableAppRow/AppFilterRow/NotificationCard. */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class)
class AppIconTest {

    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val composeRule = createAndroidComposeRule<HiltTestActivity>()

    @Before
    fun setUp() {
        hiltRule.inject()
    }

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
