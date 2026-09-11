package com.hushbox.app.notification

import com.hushbox.app.data.local.resetHushboxSettingsStorage
import com.hushbox.app.data.local.quietModeStateStore
import android.app.Notification
import android.app.NotificationManager
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.data.local.AppDatabase
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.repository.ClassifierDataRepositoryImpl
import com.hushbox.app.data.repository.NotificationEventRepositoryImpl
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.data.repository.NotificationRepositoryImpl
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowNotificationManager

/**
 * Покрывает [QueuedImportantNotifier.showQueuedIfEnabled] (вызывает напрямую, минуя
 * [QuietModeStateStore.manualQuietModeEnded]/applicationScope — тот же прецедент, что и
 * [com.hushbox.app.di.SnoozeAlarmSchedulerTest]) и [showQueuedNotification] — саму бизнес-логику
 * репоста, по образцу [SnoozeAlarmReceiverTest].
 */
@RunWith(RobolectricTestRunner::class)
class QueuedImportantNotifierTest {

    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private lateinit var database: AppDatabase
    private lateinit var repository: NotificationRepository
    private lateinit var quietModeStateStore: QuietModeStateStore
    private lateinit var notifierScope: CoroutineScope
    private lateinit var notifier: QueuedImportantNotifier
    private lateinit var shadowNotificationManager: ShadowNotificationManager

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(Runnable::run)
            .setTransactionExecutor(Runnable::run)
            .build()
        val classifierDataRepository = ClassifierDataRepositoryImpl(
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
        context.resetHushboxSettingsStorage()
        quietModeStateStore = context.quietModeStateStore()
        notifierScope = CoroutineScope(SupervisorJob())
        notifier = QueuedImportantNotifier(context, repository, quietModeStateStore, notifierScope)

        ensureQuietModeQueuedChannel(context)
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
    fun `showQueuedIfEnabled does nothing when the setting is off`() = runTest {
        val id = repository.upsert(sampleNotification(key = "key-1"))
        repository.setQueuedForQuietMode(id)

        notifier.showQueuedIfEnabled()

        assertNull(shadowNotificationManager.getNotification(QUEUED_NOTIFICATION_ID_OFFSET + id.toInt()))
        assertEquals(1, repository.getAllQueuedForQuietMode().size)
    }

    @Test
    fun `showQueuedIfEnabled reposts every queued notification and clears the flag`() = runTest {
        quietModeStateStore.setQueueImportantEnabled(true)
        val id1 = repository.upsert(sampleNotification(key = "key-1", title = "First"))
        repository.setQueuedForQuietMode(id1)
        val id2 = repository.upsert(sampleNotification(key = "key-2", title = "Second"))
        repository.setQueuedForQuietMode(id2)
        repository.upsert(sampleNotification(key = "key-3", title = "Not queued"))

        notifier.showQueuedIfEnabled()

        val first = shadowNotificationManager.getNotification(QUEUED_NOTIFICATION_ID_OFFSET + id1.toInt())
        assertEquals("First", first.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        val second = shadowNotificationManager.getNotification(QUEUED_NOTIFICATION_ID_OFFSET + id2.toInt())
        assertEquals("Second", second.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertTrue(repository.getAllQueuedForQuietMode().isEmpty())
    }

    @Test
    fun `showQueuedNotification is silently skipped when notifications are disabled`() {
        shadowNotificationManager.setNotificationsEnabled(false)

        showQueuedNotification(context, sampleEntity(id = 1))

        assertNull(shadowNotificationManager.getNotification(QUEUED_NOTIFICATION_ID_OFFSET + 1))
    }

    @Test
    fun `showQueuedNotification shows the original title and text, with text as the big-style body`() {
        showQueuedNotification(context, sampleEntity(id = 1, title = "Original title", text = "Original text"))

        val notification = shadowNotificationManager.getNotification(QUEUED_NOTIFICATION_ID_OFFSET + 1)
        assertEquals("Original title", notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertEquals("Original text", notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        assertEquals(Notification.VISIBILITY_SECRET, notification.visibility)
    }

    private fun sampleNotification(key: String, title: String? = "Title") = NotificationEntity(
        notificationKey = key,
        packageName = "com.example.app",
        title = title,
        text = "Text",
        postedAt = 1_000,
    )

    private fun sampleEntity(id: Long, title: String? = "Title", text: String? = "Text") = NotificationEntity(
        id = id,
        notificationKey = "key-$id",
        packageName = "com.example.app",
        title = title,
        text = text,
        postedAt = 1_000,
    )

    private companion object {
        const val QUEUED_NOTIFICATION_ID_OFFSET = 200_000
    }
}
