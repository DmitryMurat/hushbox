package com.hushbox.app.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.robolectric.RobolectricTestRunner
import org.junit.runner.RunWith

@RunWith(RobolectricTestRunner::class)
class BackupSnapshotSerializerTest {

    @Test
    fun `round trip preserves every field including nested lists`() {
        val snapshot = BackupSnapshot(
            schemaVersion = BackupSnapshot.CURRENT_SCHEMA_VERSION,
            createdAt = 1000L,
            whitelistRules = listOf(
                WhitelistRuleSnapshot(
                    packageName = "com.example.app",
                    channelId = "messages",
                    priority = "IMPORTANT",
                    enabled = true,
                    createdAt = 500L,
                    textPattern = "urgent",
                ),
                WhitelistRuleSnapshot(
                    packageName = "com.example.other",
                    channelId = "",
                    priority = "LOW",
                    enabled = false,
                    createdAt = 600L,
                    textPattern = null,
                ),
            ),
            blacklistRules = listOf(
                BlacklistRuleSnapshot(
                    packageName = "com.example.spam",
                    channelId = "promo",
                    enabled = true,
                    createdAt = 700L,
                    textPattern = null,
                ),
            ),
            classifierWeights = WeightsSnapshot(
                wBias = -1.0,
                wChannelImportance = 2.0,
                wCategoryPrior = 1.0,
                wAffinity = 0.3,
                updatedAt = 800L,
            ),
            classifierWeightsPairs = listOf(
                WeightsPairSnapshot(
                    packageName = "com.example.app",
                    channelId = "messages",
                    wBias = -0.5,
                    wChannelImportance = 1.8,
                    wCategoryPrior = 0.9,
                    wAffinity = 0.1,
                    updateCount = 3,
                    updatedAt = 900L,
                ),
            ),
            settings = SettingsSnapshot(
                retentionDays = 30,
                processRuleNotifications = true,
                showReadNotifications = false,
                appLanguage = "ru",
                processingEnabled = true,
                autostartEnabled = true,
                backupIntervalHours = 24,
            ),
            favorites = listOf(
                FavoriteNotificationSnapshot(
                    notificationKey = "key-1",
                    packageName = "com.example.chat",
                    title = "Alice",
                    text = "Привет",
                    postedAt = 1500L,
                    correctedPriority = "IMPORTANT",
                    attachmentBase64 = "AQIDBAU=",
                ),
                FavoriteNotificationSnapshot(
                    notificationKey = "key-2",
                    packageName = "com.example.chat",
                    title = null,
                    text = null,
                    postedAt = 1600L,
                    correctedPriority = null,
                    attachmentBase64 = null,
                ),
            ),
        )

        val restored = BackupSnapshotSerializer.fromJson(BackupSnapshotSerializer.toJson(snapshot))

        assertEquals(snapshot, restored)
    }

    @Test
    fun `round trip preserves null classifierWeights and empty lists`() {
        val snapshot = BackupSnapshot(
            schemaVersion = BackupSnapshot.CURRENT_SCHEMA_VERSION,
            createdAt = 1000L,
            whitelistRules = emptyList(),
            blacklistRules = emptyList(),
            classifierWeights = null,
            classifierWeightsPairs = emptyList(),
            settings = SettingsSnapshot(
                retentionDays = 7,
                processRuleNotifications = false,
                showReadNotifications = true,
                appLanguage = null,
                processingEnabled = false,
                autostartEnabled = false,
                backupIntervalHours = BACKUP_INTERVAL_MANUAL,
            ),
            favorites = emptyList(),
        )

        val restored = BackupSnapshotSerializer.fromJson(BackupSnapshotSerializer.toJson(snapshot))

        assertEquals(snapshot, restored)
        assertNull(restored.classifierWeights)
        assertNull(restored.settings.appLanguage)
    }

    @Test
    fun `fromJson fills in defaults for settings fields missing from an older backup file`() {
        val legacyJson = """
            {
              "schemaVersion": 1,
              "createdAt": 1000,
              "whitelistRules": [],
              "blacklistRules": [],
              "classifierWeights": null,
              "classifierWeightsPairs": [],
              "settings": {
                "retentionDays": 30,
                "processRuleNotifications": true,
                "showReadNotifications": false
              }
            }
        """.trimIndent()

        val restored = BackupSnapshotSerializer.fromJson(legacyJson)

        assertEquals(30, restored.settings.retentionDays)
        assertNull(restored.settings.appLanguage)
        assertEquals(true, restored.settings.processingEnabled)
        assertEquals(false, restored.settings.autostartEnabled)
        assertEquals(DEFAULT_BACKUP_INTERVAL_HOURS, restored.settings.backupIntervalHours)
        assertEquals(emptyList<FavoriteNotificationSnapshot>(), restored.favorites)
    }
}
