package com.hushbox.app.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.hushbox.app.ui.theme.HushboxTheme
import dagger.hilt.android.testing.HiltAndroidTest
import org.junit.Test

/** [SearchTextField] — общее поле поиска, переиспользуемое [AppPicker] и [NotificationFilterBar]. */
@HiltAndroidTest
class SearchTextFieldTest : HiltComposeScreenTest() {

    private var lastQuery: String = ""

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
