package com.hushbox.app.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import com.hushbox.app.R
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.notification.Priority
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
 * [EventStatsScreen] — экран «Статистика по событиям»: пустое состояние и отображение блоков при
 * наличии данных. Использует настоящий Hilt-граф (in-memory БД, см. [MainScreenNavigationTest]),
 * т.к. экран сам берёт [EventStatsViewModel] через `hiltViewModel()`. Сама отрисовка Vico-графиков
 * (canvas) не проверяется — только то, что вокруг них: заголовки, empty state, легенда приоритетов.
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class)
class EventStatsScreenTest {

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
            HushboxTheme { EventStatsScreen() }
        }
    }

    private fun sampleNotification(key: String, packageName: String, correctedPriority: Priority? = null) = NotificationEntity(
        notificationKey = key,
        packageName = packageName,
        title = "Title $key",
        text = "Text",
        postedAt = System.currentTimeMillis(),
        correctedPriority = correctedPriority,
    )

    @Test
    fun `shows empty state when there is no data in the last 30 days`() {
        setContent()

        composeRule.onNodeWithText(composeRule.activity.getString(R.string.stats_empty)).assertIsDisplayed()
    }

    @Test
    fun `shows chart titles and priority legend once data is loaded`() {
        runBlocking {
            repository.upsert(sampleNotification(key = "critical-1", packageName = "com.example.app", correctedPriority = Priority.CRITICAL))
            repository.upsert(sampleNotification(key = "critical-2", packageName = "com.example.app", correctedPriority = Priority.CRITICAL))
            repository.upsert(sampleNotification(key = "low-1", packageName = "com.example.other", correctedPriority = Priority.LOW))
        }

        setContent()
        composeRule.waitForIdle()

        composeRule.onNodeWithText(composeRule.activity.getString(R.string.stats_top_apps_title)).assertIsDisplayed()
        composeRule.onNodeWithText(composeRule.activity.getString(R.string.stats_by_hour_title)).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(composeRule.activity.getString(R.string.stats_priority_ratio_title)).performScrollTo().assertIsDisplayed()

        val criticalLabel = composeRule.activity.getString(R.string.tab_critical)
        val lowLabel = composeRule.activity.getString(R.string.tab_low)
        composeRule.onNodeWithText("$criticalLabel: 2").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("$lowLabel: 1").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `shows an app row with its label and count for each app in top apps`() {
        runBlocking {
            repository.upsert(sampleNotification(key = "app-1", packageName = "com.example.app"))
            repository.upsert(sampleNotification(key = "app-2", packageName = "com.example.app"))
            repository.upsert(sampleNotification(key = "other-1", packageName = "com.example.other"))
        }

        setContent()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("com.example.app").assertIsDisplayed()
        composeRule.onNodeWithText("com.example.other").assertIsDisplayed()
        composeRule.onNodeWithText("2").assertIsDisplayed()
        composeRule.onNodeWithText("1").performScrollTo().assertIsDisplayed()
    }
}
