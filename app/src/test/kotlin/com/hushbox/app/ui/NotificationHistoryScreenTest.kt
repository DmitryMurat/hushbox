package com.hushbox.app.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import com.hushbox.app.R
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.test.HiltTestActivity
import com.hushbox.app.ui.theme.HushboxTheme
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import javax.inject.Inject
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * [NotificationHistoryScreen] сам берёт [NotificationHistoryViewModel] через `hiltViewModel()` (в
 * отличие от [SettingsScreen], которому viewModel передают параметром) — поэтому единственный
 * способ прогнать её реальную empty/non-empty-ветку целиком, как в проде, это настоящий Hilt-граф
 * с in-memory БД, по образцу [MainScreenNavigationTest].
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class)
class NotificationHistoryScreenTest {

    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val composeRule = createAndroidComposeRule<HiltTestActivity>()

    @Inject
    lateinit var repository: NotificationRepository

    @Before
    fun setUp() {
        hiltRule.inject()
    }

    private fun setContent() {
        composeRule.setContent {
            HushboxTheme {
                NotificationHistoryScreen()
            }
        }
    }

    private fun string(resId: Int): String = composeRule.activity.getString(resId)

    @Test
    fun `shows the empty state when there is no history`() {
        setContent()

        composeRule.onNodeWithText(string(R.string.history_empty)).assertIsDisplayed()
    }

    @Test
    fun `shows the notification once one exists in the repository`() {
        runBlocking {
            repository.upsert(
                NotificationEntity(
                    notificationKey = "history-key-1",
                    packageName = "com.example.app",
                    title = "History title",
                    text = "History text",
                    postedAt = System.currentTimeMillis(),
                ),
            )
        }

        setContent()

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("History title").fetchSemanticsNodes().isNotEmpty()
        }
    }
}
