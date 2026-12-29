package com.hushbox.app.notification

import com.hushbox.app.data.local.processingStateStore
import android.app.NotificationManager
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.data.local.AppAffinityEntity
import com.hushbox.app.data.local.AppDatabase
import com.hushbox.app.data.local.AppRuleEntity
import com.hushbox.app.data.local.ClassifierWeightsEntity
import com.hushbox.app.data.local.ClassifierWeightsPairEntity
import com.hushbox.app.data.local.ContentAffinityEntity
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.local.NotificationFeatureEntity
import com.hushbox.app.data.local.RuleKind
import com.hushbox.app.data.repository.AppWhitelistRuleRepositoryImpl
import com.hushbox.app.data.repository.ClassifierDataRepositoryImpl
import com.hushbox.app.data.repository.CriticalPackageRepositoryImpl
import com.hushbox.app.data.repository.NotificationEventRepositoryImpl
import kotlinx.coroutines.CoroutineScope
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * [NotificationEnricher.toListItem] — тестируется через прямой вызов чистой (не suspend)
 * перегрузки с ручным [EnrichmentContext]. Единственная Android-зависимость самого метода —
 * [AppCategoryResolver.resolve], которому нужен обычный [Context] (Robolectric, без реального
 * PackageManager-резолва пакета — пакет из фикстур не установлен, категория будет null).
 * Остальные зависимости конструктора [NotificationEnricher] не используются этой перегруткой,
 * но всё равно нужны для сборки объекта — используются настоящие реализации поверх in-memory БД
 * (см. [ClassifierFeedbackUseCaseTest][com.hushbox.app.notification.ClassifierFeedbackUseCaseTest]),
 * а не Hilt-граф, т.к. это чистый unit-тест функции, а не Compose-экрана.
 */
@RunWith(RobolectricTestRunner::class)
class NotificationEnricherTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var database: AppDatabase
    private lateinit var enricher: NotificationEnricher

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(Runnable::run)
            .setTransactionExecutor(Runnable::run)
            .build()
        enricher = NotificationEnricher(
            classifierDataRepository = ClassifierDataRepositoryImpl(
                notificationFeatureDao = database.notificationFeatureDao(),
                notificationEventDao = database.notificationEventDao(),
                appAffinityDao = database.appAffinityDao(),
                classifierWeightsDao = database.classifierWeightsDao(),
                classifierWeightsPairDao = database.classifierWeightsPairDao(),
                contentAffinityDao = database.contentAffinityDao(), database.senderAffinityDao(),
            ),
            criticalPackageRepository = CriticalPackageRepositoryImpl(database.criticalPackageDao()),
            appWhitelistRuleRepository = AppWhitelistRuleRepositoryImpl(
                appRuleDao = database.appRuleDao(),
                notificationDao = database.notificationDao(),
                notificationFeatureDao = database.notificationFeatureDao(),
            ),
            processingStateStore = context.processingStateStore(),
            context = context,
            appScope = CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined),
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun notification(
        id: Long = 1L,
        packageName: String = "com.example.app",
        isSystem: Boolean = false,
        correctedPriority: Priority? = null,
        classifiedPriority: Priority? = null,
        score: Double? = null,
        ratingSnoozed: Boolean = false,
    ) = NotificationEntity(
        id = id,
        notificationKey = "key-$id",
        packageName = packageName,
        title = "Title",
        text = "Text",
        postedAt = System.currentTimeMillis(),
        isSystem = isSystem,
        correctedPriority = correctedPriority,
        classifiedPriority = classifiedPriority,
        score = score,
        ratingSnoozed = ratingSnoozed,
    )

    private fun features(
        notificationId: Long = 1L,
        channelId: String? = "channel-1",
        hasSensitiveKeyword: Boolean = false,
        channelImportance: Int? = 3,
        isCallOrAlarmCategory: Boolean = false,
        notificationCategory: String? = null,
        templateId: String? = null,
    ) = NotificationFeatureEntity(
        notificationId = notificationId,
        appCategory = null,
        channelId = channelId,
        channelImportance = channelImportance,
        hasSensitiveKeyword = hasSensitiveKeyword,
        hourOfDay = 12,
        isCallOrAlarmCategory = isCallOrAlarmCategory,
        notificationCategory = notificationCategory,
        templateId = templateId,
        templatePreview = templateId,
    )

    private fun ctx(
        weights: ClassifierWeightsEntity = ClassifierWeightsEntity.DEFAULT,
        pairWeightsByKey: Map<Pair<String, String>, ClassifierWeightsPairEntity> = emptyMap(),
        affinityByKey: Map<Pair<String, String>, AppAffinityEntity> = emptyMap(),
        contentAffinityByKey: Map<Triple<String, String, String>, ContentAffinityEntity> = emptyMap(),
        criticalPackages: Set<String> = emptySet(),
        emergencyPackages: Set<String> = emptySet(),
        enabledRules: List<AppRuleEntity> = emptyList(),
        processRuleNotifications: Boolean = true,
    ) = EnrichmentContext(
        weights = weights,
        pairWeightsByKey = pairWeightsByKey,
        affinityByKey = affinityByKey,
        contentAffinityByKey = contentAffinityByKey,
        criticalPackages = criticalPackages,
        emergencyPackages = emergencyPackages,
        enabledRules = enabledRules,
        processRuleNotifications = processRuleNotifications,
    )

    /** «Все каналы» — [AppRuleEntity.channelId] = [AppRuleEntity.ALL_CHANNELS_ID]. */
    private fun allChannelsRule(packageName: String, priority: Priority, id: Long = 1L) = AppRuleEntity(
        id = id,
        kind = RuleKind.WHITELIST,
        packageName = packageName,
        channelId = AppRuleEntity.ALL_CHANNELS_ID,
        priority = priority,
        enabled = true,
        createdAt = 0L,
    )

    private fun channelRule(packageName: String, channelId: String, priority: Priority, id: Long = 1L) = AppRuleEntity(
        id = id,
        kind = RuleKind.WHITELIST,
        packageName = packageName,
        channelId = channelId,
        priority = priority,
        enabled = true,
        createdAt = 0L,
    )

    private fun affinity(packageName: String, channelId: String, opens: Double, dismissals: Double, score: Double) =
        AppAffinityEntity(
            packageName = packageName,
            channelId = channelId,
            opens = opens,
            dismissals = dismissals,
            score = score,
            updatedAt = 0L,
        )

    @Test
    fun `isSystem returns Priority SYSTEM, no reasons, not pinned, ignoring everything else`() {
        val entity = notification(isSystem = true, correctedPriority = Priority.CRITICAL)

        val result = enricher.toListItem(entity, ctx(enabledRules = listOf(allChannelsRule("com.example.app", Priority.LOW))), features())

        assertEquals(Priority.SYSTEM, result.priority)
        assertTrue(result.reasons.isEmpty())
        assertFalse(result.isPinned)
    }

    @Test
    fun `no features, no correction, no rule defaults to IMPORTANT and not pinned`() {
        val entity = notification()

        val result = enricher.toListItem(entity, ctx(), features = null)

        assertEquals(Priority.IMPORTANT, result.priority)
        assertFalse(result.isPinned)
        assertFalse(result.matchesRule)
    }

    @Test
    fun `a still-visible low score stays IMPORTANT when the shade snapshot says so`() {
        val entity = notification(score = 0.1, classifiedPriority = Priority.IMPORTANT)
        val featureEntity = features(channelImportance = NotificationManager.IMPORTANCE_LOW)

        val result = enricher.toListItem(entity, ctx(), featureEntity)

        assertEquals(Priority.IMPORTANT, result.priority)
        assertFalse(result.isPinned)
    }

    @Test
    fun `a low score with a LOW shade snapshot stays hidden`() {
        val entity = notification(score = 0.1, classifiedPriority = Priority.LOW)
        val featureEntity = features(channelImportance = NotificationManager.IMPORTANCE_MIN)

        val result = enricher.toListItem(entity, ctx(), featureEntity)

        assertEquals(Priority.LOW, result.priority)
    }

    @Test
    fun `a LOW rule still hides a notification whose shade snapshot is IMPORTANT`() {
        val entity = notification(score = 0.1, classifiedPriority = Priority.IMPORTANT)
        val featureEntity = features(channelImportance = NotificationManager.IMPORTANCE_LOW)

        val result = enricher.toListItem(
            entity,
            ctx(enabledRules = listOf(allChannelsRule("com.example.app", Priority.LOW))),
            featureEntity,
        )

        assertEquals(Priority.LOW, result.priority)
    }

    @Test
    fun `a rating-snoozed low score stays hidden even when classifiedPriority is stale IMPORTANT`() {
        val entity = notification(
            score = 0.1,
            classifiedPriority = Priority.IMPORTANT,
            ratingSnoozed = true,
        )
        val featureEntity = features(channelImportance = NotificationManager.IMPORTANCE_DEFAULT)

        val result = enricher.toListItem(entity, ctx(), featureEntity)

        assertEquals(Priority.LOW, result.priority)
    }

    @Test
    fun `no features, correctedPriority set wins and pins`() {
        val entity = notification(correctedPriority = Priority.LOW)

        val result = enricher.toListItem(entity, ctx(), features = null)

        assertEquals(Priority.LOW, result.priority)
        assertTrue(result.isPinned)
    }

    @Test
    fun `no features, allChannelsRulePriority entry wins, pins, and matches rule`() {
        val entity = notification(packageName = "com.example.app")

        val result = enricher.toListItem(
            entity,
            ctx(enabledRules = listOf(allChannelsRule("com.example.app", Priority.IMPORTANT))),
            features = null,
        )

        assertEquals(Priority.IMPORTANT, result.priority)
        assertTrue(result.isPinned)
        assertTrue(result.matchesRule)
    }

    @Test
    fun `channel-specific rule wins over all-channels rule for the same package`() {
        val entity = notification(packageName = "com.example.app", score = 0.9)
        val featureEntity = features(channelId = "channel-1")

        val result = enricher.toListItem(
            entity,
            ctx(
                enabledRules = listOf(
                    allChannelsRule("com.example.app", Priority.LOW, id = 1L),
                    channelRule("com.example.app", "channel-1", Priority.IMPORTANT, id = 2L),
                ),
            ),
            featureEntity,
        )

        assertEquals(Priority.IMPORTANT, result.priority)
        assertTrue(result.matchesRule)
    }

    @Test
    fun `rule with a text pattern only applies when title or text contains it`() {
        // Регресс: раньше EnrichmentContext собирал готовые карты (pkg, channel) -> Priority без
        // учёта AppRuleEntity.textPattern, поэтому правило по ключевому слову применялось ко всем
        // уведомлениям пакета/канала без разбора — в отличие от HushboxStatusNotifier.classifyLow,
        // который использует findMatchingRuleInMemory и честно проверяет текстовое условие. Из-за
        // этого вкладка могла показать уведомление под одним приоритетом, а счётчик "непрочитано"
        // у виджета/статус-уведомления — под другим.
        val rule = allChannelsRule("com.example.app", Priority.LOW).copy(textPattern = "реклама")
        val featureEntity = features(channelId = "channel-1")

        val matching = enricher.toListItem(
            notification(packageName = "com.example.app").copy(title = "реклама", text = "Text"),
            ctx(enabledRules = listOf(rule)),
            featureEntity,
        )
        val notMatching = enricher.toListItem(
            notification(packageName = "com.example.app"),
            ctx(enabledRules = listOf(rule)),
            featureEntity,
        )

        assertEquals(Priority.LOW, matching.priority)
        assertTrue(matching.matchesRule)
        assertFalse(notMatching.matchesRule)
    }

    @Test
    fun `reasons are empty when rule priority is IMPORTANT (already shown via classification)`() {
        val entity = notification(score = 0.9)
        val featureEntity = features()

        val result = enricher.toListItem(
            entity,
            ctx(enabledRules = listOf(allChannelsRule("com.example.app", Priority.IMPORTANT))),
            featureEntity,
            includeDebugFields = true,
        )

        assertEquals(emptyList<String>(), result.reasons)
    }

    @Test
    fun `reasons show the downgrade label when rule priority is LOW`() {
        val entity = notification(score = 0.1)
        val featureEntity = features()

        val result = enricher.toListItem(
            entity,
            ctx(enabledRules = listOf(allChannelsRule("com.example.app", Priority.LOW))),
            featureEntity,
            includeDebugFields = true,
        )

        assertEquals(listOf("Понижено правилом"), result.reasons)
    }

    @Test
    fun `reasons show the sensitive keyword label when there is no rule and hasSensitiveKeyword is true`() {
        val entity = notification(score = 0.9)
        val featureEntity = features(hasSensitiveKeyword = true)

        val result = enricher.toListItem(entity, ctx(), featureEntity, includeDebugFields = true)

        assertEquals(listOf("похоже на код подтверждения/OTP"), result.reasons)
        assertEquals(ExplanationReason.SENSITIVE_KEYWORD, result.explanation!!.primary)
    }

    @Test
    fun `user-facing explanation is populated even when debug fields are off`() {
        val entity = notification(score = 0.1)
        val featureEntity = features()

        val result = enricher.toListItem(
            entity,
            ctx(enabledRules = listOf(allChannelsRule("com.example.app", Priority.LOW))),
            featureEntity,
            includeDebugFields = false,
        )

        assertEquals(emptyList<String>(), result.reasons)
        assertEquals(ExplanationReason.RULE_LOW, result.explanation!!.primary)
    }

    @Test
    fun `reasons show the call or alarm label when there is no rule or sensitive keyword`() {
        val entity = notification(score = 0.9)
        val featureEntity = features(isCallOrAlarmCategory = true)

        val result = enricher.toListItem(entity, ctx(), featureEntity, includeDebugFields = true)

        assertEquals(listOf("похоже на звонок или будильник"), result.reasons)
    }

    @Test
    fun `notificationCategory is populated from features for the debug screen`() {
        val entity = notification(score = 0.9)
        val featureEntity = features(notificationCategory = "call")

        val result = enricher.toListItem(entity, ctx(), featureEntity)

        assertEquals("call", result.notificationCategory)
    }

    @Test
    fun `reasons fall back to Explainability topReasons filtered when no rule and no sensitive keyword`() {
        val entity = notification(score = 0.9)
        val featureEntity = features(hasSensitiveKeyword = false)

        val result = enricher.toListItem(entity, ctx(), featureEntity, includeDebugFields = true)

        assertTrue(result.reasons.none { it.startsWith("обычная реакция") || it.startsWith("важность канала") })
    }

    @Test
    fun `affinityScore is populated when the pair is present in affinityByKey`() {
        val entity = notification(packageName = "com.example.app", score = 0.9)
        val featureEntity = features(channelId = "channel-1")
        val aff = affinity("com.example.app", "channel-1", opens = 5.0, dismissals = 1.0, score = 0.8)

        val result = enricher.toListItem(
            entity,
            ctx(affinityByKey = mapOf(("com.example.app" to "channel-1") to aff)),
            featureEntity,
            includeDebugFields = true,
        )

        assertEquals(0.8, result.affinityScore)
        assertNotNull(result.affinityConfidence)
        assertEquals(AffinitySmoothing.confidence(5.0, 1.0), result.affinityConfidence)
    }

    @Test
    fun `affinityScore is null and opens dismissals default to 0 when the pair is absent`() {
        val entity = notification(packageName = "com.example.app", score = 0.9)
        val featureEntity = features(channelId = "channel-1")

        val result = enricher.toListItem(entity, ctx(), featureEntity, includeDebugFields = true)

        assertNull(result.affinityScore)
        assertEquals(AffinitySmoothing.confidence(0.0, 0.0), result.affinityConfidence)
    }

    @Test
    fun `emergency package wins over correctedPriority, rule and score`() {
        val entity = notification(packageName = "com.android.cellbroadcastreceiver", correctedPriority = Priority.LOW, score = 0.0)
        val featureEntity = features()

        val result = enricher.toListItem(
            entity,
            ctx(
                emergencyPackages = setOf("com.android.cellbroadcastreceiver"),
                enabledRules = listOf(allChannelsRule("com.android.cellbroadcastreceiver", Priority.LOW)),
            ),
            featureEntity,
            includeDebugFields = true,
        )

        assertEquals(Priority.CRITICAL, result.priority)
        assertEquals(listOf("экстренное оповещение (WEA/Cell Broadcast)"), result.reasons)
    }

    @Test
    fun `currentScore is present when features are not null and includeDebugFields is true`() {
        val entity = notification(score = 0.9)
        val featureEntity = features()

        val result = enricher.toListItem(entity, ctx(), featureEntity, includeDebugFields = true)

        assertNotNull(result.currentScore)
    }

    @Test
    fun `currentScore uses the pair weights from ctx pairWeightsByKey when the key matches, not just the global model`() {
        // Регресс на прокидывание весов пары через EnrichmentContext (см. NotificationEnricher.toListItem):
        // если lookup по ключу packageName+channelId сломан (например, перепутан порядок или не читается
        // ctx.pairWeightsByKey вовсе), currentScore тихо откатится к чистой глобальной модели.
        val entity = notification(packageName = "com.example.app", score = 0.9)
        val featureEntity = features(channelId = "channel-1", channelImportance = NotificationManager.IMPORTANCE_DEFAULT)
        val trustedPair = ClassifierWeightsPairEntity(
            packageName = "com.example.app",
            channelId = "channel-1",
            wBias = 8.0,
            wChannelImportance = -8.0,
            wCategoryPrior = ClassifierWeightsEntity.DEFAULT.wCategoryPrior,
            wAffinity = ClassifierWeightsEntity.DEFAULT.wAffinity,
            updateCount = 100,
            updatedAt = 0L,
        )

        val globalOnly = enricher.toListItem(entity, ctx(), featureEntity, includeDebugFields = true).currentScore!!
        val withPair = enricher.toListItem(
            entity,
            ctx(pairWeightsByKey = mapOf(("com.example.app" to "channel-1") to trustedPair)),
            featureEntity,
            includeDebugFields = true,
        ).currentScore!!

        assertNotEquals(globalOnly, withPair, 1e-6)
    }

    @Test
    fun `currentScore uses content affinity from ctx when the templateId matches`() {
        val entity = notification(packageName = "com.example.app", score = 0.9)
        val featureEntity = features(channelId = "channel-1", templateId = "tpl-nps")
        val mixedAffinity = affinity("com.example.app", "channel-1", opens = 8.0, dismissals = 8.0, score = 0.5)
        val npsTemplate = ContentAffinityEntity(
            packageName = "com.example.app",
            channelId = "channel-1",
            templateId = "tpl-nps",
            preview = "вам понравился заказ?",
            opens = 0.0,
            dismissals = 8.0,
            score = 0.0,
            updatedAt = 0L,
        )
        val ctxWithChannel = ctx(affinityByKey = mapOf(("com.example.app" to "channel-1") to mixedAffinity))

        val withoutTemplate = enricher.toListItem(
            entity,
            ctxWithChannel,
            featureEntity,
            includeDebugFields = true,
        ).currentScore!!
        val withTemplate = enricher.toListItem(
            entity,
            ctxWithChannel.copy(
                contentAffinityByKey = mapOf(
                    Triple("com.example.app", "channel-1", "tpl-nps") to npsTemplate,
                ),
            ),
            featureEntity,
            includeDebugFields = true,
        ).currentScore!!

        assertTrue(withTemplate < withoutTemplate)
        assertEquals(
            NotificationClassifier.score(
                featureEntity,
                ClassifierWeightsEntity.DEFAULT,
                opens = 8.0,
                dismissals = 8.0,
                templateOpens = 0.0,
                templateDismissals = 8.0,
            ),
            withTemplate,
            1e-9,
        )
    }

    @Test
    fun `includeDebugFields defaults to false and skips currentScore, affinityConfidence and reasons entirely`() {
        // Регресс на находку "лишние вычисления в горячем пути": История/Избранное/Статистика не
        // показывают эти поля и не должны платить за их расчёт на каждый элемент списка — см.
        // NotificationEnricher.toListItem.
        val entity = notification(packageName = "com.example.app", score = 0.9)
        val featureEntity = features(hasSensitiveKeyword = true)
        val aff = affinity("com.example.app", "channel-1", opens = 5.0, dismissals = 1.0, score = 0.8)

        val result = enricher.toListItem(
            entity,
            ctx(affinityByKey = mapOf(("com.example.app" to "channel-1") to aff)),
            featureEntity,
        )

        assertNull(result.currentScore)
        assertNull(result.affinityConfidence)
        assertEquals(emptyList<String>(), result.reasons)
        // Поля вне includeDebugFields (приоритет, affinityScore) считаются как обычно.
        assertEquals(0.8, result.affinityScore)
    }
}
