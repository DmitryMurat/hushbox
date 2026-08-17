package com.hushbox.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.hushbox.app.R
import com.hushbox.app.ui.theme.HushboxTheme
import dagger.hilt.android.testing.HiltAndroidTest
import org.junit.Test

/**
 * [NotificationFilterBar] — панель поиска по тексту и фильтра по приложению, переиспользуемая
 * [HistoryScreen]/[DebugScreen]. `internal` — доступна из тестового
 * сорс-сета так же, как [groupNotificationsByPriority][NotificationsScreenGroupingTest].
 */
@HiltAndroidTest
class NotificationFilterBarTest : HiltComposeScreenTest() {

    private var lastQuery: String = ""
    private var lastSelectedPackage: String? = "unset"

    private fun setContent(
        availableApps: List<String> = emptyList(),
        initialSelectedPackage: String? = null,
    ) {
        composeRule.setContent {
            HushboxTheme {
                var query by remember { mutableStateOf("") }
                var selectedPackage by remember { mutableStateOf(initialSelectedPackage) }
                NotificationFilterBar(
                    query = query,
                    onQueryChange = { query = it; lastQuery = it },
                    availableApps = availableApps,
                    selectedPackage = selectedPackage,
                    onPackageSelected = { selectedPackage = it; lastSelectedPackage = it },
                )
            }
        }
    }

    @Test
    fun `search field and filter button render with placeholder`() {
        setContent()

        composeRule.onNodeWithText(string(R.string.search_by_text_placeholder)).assertIsDisplayed()
        composeRule.onNodeWithContentDescription(string(R.string.cd_filter_by_app)).assertIsDisplayed()
    }

    @Test
    fun `typing in the search field reports the typed text`() {
        setContent()

        composeRule.onNodeWithText(string(R.string.search_by_text_placeholder)).performTextInput("mail")

        composeRule.waitUntil(timeoutMillis = 5_000) { lastQuery == "mail" }
    }

    @Test
    fun `opening the filter sheet lists the available apps by package name fallback label`() {
        setContent(availableApps = listOf("com.example.app", "com.example.other"))

        composeRule.onNodeWithContentDescription(string(R.string.cd_filter_by_app)).performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("com.example.app").assertIsDisplayed()
        composeRule.onNodeWithText("com.example.other").assertIsDisplayed()
    }

    @Test
    fun `selecting an app in the filter sheet invokes onPackageSelected with that package`() {
        setContent(availableApps = listOf("com.example.app", "com.example.other"))

        composeRule.onNodeWithContentDescription(string(R.string.cd_filter_by_app)).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("com.example.app").performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) { lastSelectedPackage == "com.example.app" }
    }

    @Test
    fun `reset filter button clears the selected package`() {
        setContent(availableApps = listOf("com.example.app"), initialSelectedPackage = "com.example.app")

        composeRule.onNodeWithContentDescription(string(R.string.cd_filter_by_app)).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(string(R.string.cd_reset_filter)).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) { lastSelectedPackage == null }
    }
}
