package com.hushbox.app.data.repository

import com.hushbox.app.data.local.processingStateStore
import com.hushbox.app.data.local.retentionStore
import com.hushbox.app.data.local.backupSettingsStore
import com.hushbox.app.data.local.resetHushboxSettingsStorage
import com.hushbox.app.data.local.resetHushboxRetentionStorage
import com.hushbox.app.data.local.resetHushboxBackupStorage
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.backup.BackupSettingsStore
import com.hushbox.app.notification.LANGUAGE_EN
import com.hushbox.app.notification.ProcessingStateStore
import com.hushbox.app.notification.RetentionStore
import com.hushbox.app.notification.THEME_DARK
import com.hushbox.app.notification.THEME_SYSTEM
import com.hushbox.app.security.AppLockStore
import com.hushbox.app.security.DEFAULT_LOCK_TIMEOUT_MINUTES
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class FeedbackRepositoryTest {

    private lateinit var processingStateStore: ProcessingStateStore
    private lateinit var retentionStore: RetentionStore
    private lateinit var appLockStore: AppLockStore
    private lateinit var backupSettingsStore: BackupSettingsStore

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        context.resetHushboxSettingsStorage()
        context.resetHushboxRetentionStorage()
        context.resetHushboxBackupStorage()
        context.getSharedPreferences("hushbox_app_lock", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        processingStateStore = context.processingStateStore()
        retentionStore = context.retentionStore()
        appLockStore = AppLockStore(context)
        backupSettingsStore = context.backupSettingsStore()
    }

    @Test
    fun `collectDeviceStats includes every user-facing setting`() = kotlinx.coroutines.test.runTest {
        processingStateStore.setEnabled(false)
        processingStateStore.setProcessRuleNotifications(true)
        processingStateStore.setAutostartEnabled(true)
        processingStateStore.setAppLanguage(LANGUAGE_EN)
        processingStateStore.setAppTheme(THEME_DARK)
        retentionStore.setRetentionDays(90)
        appLockStore.setPin("1234")
        appLockStore.setBiometricEnabled(true)
        appLockStore.setLockTimeoutMinutes(180)
        backupSettingsStore.setIntervalHours(24)

        val stats = collectDeviceStats(
            ApplicationProvider.getApplicationContext(),
            processingStateStore,
            retentionStore,
            appLockStore,
            backupSettingsStore,
        )

        assertEquals(false, stats["processingEnabled"])
        assertEquals(true, stats["processRuleNotifications"])
        assertEquals(true, stats["autostartEnabled"])
        assertEquals(LANGUAGE_EN, stats["appLanguage"])
        assertEquals(THEME_DARK, stats["appTheme"])
        assertEquals(90, stats["retentionDays"])
        assertEquals(true, stats["lockEnabled"])
        assertEquals(true, stats["biometricEnabled"])
        assertEquals(180, stats["lockTimeoutMinutes"])
        assertEquals(24, stats["backupIntervalHours"])
    }

    @Test
    fun `collectDeviceStats reflects default settings when nothing was changed`() {
        val stats = collectDeviceStats(
            ApplicationProvider.getApplicationContext(),
            processingStateStore,
            retentionStore,
            appLockStore,
            backupSettingsStore,
        )

        assertEquals(true, stats["processingEnabled"])
        assertEquals(true, stats["processRuleNotifications"])
        assertEquals(true, stats["smsProcessingEnabled"])
        assertEquals(false, stats["autostartEnabled"])
        assertEquals(THEME_SYSTEM, stats["appTheme"])
        assertEquals(30, stats["retentionDays"])
        assertEquals(false, stats["lockEnabled"])
        assertEquals(false, stats["biometricEnabled"])
        assertEquals(DEFAULT_LOCK_TIMEOUT_MINUTES, stats["lockTimeoutMinutes"])
        assertEquals(12, stats["backupIntervalHours"])
    }

    @Test
    fun `collectDeviceStats never includes a user or device identifier`() {
        val stats = collectDeviceStats(
            ApplicationProvider.getApplicationContext(),
            processingStateStore,
            retentionStore,
            appLockStore,
            backupSettingsStore,
        )

        val forbiddenKeys = setOf("androidId", "deviceId", "advertisingId", "imei", "userId")
        assertEquals(emptySet<String>(), stats.keys intersect forbiddenKeys)
    }
}
