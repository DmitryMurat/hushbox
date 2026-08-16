package com.hushbox.app.notification

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import com.hushbox.app.data.local.AppDatabase
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.data.repository.NotificationRepositoryImpl
import kotlinx.coroutines.flow.first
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
 * [SnoozeCheckWorker] — периодическая проверка наступивших [NotificationEntity.snoozedUntil].
 * Собирается через [TestListenableWorkerBuilder] с ручной [WorkerFactory] (без Hilt), т.к.
 * [SnoozeCheckWorker] инжектит [NotificationRepository] через `@AssistedInject`.
 */
@RunWith(RobolectricTestRunner::class)
class SnoozeCheckWorkerTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var database: AppDatabase
    private lateinit var repository: NotificationRepository
    private lateinit var shadowNotificationManager: ShadowNotificationManager

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(Runnable::run)
            .setTransactionExecutor(Runnable::run)
            .build()
        repository = NotificationRepositoryImpl(
            database.notificationDao(),
            database.notificationEventDao(),
            database.notificationFeatureDao(),
            database.appAffinityDao(),
            database.classifierWeightsDao(),
            database.classifierWeightsPairDao(),
            ClassifierFeedbackUseCase(
                database.notificationDao(),
                database.notificationEventDao(),
                database.notificationFeatureDao(),
                database.appAffinityDao(),
                database.classifierWeightsDao(),
                database.classifierWeightsPairDao(),
            ),
        )
        ensureSnoozeReminderChannel(context)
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
    fun `doWork posts a reminder for a due snoozed notification and clears its snoozedUntil`() = runTest {
        val id = repository.upsert(sampleNotification(key = "key-due"))
        repository.setSnoozedUntil(id, System.currentTimeMillis() - 1_000)

        buildWorker().doWork()

        val notification = shadowNotificationManager.getNotification(SNOOZE_NOTIFICATION_ID_OFFSET + id.toInt())
        assertEquals("Title key-due", notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertEquals("Text", notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        assertNull(database.notificationDao().observeAll().first().single { it.id == id }.snoozedUntil)
    }

    @Test
    fun `doWork does not touch a notification whose snooze time has not arrived yet`() = runTest {
        val id = repository.upsert(sampleNotification(key = "key-future"))
        repository.setSnoozedUntil(id, System.currentTimeMillis() + 60_000)

        buildWorker().doWork()

        assertNull(shadowNotificationManager.getNotification(SNOOZE_NOTIFICATION_ID_OFFSET + id.toInt()))
        assertEquals(
            true,
            database.notificationDao().observeAll().first().single { it.id == id }.snoozedUntil != null,
        )
    }

    @Test
    fun `doWork ignores notifications that were never snoozed`() = runTest {
        repository.upsert(sampleNotification(key = "key-plain"))

        val result = buildWorker().doWork()

        assertTrue(result is ListenableWorker.Result.Success)
        assertEquals(0, shadowNotificationManager.allNotifications.size)
    }

    @Test
    fun `doWork resolves the tap intent from the source package's launcher activity`() = runTest {
        val id = repository.upsert(sampleNotification(key = "key-due", packageName = context.packageName))
        repository.setSnoozedUntil(id, System.currentTimeMillis() - 1_000)

        buildWorker().doWork()

        val notification = shadowNotificationManager.getNotification(SNOOZE_NOTIFICATION_ID_OFFSET + id.toInt())
        assertTrue(notification.contentIntent != null)
    }

    private fun buildWorker(): SnoozeCheckWorker {
        val factory = object : WorkerFactory() {
            override fun createWorker(
                appContext: Context,
                workerClassName: String,
                workerParameters: WorkerParameters,
            ): ListenableWorker = SnoozeCheckWorker(appContext, workerParameters, repository)
        }
        return TestListenableWorkerBuilder<SnoozeCheckWorker>(context).setWorkerFactory(factory).build()
    }

    private fun sampleNotification(key: String, packageName: String = "com.example.app") = NotificationEntity(
        notificationKey = key,
        packageName = packageName,
        title = "Title $key",
        text = "Text",
        postedAt = 1_000,
    )

    private companion object {
        // Совпадает с приватной константой в SnoozeCheckWorker — держится в синхроне только
        // тестом; если офсет там поменяется, эти проверки укажут на несовпадение id.
        const val SNOOZE_NOTIFICATION_ID_OFFSET = 100_000
    }
}
