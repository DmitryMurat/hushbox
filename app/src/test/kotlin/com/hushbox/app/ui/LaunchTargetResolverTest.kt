package com.hushbox.app.ui

import com.hushbox.app.data.local.resetHushboxNavigationStateStorage
import com.hushbox.app.data.local.processingStateStore
import com.hushbox.app.data.local.quietModeStateStore
import com.hushbox.app.data.local.lastScreenStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.data.local.AppDatabase
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.repository.AppWhitelistRuleRepositoryImpl
import com.hushbox.app.data.repository.ClassifierDataRepositoryImpl
import com.hushbox.app.data.repository.NotificationEventRepositoryImpl
import com.hushbox.app.data.repository.CriticalPackageRepositoryImpl
import com.hushbox.app.data.repository.NotificationRepositoryImpl
import com.hushbox.app.notification.ClassifierFeedbackUseCase
import com.hushbox.app.notification.HushboxStatusNotifier
import com.hushbox.app.notification.NotificationEnricher
import com.hushbox.app.notification.Priority
import com.hushbox.app.notification.ProcessingStateStore
import com.hushbox.app.ui.nav.HushboxDestination
import com.hushbox.app.widget.NoOpWidgetUpdater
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

/**
 * [LaunchTargetResolver] — вынесен из MainActivity, чтобы логику выбора цели открытия из шторки
 * (см. [EXTRA_FROM_SHADE]) можно было проверить без Activity/Compose.
 */
@RunWith(RobolectricTestRunner::class)
class LaunchTargetResolverTest {

    private lateinit var database: AppDatabase
    private lateinit var lastScreenStore: LastScreenStore
    private lateinit var classifierDataRepository: ClassifierDataRepositoryImpl
    private lateinit var statusNotifier: HushboxStatusNotifier
    private lateinit var statusNotifierScope: CoroutineScope
    private lateinit var resolver: LaunchTargetResolver

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        context.resetHushboxNavigationStateStorage()
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(Runnable::run)
            .setTransactionExecutor(Runnable::run)
            .build()
        lastScreenStore = context.lastScreenStore()
        statusNotifierScope = CoroutineScope(SupervisorJob())
        classifierDataRepository = ClassifierDataRepositoryImpl(database.notificationFeatureDao(), database.notificationEventDao(), database.appAffinityDao(), database.classifierWeightsDao(), database.classifierWeightsPairDao(), database.contentAffinityDao(), database.senderAffinityDao())
        val repository = NotificationRepositoryImpl(
            database.notificationDao(),
            database.notificationEventDao(),
            database.notificationFeatureDao(),
            classifierDataRepository,
        )
        val processingStateStore = context.processingStateStore()
        statusNotifier = HushboxStatusNotifier(
            context,
            repository,
            NotificationEnricher(
                classifierDataRepository,
                CriticalPackageRepositoryImpl(database.criticalPackageDao()),
                AppWhitelistRuleRepositoryImpl(database.appRuleDao(), database.notificationDao(), database.notificationFeatureDao()),
                processingStateStore,
                context,
                CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined),
            ),
            processingStateStore,
            context.quietModeStateStore(),
            NoOpWidgetUpdater,
            statusNotifierScope,
        )
        resolver = LaunchTargetResolver(lastScreenStore, statusNotifier)
    }

    @After
    fun tearDown() {
        statusNotifierScope.cancel()
        database.close()
    }

    @Test
    fun `resolveInitial falls back to Main with no priority when nothing was ever recorded`() {
        val target = resolver.resolveInitial { 1 }

        assertEquals(HushboxDestination.Main, target.destination)
        assertNull(target.priority)
        assertEquals(1, target.id)
    }

    @Test
    fun `resolveInitial returns the last recorded route and tab priority`() {
        lastScreenStore.setLastRoute(HushboxDestination.History.routeId)
        lastScreenStore.setLastTabPriority(Priority.IMPORTANT)

        val target = resolver.resolveInitial { 7 }

        assertEquals(HushboxDestination.History, target.destination)
        assertEquals(Priority.IMPORTANT, target.priority)
        assertEquals(7, target.id)
    }

    @Test
    fun `resolveInitial uses the id provided by the caller`() {
        var nextId = 0
        val target = resolver.resolveInitial { ++nextId }

        assertEquals(1, target.id)
    }

    @Test
    fun `resolveUnreadOverride is null when there are no unread hidden notifications`() = runTest {
        assertNull(resolver.resolveUnreadOverride { 1 })
    }

    @Test
    fun `resolveUnreadOverride points to the Main screen's LOW tab when an unread hidden notification exists`() = runTest {
        val id = database.notificationDao().upsert(
            NotificationEntity(
                notificationKey = "key-1",
                packageName = "com.example.app",
                title = "Title",
                text = "Text",
                postedAt = System.currentTimeMillis(),
            ),
        )
        val features = com.hushbox.app.data.local.NotificationFeatureEntity(
            notificationId = id,
            appCategory = null,
            channelId = null,
            channelImportance = android.app.NotificationManager.IMPORTANCE_MIN,
            hasSensitiveKeyword = false,
            hourOfDay = 12,
        )
        database.notificationFeatureDao().upsert(features)
        // Как реальный пайплайн (см. NotificationIngestionUseCase): score считается и сохраняется
        // явно — countLow классифицирует по нему, а не по channelImportance напрямую, и score = null
        // (просто после upsert/saveFeatures) по умолчанию трактуется как IMPORTANT, а не LOW.
        val score = com.hushbox.app.notification.NotificationClassifier.score(features, classifierDataRepository.getWeights(), opens = 0.0, dismissals = 0.0)
        database.notificationDao().updateScore(id, score)

        val override = resolver.resolveUnreadOverride { 3 }

        assertEquals(HushboxDestination.Main, override?.destination)
        assertEquals(Priority.LOW, override?.priority)
        assertEquals(3, override?.id)
    }
}
