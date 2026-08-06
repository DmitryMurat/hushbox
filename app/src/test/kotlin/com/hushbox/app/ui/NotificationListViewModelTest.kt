package com.hushbox.app.ui

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.data.local.AppDatabase
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.local.NotificationEventType
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.data.repository.NotificationRepositoryImpl
import com.hushbox.app.notification.HushboxStatusNotifier
import com.hushbox.app.notification.Priority
import com.hushbox.app.notification.ProcessingStateStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Регрессия для бага: affinity на экране отладки не пересчитывался после дисмисса уведомления
 * (особенно свайпа с экрана блокировки), потому что читался разовым запросом, подмешиваемым
 * только при переэмиссии Flow уведомлений, а дисмисс не трогает таблицу `notifications`.
 */
@RunWith(RobolectricTestRunner::class)
class NotificationListViewModelTest {

    private lateinit var database: AppDatabase
    private lateinit var repository: NotificationRepository
    private lateinit var viewModel: NotificationListViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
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
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        // Робелектрик может переиспользовать один и тот же файл SharedPreferences между тестовыми
        // методами — без явной очистки значение "enabled" протекало бы из предыдущего теста.
        context.getSharedPreferences("hushbox_settings", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        val processingStateStore = ProcessingStateStore(context)
        val statusNotifier = HushboxStatusNotifier(context, repository, processingStateStore, CoroutineScope(SupervisorJob()))
        viewModel = NotificationListViewModel(repository, processingStateStore, statusNotifier, context)
    }

    @After
    fun tearDown() {
        database.close()
        Dispatchers.resetMain()
    }

    @Test
    fun `affinity update without a notifications table write is reflected in the list`() = runTest {
        repository.upsert(sampleNotification(key = "key-1", packageName = "com.example.app"))
        val initial = viewModel.notifications.first { it.isNotEmpty() }
        assertEquals(null, initial.single().affinityScore)

        // Simulates the dismiss path (recordEventForKey): only app_affinity is written,
        // the notifications row itself is left untouched.
        repository.recordEventForKey("key-1", NotificationEventType.DISMISSED, timestamp = 1_000)

        val updated = viewModel.notifications.first { it.single().affinityScore != null }
        assertEquals(0.0, updated.single().affinityScore)
    }

    @Test
    fun `multiple affinity updates for the same package keep refreshing the score`() = runTest {
        repository.upsert(sampleNotification(key = "key-1", packageName = "com.example.app"))
        viewModel.notifications.first { it.isNotEmpty() }

        repository.recordEventForKey("key-1", NotificationEventType.DISMISSED, timestamp = 1_000)
        viewModel.notifications.first { it.singleOrNull()?.affinityScore == 0.0 }

        repository.upsert(sampleNotification(key = "key-2", packageName = "com.example.app"))
        viewModel.notifications.first { it.size == 2 }
        repository.recordEventForKey("key-2", NotificationEventType.OPENED, timestamp = 2_000)

        val updated = viewModel.notifications.first { list -> list.all { it.affinityScore == 0.5 } }
        val affinities = updated.associate { it.notification.notificationKey to it.affinityScore }
        assertEquals(0.5, affinities.getValue("key-1")!!, 0.0)
        assertEquals(0.5, affinities.getValue("key-2")!!, 0.0)
    }

    @Test
    fun `notifications older than 24 hours are filtered out of the main list`() = runTest {
        val now = System.currentTimeMillis()
        repository.upsert(sampleNotification(key = "recent", packageName = "com.example.app", postedAt = now))
        repository.upsert(
            sampleNotification(
                key = "stale",
                packageName = "com.example.app",
                postedAt = now - 25 * 60 * 60 * 1000L,
            ),
        )

        val list = viewModel.notifications.first { it.isNotEmpty() }
        assertEquals(listOf("recent"), list.map { it.notification.notificationKey })
    }

    @Test
    fun `markAllRead only affects notifications with the given priority`() = runTest {
        repository.setPinnedPriority("com.example.critical", Priority.CRITICAL, timestamp = 0)
        repository.upsert(sampleNotification(key = "critical-1", packageName = "com.example.critical"))
        repository.upsert(sampleNotification(key = "important-1", packageName = "com.example.important"))

        viewModel.notifications.first { it.size == 2 }

        viewModel.markAllRead(Priority.IMPORTANT)

        val updated = viewModel.notifications.first { list ->
            list.single { it.notification.notificationKey == "important-1" }.notification.isRead
        }
        val critical = updated.single { it.notification.notificationKey == "critical-1" }
        assertEquals(false, critical.notification.isRead)
    }

    @Test
    fun `processingEnabled defaults to true before any value was ever saved`() = runTest {
        assertEquals(true, viewModel.processingEnabled.first())
    }

    @Test
    fun `setProcessingEnabled false flips processingEnabled to false`() = runTest {
        viewModel.setProcessingEnabled(false)

        val updated = viewModel.processingEnabled.first { !it }
        assertEquals(false, updated)
    }

    private fun sampleNotification(key: String, packageName: String, postedAt: Long = System.currentTimeMillis()) = NotificationEntity(
        notificationKey = key,
        packageName = packageName,
        title = "Title",
        text = "Text",
        postedAt = postedAt,
    )
}
