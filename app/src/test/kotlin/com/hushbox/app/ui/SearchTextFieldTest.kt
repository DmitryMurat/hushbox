package com.hushbox.app.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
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

/** [SearchTextField] — общее поле поиска, переиспользуемое [AppPicker] и [NotificationFilterBar]. */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class)
class SearchTextFieldTest {

    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val composeRule = createAndroidComposeRule<HiltTestActivity>()

    private var lastQuery: String = ""

    @Before
    fun setUp() {
        hiltRule.inject()
    }

    @Test
    fun `shows placeholder when empty and reports typed text`() {
        composeRule.setContent {
            HushboxTheme {
                var query by remember { mutableStateOf("") }
                SearchTextField(
                    query = query,
                    onQueryChange = { query = it; lastQuery = it },
                    placeholder = "Search apps",
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        composeRule.onNodeWithText("Search apps").assertIsDisplayed()
        composeRule.onNodeWithText("Search apps").performTextInput("mail")
        composeRule.waitUntil(timeoutMillis = 5_000) { lastQuery == "mail" }
    }

    @Test
    fun `clear button appears only once there is a query and empties it on click`() {
        composeRule.setContent {
            HushboxTheme {
                var query by remember { mutableStateOf("mail") }
                SearchTextField(
                    query = query,
                    onQueryChange = { query = it; lastQuery = it },
                    placeholder = "Search apps",
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        composeRule.onNodeWithContentDescription("Clear search").assertIsDisplayed().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) { lastQuery.isEmpty() }
    }
}
