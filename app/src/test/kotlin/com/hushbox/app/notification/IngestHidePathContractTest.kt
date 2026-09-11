package com.hushbox.app.notification

import com.hushbox.app.data.local.resetHushboxSettingsStorage
import com.hushbox.app.data.local.quietModeStateStore
import android.app.NotificationManager
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.data.local.AppDatabase
import com.hushbox.app.data.repository.ClassifierDataRepository
import com.hushbox.app.data.repository.ClassifierDataRepositoryImpl
import com.hushbox.app.data.repository.NotificationEventRepositoryImpl
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.data.repository.NotificationRepositoryImpl
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Контракт hide-пути на сервисе (документация + лёгкие инварианты):
 *
 * 1. early cancelNotification (ответственность [HushboxNotificationListenerService]: на
 *    binder-потоке для кэш-HIDE, без extras для unconditional blacklist/тихого режима, иначе
 *    после decide; persist всегда после cancel);
 * 2. decide — может идти с `attachmentPath = null` (картинка дописывается отдельно);
 * 2. decide — может идти с `attachmentPath = null` (картинка дописывается отдельно);
 * 3. persist пишет строку; [NotificationIngestionUseCase.persist]'s `afterRowWritten` больше не
 *    обязан вызывать cancel — колбэк остаётся для тестов/опциональных побочных эффектов.
 */
@RunWith(RobolectricTestRunner::class)
class IngestHidePathContractTest {

    private lateinit var database: AppDatabase
    private lateinit var repository: NotificationRepository
    private lateinit var classifierDataRepository: ClassifierDataRepository
    private lateinit var useCase: NotificationIngestionUseCase

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.resetHushboxSettingsStorage()
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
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
        useCase = NotificationIngestionUseCase(
            repository,
            NotificationEventRepositoryImpl(database.notificationEventDao()),
            classifierDataRepository,
            context.quietModeStateStore(),
            database,
            context,
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `decide with null attachmentPath still yields a Decision`() = runTest {
        val decision = useCase.decide(
            notificationKey = "key-1",
            packageName = "com.example.app",
            channelId = "promo",
            postedAt = 1_000,
            title = "Title",
            text = "Text",
            isSystemNotification = false,
            channelImportance = NotificationManager.IMPORTANCE_LOW,
            rawRulePriority = null,
            isCriticalPackage = false,
            attachmentPath = null,
        )

        assertNotNull(decision)
        assertNull(decision.attachmentPath)
        assertEquals("key-1", decision.notificationKey)
    }

    @Test
    fun `persist without afterRowWritten cancel still writes the row with null attachmentPath`() = runTest {
        // На сервисе cancel уже случился до persist; здесь проверяем, что persist сам по себе
        // не требует колбэка и пишет строку с null path (ранний cancel-path).
        val decision = useCase.decide(
            notificationKey = "key-1",
            packageName = "com.example.app",
            channelId = "promo",
            postedAt = 1_000,
            title = "Title",
            text = "Text",
            isSystemNotification = false,
            channelImportance = NotificationManager.IMPORTANCE_LOW,
            rawRulePriority = null,
            isCriticalPackage = false,
            attachmentPath = null,
        )

        useCase.persist(decision)

        val stored = repository.observeAll().first().single()
        assertEquals("key-1", stored.notificationKey)
        assertNull(stored.attachmentPath)
        assertNotNull(classifierDataRepository.getFeatures(stored.id))
    }
}
