package com.hushbox.app.notification

import android.app.Notification
import android.app.NotificationManager
import android.content.pm.ApplicationInfo
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.data.local.AppDatabase
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.local.NotificationFeatureEntity
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.data.repository.NotificationRepositoryImpl
import com.hushbox.app.ui.EXTRA_TARGET_PRIORITY
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowNotificationManager

@RunWith(RobolectricTestRunner::class)
class HushboxStatusNotifierTest {

    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private lateinit var database: AppDatabase
    private lateinit var repository: NotificationRepository
    private lateinit var processingStateStore: ProcessingStateStore
    private lateinit var notifier: HushboxStatusNotifier
    private lateinit var notifierScope: CoroutineScope
    private lateinit var shadowNotificationManager: ShadowNotificationManager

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
        repository = NotificationRepositoryImpl(
            database.notificationDao(),
            database.notificationEventDao(),
            database.notificationFeatureDao(),
            database.appAffinityDao(),
            database.classifierWeightsDao(),
            database.appSettingsDao(),
            database.criticalPackageDao(),
        )
        // Робелектрик может переиспользовать один и тот же файл SharedPreferences между тестовыми
        // методами — без явной очистки значение "enabled" протекало бы из предыдущего теста.
        context.getSharedPreferences("hushbox_settings", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        processingStateStore = ProcessingStateStore(context)
        notifierScope = CoroutineScope(SupervisorJob())
        notifier = HushboxStatusNotifier(context, repository, processingStateStore, notifierScope)
        shadowNotificationManager = shadowOf(context.getSystemService(NotificationManager::class.java))
        shadowNotificationManager.setNotificationsEnabled(true)
        shadowOf(ApplicationProvider.getApplicationContext<android.app.Application>())
            .grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
    }

    @After
    fun tearDown() {
        notifierScope.cancel()
        database.close()
    }

    @Test
    fun `counts unread notifications into the matching priority bucket`() = runTest {
        val critical = insertNotification(key = "c1", channelImportance = null, hasSensitiveKeyword = true)
        val important = insertNotification(key = "i1", channelImportance = NotificationManager.IMPORTANCE_HIGH)
        val low1 = insertNotification(key = "l1", channelImportance = NotificationManager.IMPORTANCE_LOW)
        val low2 = insertNotification(key = "l2", channelImportance = NotificationManager.IMPORTANCE_MIN)

        notifier.updateNotification(listOf(critical, important, low1, low2))

        assertEquals("🔴 1 · 🟡 1 · 🟢 2", statusNotificationText())
    }

    @Test
    fun `read notifications are not counted`() {
        runTest {
            val unread = insertNotification(key = "unread", channelImportance = NotificationManager.IMPORTANCE_HIGH)
            val readEntity = insertNotification(key = "read", channelImportance = NotificationManager.IMPORTANCE_HIGH)
            val read = readEntity.copy(isRead = true)

            notifier.updateNotification(listOf(unread, read))

            assertEquals("🔴 0 · 🟡 1 · 🟢 0", statusNotificationText())
        }
    }

    @Test
    fun `notifications without saved features default to important, matching the in-app list`() = runTest {
        val withFeatures = insertNotification(key = "with-features", channelImportance = NotificationManager.IMPORTANCE_HIGH)
        val withoutFeaturesId = repository.upsert(sampleNotification(key = "no-features"))
        val withoutFeatures = sampleNotification(key = "no-features").copy(id = withoutFeaturesId)

        notifier.updateNotification(listOf(withFeatures, withoutFeatures))

        assertEquals("🔴 0 · 🟡 2 · 🟢 0", statusNotificationText())
    }

    @Test
    fun `manually pinned priority overrides the auto classifier, matching the in-app list`() = runTest {
        val pinnedToLow = insertNotification(key = "pinned-low", channelImportance = NotificationManager.IMPORTANCE_HIGH)
        repository.setPinnedPriority(pinnedToLow.packageName, Priority.LOW, timestamp = 2_000)

        notifier.updateNotification(listOf(pinnedToLow))

        assertEquals("🔴 0 · 🟡 0 · 🟢 1", statusNotificationText())
    }

    @Test
    fun `notifications without title or text are excluded, matching the in-app list`() = runTest {
        val blankEntity = sampleNotification(key = "blank").copy(title = null, text = " ")
        val blankId = repository.upsert(blankEntity)
        repository.saveFeatures(sampleFeatures(notificationId = blankId, channelImportance = NotificationManager.IMPORTANCE_HIGH))
        val blank = blankEntity.copy(id = blankId)

        notifier.updateNotification(listOf(blank))

        assertEquals("🔴 0 · 🟡 0 · 🟢 0", statusNotificationText())
    }

    @Test
    fun `all counts at zero still posts the status notification while processing is enabled`() = runTest {
        val entity = insertNotification(key = "posted-then-read", channelImportance = NotificationManager.IMPORTANCE_HIGH)
        notifier.updateNotification(listOf(entity))
        assertEquals("🔴 0 · 🟡 1 · 🟢 0", statusNotificationText())

        notifier.updateNotification(emptyList())

        assertEquals("🔴 0 · 🟡 0 · 🟢 0", statusNotificationText())
    }

    @Test
    fun `disabled processing cancels the status notification regardless of counts`() = runTest {
        val entity = insertNotification(key = "unread", channelImportance = NotificationManager.IMPORTANCE_HIGH)

        notifier.updateNotification(listOf(entity), enabled = false)

        assertNull(activeStatusNotification())
    }

    @Test
    fun `content intent targets the critical tab when a critical notification is unread`() = runTest {
        val critical = insertNotification(key = "c1", channelImportance = null, hasSensitiveKeyword = true)
        val important = insertNotification(key = "i1", channelImportance = NotificationManager.IMPORTANCE_HIGH)
        val low = insertNotification(key = "l1", channelImportance = NotificationManager.IMPORTANCE_LOW)

        notifier.updateNotification(listOf(critical, important, low))

        assertEquals(Priority.CRITICAL.name, targetPriorityExtra())
    }

    @Test
    fun `content intent targets the important tab when there is no unread critical notification`() = runTest {
        val important = insertNotification(key = "i1", channelImportance = NotificationManager.IMPORTANCE_HIGH)
        val low = insertNotification(key = "l1", channelImportance = NotificationManager.IMPORTANCE_LOW)

        notifier.updateNotification(listOf(important, low))

        assertEquals(Priority.IMPORTANT.name, targetPriorityExtra())
    }

    @Test
    fun `content intent targets the low tab when only low-priority notifications are unread`() = runTest {
        val low = insertNotification(key = "l1", channelImportance = NotificationManager.IMPORTANCE_LOW)

        notifier.updateNotification(listOf(low))

        assertEquals(Priority.LOW.name, targetPriorityExtra())
    }

    @Test
    fun `content intent defaults to the critical tab when nothing is unread`() = runTest {
        notifier.updateNotification(emptyList())

        assertEquals(Priority.CRITICAL.name, targetPriorityExtra())
    }

    @Test
    fun `refresh reposts the current snapshot using the persisted processing flag`() = runTest {
        insertNotification(key = "unread", channelImportance = NotificationManager.IMPORTANCE_HIGH)

        notifier.refresh()

        assertEquals("🔴 0 · 🟡 1 · 🟢 0", statusNotificationText())
    }

    @Test
    fun `refresh cancels the status notification when processing is disabled`() = runTest {
        insertNotification(key = "unread", channelImportance = NotificationManager.IMPORTANCE_HIGH)
        processingStateStore.setEnabled(false)

        notifier.refresh()

        assertNull(activeStatusNotification())
    }

    private fun statusNotificationText(): String {
        val notification = activeStatusNotification() ?: error("no status notification posted")
        return notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString()
    }

    private fun activeStatusNotification(): Notification? = shadowNotificationManager.getNotification(STATUS_NOTIFICATION_ID)

    private fun targetPriorityExtra(): String? {
        val notification = activeStatusNotification() ?: error("no status notification posted")
        val pendingIntent = notification.contentIntent ?: error("no content intent set")
        return shadowOf(pendingIntent).savedIntent.getStringExtra(EXTRA_TARGET_PRIORITY)
    }

    private var nextId = 1L

    /**
     * Помимо upsert+saveFeatures, считает и сохраняет score — как это делает боевой пайплайн
     * постановки уведомления ([HushboxNotificationListenerService.onNotificationPosted]) — иначе
     * [HushboxStatusNotifier] (который теперь читает [NotificationEntity.score], а не
     * пересчитывает приоритет заново по live-весам) видел бы score = null для всех тестовых
     * уведомлений и не мог бы отличить important/low по channelImportance.
     */
    private suspend fun insertNotification(
        key: String,
        channelImportance: Int?,
        hasSensitiveKeyword: Boolean = false,
    ): NotificationEntity {
        val entity = sampleNotification(key = key)
        val id = repository.upsert(entity)
        val features = sampleFeatures(
            notificationId = id,
            channelImportance = channelImportance,
            hasSensitiveKeyword = hasSensitiveKeyword,
        )
        repository.saveFeatures(features)
        val score = NotificationClassifier.score(features, repository.getWeights(), affinityScore = null, dismissals = 0)
        repository.updateScore(id, score)
        return entity.copy(id = id, score = score)
    }

    // title включает key — иначе NotificationDao.upsert() схлопывает разные тестовые уведомления
    // в одну строку по findRecentDuplicateByContent (совпадение packageName+title+text в пределах
    // DUPLICATE_CONTENT_WINDOW_MS), и они начинают делить один и тот же id/features/score.
    private fun sampleNotification(key: String) = NotificationEntity(
        notificationKey = key,
        packageName = "com.example.app",
        title = "Title $key",
        text = "Text",
        postedAt = 1_000,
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
}
