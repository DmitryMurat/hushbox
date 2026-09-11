package com.hushbox.app.notification

import com.hushbox.app.data.local.resetHushboxSettingsStorage
import com.hushbox.app.data.local.testApplicationScope
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.data.local.AppDatabase
import com.hushbox.app.data.local.AppRuleEntity
import com.hushbox.app.data.local.ClassifierWeightsEntity
import com.hushbox.app.data.local.ClassifierWeightsPairEntity
import com.hushbox.app.data.local.RuleKind
import com.hushbox.app.data.repository.AppBlacklistRuleRepositoryImpl
import com.hushbox.app.data.repository.AppWhitelistRuleRepositoryImpl
import com.hushbox.app.data.repository.ClassifierDataRepositoryImpl
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * HideDecisionCache должен сбрасываться при смене правил, тихого режима и общих весов
 * классификатора (целиком) и точечно при обучении affinity/pair-весов —
 * иначе early-hide продолжит применять устаревшее решение.
 */
@RunWith(RobolectricTestRunner::class)
class HideDecisionCacheInvalidationTest {

    private lateinit var database: AppDatabase
    private lateinit var cache: HideDecisionCache
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.resetHushboxSettingsStorage()
        cache = HideDecisionCache()
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(Runnable::run)
            .setTransactionExecutor(Runnable::run)
            .build()
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun seedCache() {
        cache.put("com.chat", "msgs", CachedHideDecision.HIDE)
    }

    @Test
    fun `whitelist upsertRule clears hide decision cache`() = runTest {
        seedCache()
        val repo = AppWhitelistRuleRepositoryImpl(
            database.appRuleDao(),
            database.notificationDao(),
            database.notificationFeatureDao(),
            cache,
        )

        repo.upsertRule(
            AppRuleEntity(
                kind = RuleKind.WHITELIST,
                packageName = "com.example.app",
                channelId = AppRuleEntity.ALL_CHANNELS_ID,
                priority = Priority.IMPORTANT,
                enabled = true,
                createdAt = 1_000,
            ),
        )

        assertNull(cache.get("com.chat", "msgs"))
    }

    @Test
    fun `blacklist upsertRule clears hide decision cache`() = runTest {
        seedCache()
        val repo = AppBlacklistRuleRepositoryImpl(
            database.appRuleDao(),
            database.notificationDao(),
            database.notificationFeatureDao(),
            cache,
        )

        repo.upsertRule(
            AppRuleEntity(
                kind = RuleKind.BLACKLIST,
                packageName = "com.example.spam",
                channelId = AppRuleEntity.ALL_CHANNELS_ID,
                enabled = true,
                createdAt = 1_000,
            ),
        )

        assertNull(cache.get("com.chat", "msgs"))
    }

    @Test
    fun `quiet mode enableManual and disableManual clear hide decision cache`() {
        val quiet = QuietModeStateStore(context, testApplicationScope(), cache)

        seedCache()
        quiet.enableManual()
        assertNull(cache.get("com.chat", "msgs"))

        seedCache()
        quiet.disableManual()
        assertNull(cache.get("com.chat", "msgs"))
    }

    @Test
    fun `classifier saveWeights clears hide decision cache`() = runTest {
        seedCache()
        val repo = ClassifierDataRepositoryImpl(
            database.notificationFeatureDao(),
            database.notificationEventDao(),
            database.appAffinityDao(),
            database.classifierWeightsDao(),
            database.classifierWeightsPairDao(),
            database.contentAffinityDao(), database.senderAffinityDao(),
            cache,
        )

        repo.saveWeights(ClassifierWeightsEntity.DEFAULT.copy(wBias = -0.5, updatedAt = 1_000))

        assertNull(cache.get("com.chat", "msgs"))
    }

    @Test
    fun `affinity increment clears hide cache only for that pair`() = runTest {
        cache.put("com.chat", "msgs", CachedHideDecision.HIDE)
        cache.put("com.spam", "promo", CachedHideDecision.HIDE)
        val repo = ClassifierDataRepositoryImpl(
            database.notificationFeatureDao(),
            database.notificationEventDao(),
            database.appAffinityDao(),
            database.classifierWeightsDao(),
            database.classifierWeightsPairDao(),
            database.contentAffinityDao(), database.senderAffinityDao(),
            cache,
        )

        repo.incrementAffinityDismiss("com.chat", "msgs", timestamp = 1_000)

        assertNull(cache.get("com.chat", "msgs"))
        assertEquals(CachedHideDecision.HIDE, cache.get("com.spam", "promo"))
    }

    @Test
    fun `savePairWeights clears hide cache only for that pair`() = runTest {
        cache.put("com.chat", "msgs", CachedHideDecision.HIDE)
        cache.put("com.spam", "promo", CachedHideDecision.HIDE)
        val repo = ClassifierDataRepositoryImpl(
            database.notificationFeatureDao(),
            database.notificationEventDao(),
            database.appAffinityDao(),
            database.classifierWeightsDao(),
            database.classifierWeightsPairDao(),
            database.contentAffinityDao(), database.senderAffinityDao(),
            cache,
        )

        repo.savePairWeights(
            ClassifierWeightsPairEntity.seedFrom(
                ClassifierWeightsEntity.DEFAULT,
                packageName = "com.chat",
                channelId = "msgs",
            ),
        )

        assertNull(cache.get("com.chat", "msgs"))
        assertEquals(CachedHideDecision.HIDE, cache.get("com.spam", "promo"))
    }
}
