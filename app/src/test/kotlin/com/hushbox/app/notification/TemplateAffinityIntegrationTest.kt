package com.hushbox.app.notification
import com.hushbox.app.data.local.processingStateStore
import com.hushbox.app.data.local.resetHushboxSettingsStorage
import com.hushbox.app.data.local.quietModeStateStore
import com.hushbox.app.data.local.contentTemplatePromoter

import android.app.NotificationManager
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.data.local.AppDatabase
import com.hushbox.app.data.repository.ClassifierDataRepositoryImpl
import com.hushbox.app.data.repository.CriticalPackageRepositoryImpl
import com.hushbox.app.data.repository.NotificationEventRepositoryImpl
import com.hushbox.app.data.repository.NotificationRepositoryImpl
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Сквозной сценарий «один канал, два шаблона»: оплаты открывают, NPS смахивают —
 * следующие NPS должны уходить в Скрытые, оплаты оставаться важными.
 */
@RunWith(RobolectricTestRunner::class)
class TemplateAffinityIntegrationTest {

    private lateinit var database: AppDatabase
    private lateinit var ingestion: NotificationIngestionUseCase
    private lateinit var feedback: ClassifierFeedbackUseCase

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java,
        ).allowMainThreadQueries()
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
        val repository = NotificationRepositoryImpl(
            database.notificationDao(),
            database.notificationEventDao(),
            database.notificationFeatureDao(),
            classifierDataRepository,
        )
        val eventRepository = NotificationEventRepositoryImpl(database.notificationEventDao())
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        context.resetHushboxSettingsStorage()
        ingestion = NotificationIngestionUseCase(
            repository,
            eventRepository,
            classifierDataRepository,
            context.quietModeStateStore(),
            database,
            context,
        )
        feedback = ClassifierFeedbackUseCase(
            repository,
            eventRepository,
            classifierDataRepository,
            database.contentTemplatePromoter(),
            CriticalPackageRepositoryImpl(database.criticalPackageDao()),
            context.processingStateStore(),
            database,
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `ozon nps is hidden after repeats while purchases in the same channel stay visible`() = runTest {
        val pkg = "ru.ozon.app.android"
        val channel = "push"

        // Два открытия оплаты (номера заказов схлопываются в один шаблон) и несколько смахиваний
        // одного и того же NPS — дальше NPS должен уйти в Скрытые, а следующая оплата нет.
        ingestAndReact(pkg, channel, "purchase-1", "Заказ №1847291 оплачен", opened = true, at = 1_000)
        ingestAndReact(pkg, channel, "purchase-2", "Заказ №9901 оплачен", opened = true, at = 30_000)
        ingestAndReact(pkg, channel, "nps-1", "Вам понравился заказ?", opened = false, at = 60_000)
        ingestAndReact(pkg, channel, "nps-2", "Вам понравился заказ?", opened = false, at = 90_000)
        ingestAndReact(pkg, channel, "nps-3", "Вам понравился заказ?", opened = false, at = 120_000)
        ingestAndReact(pkg, channel, "nps-4", "Вам понравился заказ?", opened = false, at = 150_000)

        val nextNpsHidden = ingest(pkg, channel, "nps-5", "Вам понравился заказ?", at = 180_000)
        val nextPurchaseHidden = ingest(pkg, channel, "purchase-3", "Заказ №55102 оплачен", at = 210_000)

        assertTrue(nextNpsHidden)
        assertFalse(nextPurchaseHidden)
        assertEquals(2, database.contentAffinityDao().observeAll().first().size)
        // Канал: только первое open оплаты + первое dismiss NPS (до промоута каждого шаблона).
        // Четыре NPS-свайпа не должны раздувать app_affinity — иначе смешанный канал тянул бы оплаты вниз.
        val affinity = database.appAffinityDao().find(pkg, channel)!!
        assertEquals(1.0, affinity.opens, 0.0001)
        assertEquals(1.0, affinity.dismissals, 0.0001)
    }

    @Test
    fun `ozon pickup with different dates shares a template and hides after dismissals`() = runTest {
        val pkg = "ru.ozon.app.android"
        val channel = "push"
        ingestAndReact(pkg, channel, "purchase-1", "Заказ №1847291 оплачен", opened = true, at = 1_000)
        ingestAndReact(pkg, channel, "purchase-2", "Заказ №9901 оплачен", opened = true, at = 30_000)
        ingestPickup(pkg, channel, "pickup-1", "воскресенья, 20 сентября", "22:00", "211", opened = false, at = 60_000)
        ingestPickup(pkg, channel, "pickup-2", "понедельника, 3 октября", "21:00", "50", opened = false, at = 90_000)
        ingestPickup(pkg, channel, "pickup-3", "среды, 15 ноября", "19:30", "1200", opened = false, at = 120_000)
        ingestPickup(pkg, channel, "pickup-4", "пятницы, 2 января", "18:00", "80", opened = false, at = 150_000)

        val nextPickupHidden = ingest(
            pkg,
            channel,
            "pickup-5",
            "Товары в пункте выдачи",
            at = 180_000,
            text = pickupText("субботы, 10 февраля", "20:00", "99"),
        )
        val nextPurchaseHidden = ingest(pkg, channel, "purchase-3", "Заказ №55102 оплачен", at = 210_000)

        assertTrue(nextPickupHidden)
        assertFalse(nextPurchaseHidden)
        assertEquals(2, database.contentAffinityDao().observeAll().first().size)
    }

    @Test
    fun `unique clothing-store copy does not hide later unique pushes from a mixed channel`() = runTest {
        val pkg = "com.example.shop"
        val channel = "promo"
        ingestAndReact(pkg, channel, "sale-1", "Новая коллекция весна уже в магазине", opened = false, at = 1_000)
        ingestAndReact(pkg, channel, "sale-2", "Скидка на пальто только сегодня", opened = false, at = 2_000)
        ingestAndReact(pkg, channel, "sale-3", "Бесплатная доставка на заказы от 3000", opened = true, at = 3_000)

        val nextHidden = ingest(pkg, channel, "sale-4", "Смотрите лукбук осень в приложении", at = 4_000)

        assertFalse(nextHidden)
    }

    private suspend fun ingestPickup(
        packageName: String,
        channelId: String,
        key: String,
        deadline: String,
        time: String,
        amount: String,
        opened: Boolean,
        at: Long,
    ) {
        ingestAndReact(
            packageName,
            channelId,
            key,
            "Товары в пункте выдачи",
            opened,
            at,
            text = pickupText(deadline, time, amount),
        )
    }

    private fun pickupText(deadline: String, time: String, amount: String): String =
        "Заберите их до $deadline, до $time. К оплате при получении — $amount ₽. Проверьте лимиты счёта в Ozon Банке"

    private suspend fun ingestAndReact(
        packageName: String,
        channelId: String,
        key: String,
        title: String,
        opened: Boolean,
        at: Long,
        text: String? = null,
    ) {
        ingest(packageName, channelId, key, title, at, text)
        val stored = database.notificationDao().observeAll().first().first { it.notificationKey == key }
        val features = database.notificationFeatureDao().findFor(stored.id)
        feedback.apply(
            stored.id,
            packageName,
            features,
            affinityLabel = if (opened) 1 else 0,
            sgdLabel = if (opened) 1 else 0,
            timestamp = at,
        )
    }

    private suspend fun ingest(
        packageName: String,
        channelId: String,
        key: String,
        title: String,
        at: Long,
        text: String? = null,
    ): Boolean {
        val decision = ingestion.decide(
            notificationKey = key,
            packageName = packageName,
            channelId = channelId,
            postedAt = at,
            title = title,
            text = text,
            isSystemNotification = false,
            channelImportance = NotificationManager.IMPORTANCE_HIGH,
            rawRulePriority = null,
            isCriticalPackage = false,
        )
        ingestion.persist(decision)
        return decision.shouldHide
    }
}
