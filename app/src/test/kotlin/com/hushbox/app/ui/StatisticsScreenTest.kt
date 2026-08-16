package com.hushbox.app.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.hushbox.app.R
import com.hushbox.app.data.local.AppAffinityDao
import com.hushbox.app.data.local.AppAffinityEntity
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.notification.Priority
import com.hushbox.app.test.HiltTestActivity
import com.hushbox.app.ui.theme.HushboxTheme
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * [StatisticsScreen] — экран «Статистика по событиям»: пустое состояние и отображение блоков при
 * наличии данных. Использует настоящий Hilt-граф (in-memory БД, см. [MainScreenNavigationTest]),
 * т.к. экран сам берёт [StatisticsViewModel] через `hiltViewModel()`.
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class)
class StatisticsScreenTest {

    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val composeRule = createAndroidComposeRule<HiltTestActivity>()

    @Inject
    lateinit var repository: NotificationRepository

    @Inject
    lateinit var appAffinityDao: AppAffinityDao

    @Before
    fun setUp() {
        hiltRule.inject()
    }

    private fun setContent() {
        composeRule.setContent {
            HushboxTheme { StatisticsScreen() }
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
        composeRule.waitForIdle()

        composeRule.onNodeWithText(composeRule.activity.getString(R.string.stats_top_apps_empty)).assertIsDisplayed()
    }

    @Test
    fun `shows chart title once data is loaded`() {
        runBlocking {
            repository.upsert(sampleNotification(key = "app-1", packageName = "com.example.app"))
        }

        setContent()
        composeRule.waitForIdle()

        composeRule.onNodeWithText(composeRule.activity.getString(R.string.stats_top_apps_title)).assertIsDisplayed()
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

    @Test
    fun `shows hidden per day chart title when there is a hidden notification`() {
        runBlocking {
            repository.upsert(sampleNotification(key = "hidden-1", packageName = "com.example.app", correctedPriority = Priority.LOW))
        }

        setContent()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(composeRule.activity.getString(R.string.stats_tab_hidden)).performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText(composeRule.activity.getString(R.string.stats_hidden_per_day_title))
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun `shows a daily row with its date and count for each day with hidden notifications`() {
        runBlocking {
            repository.upsert(sampleNotification(key = "hidden-1", packageName = "com.example.app", correctedPriority = Priority.LOW))
            repository.upsert(sampleNotification(key = "hidden-2", packageName = "com.example.app", correctedPriority = Priority.LOW))
        }

        setContent()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(composeRule.activity.getString(R.string.stats_tab_hidden)).performClick()
        composeRule.waitForIdle()

        val today = java.time.Instant.now().atZone(ZoneId.systemDefault()).toLocalDate()
        val todayLabel = today.format(DateTimeFormatter.ofPattern("d.MM"))
        composeRule.onNodeWithText(todayLabel).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("2").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `shows hidden per day empty state when no LOW priority notifications exist`() {
        runBlocking {
            repository.upsert(sampleNotification(key = "important-1", packageName = "com.example.app", correctedPriority = Priority.IMPORTANT))
        }

        setContent()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(composeRule.activity.getString(R.string.stats_tab_hidden)).performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText(composeRule.activity.getString(R.string.stats_hidden_per_day_empty))
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun `shows dismissed channels empty state when no channel has enough dismissals`() {
        runBlocking {
            repository.upsert(sampleNotification(key = "app-1", packageName = "com.example.app"))
        }

        setContent()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(composeRule.activity.getString(R.string.stats_tab_dismissed)).performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText(composeRule.activity.getString(R.string.stats_top_dismissed_channels_empty))
            .assertIsDisplayed()
    }

    @Test
    fun `switching to the channels tab shows the dismissed channels chart`() {
        runBlocking {
            repository.upsert(sampleNotification(key = "app-1", packageName = "com.example.app"))
        }

        setContent()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(composeRule.activity.getString(R.string.stats_tab_dismissed)).performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText(composeRule.activity.getString(R.string.stats_top_dismissed_channels_title))
            .assertIsDisplayed()
    }

    @Test
    fun `tab navigation stays available when top apps chart is empty but other tabs have data`() {
        runBlocking {
            // topApps считается по notifications, а dismissed channels — по отдельной таблице
            // app_affinity: можно получить пустой первый график при непустых остальных.
            appAffinityDao.upsert(
                AppAffinityEntity(
                    packageName = "com.example.app",
                    channelId = "promo",
                    opens = 1.0,
                    dismissals = 9.0,
                    score = 0.1,
                    updatedAt = System.currentTimeMillis(),
                ),
            )
        }

        setContent()
        composeRule.waitForIdle()

        composeRule.onNodeWithText(composeRule.activity.getString(R.string.stats_top_apps_empty)).assertIsDisplayed()

        composeRule.onNodeWithText(composeRule.activity.getString(R.string.stats_tab_dismissed)).performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText(composeRule.activity.getString(R.string.stats_top_dismissed_channels_title))
            .assertIsDisplayed()
    }
}
