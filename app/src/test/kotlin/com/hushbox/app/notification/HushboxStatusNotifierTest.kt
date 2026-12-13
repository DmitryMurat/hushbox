package com.hushbox.app.notification

import com.hushbox.app.R
import com.hushbox.app.data.local.resetHushboxSettingsStorage
import com.hushbox.app.data.local.processingStateStore
import com.hushbox.app.data.local.quietModeStateStore
import android.app.Notification
import android.app.NotificationManager
import android.graphics.Bitmap
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.data.local.AppDatabase
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.local.AppRuleEntity
import com.hushbox.app.data.local.RuleKind
import com.hushbox.app.data.local.NotificationFeatureEntity
import com.hushbox.app.data.local.NotificationWithFeatures
import com.hushbox.app.data.repository.AppWhitelistRuleRepository
import com.hushbox.app.data.repository.AppWhitelistRuleRepositoryImpl
import com.hushbox.app.data.repository.ClassifierDataRepository
import com.hushbox.app.data.repository.ClassifierDataRepositoryImpl
import com.hushbox.app.data.repository.NotificationEventRepositoryImpl
import com.hushbox.app.data.repository.CriticalPackageRepository
import com.hushbox.app.data.repository.CriticalPackageRepositoryImpl
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.data.repository.NotificationRepositoryImpl
import com.hushbox.app.ui.EXTRA_FROM_SHADE
import com.hushbox.app.widget.NoOpWidgetUpdater
import com.hushbox.app.widget.WidgetUpdater
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNotificationManager
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.ceil

// Тексты статус-уведомления локализованы (см. HushboxApp/wrapContextWithAppLocale), а тестовый
// Application подменён на пустой android.app.Application (см. robolectric.properties) — поэтому
// обёртка контекста локалью не выполняется, и без явного qualifier ресурсы резолвятся по
// умолчанию для Robolectric (en), а не в ru, который эти тесты ожидают.
@Config(qualifiers = "ru")
@RunWith(RobolectricTestRunner::class)
class HushboxStatusNotifierTest {

    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private lateinit var database: AppDatabase
    private lateinit var repository: NotificationRepository
    private lateinit var classifierDataRepository: ClassifierDataRepository
    private lateinit var appWhitelistRuleRepository: AppWhitelistRuleRepository
    private lateinit var criticalPackageRepository: CriticalPackageRepository
    private lateinit var processingStateStore: ProcessingStateStore
    private lateinit var quietModeStateStore: QuietModeStateStore
    private lateinit var notifier: HushboxStatusNotifier
    private lateinit var notifierScope: CoroutineScope
    private lateinit var shadowNotificationManager: ShadowNotificationManager

    // "Сегодня" по мнению HushboxStatusNotifier — начало текущих суток в системной таймзоне.
    private val todayMillis = LocalDate.now(ZoneId.systemDefault())
        .atStartOfDay(ZoneId.systemDefault())
        .toInstant()
        .toEpochMilli() + 60_000
    private val yesterdayMillis = todayMillis - 24 * 60 * 60 * 1000

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java,
        ).allowMainThreadQueries()
            // Room's default invalidation-tracker executor is a real background thread that can
            // outlive the test's Robolectric sandbox; forcing it synchronous avoids that race.
            .setQueryExecutor(Runnable::run)
            .setTransactionExecutor(Runnable::run)
            .build()
        classifierDataRepository = ClassifierDataRepositoryImpl(
            database.notificationFeatureDao(),
        database.notificationEventDao(),
            database.appAffinityDao(),
            database.classifierWeightsDao(),
            database.classifierWeightsPairDao(),
            database.contentAffinityDao(), database.senderAffinityDao(),
        )
        repository = NotificationRepositoryImpl(
            database.notificationDao(),
            database.notificationEventDao(),
            database.notificationFeatureDao(),
            classifierDataRepository,
        )
        appWhitelistRuleRepository = AppWhitelistRuleRepositoryImpl(database.appRuleDao(), database.notificationDao(), database.notificationFeatureDao())
        criticalPackageRepository = CriticalPackageRepositoryImpl(database.criticalPackageDao())
        // Робелектрик может переиспользовать один и тот же файл SharedPreferences между тестовыми
        // методами — без явной очистки значение "enabled" протекало бы из предыдущего теста.
        context.resetHushboxSettingsStorage()
        processingStateStore = context.processingStateStore()
        quietModeStateStore = context.quietModeStateStore()
        notifierScope = CoroutineScope(SupervisorJob())
        notifier = createNotifier(NoOpWidgetUpdater)
        shadowNotificationManager = shadowOf(context.getSystemService(NotificationManager::class.java))
        shadowNotificationManager.setNotificationsEnabled(true)
        shadowOf(ApplicationProvider.getApplicationContext<android.app.Application>())
            .grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        ShadeAppIconCache.clear()
    }

    @After
    fun tearDown() {
        ShadeAppIconCache.clear()
        notifierScope.cancel()
        database.close()
    }

    @Test
    fun `counts today's low notifications, all unread`() = runTest {
        val low1 = insertNotification(key = "l1", channelImportance = NotificationManager.IMPORTANCE_LOW)
        val low2 = insertNotification(key = "l2", channelImportance = NotificationManager.IMPORTANCE_MIN)
        val important = insertNotification(key = "i1", channelImportance = NotificationManager.IMPORTANCE_HIGH)

        notifier.updateNotification(listOf(low1, low2, important))

        assertEquals("Глушилка", statusNotificationTitle())
        assertEquals("Сегодня скрыто 2 уведомления", statusNotificationText())
        assertEquals("Новые уведомления: ", statusNotificationSecondLine())
    }

    @Test
    fun `switching the in-app language updates the status notification text without a process restart`() = runTest {
        val low = insertNotification(key = "l1", channelImportance = NotificationManager.IMPORTANCE_LOW)
        notifier.updateNotification(listOf(low))
        assertEquals("Глушилка", statusNotificationTitle())
        assertEquals("Сегодня скрыто 1 уведомление", statusNotificationText())

        processingStateStore.setAppLanguage(LANGUAGE_EN)
        notifier.updateNotification(listOf(low))

        assertEquals("Hushbox", statusNotificationTitle())
        assertEquals("1 notifications hidden today", statusNotificationText())
        assertEquals("New notifications: ", statusNotificationSecondLine())
    }

    @Test
    fun `read low notifications are counted in the total but not in the unread suffix`() = runTest {
        val readLow = insertNotification(key = "read-low", channelImportance = NotificationManager.IMPORTANCE_LOW)
            .withEntity { it.copy(isRead = true) }

        notifier.updateNotification(listOf(readLow))

        assertEquals("Сегодня скрыто 1 уведомление", statusNotificationText())
        assertNull(statusNotificationSecondLine())
    }

    @Test
    fun `unread suffix shows only when some of today's low notifications are unread`() = runTest {
        val readLow = insertNotification(key = "read-low", channelImportance = NotificationManager.IMPORTANCE_LOW)
            .withEntity { it.copy(isRead = true) }
        val unreadLow1 = insertNotification(key = "unread-low-1", channelImportance = NotificationManager.IMPORTANCE_LOW)
        val unreadLow2 = insertNotification(key = "unread-low-2", channelImportance = NotificationManager.IMPORTANCE_MIN)

        notifier.updateNotification(listOf(readLow, unreadLow1, unreadLow2))

        assertEquals("Сегодня скрыто 3 уведомления", statusNotificationText())
        assertEquals("Новые уведомления: ", statusNotificationSecondLine())
    }

    @Test
    fun `low notifications from before today are not counted`() = runTest {
        val yesterdayLow = insertNotification(
            key = "yesterday-low",
            channelImportance = NotificationManager.IMPORTANCE_LOW,
            postedAt = yesterdayMillis,
        )
        val todayLow = insertNotification(key = "today-low", channelImportance = NotificationManager.IMPORTANCE_LOW)

        notifier.updateNotification(listOf(yesterdayLow, todayLow))

        assertEquals("Сегодня скрыто 1 уведомление", statusNotificationText())
        assertEquals("Новые уведомления: ", statusNotificationSecondLine())
    }

    @Test
    fun `notifications without saved features default to important, matching the in-app list`() = runTest {
        val withFeatures = insertNotification(key = "with-features", channelImportance = NotificationManager.IMPORTANCE_HIGH)
        val withoutFeaturesId = repository.upsert(sampleNotification(key = "no-features"))
        val withoutFeatures = row(sampleNotification(key = "no-features").copy(id = withoutFeaturesId), features = null)

        notifier.updateNotification(listOf(withFeatures, withoutFeatures))

        assertEquals("Сегодня скрыто 0 уведомлений", statusNotificationText())
    }

    @Test
    fun `a LOW rule overrides the auto classifier, matching the in-app list, without needing the rule-processing switch`() = runTest {
        // LOW-правило — прямой потомок старого pinnedPriority: в отличие от IMPORTANT-правил,
        // никогда не гейтится тумблером processRuleNotifications (оставлен включённым по умолчанию).
        val pinnedToLow = insertNotification(key = "pinned-low", channelImportance = NotificationManager.IMPORTANCE_HIGH)
        appWhitelistRuleRepository.upsertRule(
            AppRuleEntity(kind = RuleKind.WHITELIST, packageName = pinnedToLow.notification.packageName, channelId = AppRuleEntity.ALL_CHANNELS_ID, priority = Priority.LOW, enabled = true, createdAt = 2_000),
        )

        notifier.updateNotification(listOf(pinnedToLow))

        assertEquals("Сегодня скрыто 1 уведомление", statusNotificationText())
        assertEquals("Новые уведомления: ", statusNotificationSecondLine())
    }

    @Test
    fun `a rule with a textPattern only overrides the classifier for notifications whose title matches`() = runTest {
        // Оба уведомления на один пакет+ALL_CHANNELS правило, но textPattern сужает его действие —
        // счётчик должен отличать совпавшее (title содержит "секрет") от несовпавшего.
        val matching = insertNotification(key = "секрет-код", channelImportance = NotificationManager.IMPORTANCE_HIGH)
        val nonMatching = insertNotification(key = "обычное", channelImportance = NotificationManager.IMPORTANCE_HIGH)
        appWhitelistRuleRepository.upsertRule(
            AppRuleEntity(kind = RuleKind.WHITELIST, 
                packageName = matching.notification.packageName,
                channelId = AppRuleEntity.ALL_CHANNELS_ID,
                priority = Priority.LOW,
                enabled = true,
                createdAt = 2_000,
                textPattern = "секрет",
            ),
        )

        notifier.updateNotification(listOf(matching, nonMatching))

        assertEquals("Сегодня скрыто 1 уведомление", statusNotificationText())
    }

    @Test
    fun `a low-scored whitelisted notification is not counted by default, matching the tabs`() = runTest {
        // Вкладки всегда прячут whitelisted-уведомления независимо от тумблера processRuleNotifications
        // (см. NotificationFeedViewModel.notifications) — счётчик сводки должен вести себя так же.
        val whitelistedLow = insertNotification(key = "whitelisted-low", channelImportance = NotificationManager.IMPORTANCE_LOW)
            .withEntity { it.copy(isWhitelisted = true) }

        notifier.updateNotification(listOf(whitelistedLow))

        assertEquals("Сегодня скрыто 0 уведомлений", statusNotificationText())
        assertNull(statusNotificationSecondLine())
    }

    @Test
    fun `a low-scored whitelisted notification stays uncounted even when the rule-processing toggle is off, matching the tabs`() = runTest {
        // Начиная с "Скрыть Белый список на главном экране независимо от тумблера" вкладки всегда
        // прячут whitelisted-уведомления, а тумблер processRuleNotifications управляет только
        // «Историей» — счётчик сводки должен вести себя так же независимо от состояния тумблера.
        processingStateStore.setProcessRuleNotifications(false)
        val whitelistedLow = insertNotification(key = "whitelisted-low", channelImportance = NotificationManager.IMPORTANCE_LOW)
            .withEntity { it.copy(isWhitelisted = true) }

        notifier.updateNotification(listOf(whitelistedLow))

        assertEquals("Сегодня скрыто 0 уведомлений", statusNotificationText())
        assertNull(statusNotificationSecondLine())
    }

    @Test
    fun `a low-scored blacklisted notification is not counted by default, matching the tabs`() = runTest {
        // Зеркало whitelisted-теста выше — чёрный список тоже безусловно скрыт со вкладок
        // (см. NotificationFeedViewModel.notifications), счётчик сводки должен вести себя так же.
        val blacklistedLow = insertNotification(key = "blacklisted-low", channelImportance = NotificationManager.IMPORTANCE_LOW)
            .withEntity { it.copy(isBlacklisted = true) }

        notifier.updateNotification(listOf(blacklistedLow))

        assertEquals("Сегодня скрыто 0 уведомлений", statusNotificationText())
        assertNull(statusNotificationSecondLine())
    }

    @Test
    fun `a low-scored blacklisted notification stays uncounted even when the rule-processing toggle is off, matching the tabs`() = runTest {
        processingStateStore.setProcessRuleNotifications(false)
        val blacklistedLow = insertNotification(key = "blacklisted-low", channelImportance = NotificationManager.IMPORTANCE_LOW)
            .withEntity { it.copy(isBlacklisted = true) }

        notifier.updateNotification(listOf(blacklistedLow))

        assertEquals("Сегодня скрыто 0 уведомлений", statusNotificationText())
        assertNull(statusNotificationSecondLine())
    }

    @Test
    fun `notifications without title or text are excluded, matching the in-app list`() = runTest {
        val blankEntity = sampleNotification(key = "blank").copy(title = null, text = " ")
        val blankId = repository.upsert(blankEntity)
        val blankFeatures = sampleFeatures(notificationId = blankId, channelImportance = NotificationManager.IMPORTANCE_LOW)
        classifierDataRepository.saveFeatures(blankFeatures)
        val blank = row(blankEntity.copy(id = blankId), blankFeatures)

        notifier.updateNotification(listOf(blank))

        assertEquals("Сегодня скрыто 0 уведомлений", statusNotificationText())
    }

    @Test
    fun `all counts at zero still posts the status notification while processing is enabled`() = runTest {
        val entity = insertNotification(key = "posted-then-read", channelImportance = NotificationManager.IMPORTANCE_HIGH)
        notifier.updateNotification(listOf(entity))
        assertEquals("Сегодня скрыто 0 уведомлений", statusNotificationText())

        notifier.updateNotification(emptyList())

        assertEquals("Сегодня скрыто 0 уведомлений", statusNotificationText())
    }

    @Test
    fun `disabled processing cancels the status notification regardless of counts`() = runTest {
        val entity = insertNotification(key = "unread", channelImportance = NotificationManager.IMPORTANCE_HIGH)

        notifier.updateNotification(listOf(entity), enabled = false)

        assertNull(activeStatusNotification())
    }

    @Test
    fun `a failed widget update does not freeze the next shade count`() = runTest {
        var calls = 0
        val updater = object : WidgetUpdater {
            override suspend fun updateAll() {
                calls++
                if (calls == 1) error("widget failed")
            }
        }
        val failing = notifierWith(updater)
        val first = insertNotification(key = "first", channelImportance = NotificationManager.IMPORTANCE_LOW)
        failing.updateNotification(listOf(first))
        assertEquals("Сегодня скрыто 1 уведомление", statusNotificationText())

        val second = insertNotification(key = "second", channelImportance = NotificationManager.IMPORTANCE_LOW)
        failing.updateNotification(listOf(first, second))

        assertEquals("Сегодня скрыто 2 уведомления", statusNotificationText())
        assertEquals(2, calls)
    }

    @Test
    fun `updateNotification calls the widget updater exactly once when posting the status notification`() = runTest {
        var callCount = 0
        val notifierWithFake = notifierWith(RecordingWidgetUpdater { callCount++ })
        val entity = insertNotification(key = "l1", channelImportance = NotificationManager.IMPORTANCE_LOW)

        notifierWithFake.updateNotification(listOf(entity))

        assertEquals(1, callCount)
    }

    @Test
    fun `updateNotification calls the widget updater exactly once when cancelling the status notification`() = runTest {
        var callCount = 0
        val notifierWithFake = notifierWith(RecordingWidgetUpdater { callCount++ })
        val entity = insertNotification(key = "l1", channelImportance = NotificationManager.IMPORTANCE_HIGH)

        notifierWithFake.updateNotification(listOf(entity), enabled = false)

        assertEquals(1, callCount)
    }

    @Test
    fun `widget updater is invoked only after the status notification is already visible in the shade`() = runTest {
        var shadeVisibleWhenWidgetUpdated: Boolean? = null
        val notifierWithFake = notifierWith(
            RecordingWidgetUpdater { shadeVisibleWhenWidgetUpdated = activeStatusNotification() != null },
        )
        val entity = insertNotification(key = "l1", channelImportance = NotificationManager.IMPORTANCE_LOW)

        notifierWithFake.updateNotification(listOf(entity))

        assertEquals(true, shadeVisibleWhenWidgetUpdated)
    }

    @Test
    fun `slower earlier update cannot put the unread dot back on the widget after a newer one cleared the shade`() = runTest {
        val firstWidgetUpdateStarted = CompletableDeferred<Unit>()
        val releaseFirstWidgetUpdate = CompletableDeferred<Unit>()
        var widgetUpdateCalls = 0
        var lastUnreadSeenByWidget: Boolean? = null
        lateinit var racingNotifier: HushboxStatusNotifier
        val updater = object : WidgetUpdater {
            override suspend fun updateAll() {
                val hasUnread = racingNotifier.widgetSummary().hasUnreadToday
                widgetUpdateCalls++
                if (widgetUpdateCalls == 1) {
                    firstWidgetUpdateStarted.complete(Unit)
                    releaseFirstWidgetUpdate.await()
                }
                lastUnreadSeenByWidget = hasUnread
            }
        }
        racingNotifier = notifierWith(updater)
        val unread = insertNotification(key = "hidden-unread", channelImportance = NotificationManager.IMPORTANCE_LOW)
        val read = unread.withEntity { it.copy(isRead = true) }

        val first = launch { racingNotifier.updateNotification(listOf(unread)) }
        advanceUntilIdle()
        firstWidgetUpdateStarted.await()

        val second = launch { racingNotifier.updateNotification(listOf(read)) }
        advanceUntilIdle()
        releaseFirstWidgetUpdate.complete(Unit)
        advanceUntilIdle()
        first.join()
        second.join()

        assertEquals("Глушилка", statusNotificationTitle())
        assertEquals(false, lastUnreadSeenByWidget)
    }

    @Test
    fun `updateNotification builds the widget history from the past-day map and takes today from the exact list`() = runTest {
        // 8 календарных дней истории, чтобы hasEnoughHistory (>= 7) сработало.
        val today = LocalDate.now(ZoneId.systemDefault())
        val pastDays = (1..8L).associate { daysAgo -> today.minusDays(daysAgo) to 2 } +
            // Значение "сегодня" в карте намеренно завышено — должно быть перезаписано todayLow.size.
            (today to 99)
        val todayLow = insertNotification(key = "today-low", channelImportance = NotificationManager.IMPORTANCE_LOW)

        notifier.updateNotification(
            listOf(todayLow),
            hiddenLowCountsByPastDay = pastDays,
            earliestPostedAt = today.minusDays(8).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli(),
        )
        val summary = notifier.widgetSummary()

        assertEquals(1, summary.hiddenToday) // из todayLow, а не 99 из карты
        // Вчера = 2 (из карты), сегодня = 1 -> (1-2)/2 * 100 = -50.
        assertEquals(-50, summary.changeVsYesterdayPercent)
        assertEquals(false, summary.isNoisyDay)
    }

    @Test
    fun `content intent always carries the from-shade marker`() = runTest {
        val critical = insertNotification(key = "c1", channelImportance = null, hasSensitiveKeyword = true)
        val important = insertNotification(key = "i1", channelImportance = NotificationManager.IMPORTANCE_HIGH)
        val low = insertNotification(key = "l1", channelImportance = NotificationManager.IMPORTANCE_LOW)

        notifier.updateNotification(listOf(critical, important, low))

        assertTrue(fromShadeExtra())
    }

    @Test
    fun `content intent carries the from-shade marker even when nothing is unread`() = runTest {
        notifier.updateNotification(emptyList())

        assertTrue(fromShadeExtra())
    }

    @Test
    fun `hasUnreadHidden reflects whether an unread low notification exists today in the repository`() = runTest {
        assertFalse(notifier.hasUnreadHidden())

        val readLow = insertNotification(key = "read-low", channelImportance = NotificationManager.IMPORTANCE_LOW)
        repository.markRead(readLow.notification.id)
        assertFalse(notifier.hasUnreadHidden())

        insertNotification(key = "unread-low", channelImportance = NotificationManager.IMPORTANCE_LOW)
        assertTrue(notifier.hasUnreadHidden())
    }

    @Test
    fun `countHiddenToday is zero when there are no low notifications today`() = runTest {
        assertEquals(0, notifier.countHiddenToday())
    }

    @Test
    fun `countHiddenToday counts today's low notifications regardless of read state`() = runTest {
        val unreadLow = insertNotification(key = "unread-low", channelImportance = NotificationManager.IMPORTANCE_LOW)
        val readLow = insertNotification(key = "read-low", channelImportance = NotificationManager.IMPORTANCE_MIN)
        repository.markRead(readLow.notification.id)

        assertEquals(2, notifier.countHiddenToday())
    }

    @Test
    fun `countHiddenToday excludes low notifications from before today`() = runTest {
        insertNotification(key = "yesterday-low", channelImportance = NotificationManager.IMPORTANCE_LOW, postedAt = yesterdayMillis)
        insertNotification(key = "today-low", channelImportance = NotificationManager.IMPORTANCE_LOW)

        assertEquals(1, notifier.countHiddenToday())
    }

    @Test
    fun `countHiddenToday excludes whitelisted and blacklisted notifications, matching the tabs`() = runTest {
        insertNotification(key = "whitelisted-low", channelImportance = NotificationManager.IMPORTANCE_LOW, isWhitelisted = true)
        insertNotification(key = "blacklisted-low", channelImportance = NotificationManager.IMPORTANCE_LOW, isBlacklisted = true)
        insertNotification(key = "plain-low", channelImportance = NotificationManager.IMPORTANCE_LOW)

        assertEquals(1, notifier.countHiddenToday())
    }

    @Test
    fun `widgetSummary falls back to a neutral state when history is shorter than 7 days`() = runTest {
        insertNotification(key = "today-low", channelImportance = NotificationManager.IMPORTANCE_LOW)

        val summary = notifier.widgetSummary()

        assertEquals(1, summary.hiddenToday)
        assertEquals(TIME_SAVED_PER_HIDDEN_NOTIFICATION_MS, summary.timeSavedMs)
        assertNull(summary.changeVsYesterdayPercent)
        assertNull(summary.isNoisyDay)
        assertNull(summary.calmStreakDays)
    }

    @Test
    fun `widgetSummary treats exactly 7 days of history as enough`() = runTest {
        insertLowNotifications(count = 1, daysAgo = 7, keyPrefix = "history-marker")

        val summary = notifier.widgetSummary()

        assertEquals(0, summary.changeVsYesterdayPercent)
        assertEquals(false, summary.isNoisyDay)
        // Дни 1..6 пустые (0 <= среднего 1/7), день 7 — сам маркер (1 > среднего 1/7) обрывает серию.
        assertEquals(6, summary.calmStreakDays)
    }

    @Test
    fun `widgetSummary's calm streak stops at the first day above the 7-day average`() = runTest {
        insertLowNotifications(count = 1, daysAgo = 9, keyPrefix = "history-marker")
        insertLowNotifications(count = 2, daysAgo = 1, keyPrefix = "day1")
        insertLowNotifications(count = 2, daysAgo = 2, keyPrefix = "day2")
        insertLowNotifications(count = 12, daysAgo = 3, keyPrefix = "day3-noisy")
        insertLowNotifications(count = 2, daysAgo = 4, keyPrefix = "day4")
        insertLowNotifications(count = 2, daysAgo = 5, keyPrefix = "day5")
        insertLowNotifications(count = 2, daysAgo = 6, keyPrefix = "day6")
        insertLowNotifications(count = 2, daysAgo = 7, keyPrefix = "day7")

        // Среднее за 7 дней = (2+2+12+2+2+2+2)/7 ≈ 3.43 — день -3 (12) выше среднего и обрывает
        // серию сразу после двух спокойных дней (-1, -2).
        assertEquals(2, notifier.widgetSummary().calmStreakDays)
    }

    @Test
    fun `widgetSummary's calm streak is bounded by how far back the notification history actually goes`() = runTest {
        for (daysAgo in 1..7) {
            insertLowNotifications(count = 2, daysAgo = daysAgo, keyPrefix = "day$daysAgo")
        }

        // Все 7 дней истории спокойные (счёт всегда равен среднему) — серия не должна "додумывать"
        // спокойные дни за пределами того, что реально есть в базе (earliestDay = день -7).
        assertEquals(7, notifier.widgetSummary().calmStreakDays)
    }

    @Test
    fun `widgetSummary computes the percent change versus yesterday`() = runTest {
        insertLowNotifications(count = 1, daysAgo = 8, keyPrefix = "history-marker")
        insertLowNotifications(count = 10, daysAgo = 1, keyPrefix = "yesterday")
        insertLowNotifications(count = 15, daysAgo = 0, keyPrefix = "today")

        val summary = notifier.widgetSummary()

        assertEquals(15, summary.hiddenToday)
        assertEquals(50, summary.changeVsYesterdayPercent)
    }

    @Test
    fun `widgetSummary reports a 100 percent increase when there were no hidden notifications yesterday`() = runTest {
        insertLowNotifications(count = 1, daysAgo = 8, keyPrefix = "history-marker")
        insertLowNotifications(count = 3, daysAgo = 0, keyPrefix = "today")

        assertEquals(100, notifier.widgetSummary().changeVsYesterdayPercent)
    }

    @Test
    fun `widgetSummary reports no trend right after midnight when yesterday had hidden notifications but today has none yet`() = runTest {
        insertLowNotifications(count = 1, daysAgo = 8, keyPrefix = "history-marker")
        insertLowNotifications(count = 3, daysAgo = 1, keyPrefix = "yesterday")

        val summary = notifier.widgetSummary()

        assertEquals(0, summary.hiddenToday)
        assertNull(summary.changeVsYesterdayPercent)
    }

    @Test
    fun `widgetSummary reports zero change when both today and yesterday have no hidden notifications`() = runTest {
        insertLowNotifications(count = 1, daysAgo = 8, keyPrefix = "history-marker")

        val summary = notifier.widgetSummary()

        assertEquals(0, summary.changeVsYesterdayPercent)
        assertEquals(false, summary.isNoisyDay)
    }

    @Test
    fun `widgetSummary marks the day as noisy when above the 7-day average`() = runTest {
        insertLowNotifications(count = 1, daysAgo = 8, keyPrefix = "history-marker")
        for (daysAgo in 1..7) {
            insertLowNotifications(count = 2, daysAgo = daysAgo, keyPrefix = "past-$daysAgo")
        }
        insertLowNotifications(count = 5, daysAgo = 0, keyPrefix = "today")

        assertEquals(true, notifier.widgetSummary().isNoisyDay)
    }

    @Test
    fun `widgetSummary marks the day as calm when at or below the 7-day average`() = runTest {
        insertLowNotifications(count = 1, daysAgo = 8, keyPrefix = "history-marker")
        for (daysAgo in 1..7) {
            insertLowNotifications(count = 4, daysAgo = daysAgo, keyPrefix = "past-$daysAgo")
        }
        insertLowNotifications(count = 2, daysAgo = 0, keyPrefix = "today")

        assertEquals(false, notifier.widgetSummary().isNoisyDay)
    }

    @Test
    fun `widgetSummary stays calm when today is above the average but within the 20 percent margin`() = runTest {
        insertLowNotifications(count = 1, daysAgo = 8, keyPrefix = "history-marker")
        for (daysAgo in 1..7) {
            insertLowNotifications(count = 10, daysAgo = daysAgo, keyPrefix = "past-$daysAgo")
        }
        insertLowNotifications(count = 12, daysAgo = 0, keyPrefix = "today")

        assertEquals(false, notifier.widgetSummary().isNoisyDay)
    }

    @Test
    fun `widgetSummary marks the day as noisy when today exceeds the average by more than 20 percent`() = runTest {
        insertLowNotifications(count = 1, daysAgo = 8, keyPrefix = "history-marker")
        for (daysAgo in 1..7) {
            insertLowNotifications(count = 10, daysAgo = daysAgo, keyPrefix = "past-$daysAgo")
        }
        insertLowNotifications(count = 13, daysAgo = 0, keyPrefix = "today")

        assertEquals(true, notifier.widgetSummary().isNoisyDay)
    }

    @Test
    fun `widgetSummary's hiddenToday matches countHiddenToday, using the same definition of hidden`() = runTest {
        insertLowNotifications(count = 1, daysAgo = 8, keyPrefix = "history-marker")
        insertLowNotifications(count = 3, daysAgo = 0, keyPrefix = "today")
        insertNotification(key = "today-important", channelImportance = NotificationManager.IMPORTANCE_HIGH)

        assertEquals(notifier.countHiddenToday(), notifier.widgetSummary().hiddenToday)
    }

    @Test
    fun `title stays the app name while the icon row tracks unread hidden notifications`() = runTest {
        val readLow = insertNotification(key = "read-low", channelImportance = NotificationManager.IMPORTANCE_LOW)
            .withEntity { it.copy(isRead = true) }

        notifier.updateNotification(listOf(readLow))
        assertEquals("Глушилка", statusNotificationTitle())
        assertNull(statusNotificationSecondLine())

        val unreadLow = insertNotification(key = "unread-low", channelImportance = NotificationManager.IMPORTANCE_LOW)
        notifier.updateNotification(listOf(readLow, unreadLow))
        assertEquals("Глушилка", statusNotificationTitle())
        assertEquals("Новые уведомления: ", statusNotificationSecondLine())

        notifier.updateNotification(listOf(readLow, unreadLow.withEntity { it.copy(isRead = true) }))
        assertEquals("Глушилка", statusNotificationTitle())
        assertNull(statusNotificationSecondLine())
    }

    @Test
    fun `title reflects active quiet mode and reverts once it is turned off`() = runTest {
        notifier.updateNotification(emptyList())
        assertEquals("Глушилка", statusNotificationTitle())

        quietModeStateStore.toggleManual()
        notifier.updateNotification(emptyList())
        assertEquals("Глушилка в тихом режиме", statusNotificationTitle())

        quietModeStateStore.toggleManual()
        notifier.updateNotification(emptyList())
        assertEquals("Глушилка", statusNotificationTitle())
    }

    @Test
    fun `quiet mode title has no unread marker and still shows the new-notifications row`() = runTest {
        quietModeStateStore.toggleManual()
        val unreadLow = insertNotification(key = "unread-low", channelImportance = NotificationManager.IMPORTANCE_LOW)

        notifier.updateNotification(listOf(unreadLow))

        assertEquals("Глушилка в тихом режиме", statusNotificationTitle())
        assertEquals("Новые уведомления: ", statusNotificationSecondLine())
        assertEquals(View.VISIBLE, collapsedStatusRoot().findViewById<View>(R.id.status_new_row).visibility)
        assertEquals(View.VISIBLE, expandedStatusRoot().findViewById<View>(R.id.status_new_row).visibility)
    }

    @Test
    fun `title reflects quiet mode activated by the recurring schedule, not just the manual flag`() = runTest {
        // Расписание на весь день и все дни недели — не зависит от момента запуска теста.
        quietModeStateStore.setScheduleEnabled(true)
        quietModeStateStore.setScheduleWindow(startMinute = 0, endMinute = 23 * 60 + 59)
        quietModeStateStore.setScheduleDaysMask(QUIET_MODE_ALL_DAYS_MASK)

        notifier.updateNotification(emptyList())

        assertEquals("Глушилка в тихом режиме", statusNotificationTitle())
    }

    @Test
    fun `refresh reposts the current snapshot using the persisted processing flag`() = runTest {
        insertNotification(key = "low", channelImportance = NotificationManager.IMPORTANCE_LOW)

        notifier.refresh()

        assertEquals("Сегодня скрыто 1 уведомление", statusNotificationText())
        assertEquals("Новые уведомления: ", statusNotificationSecondLine())
    }

    @Test
    fun `refresh cancels the status notification when processing is disabled`() = runTest {
        insertNotification(key = "unread", channelImportance = NotificationManager.IMPORTANCE_HIGH)
        processingStateStore.setEnabled(false)

        notifier.refresh()

        assertNull(activeStatusNotification())
    }

    @Test
    fun `start re-queries today on date change signal without a notifications table write`() = runTest {
        val counting = CountingTodayRepository(repository)
        val signal = DateChangeSignal()
        val testNotifier = HushboxStatusNotifier(
            context,
            counting,
            NotificationEnricher(
                classifierDataRepository,
                criticalPackageRepository,
                appWhitelistRuleRepository,
                processingStateStore,
                context,
                CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined),
            ),
            processingStateStore,
            quietModeStateStore,
            NoOpWidgetUpdater,
            backgroundScope,
            signal,
        )
        testNotifier.start()
        advanceTimeBy(400)
        advanceUntilIdle()
        val afterStart = counting.observeTodayCallCount
        assertTrue(afterStart >= 1)

        signal.notifyDateChanged()
        advanceTimeBy(400)
        advanceUntilIdle()

        assertEquals(afterStart + 1, counting.observeTodayCallCount)
    }

    @Test
    fun `the summary carries a Disable action wired to NotificationDisableReceiver`() = runTest {
        notifier.updateNotification(emptyList())

        val notification = activeStatusNotification() ?: error("no status notification posted")
        assertEquals(2, notification.actions?.size)
        val action = notification.actions!![0]
        assertEquals("Отключить", action.title)
        val receiverIntent = shadowOf(action.actionIntent).savedIntent
        assertEquals(
            NotificationDisableReceiver::class.java.name,
            receiverIntent.component?.className,
        )
    }

    @Test
    fun `the summary carries a quiet mode toggle action wired to QuietModeToggleReceiver, label reflecting current state`() = runTest {
        notifier.updateNotification(emptyList(), quietModeManualEnabled = false)
        var notification = activeStatusNotification() ?: error("no status notification posted")
        var action = notification.actions!![1]
        assertEquals("Тихий режим", action.title)
        assertEquals(
            QuietModeToggleReceiver::class.java.name,
            shadowOf(action.actionIntent).savedIntent.component?.className,
        )

        notifier.updateNotification(emptyList(), quietModeManualEnabled = true)
        notification = activeStatusNotification() ?: error("no status notification posted")
        action = notification.actions!![1]
        assertEquals("Обычный режим", action.title)
    }

    @Test
    fun `collapsed and expanded shade share the title and the summary gap`() = runTest {
        val low = insertNotification(key = "l1", channelImportance = NotificationManager.IMPORTANCE_LOW)
        notifier.updateNotification(listOf(low))

        val notification = activeStatusNotification() ?: error("no status notification posted")
        assertEquals("Глушилка", statusNotificationTitle())
        assertEquals("Сегодня скрыто 1 уведомление", statusNotificationText())

        val lineGap = context.resources.getDimensionPixelSize(R.dimen.status_notification_line_gap)
        listOf(collapsedStatusRoot(), expandedStatusRoot()).forEach { root ->
            val body = root as ViewGroup
            assertEquals(R.id.status_title, body.getChildAt(0).id)
            assertEquals(R.id.status_new_row, body.getChildAt(1).id)
            assertEquals(R.id.status_summary, body.getChildAt(2).id)
            assertEquals("Глушилка", body.findViewById<TextView>(R.id.status_title).text.toString())
            assertEquals(
                "Сегодня скрыто 1 уведомление",
                body.findViewById<TextView>(R.id.status_summary).text.toString(),
            )
            assertEquals(0, topMargin(body))
            assertEquals(lineGap, topMargin(body.findViewById(R.id.status_new_row)))
            assertEquals(lineGap, topMargin(body.findViewById(R.id.status_summary)))
            assertEquals(View.VISIBLE, body.findViewById<View>(R.id.status_new_row).visibility)
        }
    }

    @Test
    fun `shade without unread icons keeps the summary and hides the icon row`() = runTest {
        notifier.updateNotification(emptyList())

        val collapsed = collapsedStatusRoot()
        assertEquals(
            "Сегодня скрыто 0 уведомлений",
            collapsed.findViewById<TextView>(R.id.status_summary).text.toString(),
        )
        assertEquals(View.GONE, collapsed.findViewById<View>(R.id.status_new_row).visibility)
        assertEquals(View.GONE, expandedStatusRoot().findViewById<View>(R.id.status_new_row).visibility)
    }

    @Test
    fun `new label is full for up to four icons and short when there are more`() = runTest {
        suspend fun postIcons(count: Int) {
            val rows = (1..count).map { index ->
                val packageName = "com.hidden.$index"
                installApp(packageName, "App $index")
                insertNotification(
                    key = "hidden-$index",
                    channelImportance = NotificationManager.IMPORTANCE_LOW,
                    packageName = packageName,
                    postedAt = todayMillis + index,
                )
            }
            notifier.updateNotification(rows)
        }

        postIcons(4)
        assertEquals("Новые уведомления: ", statusNotificationSecondLine())
        assertEquals(4, visibleStatusAppIcons().size)

        postIcons(5)
        assertEquals("Новые: ", statusNotificationSecondLine())
        assertEquals(5, visibleStatusAppIcons().size)

        processingStateStore.setAppLanguage(LANGUAGE_EN)
        postIcons(4)
        assertEquals("New notifications: ", statusNotificationSecondLine())
        postIcons(5)
        assertEquals("New: ", statusNotificationSecondLine())
    }

    @Test
    fun `second line shows one icon per unread hidden app, newest first`() = runTest {
        installApp("com.mail", "Mail")
        installApp("com.telegram", "Telegram")
        val older = insertNotification(
            key = "mail-old",
            channelImportance = NotificationManager.IMPORTANCE_LOW,
            packageName = "com.mail",
            postedAt = todayMillis,
        )
        val newerSameApp = insertNotification(
            key = "mail-new",
            channelImportance = NotificationManager.IMPORTANCE_MIN,
            packageName = "com.mail",
            postedAt = todayMillis + 2_000,
        )
        val newestOtherApp = insertNotification(
            key = "tg",
            channelImportance = NotificationManager.IMPORTANCE_LOW,
            packageName = "com.telegram",
            postedAt = todayMillis + 4_000,
        )
        // Прочитанное с третьего пакета иконку не добавляет.
        installApp("com.read", "Read")
        val readOther = insertNotification(
            key = "read-other",
            channelImportance = NotificationManager.IMPORTANCE_LOW,
            packageName = "com.read",
            postedAt = todayMillis + 5_000,
        ).withEntity { it.copy(isRead = true) }

        notifier.updateNotification(listOf(older, newerSameApp, newestOtherApp, readOther))

        val icons = visibleStatusAppIcons()
        assertEquals(listOf("Telegram", "Mail"), icons.map { it.contentDescription.toString() })
        assertEquals(View.GONE, expandedStatusRoot().findViewById<View>(R.id.status_new_overflow).visibility)
        val lineHeight = context.resources.getDimensionPixelSize(R.dimen.status_notification_new_line_height)
        val row = expandedStatusRoot().findViewById<View>(R.id.status_new_row)
        assertEquals(lineHeight, row.layoutParams.height)
        val gapPx = statusIconGapPx(statusLinePaint(context.resources))
        icons.forEachIndexed { index, icon ->
            assertEquals(lineHeight, icon.layoutParams.height)
            assertEquals(lineHeight, icon.layoutParams.width)
            assertNotNull(icon.drawable)
            val margin = (icon.layoutParams as ViewGroup.MarginLayoutParams).marginStart
            assertEquals(if (index == 0) STATUS_LABEL_ICON_GAP_EXTRA_PX else gapPx, margin)
        }
    }

    @Test
    fun `second line skips an app whose icon cannot be loaded`() = runTest {
        installApp("com.telegram", "Telegram")
        val installed = insertNotification(
            key = "installed",
            channelImportance = NotificationManager.IMPORTANCE_LOW,
            packageName = "com.telegram",
        )
        val missing = insertNotification(
            key = "missing",
            channelImportance = NotificationManager.IMPORTANCE_LOW,
            packageName = "com.not.installed",
            postedAt = todayMillis + 1_000,
        )

        notifier.updateNotification(listOf(installed, missing))

        assertEquals(listOf("Telegram"), visibleStatusAppIcons().map { it.contentDescription.toString() })
        assertEquals(View.GONE, expandedStatusRoot().findViewById<View>(R.id.status_new_overflow).visibility)
    }

    @Test
    fun `second line keeps a snoozed ongoing app icon after the package is no longer visible`() = runTest {
        val bitmap = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
        ShadeAppIconCache.store("com.vpn.status", "VPN", bitmap)
        val hidden = insertNotification(
            key = "vpn",
            channelImportance = NotificationManager.IMPORTANCE_LOW,
            packageName = "com.vpn.status",
        )

        notifier.updateNotification(listOf(hidden))

        assertEquals(listOf("VPN"), visibleStatusAppIcons().map { it.contentDescription.toString() })
    }

    @Test
    fun `second line collapses apps that do not fit into a plus count`() = runTest {
        val rows = (1..12).map { index ->
            val packageName = "com.hidden.$index"
            installApp(packageName, "App $index")
            insertNotification(
                key = "hidden-$index",
                channelImportance = NotificationManager.IMPORTANCE_LOW,
                packageName = packageName,
                postedAt = todayMillis + index,
            )
        }
        notifier.updateNotification(rows)

        val expected = statusIconRowFor(
            processingStateStore.localizedContext(),
            unreadHiddenPackageNames(rows.map { it.notification }),
        )
        assertTrue(expected.overflow > 0)
        assertEquals(
            expected.packageNames,
            visibleStatusAppIcons().map { it.contentDescription.toString().removePrefix("App ").let { "com.hidden.$it" } },
        )
        val root = expandedStatusRoot()
        val overflow = root.findViewById<TextView>(R.id.status_new_overflow)
        assertEquals(STATUS_ICON_OVERFLOW_ELLIPSIS, overflow.text.toString())
        val gapPx = statusIconGapPx(statusLinePaint(context.resources))
        assertEquals(gapPx, (overflow.layoutParams as ViewGroup.MarginLayoutParams).marginStart)
        val row = root.findViewById<View>(R.id.status_new_row)
        val chevronEndInsetPx = statusChevronEndInsetPx(context.resources)
        assertEquals(chevronEndInsetPx, row.paddingEnd)
        val spacer = root.findViewById<View>(R.id.status_new_overflow_spacer)
        val spacerParams = spacer.layoutParams as LinearLayout.LayoutParams
        assertEquals(0, spacerParams.width)
        assertTrue(spacerParams.weight > 0f)
        val rowGroup = row as ViewGroup
        assertEquals(rowGroup.indexOfChild(spacer) + 1, rowGroup.indexOfChild(overflow))
    }

    @Test
    fun `unread hidden packages are one per app, newest first, skipping read`() {
        val older = notification(packageName = "com.older", postedAt = 10, isRead = false)
        val newerSame = notification(packageName = "com.older", postedAt = 30, isRead = false)
        val middle = notification(packageName = "com.middle", postedAt = 20, isRead = false)
        val readNewest = notification(packageName = "com.read", postedAt = 40, isRead = true)
        assertEquals(
            listOf("com.older", "com.middle"),
            unreadHiddenPackageNames(listOf(older, middle, newerSame, readNewest)),
        )
    }

    @Test
    fun `icon row keeps every app while they fit`() {
        val row = statusAppIconRow(
            packageNames = listOf("a", "b"),
            maxSlots = 8,
            budgetPx = 1_000,
            iconSizePx = 20,
            iconGapPx = 2,
            ellipsisWidthPx = 30,
        )
        assertEquals(listOf("a", "b"), row.packageNames)
        assertEquals(0, row.overflow)
    }

    @Test
    fun `icon row shows an ellipsis when the next icon would exceed the width`() {
        val row = statusAppIconRow(
            packageNames = listOf("a", "b", "c"),
            maxSlots = 8,
            // Две иконки и многоточие влезают впритык, третья иконка — уже нет.
            budgetPx = 20 + 2 + 20 + 2 + 10,
            iconSizePx = 20,
            iconGapPx = 2,
            ellipsisWidthPx = 10,
        )
        assertEquals(listOf("a", "b"), row.packageNames)
        assertEquals(1, row.overflow)
    }

    @Test
    fun `icon row reserves room for the ellipsis and stays within the slot cap`() {
        val many = (1..12).map { "app$it" }
        val capped = statusAppIconRow(
            packageNames = many,
            maxSlots = 8,
            budgetPx = 10_000,
            iconSizePx = 20,
            iconGapPx = 2,
            ellipsisWidthPx = 30,
        )
        assertEquals(8, capped.packageNames.size)
        assertEquals(4, capped.overflow)

        val narrow = statusAppIconRow(
            packageNames = many,
            maxSlots = 8,
            // Одна иконка и многоточие влезают впритык: размер + зазор + ширина «…».
            // Вторая иконка добавляет ещё размер и зазор.
            budgetPx = 20 + 2 + 40,
            iconSizePx = 20,
            iconGapPx = 2,
            ellipsisWidthPx = 40,
        )
        assertEquals(listOf("app1"), narrow.packageNames)
        assertEquals(11, narrow.overflow)
    }

    @Test
    fun `icon row right edge is the expand chevron, not the notification edge`() {
        val packages = (1..20).map { "app$it" }
        val resources = context.resources
        val paint = statusLinePaint(resources)
        val labelWidth = ceil(
            paint.measureText(statusNewNotificationsLabel(context, packages.size)).toDouble(),
        ).toInt()
        val iconSizePx = resources.getDimensionPixelSize(R.dimen.status_notification_new_line_height)
        val iconGapPx = statusIconGapPx(paint)
        val ellipsisWidthPx = ceil(paint.measureText(STATUS_ICON_OVERFLOW_ELLIPSIS).toDouble()).toInt()
        fun row(contentWidthPx: Int) = statusAppIconRow(
            packageNames = packages,
            maxSlots = STATUS_APP_ICON_SLOT_COUNT,
            budgetPx = (contentWidthPx - labelWidth - iconGapPx - STATUS_LABEL_ICON_GAP_EXTRA_PX).coerceAtLeast(0),
            iconSizePx = iconSizePx,
            iconGapPx = iconGapPx,
            ellipsisWidthPx = ellipsisWidthPx,
        )

        // Правая граница — край шеврона: ширина экрана минус поля шаблона и padding глифа.
        val atChevron = row(statusIconRowContentWidthPx(resources))
        assertEquals(atChevron, statusIconRowFor(context, packages))
        assertTrue(statusIconRowContentWidthPx(resources) <= resources.displayMetrics.widthPixels)
    }

    private fun notification(packageName: String, postedAt: Long, isRead: Boolean) = NotificationEntity(
        notificationKey = "$packageName-$postedAt",
        packageName = packageName,
        title = packageName,
        text = "text",
        postedAt = postedAt,
        isRead = isRead,
    )

    private fun installApp(packageName: String, label: String) {
        val appInfo = ApplicationInfo().apply {
            this.packageName = packageName
            nonLocalizedLabel = label
        }
        val packageInfo = PackageInfo().apply {
            this.packageName = packageName
            applicationInfo = appInfo
        }
        shadowOf(context.packageManager).installPackage(packageInfo)
    }

    private fun statusNotificationText(): String {
        val notification = activeStatusNotification() ?: error("no status notification posted")
        return notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString()
    }

    private fun statusNotificationSecondLine(): String? {
        val expanded = statusNewLabel(expandedStatusRoot())
        val collapsed = statusNewLabel(collapsedStatusRoot())
        assertEquals(expanded, collapsed)
        return expanded
    }

    private fun statusNewLabel(root: View): String? {
        val row = root.findViewById<View>(R.id.status_new_row) ?: return null
        if (row.visibility != View.VISIBLE) return null
        return root.findViewById<TextView>(R.id.status_new_label).text.toString()
    }

    private fun collapsedStatusRoot(): View {
        val notification = activeStatusNotification() ?: error("no status notification posted")
        @Suppress("DEPRECATION")
        val remote = notification.contentView ?: error("no collapsed status content")
        return remote.apply(context, FrameLayout(context))
    }

    private fun expandedStatusRoot(): View {
        val notification = activeStatusNotification() ?: error("no status notification posted")
        @Suppress("DEPRECATION")
        val remote = notification.bigContentView ?: error("no expanded status content")
        return remote.apply(context, FrameLayout(context))
    }

    private fun topMargin(view: View): Int =
        (view.layoutParams as ViewGroup.MarginLayoutParams).topMargin

    private fun visibleStatusAppIcons(): List<ImageView> {
        val expanded = visibleStatusAppIcons(expandedStatusRoot())
        val collapsed = visibleStatusAppIcons(collapsedStatusRoot())
        assertEquals(
            expanded.map { it.contentDescription?.toString() },
            collapsed.map { it.contentDescription?.toString() },
        )
        return expanded
    }

    private fun visibleStatusAppIcons(root: View): List<ImageView> {
        return listOf(
            R.id.status_app_icon_0,
            R.id.status_app_icon_1,
            R.id.status_app_icon_2,
            R.id.status_app_icon_3,
            R.id.status_app_icon_4,
            R.id.status_app_icon_5,
            R.id.status_app_icon_6,
            R.id.status_app_icon_7,
        ).map { root.findViewById<ImageView>(it) }
            .filter { it.visibility == View.VISIBLE }
    }

    private fun statusNotificationTitle(): String {
        val notification = activeStatusNotification() ?: error("no status notification posted")
        return notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString()
    }

    private fun activeStatusNotification(): Notification? = shadowNotificationManager.getNotification(STATUS_NOTIFICATION_ID)

    private fun fromShadeExtra(): Boolean {
        val notification = activeStatusNotification() ?: error("no status notification posted")
        val pendingIntent = notification.contentIntent ?: error("no content intent set")
        return shadowOf(pendingIntent).savedIntent.getBooleanExtra(EXTRA_FROM_SHADE, false)
    }

    /** Вставляет [count] уведомлений с приоритетом LOW за день, отстоящий от "сегодня" на
     *  [daysAgo] суток — для тестов [HushboxStatusNotifier.widgetSummary], где нужны данные за
     *  несколько дней подряд. [keyPrefix] должен быть уникален для каждого вызова в тесте, иначе
     *  дедупликация по совпадению контента (см. комментарий у [sampleNotification]) схлопнёт
     *  вставки в одну строку. */
    private suspend fun insertLowNotifications(count: Int, daysAgo: Int, keyPrefix: String) {
        val postedAt = todayMillis - daysAgo * 24 * 60 * 60 * 1000L
        repeat(count) { index ->
            insertNotification(key = "$keyPrefix-$index", channelImportance = NotificationManager.IMPORTANCE_LOW, postedAt = postedAt)
        }
    }

    private var nextId = 1L

    /**
     * Помимо upsert+saveFeatures, считает и сохраняет score и classifiedPriority — как боевой
     * пайплайн постановки ([HushboxNotificationListenerService.onNotificationPosted]). Иначе
     * шторка не отличила бы important/low по channelImportance (`score = null` → IMPORTANT), а SQL
     * «скрытые за день» не увидел бы LOW без [NotificationEntity.classifiedPriority].
     */
    private suspend fun insertNotification(
        key: String,
        channelImportance: Int?,
        hasSensitiveKeyword: Boolean = false,
        postedAt: Long = todayMillis,
        isWhitelisted: Boolean = false,
        isBlacklisted: Boolean = false,
        packageName: String = "com.example.app",
    ): NotificationWithFeatures {
        val featuresForScore = sampleFeatures(
            notificationId = 0,
            channelImportance = channelImportance,
            hasSensitiveKeyword = hasSensitiveKeyword,
        )
        val score = NotificationClassifier.score(
            featuresForScore,
            classifierDataRepository.getWeights(),
            opens = 0.0,
            dismissals = 0.0,
        )
        val classifiedPriority = NotificationClassifier.classifyFromScore(featuresForScore, score)
        val entity = sampleNotification(key = key, postedAt = postedAt, packageName = packageName).copy(
            isWhitelisted = isWhitelisted,
            isBlacklisted = isBlacklisted,
            score = score,
            classifiedPriority = classifiedPriority,
        )
        val id = repository.upsert(entity)
        val features = featuresForScore.copy(notificationId = id)
        classifierDataRepository.saveFeatures(features)
        return row(entity.copy(id = id), features)
    }

    private fun row(entity: NotificationEntity, features: NotificationFeatureEntity? = null) =
        NotificationWithFeatures(entity, features)

    private fun NotificationWithFeatures.withEntity(transform: (NotificationEntity) -> NotificationEntity) =
        row(transform(notification), features)

    // title включает key — иначе NotificationDao.upsert() схлопывает разные тестовые уведомления
    // в одну строку по findRecentDuplicateByContent (совпадение packageName+title+text в пределах
    // DUPLICATE_CONTENT_WINDOW_MS), и они начинают делить один и тот же id/features/score.
    private fun sampleNotification(
        key: String,
        postedAt: Long = todayMillis,
        packageName: String = "com.example.app",
    ) = NotificationEntity(
        notificationKey = key,
        packageName = packageName,
        title = "Title $key",
        text = "Text",
        postedAt = postedAt,
    )

    private fun sampleFeatures(
        notificationId: Long,
        channelImportance: Int?,
        hasSensitiveKeyword: Boolean = false,
    ) = NotificationFeatureEntity(
        notificationId = notificationId,
        appCategory = ApplicationInfo.CATEGORY_UNDEFINED,
        channelId = null,
        channelImportance = channelImportance,
        hasSensitiveKeyword = hasSensitiveKeyword,
        hourOfDay = 12,
    )

    // Отдельный экземпляр с подменённым WidgetUpdater — notifier из setUp() всегда на NoOpWidgetUpdater,
    // а тестам на сам факт/момент вызова нужен наблюдаемый двойник.
    private fun notifierWith(widgetUpdater: WidgetUpdater) = createNotifier(widgetUpdater)

    private fun createNotifier(widgetUpdater: WidgetUpdater) = HushboxStatusNotifier(
        context,
        repository,
        NotificationEnricher(
            classifierDataRepository,
            criticalPackageRepository,
            appWhitelistRuleRepository,
            processingStateStore,
            context,
            CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined),
        ),
        processingStateStore,
        quietModeStateStore,
        widgetUpdater,
        notifierScope,
    )
}

private class RecordingWidgetUpdater(private val onUpdate: () -> Unit) : WidgetUpdater {
    override suspend fun updateAll() = onUpdate()
}

/** Оборачивает реальный [NotificationRepository], считая обращения к [NotificationRepository.observeToday]
 *  — регрессия для полуночного DateChangeSignal в [HushboxStatusNotifier.start]. */
private class CountingTodayRepository(
    private val delegate: NotificationRepository,
) : NotificationRepository by delegate {
    var observeTodayCallCount = 0
        private set

    override fun observeToday(): Flow<List<NotificationWithFeatures>> {
        observeTodayCallCount++
        return delegate.observeToday()
    }
}
