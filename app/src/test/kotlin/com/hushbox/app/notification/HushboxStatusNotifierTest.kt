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
    private lateinit var shadowNotificationManager: ShadowNotificationManager

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java,
        ).allowMainThreadQueries().build()
        repository = NotificationRepositoryImpl(
            database.notificationDao(),
            database.notificationEventDao(),
            database.notificationFeatureDao(),
            database.appAffinityDao(),
            database.classifierWeightsDao(),
            database.appSettingsDao(),
        )
        // Робелектрик может переиспользовать один и тот же файл SharedPreferences между тестовыми
        // методами — без явной очистки значение "enabled" протекало бы из предыдущего теста.
        context.getSharedPreferences("hushbox_settings", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        processingStateStore = ProcessingStateStore(context)
        notifier = HushboxStatusNotifier(context, repository, processingStateStore, CoroutineScope(SupervisorJob()))
        shadowNotificationManager = shadowOf(context.getSystemService(NotificationManager::class.java))
        shadowNotificationManager.setNotificationsEnabled(true)
        shadowOf(ApplicationProvider.getApplicationContext<android.app.Application>())
            .grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
    }

    @After
    fun tearDown() {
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
        val id = repository.upsert(sampleNotification(key = "posted-then-read"))
        repository.saveFeatures(
            sampleFeatures(notificationId = id, channelImportance = NotificationManager.IMPORTANCE_HIGH),
        )
        notifier.updateNotification(listOf(sampleNotification(key = "posted-then-read").copy(id = id)))
        assertEquals("🔴 0 · 🟡 1 · 🟢 0", statusNotificationText())

        notifier.updateNotification(emptyList())

        assertEquals("🔴 0 · 🟡 0 · 🟢 0", statusNotificationText())
    }

    @Test
    fun `disabled processing cancels the status notification regardless of counts`() = runTest {
        val id = repository.upsert(sampleNotification(key = "unread"))
        repository.saveFeatures(
            sampleFeatures(notificationId = id, channelImportance = NotificationManager.IMPORTANCE_HIGH),
        )

        notifier.updateNotification(listOf(sampleNotification(key = "unread").copy(id = id)), enabled = false)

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
        val id = repository.upsert(sampleNotification(key = "unread"))
        repository.saveFeatures(
            sampleFeatures(notificationId = id, channelImportance = NotificationManager.IMPORTANCE_HIGH),
        )

        notifier.refresh()

        assertEquals("🔴 0 · 🟡 1 · 🟢 0", statusNotificationText())
    }

    @Test
    fun `refresh cancels the status notification when processing is disabled`() = runTest {
        val id = repository.upsert(sampleNotification(key = "unread"))
        repository.saveFeatures(
            sampleFeatures(notificationId = id, channelImportance = NotificationManager.IMPORTANCE_HIGH),
        )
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

    private suspend fun insertNotification(
        key: String,
        channelImportance: Int?,
        hasSensitiveKeyword: Boolean = false,
    ): NotificationEntity {
        val entity = sampleNotification(key = key)
        val id = repository.upsert(entity)
        repository.saveFeatures(
            sampleFeatures(
                notificationId = id,
                channelImportance = channelImportance,
                hasSensitiveKeyword = hasSensitiveKeyword,
            ),
        )
        return entity.copy(id = id)
    }

    private fun sampleNotification(key: String) = NotificationEntity(
        notificationKey = key,
        packageName = "com.example.app",
        title = "Title",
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
