package com.hushbox.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertTopPositionInRootIsEqualTo
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

private const val SURFACE_TAG = "app_dialog_test_surface"
private const val TITLE_TAG = "app_dialog_test_title"
private const val CONTENT_TAG = "app_dialog_test_content"
private const val BUTTON_TAG = "app_dialog_test_button"

/** Допуск на погрешность округления px<->dp при вычислении отступов через [getUnclippedBoundsInRoot]. */
private fun assertApproxEquals(expected: Dp, actual: Dp, message: String) {
    assertEquals(message, expected.value, actual.value, 0.5f)
}

@RunWith(RobolectricTestRunner::class)
class AppDialogTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `all four vertical gaps match the shared spacing constants`() {
        composeRule.setContent {
            AppDialog(
                onDismissRequest = {},
                modifier = Modifier.testTag(SURFACE_TAG),
                title = { Text("Title", modifier = Modifier.testTag(TITLE_TAG)) },
                buttons = {
                    TextButton(onClick = {}, modifier = Modifier.testTag(BUTTON_TAG)) { Text("OK") }
                },
            ) {
                Box(modifier = Modifier.testTag(CONTENT_TAG).size(10.dp))
            }
        }

        val surfaceBounds = composeRule.onNodeWithTag(SURFACE_TAG).getUnclippedBoundsInRoot()
        val titleBounds = composeRule.onNodeWithTag(TITLE_TAG).getUnclippedBoundsInRoot()
        val contentBounds = composeRule.onNodeWithTag(CONTENT_TAG).getUnclippedBoundsInRoot()
        val buttonBounds = composeRule.onNodeWithTag(BUTTON_TAG).getUnclippedBoundsInRoot()

        // верх окна -> заголовок
        composeRule.onNodeWithTag(TITLE_TAG).assertTopPositionInRootIsEqualTo(DIALOG_TOP_GAP)
        // заголовок -> контент
        assertApproxEquals(DIALOG_TOP_GAP, contentBounds.top - titleBounds.bottom, "title -> content gap")
        // контент -> кнопки
        assertApproxEquals(DIALOG_BOTTOM_GAP, buttonBounds.top - contentBounds.bottom, "content -> buttons gap")
        // кнопки -> низ окна
        assertApproxEquals(DIALOG_BOTTOM_GAP, surfaceBounds.bottom - buttonBounds.bottom, "buttons -> bottom gap")
    }

    @Test
    fun `without a title, the top gap applies directly to content`() {
        composeRule.setContent {
            AppDialog(
                onDismissRequest = {},
                buttons = { TextButton(onClick = {}) { Text("OK") } },
            ) {
                Box(modifier = Modifier.testTag(CONTENT_TAG).size(10.dp))
            }
        }

        composeRule.onNodeWithTag(TITLE_TAG).assertDoesNotExist()
        composeRule.onNodeWithTag(CONTENT_TAG).assertTopPositionInRootIsEqualTo(DIALOG_TOP_GAP)
    }

    @Test
    fun `buttons render in the given order and trigger their own callbacks`() {
        var firstClicked = false
        var secondClicked = false

        composeRule.setContent {
            AppDialog(
                onDismissRequest = {},
                buttons = {
                    TextButton(onClick = { firstClicked = true }) { Text("Cancel") }
                    TextButton(onClick = { secondClicked = true }) { Text("OK") }
                },
            ) {
                Text("Body")
            }
        }

        composeRule.onNodeWithText("OK").performClick()

        assertTrue(secondClicked)
        assertFalse(firstClicked)
    }
}
