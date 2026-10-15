package com.hushbox.app.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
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
                appLanguage = "ru",
                processingEnabled = true,
                autostartEnabled = true,
                backupIntervalHours = 24,
                widgetFontFamily = "serif",
                widgetFontColorArgb = 0xFF000000.toInt(),
                widgetIconColorArgb = 0xFFF9A825.toInt(),
                widgetBackgroundColorArgb = 0xFFFFFFFF.toInt(),
                widgetTransparencyPercent = 40,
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
            contentAffinities = listOf(
                ContentAffinitySnapshot(
                    packageName = "ru.ozon.app.android",
                    channelId = "push",
                    templateId = "tpl-nps",
                    preview = "вам понравился заказ?",
                    opens = 0.0,
                    dismissals = 4.0,
                    score = 0.0,
                    updatedAt = 1700L,
                ),
            ),
            appAffinities = listOf(
                AppAffinitySnapshot(
                    packageName = "com.example.app",
                    channelId = "messages",
                    opens = 12.5,
                    dismissals = 1.0,
                    score = 0.92,
                    updatedAt = 1800L,
                ),
            ),
            senderAffinities = listOf(
                SenderAffinitySnapshot(
                    packageName = "com.google.android.apps.messaging",
                    channelId = "messages",
                    senderId = "bank",
                    opens = 0.0,
                    dismissals = 8.0,
                    score = 0.0,
                    updatedAt = 1900L,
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
    fun `fromJson ignores removed settings fields from an older backup file`() {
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
                "showReadNotifications": true
              }
            }
        """.trimIndent()

        val restored = BackupSnapshotSerializer.fromJson(legacyJson)

        assertEquals(30, restored.settings.retentionDays)
        assertEquals(true, restored.settings.processRuleNotifications)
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
        assertEquals(true, restored.settings.autostartEnabled)
        assertEquals(DEFAULT_BACKUP_INTERVAL_HOURS, restored.settings.backupIntervalHours)
        assertEquals(true, restored.settings.smsProcessingEnabled)
        val widgetDefaults = SettingsSnapshot(
            retentionDays = 30,
            processRuleNotifications = true,
            appLanguage = null,
            processingEnabled = true,
            autostartEnabled = true,
            backupIntervalHours = DEFAULT_BACKUP_INTERVAL_HOURS,
        )
        assertEquals(widgetDefaults.widgetFontFamily, restored.settings.widgetFontFamily)
        assertEquals(widgetDefaults.widgetFontColorArgb, restored.settings.widgetFontColorArgb)
        assertEquals(widgetDefaults.widgetIconColorArgb, restored.settings.widgetIconColorArgb)
        assertEquals(widgetDefaults.widgetBackgroundColorArgb, restored.settings.widgetBackgroundColorArgb)
        assertEquals(widgetDefaults.widgetTransparencyPercent, restored.settings.widgetTransparencyPercent)
        assertEquals(emptyList<FavoriteNotificationSnapshot>(), restored.favorites)
        assertEquals(emptyList<ContentAffinitySnapshot>(), restored.contentAffinities)
        assertEquals(emptyList<AppAffinitySnapshot>(), restored.appAffinities)
        assertEquals(emptyList<SenderAffinitySnapshot>(), restored.senderAffinities)
    }

    @Test
    fun `fromJson defaults smsProcessingEnabled to true when the key is absent`() {
        val legacyJson = """
            {
              "schemaVersion": 1,
              "createdAt": 1000,
              "whitelistRules": [],
              "blacklistRules": [],
              "classifierWeights": null,
              "classifierWeightsPairs": [],
              "settings": {
                "retentionDays": 14,
                "processRuleNotifications": false
              }
            }
        """.trimIndent()

        val restored = BackupSnapshotSerializer.fromJson(legacyJson)

        assertEquals(true, restored.settings.smsProcessingEnabled)
        assertEquals(false, restored.settings.processRuleNotifications)
    }

    @Test
    fun `fromJson rejects a schema version newer than the app understands`() {
        val json = """
            {
              "schemaVersion": ${BackupSnapshot.CURRENT_SCHEMA_VERSION + 1},
              "createdAt": 1000,
              "whitelistRules": [],
              "blacklistRules": [],
              "classifierWeights": null,
              "classifierWeightsPairs": [],
              "settings": {"retentionDays": 30, "processRuleNotifications": true, "showReadNotifications": false}
            }
        """.trimIndent()

        assertThrows(BackupValidationException::class.java) { BackupSnapshotSerializer.fromJson(json) }
    }

    @Test
    fun `fromJson rejects a whitelist rule with an unknown priority value`() {
        val json = """
            {
              "schemaVersion": 1,
              "createdAt": 1000,
              "whitelistRules": [
                {"packageName": "com.example.app", "channelId": "messages", "priority": "NOT_A_PRIORITY", "enabled": true, "createdAt": 1, "textPattern": null}
              ],
              "blacklistRules": [],
              "classifierWeights": null,
              "classifierWeightsPairs": [],
              "settings": {"retentionDays": 30, "processRuleNotifications": true, "showReadNotifications": false}
            }
        """.trimIndent()

        assertThrows(BackupValidationException::class.java) { BackupSnapshotSerializer.fromJson(json) }
    }

    @Test
    fun `fromJson rejects retentionDays out of range`() {
        val json = """
            {
              "schemaVersion": 1,
              "createdAt": 1000,
              "whitelistRules": [],
              "blacklistRules": [],
              "classifierWeights": null,
              "classifierWeightsPairs": [],
              "settings": {"retentionDays": 999999, "processRuleNotifications": true, "showReadNotifications": false}
            }
        """.trimIndent()

        assertThrows(BackupValidationException::class.java) { BackupSnapshotSerializer.fromJson(json) }
    }

    @Test
    fun `fromJson rejects an unknown widget font and transparency outside 0 to 100`() {
        val badFont = """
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
                "widgetFontFamily": "not-a-font"
              }
            }
        """.trimIndent()
        val badTransparency = """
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
                "widgetTransparencyPercent": 140
              }
            }
        """.trimIndent()

        assertThrows(BackupValidationException::class.java) { BackupSnapshotSerializer.fromJson(badFont) }
        assertThrows(BackupValidationException::class.java) { BackupSnapshotSerializer.fromJson(badTransparency) }
    }

    @Test
    fun `fromJson rejects backupIntervalHours out of range`() {
        val json = """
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
                "showReadNotifications": false,
                "backupIntervalHours": 999999
              }
            }
        """.trimIndent()

        assertThrows(BackupValidationException::class.java) { BackupSnapshotSerializer.fromJson(json) }
    }

    @Test
    fun `fromJson rejects a favorite with an unknown correctedPriority value`() {
        val json = """
            {
              "schemaVersion": 1,
              "createdAt": 1000,
              "whitelistRules": [],
              "blacklistRules": [],
              "classifierWeights": null,
              "classifierWeightsPairs": [],
              "settings": {"retentionDays": 30, "processRuleNotifications": true, "showReadNotifications": false},
              "favorites": [
                {
                  "notificationKey": "key-1",
                  "packageName": "com.example.chat",
                  "title": null,
                  "text": null,
                  "postedAt": 1000,
                  "correctedPriority": "NOT_A_PRIORITY",
                  "attachmentBase64": null
                }
              ]
            }
        """.trimIndent()

        assertThrows(BackupValidationException::class.java) { BackupSnapshotSerializer.fromJson(json) }
    }

    @Test
    fun `fromJson rejects a whitelistRules list longer than MAX_LIST_SIZE`() {
        val oversizedRules = (0..BackupSnapshot.MAX_LIST_SIZE).joinToString(",") {
            """{"packageName": "com.example.app", "channelId": "messages", "priority": "IMPORTANT", "enabled": true, "createdAt": 1, "textPattern": null}"""
        }
        val json = """
            {
              "schemaVersion": 1,
              "createdAt": 1000,
              "whitelistRules": [$oversizedRules],
              "blacklistRules": [],
              "classifierWeights": null,
              "classifierWeightsPairs": [],
              "settings": {"retentionDays": 30, "processRuleNotifications": true, "showReadNotifications": false}
            }
        """.trimIndent()

        assertThrows(BackupValidationException::class.java) { BackupSnapshotSerializer.fromJson(json) }
    }
}
