package com.hushbox.app.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.hushbox.app.R
import com.hushbox.app.data.local.AppAffinityDao
import com.hushbox.app.data.local.AppAffinityEntity
import com.hushbox.app.data.local.AppRuleDao
import com.hushbox.app.data.local.AppRuleEntity
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.local.NotificationEventEntity
import com.hushbox.app.data.local.NotificationEventType
import com.hushbox.app.data.local.RuleKind
import com.hushbox.app.data.repository.NotificationEventRepository
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.notification.Priority
import kotlinx.coroutines.flow.first
import com.hushbox.app.ui.theme.HushboxTheme
import dagger.hilt.android.testing.HiltAndroidTest
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import kotlinx.coroutines.runBlocking
import org.junit.Test

/**
 * [StatisticsScreen] — экран «Статистика по событиям»: пустое состояние и отображение блоков при
 * наличии данных. Использует настоящий Hilt-граф (in-memory БД, см. [MainScreenNavigationTest]),
 * т.к. экран сам берёт [StatisticsViewModel] через `hiltViewModel()`.
 */
@HiltAndroidTest
class StatisticsScreenTest : HiltComposeScreenTest() {

    @Inject
    lateinit var repository: NotificationRepository

    @Inject
    lateinit var appAffinityDao: AppAffinityDao

    @Inject
    lateinit var appRuleDao: AppRuleDao

    @Inject
    lateinit var eventRepository: NotificationEventRepository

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
        classifiedPriority = correctedPriority,
    )

    @Test
    fun `shows empty state when there is no data in the last 30 days`() {
        setContent()
        composeRule.waitForIdle()

        composeRule.onNodeWithText(composeRule.activity.getString(R.string.stats_chart_empty)).assertIsDisplayed()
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
        val locale = java.util.Locale.getDefault()
        val pattern = if (locale.language == "ru") "d MMMM" else "MMMM d"
        val todayLabel = today.format(DateTimeFormatter.ofPattern(pattern, locale))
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

        composeRule.onNodeWithText(composeRule.activity.getString(R.string.stats_chart_empty))
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun `shows usefulness empty state when no app has enough engagement`() {
        runBlocking {
            repository.upsert(sampleNotification(key = "app-1", packageName = "com.example.app"))
        }

        setContent()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(composeRule.activity.getString(R.string.stats_tab_usefulness)).performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText(composeRule.activity.getString(R.string.stats_chart_empty))
            .assertIsDisplayed()
    }

    @Test
    fun `switching to the usefulness tab shows both leaderboard titles when data is present`() {
        runBlocking {
            appAffinityDao.upsert(
                AppAffinityEntity(
                    packageName = "com.example.app",
                    channelId = "chat",
                    opens = 9.0,
                    dismissals = 1.0,
                    score = 0.9,
                    updatedAt = System.currentTimeMillis(),
                ),
            )
        }

        setContent()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(composeRule.activity.getString(R.string.stats_tab_usefulness)).performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText(composeRule.activity.getString(R.string.stats_usefulness_useful_title))
            .assertIsDisplayed()
        composeRule.onNodeWithText(composeRule.activity.getString(R.string.stats_usefulness_noisy_title))
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun `usefulness tab puts the highest-scoring app only in the useful list and the lowest only in the noisy list`() {
        runBlocking {
            // ctr=0.9, dismissRate=0.1, без критичных/времени-до-клика -> score = 0.4*0.9 + 0.2*(1-0.1) = 54.
            appAffinityDao.upsert(
                AppAffinityEntity(
                    packageName = "com.example.useful",
                    channelId = "chat",
                    opens = 9.0,
                    dismissals = 1.0,
                    score = 0.9,
                    updatedAt = System.currentTimeMillis(),
                ),
            )
            // ctr=0.1, dismissRate=0.9 -> score = 0.4*0.1 + 0.2*(1-0.9) = 6.
            appAffinityDao.upsert(
                AppAffinityEntity(
                    packageName = "com.example.noisy",
                    channelId = "promo",
                    opens = 1.0,
                    dismissals = 9.0,
                    score = 0.1,
                    updatedAt = System.currentTimeMillis(),
                ),
            )
            // 18 приложений с промежуточным скором (ctr=0.5 -> score=30) — топ-10 списки (взятые
            // с разных концов одного отсортированного списка из 20 приложений) не пересекаются
            // только когда общее число приложений не меньше 2*USEFULNESS_LEADERBOARD_SIZE (см.
            // комментарий в AppUsefulnessChart); без них при всего 2 приложениях оба списка
            // содержали бы оба сразу, и нельзя было бы проверить попадание именно в нужный список.
            repeat(18) { index ->
                appAffinityDao.upsert(
                    AppAffinityEntity(
                        packageName = "com.example.filler$index",
                        channelId = "chat",
                        opens = 5.0,
                        dismissals = 5.0,
                        score = 0.5,
                        updatedAt = System.currentTimeMillis(),
                    ),
                )
            }
        }

        setContent()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(composeRule.activity.getString(R.string.stats_tab_usefulness)).performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("com.example.useful").assertIsDisplayed()
        composeRule.onNodeWithText("54").assertIsDisplayed()
        composeRule.onNodeWithText("com.example.noisy").performScrollTo().assertIsDisplayed()
        // Инвертированная оценка шумности: 100 - 6 = 94 (см. AppUsefulnessChart).
        composeRule.onNodeWithText("94").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `tab navigation stays available when usefulness chart is empty but the hidden tab has data`() {
        runBlocking {
            // usefulness требует минимум событий в app_affinity, а скрытые уведомления считаются по
            // notifications: можно получить пустой первый график при непустом втором.
            repository.upsert(sampleNotification(key = "hidden-1", packageName = "com.example.app", correctedPriority = Priority.LOW))
        }

        setContent()
        composeRule.waitForIdle()

        composeRule.onNodeWithText(composeRule.activity.getString(R.string.stats_chart_empty)).assertIsDisplayed()

        composeRule.onNodeWithText(composeRule.activity.getString(R.string.stats_tab_hidden)).performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText(composeRule.activity.getString(R.string.stats_hidden_per_day_title))
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun `shows the rule effectiveness empty state when no rules exist`() {
        setContent()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(composeRule.activity.getString(R.string.stats_tab_rules)).performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText(composeRule.activity.getString(R.string.rule_effectiveness_empty))
            .assertIsDisplayed()
    }

    @Test
    fun `shows trigger count for a blacklist rule that hid a notification`() {
        runBlocking {
            appRuleDao.upsert(
                AppRuleEntity(
                    kind = RuleKind.BLACKLIST,
                    packageName = "com.example.spam",
                    channelId = AppRuleEntity.ALL_CHANNELS_ID,
                    enabled = true,
                    createdAt = 0,
                ),
            )
            val ruleId = appRuleDao.observeAll(RuleKind.BLACKLIST).first().single().id
            val postedAt = System.currentTimeMillis()
            val id = repository.upsert(sampleNotification(key = "spam-1", packageName = "com.example.spam"))
            eventRepository.recordEvent(
                NotificationEventEntity(notificationId = id, eventType = NotificationEventType.POSTED, timestamp = postedAt, ruleId = ruleId),
            )
        }

        setContent()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(composeRule.activity.getString(R.string.stats_tab_rules)).performClick()
        composeRule.waitForIdle()

        val expectedLabel = composeRule.activity.resources.getQuantityString(R.plurals.rule_effectiveness_trigger_count, 1, 1)
        composeRule.onNodeWithText(expectedLabel).assertIsDisplayed()
    }
}
