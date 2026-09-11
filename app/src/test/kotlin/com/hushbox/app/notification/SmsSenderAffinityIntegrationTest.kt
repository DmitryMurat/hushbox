package com.hushbox.app.notification

import android.app.NotificationManager
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.data.local.AppDatabase
import com.hushbox.app.data.local.CriticalPackageEntity
import com.hushbox.app.data.local.contentTemplatePromoter
import com.hushbox.app.data.local.processingStateStore
import com.hushbox.app.data.local.quietModeStateStore
import com.hushbox.app.data.local.resetHushboxSettingsStorage
import com.hushbox.app.data.repository.ClassifierDataRepositoryImpl
import com.hushbox.app.data.repository.CriticalPackageRepositoryImpl
import com.hushbox.app.data.repository.NotificationEventRepositoryImpl
import com.hushbox.app.data.repository.NotificationRepositoryImpl
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Soft SMS: обучение по отправителю, без отравления app_affinity канала Messages;
 * OTP остаётся CRITICAL через SensitiveKeywordMatcher.
 */
@RunWith(RobolectricTestRunner::class)
class SmsSenderAffinityIntegrationTest {

    private val pkg = "com.google.android.apps.messaging"
    private val channel = "bugle_default_channel"

    private lateinit var database: AppDatabase
    private lateinit var ingestion: NotificationIngestionUseCase
    private lateinit var feedback: ClassifierFeedbackUseCase
    private lateinit var classifierData: ClassifierDataRepositoryImpl

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java,
        ).allowMainThreadQueries()
            .setQueryExecutor(Runnable::run)
            .setTransactionExecutor(Runnable::run)
            .build()
        classifierData = ClassifierDataRepositoryImpl(
            database.notificationFeatureDao(),
            database.notificationEventDao(),
            database.appAffinityDao(),
            database.classifierWeightsDao(),
            database.classifierWeightsPairDao(),
            database.contentAffinityDao(),
            database.senderAffinityDao(),
        )
        val repository = NotificationRepositoryImpl(
            database.notificationDao(),
            database.notificationEventDao(),
            database.notificationFeatureDao(),
            classifierData,
        )
        val eventRepository = NotificationEventRepositoryImpl(database.notificationEventDao())
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        context.resetHushboxSettingsStorage()
        context.processingStateStore().setSmsProcessingEnabled(true)
        runBlockingUpsertSmsCritical()
        ingestion = NotificationIngestionUseCase(
            repository,
            eventRepository,
            classifierData,
            context.quietModeStateStore(),
            database,
            context,
        )
        feedback = ClassifierFeedbackUseCase(
            repository,
            eventRepository,
            classifierData,
            database.contentTemplatePromoter(),
            CriticalPackageRepositoryImpl(database.criticalPackageDao()),
            context.processingStateStore(),
            database,
        )
    }

    private fun runBlockingUpsertSmsCritical() {
        kotlinx.coroutines.runBlocking {
            database.criticalPackageDao().upsert(CriticalPackageEntity(pkg, CriticalAppType.SMS))
        }
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `promo sender learns dismiss without writing app_affinity while OTP stays critical`() = runTest {
        val first = decide(
            key = "sun-1",
            title = "SUNLIGHT",
            text = "Вам подарок! Скидки до 80%",
            at = 1_000,
        )
        assertNotEquals(Priority.CRITICAL, first.priority)
        assertFalse(first.shouldHide)
        persist(first)
        dismiss(first.notificationKey, at = 1_000)

        // Несколько dismiss, чтобы sender-confidence ушёл ниже порога IMPORTANT.
        repeat(5) { i ->
            val d = decide(
                key = "sun-train-$i",
                title = "SUNLIGHT",
                text = "Акция номер $i — бонусы ждут вас",
                at = 10_000L + i * 1_000,
            )
            persist(d)
            dismiss(d.notificationKey, at = 10_000L + i * 1_000)
        }

        val sender = classifierData.getSenderAffinity(pkg, channel, "SUNLIGHT")!!
        assertTrue(sender.dismissals > 0.0)
        assertNull(database.appAffinityDao().find(pkg, channel))

        val later = decide(
            key = "sun-later",
            title = "SUNLIGHT",
            text = "Новая распродажа украшений на выходные",
            at = 100_000,
        )
        assertEquals(Priority.LOW, later.priority)
        assertTrue(later.shouldHide)

        val otp = decide(
            key = "otp-1",
            title = "gosuslugi",
            text = "Вход на Госуслуги. Никому не сообщайте код. Код: 005201",
            at = 110_000,
        )
        assertEquals(Priority.CRITICAL, otp.priority)
        assertFalse(otp.shouldHide)
    }

    private suspend fun decide(
        key: String,
        title: String,
        text: String,
        at: Long,
    ): NotificationIngestionUseCase.Decision =
        ingestion.decide(
            notificationKey = key,
            packageName = pkg,
            channelId = channel,
            postedAt = at,
            title = title,
            text = text,
            isSystemNotification = false,
            channelImportance = NotificationManager.IMPORTANCE_HIGH,
            rawRulePriority = null,
            isCriticalPackage = false,
            isSmsPackage = true,
            smsProcessingEnabled = true,
        )

    private suspend fun persist(decision: NotificationIngestionUseCase.Decision) {
        ingestion.persist(decision)
    }

    private suspend fun dismiss(notificationKey: String, at: Long) {
        val stored = database.notificationDao().observeAll().first().first { it.notificationKey == notificationKey }
        val features = database.notificationFeatureDao().findFor(stored.id)
        feedback.apply(
            stored.id,
            pkg,
            features,
            affinityLabel = 0,
            sgdLabel = 0,
            timestamp = at,
        )
    }
}
