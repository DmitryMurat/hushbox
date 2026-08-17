package com.hushbox.app.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import com.hushbox.app.ui.theme.HushboxTheme
import dagger.hilt.android.testing.HiltAndroidTest
import org.junit.Test

/** Общая заглушка "пусто" (иконка + текст), переиспользуемая на главном экране, экране правил
 * и экране отладки — см. RulesScreen/TabNotificationScreen/DebugScreen. */
@HiltAndroidTest
class EmptyStateTest : HiltComposeScreenTest() {

    @Test
    fun `renders the given text`() {
        composeRule.setContent {
            HushboxTheme {
                EmptyState(text = "Nothing here")
            }
        }

        composeRule.onNodeWithText("Nothing here").assertIsDisplayed()
    }
}
