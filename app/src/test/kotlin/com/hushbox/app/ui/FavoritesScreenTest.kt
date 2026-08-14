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
 * [FavoritesScreen] — как [NotificationHistoryScreenTest], но для избранного: пустое состояние
 * по умолчанию и появление карточки после [NotificationRepository.setFavorite].
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class)
class FavoritesScreenTest {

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
                FavoritesScreen()
            }
        }
    }

    private fun string(resId: Int): String = composeRule.activity.getString(resId)

    @Test
    fun `shows the empty state when there are no favorites`() {
        setContent()

        composeRule.onNodeWithText(string(R.string.favorites_empty)).assertIsDisplayed()
    }

    @Test
    fun `shows the notification once it is marked as favorite`() {
        runBlocking {
            val id = repository.upsert(
                NotificationEntity(
                    notificationKey = "favorite-key-1",
                    packageName = "com.example.app",
                    title = "Favorite title",
                    text = "Favorite text",
                    postedAt = System.currentTimeMillis(),
                ),
            )
            repository.setFavorite(id, true)
        }

        setContent()

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("Favorite title").fetchSemanticsNodes().isNotEmpty()
        }
    }
}
