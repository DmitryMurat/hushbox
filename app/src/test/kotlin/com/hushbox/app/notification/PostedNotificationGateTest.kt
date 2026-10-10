package com.hushbox.app.notification

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.data.local.AppDatabase
import com.hushbox.app.data.local.AppRuleEntity
import com.hushbox.app.data.local.RuleKind
import com.hushbox.app.data.local.CriticalPackageEntity
import com.hushbox.app.data.local.processingStateStore
import com.hushbox.app.data.repository.AppBlacklistRuleRepositoryImpl
import com.hushbox.app.data.repository.AppWhitelistRuleRepositoryImpl
import com.hushbox.app.data.repository.CriticalPackageRepositoryImpl
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Гейтинг [HushboxNotificationListenerService.onNotificationPosted], вынесенный в
 * [PostedNotificationGate] — раньше проверялся только косвенно, через отдельные чистые функции
 * ([isSystemNotification], [isRingingClockAlarm]); здесь — сквозной прогон с реальными (in-memory)
 * репозиториями правил/критичных пакетов.
 */
@RunWith(RobolectricTestRunner::class)
class PostedNotificationGateTest {

    private lateinit var database: AppDatabase
    private lateinit var gate: PostedNotificationGate
    private lateinit var processingStateStore: ProcessingStateStore

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java,
        ).allowMainThreadQueries()
            .setQueryExecutor(Runnable::run)
            .setTransactionExecutor(Runnable::run)
            .build()
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        processingStateStore = context.processingStateStore()
        gate = PostedNotificationGate(
            CriticalPackageRepositoryImpl(database.criticalPackageDao()),
            AppWhitelistRuleRepositoryImpl(database.appRuleDao(), database.notificationDao(), database.notificationFeatureDao()),
            AppBlacklistRuleRepositoryImpl(database.appRuleDao(), database.notificationDao(), database.notificationFeatureDao()),
            processingStateStore,
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `a plain package with no rules resolves to a non-system, non-critical, non-blacklisted result`() = runTest {
        val result = gate.resolve(
            packageName = "com.example.app",
            channelId = "messages",
            title = "Title",
            text = "Text",
            notificationCategory = null,
            isUnhideableNotification = false,
            isSystemPackage = false,
        )

        assertFalse(result.isSystemNotification)
        assertFalse(result.isCriticalPackage)
        assertFalse(result.isEmergencyPackage)
        assertFalse(result.isCallOrAlarmCategory)
        assertEquals(null, result.rawRulePriority)
        assertFalse(result.isBlacklisted)
    }

    @Test
    fun `an unhideable notification from a non-critical system package is SYSTEM`() = runTest {
        val result = gate.resolve(
            packageName = "android",
            channelId = "network_status",
            title = null,
            text = null,
            notificationCategory = null,
            isUnhideableNotification = true,
            isSystemPackage = true,
        )

        assertTrue(result.isSystemNotification)
    }

    @Test
    fun `a critical package is never SYSTEM even when it's also an unhideable system package`() = runTest {
        database.criticalPackageDao().upsert(CriticalPackageEntity("com.android.calendar", CriticalAppType.CALENDAR))

        val result = gate.resolve(
            packageName = "com.android.calendar",
            channelId = "events",
            title = null,
            text = null,
            notificationCategory = null,
            isUnhideableNotification = true,
            isSystemPackage = true,
        )

        assertFalse(result.isSystemNotification)
        assertTrue(result.isCriticalPackage)
    }

    @Test
    fun `an AUTH package is treated as critical, not SYSTEM`() = runTest {
        database.criticalPackageDao().upsert(
            CriticalPackageEntity("com.google.android.apps.authenticator2", CriticalAppType.AUTH),
        )

        val result = gate.resolve(
            packageName = "com.google.android.apps.authenticator2",
            channelId = "approve",
            title = "Approve sign-in",
            text = null,
            notificationCategory = null,
            isUnhideableNotification = false,
            isSystemPackage = false,
        )

        assertFalse(result.isSystemNotification)
        assertTrue(result.isCriticalPackage)
        assertFalse(result.isEmergencyPackage)
    }

    @Test
    fun `an emergency package is never SYSTEM, even when unhideable and a system package`() = runTest {
        database.criticalPackageDao().upsert(CriticalPackageEntity("com.android.cellbroadcastreceiver", CriticalAppType.EMERGENCY))

        val result = gate.resolve(
            packageName = "com.android.cellbroadcastreceiver",
            channelId = "alerts",
            title = "Штормовое предупреждение",
            text = "Эвакуируйте прибрежную зону",
            notificationCategory = null,
            isUnhideableNotification = true,
            isSystemPackage = true,
        )

        assertFalse(result.isSystemNotification)
        assertTrue(result.isEmergencyPackage)
        assertFalse(result.isCriticalPackage)
    }

    @Test
    fun `a clock package's background status is SYSTEM, but its ringing alarm is not`() = runTest {
        database.criticalPackageDao().upsert(CriticalPackageEntity("com.android.deskclock", CriticalAppType.CLOCK))

        val backgroundStatus = gate.resolve(
            packageName = "com.android.deskclock",
            channelId = "clock",
            title = null,
            text = null,
            notificationCategory = null,
            isUnhideableNotification = false,
            isSystemPackage = false,
        )
        val ringingAlarm = gate.resolve(
            packageName = "com.android.deskclock",
            channelId = "alarm",
            title = null,
            text = null,
            notificationCategory = android.app.Notification.CATEGORY_ALARM,
            isUnhideableNotification = false,
            isSystemPackage = false,
        )

        assertTrue(backgroundStatus.isSystemNotification)
        assertFalse(ringingAlarm.isSystemNotification)
        assertTrue(ringingAlarm.isCallOrAlarmCategory)
    }

    @Test
    fun `call and alarm categories are detected regardless of package`() = runTest {
        val result = gate.resolve(
            packageName = "com.example.voip",
            channelId = "calls",
            title = null,
            text = null,
            notificationCategory = android.app.Notification.CATEGORY_CALL,
            isUnhideableNotification = false,
            isSystemPackage = false,
        )

        assertTrue(result.isCallOrAlarmCategory)
    }

    @Test
    fun `an enabled allowlist rule surfaces its priority`() = runTest {
        database.appRuleDao().upsert(
            AppRuleEntity(kind = RuleKind.WHITELIST, 
                packageName = "com.example.app",
                channelId = AppRuleEntity.ALL_CHANNELS_ID,
                priority = Priority.IMPORTANT,
                enabled = true,
                createdAt = 0,
            ),
        )

        val result = gate.resolve(
            packageName = "com.example.app",
            channelId = "promo",
            title = null,
            text = null,
            notificationCategory = null,
            isUnhideableNotification = false,
            isSystemPackage = false,
        )

        assertEquals(Priority.IMPORTANT, result.rawRulePriority)
        val storedId = database.appRuleDao().observeAll(RuleKind.WHITELIST).first().single().id
        assertEquals(storedId, result.matchedRuleId)
    }

    @Test
    fun `a disabled allowlist rule is not surfaced`() = runTest {
        database.appRuleDao().upsert(
            AppRuleEntity(kind = RuleKind.WHITELIST, 
                packageName = "com.example.app",
                channelId = AppRuleEntity.ALL_CHANNELS_ID,
                priority = Priority.IMPORTANT,
                enabled = false,
                createdAt = 0,
            ),
        )

        val result = gate.resolve(
            packageName = "com.example.app",
            channelId = "promo",
            title = null,
            text = null,
            notificationCategory = null,
            isUnhideableNotification = false,
            isSystemPackage = false,
        )

        assertEquals(null, result.rawRulePriority)
    }

    @Test
    fun `an enabled blacklist rule marks the result as blacklisted`() = runTest {
        database.appRuleDao().upsert(
            AppRuleEntity(kind = RuleKind.BLACKLIST, 
                packageName = "com.example.spammy",
                channelId = AppRuleEntity.ALL_CHANNELS_ID,
                enabled = true,
                createdAt = 0,
            ),
        )

        val result = gate.resolve(
            packageName = "com.example.spammy",
            channelId = "promo",
            title = null,
            text = null,
            notificationCategory = null,
            isUnhideableNotification = false,
            isSystemPackage = false,
        )

        assertTrue(result.isBlacklisted)
        val storedId = database.appRuleDao().observeAll(RuleKind.BLACKLIST).first().single().id
        assertEquals(storedId, result.matchedRuleId)
    }

    @Test
    fun `blacklist without textPattern sets matchedBlacklistHasTextPattern false`() = runTest {
        database.appRuleDao().upsert(
            AppRuleEntity(
                kind = RuleKind.BLACKLIST,
                packageName = "com.example.spammy",
                channelId = AppRuleEntity.ALL_CHANNELS_ID,
                enabled = true,
                createdAt = 0,
            ),
        )

        val result = gate.resolve(
            packageName = "com.example.spammy",
            channelId = "promo",
            title = "Title",
            text = "Text",
            notificationCategory = null,
            isUnhideableNotification = false,
            isSystemPackage = false,
        )

        assertTrue(result.isBlacklisted)
        assertFalse(result.matchedBlacklistHasTextPattern)
    }

    @Test
    fun `blacklist with matching textPattern sets matchedBlacklistHasTextPattern true`() = runTest {
        database.appRuleDao().upsert(
            AppRuleEntity(
                kind = RuleKind.BLACKLIST,
                packageName = "com.example.spammy",
                channelId = AppRuleEntity.ALL_CHANNELS_ID,
                enabled = true,
                createdAt = 0,
                textPattern = "реклама",
            ),
        )

        val result = gate.resolve(
            packageName = "com.example.spammy",
            channelId = "promo",
            title = "Большая реклама",
            text = "Скидки",
            notificationCategory = null,
            isUnhideableNotification = false,
            isSystemPackage = false,
        )

        assertTrue(result.isBlacklisted)
        assertTrue(result.matchedBlacklistHasTextPattern)
    }

    @Test
    fun `whitelist without textPattern sets matchedWhitelistHasTextPattern false`() = runTest {
        database.appRuleDao().upsert(
            AppRuleEntity(
                kind = RuleKind.WHITELIST,
                packageName = "com.example.app",
                channelId = AppRuleEntity.ALL_CHANNELS_ID,
                priority = Priority.IMPORTANT,
                enabled = true,
                createdAt = 0,
            ),
        )

        val result = gate.resolve(
            packageName = "com.example.app",
            channelId = "promo",
            title = "Title",
            text = "Text",
            notificationCategory = null,
            isUnhideableNotification = false,
            isSystemPackage = false,
        )

        assertEquals(Priority.IMPORTANT, result.rawRulePriority)
        assertFalse(result.matchedWhitelistHasTextPattern)
    }

    @Test
    fun `whitelist with matching textPattern sets matchedWhitelistHasTextPattern true`() = runTest {
        database.appRuleDao().upsert(
            AppRuleEntity(
                kind = RuleKind.WHITELIST,
                packageName = "com.example.app",
                channelId = AppRuleEntity.ALL_CHANNELS_ID,
                priority = Priority.IMPORTANT,
                enabled = true,
                createdAt = 0,
                textPattern = "код",
            ),
        )

        val result = gate.resolve(
            packageName = "com.example.app",
            channelId = "otp",
            title = "Ваш код",
            text = "1234",
            notificationCategory = null,
            isUnhideableNotification = false,
            isSystemPackage = false,
        )

        assertEquals(Priority.IMPORTANT, result.rawRulePriority)
        assertTrue(result.matchedWhitelistHasTextPattern)
    }

    @Test
    fun `contentFreeHints sees unconditional blacklist and ignores text-pattern blacklist`() = runTest {
        database.appRuleDao().upsert(
            AppRuleEntity(
                kind = RuleKind.BLACKLIST,
                packageName = "com.spam",
                channelId = AppRuleEntity.ALL_CHANNELS_ID,
                enabled = true,
                createdAt = 0,
            ),
        )
        database.appRuleDao().upsert(
            AppRuleEntity(
                kind = RuleKind.BLACKLIST,
                packageName = "com.other",
                channelId = AppRuleEntity.ALL_CHANNELS_ID,
                enabled = true,
                createdAt = 0,
                textPattern = "промо",
            ),
        )

        val hints = gate.contentFreeHints("com.spam", "promo", notificationCategory = null)

        assertTrue(hints.hasUnconditionalBlacklist)
        assertFalse(hints.hasTextPatternWhitelistCandidate)
        assertFalse(hints.isEmergencyPackage)
        assertFalse(hints.isCallOrAlarmCategory)
    }

    @Test
    fun `quietModePeekFacts stays null until critical and whitelist caches are warm`() = runTest {
        assertNull(gate.quietModePeekFacts("com.chat", "msgs"))
        database.appRuleDao().upsert(
            AppRuleEntity(
                kind = RuleKind.WHITELIST,
                packageName = "com.chat",
                channelId = AppRuleEntity.ALL_CHANNELS_ID,
                priority = Priority.IMPORTANT,
                enabled = true,
                createdAt = 0,
                textPattern = "код",
            ),
        )
        gate.ensureWhitelistPeekLoaded()
        assertNull(gate.quietModePeekFacts("com.chat", "msgs"))

        gate.contentFreeHints("com.chat", "msgs", notificationCategory = null)
        val facts = gate.quietModePeekFacts("com.chat", "msgs")
        assertEquals(true, facts?.hasTextPatternWhitelistCandidate)
        assertEquals(false, facts?.hasUnconditionalWhitelist)
    }

    @Test
    fun `contentFreeHintsCached matches the suspend hints once every cache is warm`() = runTest {
        assertNull(gate.contentFreeHintsCached("com.spam", "promo", notificationCategory = null))
        database.appRuleDao().upsert(
            AppRuleEntity(
                kind = RuleKind.BLACKLIST,
                packageName = "com.spam",
                channelId = AppRuleEntity.ALL_CHANNELS_ID,
                enabled = true,
                createdAt = 0,
            ),
        )
        gate.ensurePeekRulesLoaded()
        assertNull(gate.contentFreeHintsCached("com.spam", "promo", notificationCategory = null))

        val live = gate.contentFreeHints("com.spam", "promo", notificationCategory = "promo")
        assertEquals(live, gate.contentFreeHintsCached("com.spam", "promo", notificationCategory = "promo"))
        assertTrue(live.hasUnconditionalBlacklist)
        assertFalse(live.isCallOrAlarmCategory)
    }

    @Test
    fun `contentFreeHints flags text-pattern whitelist candidate without matching title`() = runTest {
        database.appRuleDao().upsert(
            AppRuleEntity(
                kind = RuleKind.WHITELIST,
                packageName = "com.chat",
                channelId = AppRuleEntity.ALL_CHANNELS_ID,
                priority = Priority.IMPORTANT,
                enabled = true,
                createdAt = 0,
                textPattern = "код",
            ),
        )

        val hints = gate.contentFreeHints("com.chat", "msgs", notificationCategory = null)

        assertTrue(hints.hasTextPatternWhitelistCandidate)
        assertFalse(hints.hasUnconditionalWhitelist)
    }

    @Test
    fun `SMS package is soft-critical when processing is enabled and hard when disabled`() = runTest {
        database.criticalPackageDao().upsert(
            CriticalPackageEntity("com.google.android.apps.messaging", CriticalAppType.SMS),
        )
        processingStateStore.setSmsProcessingEnabled(true)

        val soft = gate.resolve(
            packageName = "com.google.android.apps.messaging",
            channelId = "bugle_default_channel",
            title = "SUNLIGHT",
            text = "Скидки до 80%",
            notificationCategory = null,
            isUnhideableNotification = false,
            isSystemPackage = false,
        )
        assertTrue(soft.isSmsPackage)
        assertFalse(soft.isCriticalPackage)

        processingStateStore.setSmsProcessingEnabled(false)
        val hard = gate.resolve(
            packageName = "com.google.android.apps.messaging",
            channelId = "bugle_default_channel",
            title = "SUNLIGHT",
            text = "Скидки до 80%",
            notificationCategory = null,
            isUnhideableNotification = false,
            isSystemPackage = false,
        )
        assertTrue(hard.isSmsPackage)
        assertTrue(hard.isCriticalPackage)

        processingStateStore.setSmsProcessingEnabled(true)
    }
}
