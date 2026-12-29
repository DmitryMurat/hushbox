package com.hushbox.app.notification

import com.hushbox.app.data.local.resetHushboxSettingsStorage
import com.hushbox.app.data.local.quietModeStateStore
import android.app.NotificationManager
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.data.local.AppDatabase
import com.hushbox.app.data.local.ClassifierWeightsEntity
import com.hushbox.app.data.local.ClassifierWeightsPairEntity
import com.hushbox.app.data.local.ContentAffinityEntity
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.local.NotificationEventType
import com.hushbox.app.data.repository.ClassifierDataRepository
import com.hushbox.app.data.repository.ClassifierDataRepositoryImpl
import com.hushbox.app.data.repository.NotificationEventRepository
import com.hushbox.app.data.repository.NotificationEventRepositoryImpl
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.data.repository.NotificationRepositoryImpl
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.concurrent.atomic.AtomicInteger

/**
 * Пайплайн сохранения+классификации входящего уведомления, вынесенный из
 * [HushboxNotificationListenerService] в [NotificationIngestionUseCase] — раньше проверялся только
 * косвенно, через отдельные чистые функции (гейтинг, [NotificationClassifier]); здесь — сквозной
 * прогон с реальной (in-memory) БД, без системных `StatusBarNotification`/`RankingMap`.
 *
 * Большинство тестов зовут [ingest] — тестовый хелпер ниже с тем же интерфейсом, что был у старого
 * `NotificationIngestionUseCase.ingest()` до его разделения на [NotificationIngestionUseCase.decide]/
 * [NotificationIngestionUseCase.persist] (см. эти функции): вызывает оба шага подряд и возвращает
 * `shouldHide`, чтобы не переписывать все сценарии под новый двухшаговый API. Отдельные тесты в конце
 * файла ("decide does not touch the database"/"persist writes what decide computed") проверяют уже
 * само разделение.
 */
/** См. комментарий класса — совместимость со старым однопроходным API поверх [NotificationIngestionUseCase.decide]/[NotificationIngestionUseCase.persist]. */
private suspend fun NotificationIngestionUseCase.ingest(
    notificationKey: String,
    packageName: String,
    channelId: String?,
    postedAt: Long,
    title: String?,
    text: String?,
    isSystemNotification: Boolean,
    channelImportance: Int?,
    rawRulePriority: Priority?,
    isCriticalPackage: Boolean,
    isCallOrAlarmCategory: Boolean = false,
    notificationCategory: String? = null,
    isEmergencyPackage: Boolean = false,
    isBlacklisted: Boolean = false,
    attachmentPath: String? = null,
    ruleId: Long? = null,
): Boolean {
    val decision = decide(
        notificationKey = notificationKey,
        packageName = packageName,
        channelId = channelId,
        postedAt = postedAt,
        title = title,
        text = text,
        isSystemNotification = isSystemNotification,
        channelImportance = channelImportance,
        rawRulePriority = rawRulePriority,
        isCriticalPackage = isCriticalPackage,
        isCallOrAlarmCategory = isCallOrAlarmCategory,
        notificationCategory = notificationCategory,
        isEmergencyPackage = isEmergencyPackage,
        isBlacklisted = isBlacklisted,
        attachmentPath = attachmentPath,
        ruleId = ruleId,
    )
    persist(decision)
    return decision.shouldHide
}

@RunWith(RobolectricTestRunner::class)
class NotificationIngestionUseCaseTest {

    private lateinit var database: AppDatabase
    private lateinit var repository: NotificationRepository
    private lateinit var eventRepository: NotificationEventRepository
    private lateinit var classifierDataRepository: ClassifierDataRepository
    private lateinit var quietModeStateStore: QuietModeStateStore
    private lateinit var useCase: NotificationIngestionUseCase

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java,
        ).allowMainThreadQueries()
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
        eventRepository = NotificationEventRepositoryImpl(database.notificationEventDao())
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        context.resetHushboxSettingsStorage()
        quietModeStateStore = context.quietModeStateStore()
        useCase = NotificationIngestionUseCase(
            repository,
            eventRepository,
            classifierDataRepository,
            quietModeStateStore,
            database,
            context,
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `saves the notification and a POSTED event`() = runTest {
        useCase.ingest(
            notificationKey = "key-1",
            packageName = "com.example.app",
            channelId = "messages",
            postedAt = 1_000,
            title = "Title",
            text = "Text",
            isSystemNotification = false,
            channelImportance = NotificationManager.IMPORTANCE_HIGH,
            rawRulePriority = null,
            isCriticalPackage = false,
        )

        val stored = repository.observeAll().first().single()
        assertEquals("key-1", stored.notificationKey)
        assertEquals("com.example.app", stored.packageName)
        val events = database.notificationEventDao().observeFor(stored.id).first()
        assertEquals(listOf(NotificationEventType.POSTED), events.map { it.eventType })
    }

    @Test
    fun `a system notification is saved but skips feature extraction and classification`() = runTest {
        val shouldHide = useCase.ingest(
            notificationKey = "key-1",
            packageName = "com.example.app",
            channelId = "messages",
            postedAt = 1_000,
            title = "Title",
            text = "Text",
            isSystemNotification = true,
            channelImportance = NotificationManager.IMPORTANCE_LOW,
            rawRulePriority = null,
            isCriticalPackage = false,
        )

        assertFalse(shouldHide)
        val stored = repository.observeAll().first().single()
        assertTrue(stored.isSystem)
        assertEquals(Priority.SYSTEM, stored.classifiedPriority)
        assertEquals(null, classifierDataRepository.getFeatures(stored.id))
    }

    @Test
    fun `a blacklisted system notification is still hidden from the shade`() = runTest {
        // Дискардируемое системное уведомление (например "Нет интернета"), под которое явно
        // заведено правило чёрного списка — должно скрываться, несмотря на то, что системные
        // не проходят через ML-классификатор (см. NotificationIngestionUseCase.ingest).
        val shouldHide = useCase.ingest(
            notificationKey = "key-1",
            packageName = "android",
            channelId = "network_status",
            postedAt = 1_000,
            title = "Title",
            text = "Text",
            isSystemNotification = true,
            channelImportance = NotificationManager.IMPORTANCE_LOW,
            rawRulePriority = null,
            isCriticalPackage = false,
            isBlacklisted = true,
        )

        assertTrue(shouldHide)
    }

    @Test
    fun `a low-importance channel stays visible until the user dismisses it`() = runTest {
        val shouldHide = useCase.ingest(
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
        )

        assertFalse(shouldHide)
        val stored = repository.observeAll().first().single()
        assertEquals(false, classifierDataRepository.getFeatures(stored.id) == null)
        assertEquals(Priority.IMPORTANT, stored.classifiedPriority)
        assertTrue((stored.score ?: 1.0) < NotificationClassifier.LOW_SCORE_THRESHOLD)
        assertFalse(stored.ratingSnoozed)
    }

    @Test
    fun `a low-importance channel is snoozed after the user has dismissed that channel`() = runTest {
        classifierDataRepository.incrementAffinityDismiss("com.example.app", "promo", 1_000)
        val decision = useCase.decide(
            notificationKey = "key-1",
            packageName = "com.example.app",
            channelId = "promo",
            postedAt = 2_000,
            title = "Title",
            text = "Text",
            isSystemNotification = false,
            channelImportance = NotificationManager.IMPORTANCE_LOW,
            rawRulePriority = null,
            isCriticalPackage = false,
        )
        assertEquals(ShadeAction.SNOOZE, decision.shadeAction)
        assertEquals(Priority.LOW, decision.priority)
        assertTrue(decision.shouldHide)
        assertTrue(decision.ratingSnoozed)
    }

    @Test
    fun `a repeated template is snoozed after its own dismissals even when the channel has none`() = runTest {
        val title = "Новый пост в ленте"
        val fingerprint = NotificationTemplateFingerprint.from(title, null)
        classifierDataRepository.saveContentAffinity(
            ContentAffinityEntity(
                packageName = "ru.setka",
                channelId = "fcm_fallback_notification_channel",
                templateId = fingerprint.templateId,
                preview = fingerprint.preview,
                opens = 0.0,
                dismissals = 5.0,
                score = 0.0,
                updatedAt = 1_000,
            ),
        )

        val decision = useCase.decide(
            notificationKey = "key-1",
            packageName = "ru.setka",
            channelId = "fcm_fallback_notification_channel",
            postedAt = 2_000,
            title = title,
            text = null,
            isSystemNotification = false,
            channelImportance = NotificationManager.IMPORTANCE_DEFAULT,
            rawRulePriority = null,
            isCriticalPackage = false,
        )

        assertEquals(0.0, decision.channelDismissals, 0.0)
        assertEquals(5.0, decision.templateDismissals, 0.0)
        assertTrue((decision.score ?: 1.0) < NotificationClassifier.LOW_SCORE_THRESHOLD)
        assertEquals(ShadeAction.SNOOZE, decision.shadeAction)
        assertEquals(Priority.LOW, decision.priority)
    }

    @Test
    fun `a different template on the same channel stays visible without its own dismissals`() = runTest {
        val swiped = NotificationTemplateFingerprint.from("Новый пост в ленте", null)
        classifierDataRepository.saveContentAffinity(
            ContentAffinityEntity(
                packageName = "ru.setka",
                channelId = "fcm_fallback_notification_channel",
                templateId = swiped.templateId,
                preview = swiped.preview,
                opens = 0.0,
                dismissals = 5.0,
                score = 0.0,
                updatedAt = 1_000,
            ),
        )

        val decision = useCase.decide(
            notificationKey = "key-2",
            packageName = "ru.setka",
            channelId = "fcm_fallback_notification_channel",
            postedAt = 2_000,
            title = "Вас упомянули в комментарии",
            text = null,
            isSystemNotification = false,
            channelImportance = NotificationManager.IMPORTANCE_LOW,
            rawRulePriority = null,
            isCriticalPackage = false,
        )

        assertEquals(0.0, decision.templateDismissals, 0.0)
        assertEquals(ShadeAction.LEAVE, decision.shadeAction)
        assertEquals(Priority.IMPORTANT, decision.priority)
    }

    @Test
    fun `persist stores a template fingerprint derived from title and text`() = runTest {
        useCase.ingest(
            notificationKey = "key-1",
            packageName = "ru.ozon.app.android",
            channelId = "push",
            postedAt = 1_000,
            title = "Заказ №1847291 оплачен",
            text = null,
            isSystemNotification = false,
            channelImportance = NotificationManager.IMPORTANCE_HIGH,
            rawRulePriority = null,
            isCriticalPackage = false,
        )

        val stored = repository.observeAll().first().single()
        val features = classifierDataRepository.getFeatures(stored.id)
        val fingerprint = NotificationTemplateFingerprint.from("Заказ №1847291 оплачен", null)
        assertEquals(fingerprint.templateId, features?.templateId)
        assertEquals(fingerprint.preview, features?.templatePreview)
    }

    @Test
    fun `a trusted pair weights row for packageName+channelId overrides the global model's verdict`() = runTest {
        // Регресс на прокидывание весов пары в ingest() (см. NotificationIngestionUseCase.ingest ->
        // repository.getPairWeights -> NotificationClassifier.decidePostedNotification): без этого
        // ingest() всегда классифицировал бы по чистой глобальной модели, даже если для этой связки
        // уже накоплена персонализация.
        database.classifierWeightsPairDao().upsert(
            ClassifierWeightsPairEntity(
                packageName = "com.example.app",
                channelId = "messages",
                wBias = -8.0,
                wChannelImportance = -8.0,
                wCategoryPrior = ClassifierWeightsEntity.DEFAULT.wCategoryPrior,
                wAffinity = ClassifierWeightsEntity.DEFAULT.wAffinity,
                updateCount = 100,
                updatedAt = 0L,
            ),
        )

        // channelImportance = HIGH классифицировался бы IMPORTANT по чистой глобальной модели.
        // Веса пары уводят скор в LOW; одно смахивание открывает рейтинговый snooze.
        classifierDataRepository.incrementAffinityDismiss("com.example.app", "messages", 1_000)
        val shouldHide = useCase.ingest(
            notificationKey = "key-1",
            packageName = "com.example.app",
            channelId = "messages",
            postedAt = 1_000,
            title = "Title",
            text = "Text",
            isSystemNotification = false,
            channelImportance = NotificationManager.IMPORTANCE_HIGH,
            rawRulePriority = null,
            isCriticalPackage = false,
        )

        assertTrue(shouldHide)
    }

    @Test
    fun `an emergency package is classified CRITICAL and never hidden, even on a low-importance channel`() = runTest {
        val shouldHide = useCase.ingest(
            notificationKey = "key-1",
            packageName = "com.android.cellbroadcastreceiver",
            channelId = "alerts",
            postedAt = 1_000,
            title = "Штормовое предупреждение",
            text = "Эвакуируйте прибрежную зону",
            isSystemNotification = false,
            channelImportance = NotificationManager.IMPORTANCE_LOW,
            rawRulePriority = null,
            isCriticalPackage = false,
            isEmergencyPackage = true,
        )

        assertFalse(shouldHide)
        val stored = repository.observeAll().first().single()
        val priority = NotificationClassifier.classifyFromScore(
            classifierDataRepository.getFeatures(stored.id)!!,
            stored.score,
            isEmergencyPackage = true,
        )
        assertEquals(Priority.CRITICAL, priority)
        assertEquals(Priority.CRITICAL, stored.classifiedPriority)
    }

    @Test
    fun `a critical package with a low model score still stores classifiedPriority CRITICAL`() = runTest {
        val shouldHide = useCase.ingest(
            notificationKey = "key-1",
            packageName = "com.google.android.calendar",
            channelId = "reminders",
            postedAt = 1_000,
            title = "Встреча",
            text = "через 10 минут",
            isSystemNotification = false,
            channelImportance = NotificationManager.IMPORTANCE_LOW,
            rawRulePriority = null,
            isCriticalPackage = true,
        )

        assertFalse(shouldHide)
        val stored = repository.observeAll().first().single()
        assertTrue((stored.score ?: 1.0) < NotificationClassifier.LOW_SCORE_THRESHOLD)
        assertEquals(Priority.CRITICAL, stored.classifiedPriority)
    }

    @Test
    fun `a call-or-alarm notification with a low model score stores classifiedPriority CRITICAL`() = runTest {
        val shouldHide = useCase.ingest(
            notificationKey = "key-1",
            packageName = "com.example.voip",
            channelId = "calls",
            postedAt = 1_000,
            title = "Входящий звонок",
            text = "Алиса",
            isSystemNotification = false,
            channelImportance = NotificationManager.IMPORTANCE_LOW,
            rawRulePriority = null,
            isCriticalPackage = false,
            isCallOrAlarmCategory = true,
        )

        assertFalse(shouldHide)
        val stored = repository.observeAll().first().single()
        assertTrue((stored.score ?: 1.0) < NotificationClassifier.LOW_SCORE_THRESHOLD)
        assertEquals(Priority.CRITICAL, stored.classifiedPriority)
    }

    @Test
    fun `an IMPORTANT rule keeps a notification that would otherwise be hidden`() = runTest {
        val shouldHide = useCase.ingest(
            notificationKey = "key-1",
            packageName = "com.example.app",
            channelId = "promo",
            postedAt = 1_000,
            title = "Title",
            text = "Text",
            isSystemNotification = false,
            channelImportance = NotificationManager.IMPORTANCE_LOW,
            rawRulePriority = Priority.IMPORTANT,
            isCriticalPackage = false,
        )

        assertFalse(shouldHide)
    }

    @Test
    fun `an IMPORTANT rule marks the stored notification as whitelisted`() = runTest {
        useCase.ingest(
            notificationKey = "key-1",
            packageName = "com.example.app",
            channelId = "promo",
            postedAt = 1_000,
            title = "Title",
            text = "Text",
            isSystemNotification = false,
            channelImportance = NotificationManager.IMPORTANCE_LOW,
            rawRulePriority = Priority.IMPORTANT,
            isCriticalPackage = false,
        )

        val stored = repository.observeAll().first().single()
        assertTrue(stored.isWhitelisted)
    }

    @Test
    fun `a LOW rule does not mark the stored notification as whitelisted`() = runTest {
        useCase.ingest(
            notificationKey = "key-1",
            packageName = "com.example.app",
            channelId = "promo",
            postedAt = 1_000,
            title = "Title",
            text = "Text",
            isSystemNotification = false,
            channelImportance = NotificationManager.IMPORTANCE_LOW,
            rawRulePriority = Priority.LOW,
            isCriticalPackage = false,
        )

        val stored = repository.observeAll().first().single()
        assertFalse(stored.isWhitelisted)
    }

    @Test
    fun `an IMPORTANT rule marks the stored notification as already read`() = runTest {
        useCase.ingest(
            notificationKey = "key-1",
            packageName = "com.example.app",
            channelId = "promo",
            postedAt = 1_000,
            title = "Title",
            text = "Text",
            isSystemNotification = false,
            channelImportance = NotificationManager.IMPORTANCE_LOW,
            rawRulePriority = Priority.IMPORTANT,
            isCriticalPackage = false,
        )

        val stored = repository.observeAll().first().single()
        assertTrue(stored.isRead)
    }

    @Test
    fun `a LOW rule leaves the stored notification unread`() = runTest {
        useCase.ingest(
            notificationKey = "key-1",
            packageName = "com.example.app",
            channelId = "promo",
            postedAt = 1_000,
            title = "Title",
            text = "Text",
            isSystemNotification = false,
            channelImportance = NotificationManager.IMPORTANCE_LOW,
            rawRulePriority = Priority.LOW,
            isCriticalPackage = false,
        )

        val stored = repository.observeAll().first().single()
        assertFalse(stored.isRead)
    }

    @Test
    fun `a blacklist match marks the stored notification as blacklisted and already read`() = runTest {
        useCase.ingest(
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
            isBlacklisted = true,
        )

        val stored = repository.observeAll().first().single()
        assertTrue(stored.isBlacklisted)
        assertTrue(stored.isRead)
    }

    @Test
    fun `no blacklist match leaves the stored notification unmarked and unread`() = runTest {
        useCase.ingest(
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
            isBlacklisted = false,
        )

        val stored = repository.observeAll().first().single()
        assertFalse(stored.isBlacklisted)
        assertFalse(stored.isRead)
    }

    @Test
    fun `ingest persists the extracted attachment path onto the stored notification`() = runTest {
        useCase.ingest(
            notificationKey = "key-1",
            packageName = "com.example.app",
            channelId = "messages",
            postedAt = 1_000,
            title = "Title",
            text = "Text",
            isSystemNotification = false,
            channelImportance = NotificationManager.IMPORTANCE_HIGH,
            rawRulePriority = null,
            isCriticalPackage = false,
            attachmentPath = "/data/data/com.hushbox.app/files/attachments/abc.jpg",
        )

        val stored = repository.observeAll().first().single()
        assertEquals("/data/data/com.hushbox.app/files/attachments/abc.jpg", stored.attachmentPath)
    }

    @Test
    fun `ingest leaves attachmentPath null when no attachment was extracted`() = runTest {
        useCase.ingest(
            notificationKey = "key-1",
            packageName = "com.example.app",
            channelId = "messages",
            postedAt = 1_000,
            title = "Title",
            text = "Text",
            isSystemNotification = false,
            channelImportance = NotificationManager.IMPORTANCE_HIGH,
            rawRulePriority = null,
            isCriticalPackage = false,
        )

        val stored = repository.observeAll().first().single()
        assertEquals(null, stored.attachmentPath)
    }

    @Test
    fun `a system-redacted SMS from a blacklisted sender is hidden like a normal one`() = runTest {
        quietModeStateStore.toggleManual()

        val decision = useCase.decide(
            notificationKey = "key-sms",
            packageName = "com.google.android.apps.messaging",
            channelId = "sms",
            postedAt = 1_000,
            title = "Messages",
            text = "Sensitive notification hidden",
            isSystemNotification = false,
            channelImportance = NotificationManager.IMPORTANCE_MIN,
            rawRulePriority = Priority.LOW,
            isCriticalPackage = false,
            isBlacklisted = true,
            isSmsPackage = true,
            smsProcessingEnabled = true,
            systemRedactedSensitive = true,
        )

        assertEquals(true, decision.shouldHide)
        assertEquals(ShadeAction.CANCEL, decision.shadeAction)
        assertEquals(true, decision.quietModeMuted)
        assertEquals(Priority.LOW, decision.priority)
        assertEquals(true, decision.isBlacklisted)
        assertEquals(false, decision.isWhitelisted)
        assertEquals(true, decision.features?.systemRedactedSensitive)
        assertEquals(true, decision.systemRedactedSensitive)
        assertEquals(null, decision.features?.templateId)
    }

    @Test
    fun `a system-redacted SMS stays in the shade when the sender is not filtered`() = runTest {
        val decision = useCase.decide(
            notificationKey = "key-sms",
            packageName = "com.google.android.apps.messaging",
            channelId = "sms",
            postedAt = 1_000,
            title = "BANK",
            text = "Sensitive notification content hidden",
            isSystemNotification = false,
            channelImportance = NotificationManager.IMPORTANCE_MIN,
            rawRulePriority = null,
            isCriticalPackage = false,
            isSmsPackage = true,
            smsProcessingEnabled = true,
            systemRedactedSensitive = true,
        )

        assertEquals(false, decision.shouldHide)
        assertEquals(ShadeAction.LEAVE, decision.shadeAction)
        assertEquals(Priority.IMPORTANT, decision.priority)
        assertEquals(false, decision.ratingSnoozed)
    }

    @Test
    fun `a system-redacted SMS from a dismissed sender is rating-snoozed`() = runTest {
        classifierDataRepository.incrementSenderAffinityDismiss(
            "com.google.android.apps.messaging",
            "sms",
            "BANK",
            1_000,
        )

        val decision = useCase.decide(
            notificationKey = "key-sms",
            packageName = "com.google.android.apps.messaging",
            channelId = "sms",
            postedAt = 2_000,
            title = "BANK",
            text = "Sensitive notification content hidden",
            isSystemNotification = false,
            channelImportance = NotificationManager.IMPORTANCE_MIN,
            rawRulePriority = null,
            isCriticalPackage = false,
            isSmsPackage = true,
            smsProcessingEnabled = true,
            systemRedactedSensitive = true,
        )

        assertEquals(ShadeAction.SNOOZE, decision.shadeAction)
        assertEquals(Priority.LOW, decision.priority)
        assertEquals(true, decision.shouldHide)
        assertEquals(true, decision.ratingSnoozed)
    }

    @Test
    fun `a system-redacted SMS with a placeholder title does not use sender rating`() = runTest {
        classifierDataRepository.incrementSenderAffinityDismiss(
            "com.google.android.apps.messaging",
            "sms",
            "Sensitive notification content hidden",
            1_000,
        )

        val decision = useCase.decide(
            notificationKey = "key-sms",
            packageName = "com.google.android.apps.messaging",
            channelId = "sms",
            postedAt = 2_000,
            title = "Sensitive notification content hidden",
            text = "Sensitive notification content hidden",
            isSystemNotification = false,
            channelImportance = NotificationManager.IMPORTANCE_MIN,
            rawRulePriority = null,
            isCriticalPackage = false,
            isSmsPackage = true,
            smsProcessingEnabled = true,
            systemRedactedSensitive = true,
        )

        assertEquals(false, decision.shouldHide)
        assertEquals(ShadeAction.LEAVE, decision.shadeAction)
        assertEquals(false, decision.ratingSnoozed)
    }

    @Test
    fun `persist keeps two system-redacted SMS with the same placeholder text as separate rows`() = runTest {
        val marker = "Sensitive notification content hidden"
        val first = useCase.decide(
            notificationKey = "key-sms-1",
            packageName = "com.google.android.apps.messaging",
            channelId = "sms",
            postedAt = 1_000,
            title = "",
            text = marker,
            isSystemNotification = false,
            channelImportance = NotificationManager.IMPORTANCE_HIGH,
            rawRulePriority = null,
            isCriticalPackage = true,
            isSmsPackage = true,
            smsProcessingEnabled = true,
            systemRedactedSensitive = true,
        )
        val second = useCase.decide(
            notificationKey = "key-sms-2",
            packageName = "com.google.android.apps.messaging",
            channelId = "sms",
            postedAt = 2_000,
            title = "",
            text = marker,
            isSystemNotification = false,
            channelImportance = NotificationManager.IMPORTANCE_HIGH,
            rawRulePriority = null,
            isCriticalPackage = true,
            isSmsPackage = true,
            smsProcessingEnabled = true,
            systemRedactedSensitive = true,
        )

        useCase.persist(first)
        useCase.persist(second)

        val stored = repository.observeAll().first()
        assertEquals(2, stored.size)
        assertEquals(setOf("key-sms-1", "key-sms-2"), stored.map { it.notificationKey }.toSet())
    }

    @Test
    fun `a system-redacted notification from a filtered app follows the normal hide path`() = runTest {
        quietModeStateStore.toggleManual()

        val decision = useCase.decide(
            notificationKey = "key-chat",
            packageName = "com.example.chat",
            channelId = "messages",
            postedAt = 1_000,
            title = "Chat",
            text = "Sensitive notification content hidden",
            isSystemNotification = false,
            channelImportance = NotificationManager.IMPORTANCE_MIN,
            rawRulePriority = Priority.LOW,
            isCriticalPackage = false,
            isBlacklisted = true,
            isSmsPackage = false,
            systemRedactedSensitive = true,
        )

        assertEquals(true, decision.shouldHide)
        assertEquals(ShadeAction.CANCEL, decision.shadeAction)
        assertEquals(true, decision.quietModeMuted)
        assertEquals(Priority.LOW, decision.priority)
        assertEquals(true, decision.isBlacklisted)
        assertEquals(false, decision.isWhitelisted)
        assertEquals(true, decision.features?.systemRedactedSensitive)
        assertEquals(true, decision.systemRedactedSensitive)
        assertEquals(null, decision.features?.templateId)
    }

    @Test
    fun `a system-redacted notification from an app the user dismisses is rating-snoozed`() = runTest {
        classifierDataRepository.incrementAffinityDismiss("com.example.chat", "messages", 1_000)

        val decision = useCase.decide(
            notificationKey = "key-chat",
            packageName = "com.example.chat",
            channelId = "messages",
            postedAt = 2_000,
            title = "Chat",
            text = "Sensitive notification content hidden",
            isSystemNotification = false,
            channelImportance = NotificationManager.IMPORTANCE_MIN,
            rawRulePriority = null,
            isCriticalPackage = false,
            systemRedactedSensitive = true,
        )

        assertEquals(ShadeAction.SNOOZE, decision.shadeAction)
        assertEquals(Priority.LOW, decision.priority)
        assertEquals(true, decision.ratingSnoozed)
    }

    @Test
    fun `an active quiet mode mutes an otherwise-visible notification`() = runTest {
        quietModeStateStore.toggleManual()

        val shouldHide = useCase.ingest(
            notificationKey = "key-1",
            packageName = "com.example.app",
            channelId = "messages",
            postedAt = 1_000,
            title = "Title",
            text = "Text",
            isSystemNotification = false,
            channelImportance = NotificationManager.IMPORTANCE_HIGH,
            rawRulePriority = null,
            isCriticalPackage = false,
        )

        assertTrue(shouldHide)
    }

    @Test
    fun `an active quiet mode does not mute a critical package`() = runTest {
        quietModeStateStore.toggleManual()

        val shouldHide = useCase.ingest(
            notificationKey = "key-1",
            packageName = "com.android.dialer",
            channelId = "calls",
            postedAt = 1_000,
            title = "Incoming call",
            text = "Jane Doe",
            isSystemNotification = false,
            channelImportance = NotificationManager.IMPORTANCE_HIGH,
            rawRulePriority = null,
            isCriticalPackage = true,
        )

        assertFalse(shouldHide)
    }

    @Test
    fun `an active quiet mode does not mute a whitelisted notification by default`() = runTest {
        quietModeStateStore.toggleManual()

        val shouldHide = useCase.ingest(
            notificationKey = "key-1",
            packageName = "com.example.app",
            channelId = "messages",
            postedAt = 1_000,
            title = "Title",
            text = "Text",
            isSystemNotification = false,
            channelImportance = NotificationManager.IMPORTANCE_HIGH,
            rawRulePriority = Priority.IMPORTANT,
            isCriticalPackage = false,
        )

        assertFalse(shouldHide)
    }

    @Test
    fun `an active quiet mode mutes a whitelisted notification when respectWhitelist is off`() = runTest {
        quietModeStateStore.toggleManual()
        quietModeStateStore.setRespectWhitelist(false)

        val shouldHide = useCase.ingest(
            notificationKey = "key-1",
            packageName = "com.example.app",
            channelId = "messages",
            postedAt = 1_000,
            title = "Title",
            text = "Text",
            isSystemNotification = false,
            channelImportance = NotificationManager.IMPORTANCE_HIGH,
            rawRulePriority = Priority.IMPORTANT,
            isCriticalPackage = false,
        )

        assertTrue(shouldHide)
    }

    @Test
    fun `quiet mode does not mute anything when inactive`() = runTest {
        val shouldHide = useCase.ingest(
            notificationKey = "key-1",
            packageName = "com.example.app",
            channelId = "messages",
            postedAt = 1_000,
            title = "Title",
            text = "Text",
            isSystemNotification = false,
            channelImportance = NotificationManager.IMPORTANCE_HIGH,
            rawRulePriority = null,
            isCriticalPackage = false,
        )

        assertFalse(shouldHide)
    }

    @Test
    fun `an active quiet mode with queueImportantEnabled flags a muted IMPORTANT notification for later replay`() = runTest {
        quietModeStateStore.toggleManual()
        quietModeStateStore.setQueueImportantEnabled(true)

        useCase.ingest(
            notificationKey = "key-1",
            packageName = "com.example.app",
            channelId = "messages",
            postedAt = 1_000,
            title = "Title",
            text = "Text",
            isSystemNotification = false,
            channelImportance = NotificationManager.IMPORTANCE_HIGH,
            rawRulePriority = null,
            isCriticalPackage = false,
        )

        val stored = repository.observeAll().first().single()
        assertTrue(stored.queuedForQuietMode)
    }

    @Test
    fun `an active quiet mode does not flag a muted notification when queueImportantEnabled is off`() = runTest {
        quietModeStateStore.toggleManual()

        useCase.ingest(
            notificationKey = "key-1",
            packageName = "com.example.app",
            channelId = "messages",
            postedAt = 1_000,
            title = "Title",
            text = "Text",
            isSystemNotification = false,
            channelImportance = NotificationManager.IMPORTANCE_HIGH,
            rawRulePriority = null,
            isCriticalPackage = false,
        )

        val stored = repository.observeAll().first().single()
        assertFalse(stored.queuedForQuietMode)
    }

    @Test
    fun `an active quiet mode with queueImportantEnabled does not flag a LOW-priority muted notification`() = runTest {
        quietModeStateStore.toggleManual()
        quietModeStateStore.setQueueImportantEnabled(true)

        useCase.ingest(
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
        )

        val stored = repository.observeAll().first().single()
        assertFalse(stored.queuedForQuietMode)
    }

    @Test
    fun `an active quiet mode mutes a non-critical system notification`() = runTest {
        quietModeStateStore.toggleManual()

        val shouldHide = useCase.ingest(
            notificationKey = "key-1",
            packageName = "com.example.app",
            channelId = "status",
            postedAt = 1_000,
            title = "Title",
            text = "Text",
            isSystemNotification = true,
            channelImportance = NotificationManager.IMPORTANCE_LOW,
            rawRulePriority = null,
            isCriticalPackage = false,
        )

        assertTrue(shouldHide)
    }

    /** Регресс на гонку в [NotificationIngestionUseCase.ingest]: до появления мьютекса на пакет два
     *  почти одновременных `onNotificationPosted` для одного и того же уведомления (Android иногда
     *  перевыпускает его с новым notificationKey за миллисекунды — см. пример с Gmail в истории
     *  чата) оба успевали пройти SELECT в [com.hushbox.app.data.local.NotificationDao.upsert]
     *  раньше, чем закоммитится INSERT другого, и создавали два дубля с разными notificationKey,
     *  которые затем расходились по разным вкладкам из-за независимой классификации.
     *
     *  Проверяем именно факт сериализации (`maxConcurrentUpserts <= 1`), а не только итоговое число
     *  строк: в однопоточном кооперативном [runTest] второй `launch` в любом случае не получает
     *  управление, пока первый не проработает до следующей точки приостановки, поэтому даже без
     *  мьютекса `first` обычно успевает полностью завершить `upsert()` (SELECT+INSERT) раньше, чем
     *  `second` дойдёт до своего SELECT — итоговое число строк совпадает что с мьютексом, что без
     *  него, и не отличило бы починенное поведение от сломанного. */
    @Test
    fun `two near-simultaneous postings of the same reposted notification collapse into one row`() = runTest {
        val racyRepository = ConcurrencyTrackingNotificationRepository(repository)
        val racyUseCase = NotificationIngestionUseCase(
            racyRepository,
            eventRepository,
            classifierDataRepository,
            ApplicationProvider.getApplicationContext<android.content.Context>().quietModeStateStore(),
            database,
            ApplicationProvider.getApplicationContext(),
        )

        val first = launch {
            racyUseCase.ingest(
                notificationKey = "key-1",
                packageName = "com.google.android.gm",
                channelId = "mail",
                postedAt = 1_000,
                title = "Ермишкин Вячеслав",
                text = "SOS",
                isSystemNotification = false,
                channelImportance = NotificationManager.IMPORTANCE_HIGH,
                rawRulePriority = null,
                isCriticalPackage = false,
            )
        }
        val second = launch {
            racyUseCase.ingest(
                // Другой notificationKey — как при перевыпуске одного и того же системного
                // уведомления под новым tag/id, findIdByKey его не находит, и в дело должен
                // вступить контентный дедуп (findRecentDuplicateByContent).
                notificationKey = "key-2",
                packageName = "com.google.android.gm",
                channelId = "mail",
                postedAt = 1_169,
                title = "Ермишкин Вячеслав",
                text = "SOS",
                isSystemNotification = false,
                channelImportance = NotificationManager.IMPORTANCE_HIGH,
                rawRulePriority = null,
                isCriticalPackage = false,
            )
        }
        first.join()
        second.join()

        assertEquals(1, racyRepository.maxConcurrentUpserts.get())
        val stored = repository.observeAll().first()
        assertEquals(1, stored.size)
        assertEquals(1_169L, stored.single().postedAt)
    }

    /** Мьютекс сериализует ingest() по пакету, но не должен схлопывать содержательно разные
     *  уведомления одного приложения, пришедшие одновременно — контентный дедуп внутри upsert()
     *  сам решает, что не совпадает. */
    @Test
    fun `two near-simultaneous postings of genuinely different notifications from the same app stay separate`() = runTest {
        val racyRepository = ConcurrencyTrackingNotificationRepository(repository)
        val racyUseCase = NotificationIngestionUseCase(
            racyRepository,
            eventRepository,
            classifierDataRepository,
            ApplicationProvider.getApplicationContext<android.content.Context>().quietModeStateStore(),
            database,
            ApplicationProvider.getApplicationContext(),
        )

        val first = launch {
            racyUseCase.ingest(
                notificationKey = "key-1",
                packageName = "com.google.android.gm",
                channelId = "mail",
                postedAt = 1_000,
                title = "Ермишкин Вячеслав",
                text = "SOS",
                isSystemNotification = false,
                channelImportance = NotificationManager.IMPORTANCE_HIGH,
                rawRulePriority = null,
                isCriticalPackage = false,
            )
        }
        val second = launch {
            racyUseCase.ingest(
                notificationKey = "key-2",
                packageName = "com.google.android.gm",
                channelId = "mail",
                postedAt = 1_169,
                title = "Другой отправитель",
                text = "Другое сообщение",
                isSystemNotification = false,
                channelImportance = NotificationManager.IMPORTANCE_HIGH,
                rawRulePriority = null,
                isCriticalPackage = false,
            )
        }
        first.join()
        second.join()

        val stored = repository.observeAll().first()
        assertEquals(2, stored.size)
    }

    /** Заворачивает [upsert] искусственной задержкой (чтобы развести конкурентные вызовы
     *  [NotificationIngestionUseCase.ingest] по разным точкам приостановки в виртуальном времени
     *  теста) и считает [maxConcurrentUpserts] — наибольшее число одновременно "внутри" [upsert]
     *  вызовов. Без мьютекса на пакет оба конкурентных `ingest()` успевают одновременно попасть в
     *  [delay] здесь, и счётчик поднимется до 2 — что и означает утраченную сериализацию. */
    private class ConcurrencyTrackingNotificationRepository(
        private val delegate: NotificationRepository,
    ) : NotificationRepository by delegate {
        val maxConcurrentUpserts = AtomicInteger(0)
        private val activeUpserts = AtomicInteger(0)

        override suspend fun upsert(entity: NotificationEntity, systemRedactedSensitive: Boolean): Long {
            val current = activeUpserts.incrementAndGet()
            maxConcurrentUpserts.updateAndGet { maxOf(it, current) }
            delay(10)
            try {
                return delegate.upsert(entity, systemRedactedSensitive = systemRedactedSensitive)
            } finally {
                activeUpserts.decrementAndGet()
            }
        }
    }

    @Test
    fun `decide does not write anything to the database`() = runTest {
        useCase.decide(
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
        )

        assertTrue(repository.observeAll().first().isEmpty())
    }

    @Test
    fun `persist of a restored shade updates the important row instead of inserting a hidden duplicate`() = runTest {
        val hiddenId = repository.upsert(
            NotificationEntity(
                notificationKey = "key-1",
                packageName = "com.example.app",
                title = "Mail",
                text = "From database",
                postedAt = 1_000,
                classifiedPriority = Priority.LOW,
                ratingSnoozed = true,
                score = 0.1,
            ),
        )
        repository.updateCorrectedPriority(hiddenId, Priority.IMPORTANT)
        repository.upsert(
            NotificationEntity(
                notificationKey = "key-1",
                packageName = "com.example.app",
                title = "Mail",
                text = "From shade",
                postedAt = 2_000,
                classifiedPriority = Priority.LOW,
                score = 0.1,
            ),
        )

        val decision = useCase.decide(
            notificationKey = "key-1",
            packageName = "com.example.app",
            channelId = "promo",
            postedAt = 3_000,
            title = "Mail",
            text = "From shade",
            isSystemNotification = false,
            channelImportance = NotificationManager.IMPORTANCE_LOW,
            rawRulePriority = null,
            isCriticalPackage = false,
        )
        useCase.persist(decision.copy(shadeAction = ShadeAction.SNOOZE, shouldHide = true, ratingSnoozed = true).leavingRestoredShade())

        val stored = repository.observeAll().first()
        assertEquals(1, stored.size)
        assertEquals(hiddenId, stored.single().id)
        assertEquals("From shade", stored.single().text)
        assertEquals(Priority.IMPORTANT, stored.single().correctedPriority)
        assertEquals(Priority.IMPORTANT, stored.single().classifiedPriority)
        assertFalse(stored.single().ratingSnoozed)
    }

    @Test
    fun `persist writes what decide computed, including the shouldHide-driving score`() = runTest {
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
        )
        assertFalse(decision.shouldHide)
        assertTrue(decision.score!! < NotificationClassifier.LOW_SCORE_THRESHOLD)

        useCase.persist(decision)

        val stored = repository.observeAll().first().single()
        assertEquals(decision.score, stored.score)
        assertEquals(Priority.IMPORTANT, stored.classifiedPriority)
        assertEquals(false, classifierDataRepository.getFeatures(stored.id) == null)
    }

    @Test
    fun `persist invokes afterRowWritten after the notification row exists and before features are saved`() = runTest {
        // На сервисе cancelNotification теперь вызывается ДО persist (early hide-path).
        // afterRowWritten остаётся опциональным колбэком для тестов/редких побочных эффектов —
        // не контракт «сюда обязательно класть cancel».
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
        )

        var rowExistedInCallback = false
        var featuresExistedInCallback = false
        useCase.persist(decision) {
            val stored = repository.observeAll().first()
            rowExistedInCallback = stored.isNotEmpty()
            featuresExistedInCallback = stored.firstOrNull()?.let { classifierDataRepository.getFeatures(it.id) } != null
        }

        assertTrue(rowExistedInCallback)
        assertFalse(featuresExistedInCallback)
        val stored = repository.observeAll().first().single()
        assertEquals(false, classifierDataRepository.getFeatures(stored.id) == null)
    }

    @Test
    fun `persist keeps the notification row and rolls back later writes when features fail`() = runTest {
        val throwing = object : ClassifierDataRepository by classifierDataRepository {
            override suspend fun saveFeatures(entity: com.hushbox.app.data.local.NotificationFeatureEntity) {
                throw IllegalStateException("boom")
            }
        }
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val failing = NotificationIngestionUseCase(
            repository,
            eventRepository,
            throwing,
            quietModeStateStore,
            database,
            context,
        )
        val decision = failing.decide(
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
        )

        try {
            failing.persist(decision)
            fail("expected saveFeatures to abort persist")
        } catch (e: IllegalStateException) {
            assertEquals("boom", e.message)
        }

        val stored = repository.observeAll().first().single()
        assertEquals(null, classifierDataRepository.getFeatures(stored.id))
        assertEquals(null, stored.score)
        assertEquals(emptyList<NotificationEventType>(), database.notificationEventDao().observeFor(stored.id).first().map { it.eventType })
    }

    @Test
    fun `persist updates classifiedPriority to LOW when a snoozed repost merges into an IMPORTANT row`() = runTest {
        // Регресс: первый пост того же ключа/текста ушёл во «Важные» (classifiedPriority = IMPORTANT),
        // повторный пост после смахивания усыпляется рейтингом (SNOOZE, LOW) и склеивается в ту же
        // строку через upsert — classifiedPriority должен обновиться на LOW, иначе карточка с
        // ratingSnoozed = true попадёт во вкладку «Важные» вместе с иконкой восстановления.
        val first = useCase.decide(
            notificationKey = "key-repost",
            packageName = "ru.setka",
            channelId = "fcm_fallback_notification_channel",
            postedAt = 1_000,
            title = "Новая вакансия",
            text = "Посмотрите подборку",
            isSystemNotification = false,
            channelImportance = NotificationManager.IMPORTANCE_LOW,
            rawRulePriority = null,
            isCriticalPackage = false,
        )
        assertEquals(Priority.IMPORTANT, first.priority)
        assertFalse(first.ratingSnoozed)
        useCase.persist(first)

        classifierDataRepository.incrementAffinityDismiss("ru.setka", "fcm_fallback_notification_channel", 1_500)

        val second = useCase.decide(
            notificationKey = "key-repost",
            packageName = "ru.setka",
            channelId = "fcm_fallback_notification_channel",
            postedAt = 2_000,
            title = "Новая вакансия",
            text = "Посмотрите подборку",
            isSystemNotification = false,
            channelImportance = NotificationManager.IMPORTANCE_LOW,
            rawRulePriority = null,
            isCriticalPackage = false,
        )
        assertEquals(ShadeAction.SNOOZE, second.shadeAction)
        assertEquals(Priority.LOW, second.priority)
        assertTrue(second.ratingSnoozed)
        useCase.persist(second)

        val stored = repository.observeAll().first().single()
        assertEquals(Priority.LOW, stored.classifiedPriority)
        assertTrue(stored.ratingSnoozed)
        assertTrue(stored.score!! < NotificationClassifier.LOW_SCORE_THRESHOLD)
    }

    @Test
    fun `persist clears stale ratingSnoozed when a visible IMPORTANT repost merges into a snoozed row`() = runTest {
        val existingId = repository.upsert(
            NotificationEntity(
                notificationKey = "key-repost-visible",
                packageName = "ru.setka",
                title = "Новое сообщение",
                text = "Привет",
                postedAt = 1_000,
                classifiedPriority = Priority.LOW,
                ratingSnoozed = true,
                score = 0.2,
            ),
        )

        val decision = useCase.decide(
            notificationKey = "key-repost-visible",
            packageName = "ru.setka",
            channelId = "fcm_fallback_notification_channel",
            postedAt = 2_000,
            title = "Новое сообщение",
            text = "Привет",
            isSystemNotification = false,
            channelImportance = NotificationManager.IMPORTANCE_HIGH,
            rawRulePriority = null,
            isCriticalPackage = false,
        )
        assertEquals(ShadeAction.LEAVE, decision.shadeAction)
        assertEquals(Priority.IMPORTANT, decision.priority)
        assertFalse(decision.ratingSnoozed)
        useCase.persist(decision)

        val stored = repository.observeAll().first().single()
        assertEquals(existingId, stored.id)
        assertEquals(Priority.IMPORTANT, stored.classifiedPriority)
        assertFalse(stored.ratingSnoozed)
    }

}
