package com.hushbox.app.data.local

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Страхует правило из [com.hushbox.app.di.DatabaseModule]: начиная с version = 3
 * любое изменение схемы обязано сопровождаться Migration в [Migrations.ALL], а не
 * полагаться на destructive fallback. Этот тест проверяет, что реальные Migration-
 * объекты действительно переводят БД в целевую версию с ожидаемой схемой.
 *
 * Когда появится первая настоящая миграция (например, 3 -> 4), добавьте здесь тест,
 * который создаёт БД версии 3 через [helper], вставляет строку в старом формате и
 * вызывает `helper.runMigrationsAndValidate(TEST_DB, 4, true, *Migrations.ALL)`,
 * затем проверяет, что данные читаются в новом формате.
 */
@RunWith(RobolectricTestRunner::class)
class AppDatabaseMigrationTest {

    @get:Rule
    val helper: MigrationTestHelper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AppDatabase::class.java,
        emptyList(),
        FrameworkSQLiteOpenHelperFactory(),
    )

    @Test
    fun `current schema matches the exported version 3 snapshot`() {
        helper.createDatabase(TEST_DB, 3).close()

        helper.runMigrationsAndValidate(TEST_DB, 3, true, *Migrations.ALL)
    }

    @Test
    fun `migration 9 to 10 creates an empty app_rules table`() {
        helper.createDatabase(TEST_DB, 9).close()

        val db = helper.runMigrationsAndValidate(TEST_DB, 10, true, *Migrations.ALL)

        val cursor = db.query("SELECT COUNT(*) FROM app_rules")
        cursor.moveToFirst()
        try {
            org.junit.Assert.assertEquals(0, cursor.getInt(0))
        } finally {
            cursor.close()
        }
    }

    @Test
    fun `migration 10 to 11 pulls wChannelImportance halfway toward the default, leaves other weights untouched`() {
        val dbV10 = helper.createDatabase(TEST_DB, 10)
        // Смоделированный сильный дрейф от прошлых ручных коррекций под старой единой скоростью обучения.
        dbV10.execSQL(
            """
            INSERT INTO classifier_weights (id, wBias, wChannelImportance, wCategoryPrior, wAffinity, updatedAt)
            VALUES (0, -1.0, -6.0, 1.0, 0.3, 1000)
            """.trimIndent(),
        )
        dbV10.close()

        val db = helper.runMigrationsAndValidate(TEST_DB, 11, true, *Migrations.ALL)

        val cursor = db.query("SELECT wBias, wChannelImportance, wCategoryPrior, wAffinity FROM classifier_weights WHERE id = 0")
        cursor.moveToFirst()
        try {
            org.junit.Assert.assertEquals(-1.0, cursor.getDouble(0), 0.0001)
            // wChannelImportance: -6.0 наполовину к дефолту 2.0 -> (-6.0 + 2.0) / 2 = -2.0
            org.junit.Assert.assertEquals(-2.0, cursor.getDouble(1), 0.0001)
            org.junit.Assert.assertEquals(1.0, cursor.getDouble(2), 0.0001)
            org.junit.Assert.assertEquals(0.3, cursor.getDouble(3), 0.0001)
        } finally {
            cursor.close()
        }
    }

    @Test
    fun `migration 10 to 11 is a no-op when classifier_weights has no row yet`() {
        helper.createDatabase(TEST_DB, 10).close()

        // Не должно упасть на пустой синглтон-таблице (например, у пользователя без единой ручной коррекции).
        helper.runMigrationsAndValidate(TEST_DB, 11, true, *Migrations.ALL)
    }

    @Test
    fun `migration 11 to 12 defaults existing app_rules rows to IMPORTANT priority`() {
        val dbV11 = helper.createDatabase(TEST_DB, 11)
        dbV11.execSQL(
            """
            INSERT INTO app_rules (packageName, channelId, enabled, createdAt)
            VALUES ('com.example.app', 'messages', 1, 1000)
            """.trimIndent(),
        )
        dbV11.close()

        val db = helper.runMigrationsAndValidate(TEST_DB, 12, true, *Migrations.ALL)

        val cursor = db.query("SELECT priority FROM app_rules WHERE packageName = 'com.example.app' AND channelId = 'messages'")
        cursor.moveToFirst()
        try {
            org.junit.Assert.assertEquals("IMPORTANT", cursor.getString(0))
        } finally {
            cursor.close()
        }
    }

    @Test
    fun `migration 11 to 12 folds an IMPORTANT or LOW app_settings row into app_rules on ALL_CHANNELS_ID, then drops app_settings`() {
        val dbV11 = helper.createDatabase(TEST_DB, 11)
        dbV11.execSQL(
            """
            INSERT INTO app_settings (packageName, pinnedPriority, updatedAt) VALUES
                ('com.example.important', 'IMPORTANT', 1000),
                ('com.example.low', 'LOW', 2000)
            """.trimIndent(),
        )
        dbV11.close()

        val db = helper.runMigrationsAndValidate(TEST_DB, 12, true, *Migrations.ALL)

        val cursor = db.query("SELECT packageName, channelId, priority, enabled FROM app_rules ORDER BY packageName")
        try {
            org.junit.Assert.assertEquals(2, cursor.count)
            cursor.moveToFirst()
            org.junit.Assert.assertEquals("com.example.important", cursor.getString(0))
            org.junit.Assert.assertEquals("", cursor.getString(1))
            org.junit.Assert.assertEquals("IMPORTANT", cursor.getString(2))
            org.junit.Assert.assertEquals(1, cursor.getInt(3))
            cursor.moveToNext()
            org.junit.Assert.assertEquals("com.example.low", cursor.getString(0))
            org.junit.Assert.assertEquals("LOW", cursor.getString(2))
        } finally {
            cursor.close()
        }

        // app_settings удалена целиком — запрос к ней должен упасть.
        try {
            db.query("SELECT 1 FROM app_settings").close()
            org.junit.Assert.fail("app_settings should have been dropped")
        } catch (expected: android.database.sqlite.SQLiteException) {
            // ожидаемо: таблицы больше нет
        }
    }

    @Test
    fun `migration 11 to 12 does not overwrite an existing app_rules row with the same key`() {
        val dbV11 = helper.createDatabase(TEST_DB, 11)
        dbV11.execSQL(
            """
            INSERT INTO app_rules (packageName, channelId, enabled, createdAt)
            VALUES ('com.example.app', '', 0, 500)
            """.trimIndent(),
        )
        dbV11.execSQL(
            "INSERT INTO app_settings (packageName, pinnedPriority, updatedAt) VALUES ('com.example.app', 'LOW', 1000)",
        )
        dbV11.close()

        val db = helper.runMigrationsAndValidate(TEST_DB, 12, true, *Migrations.ALL)

        // Явно заведённое allowlist-правило (пусть даже выключенное) не перезаписывается
        // унаследованным пакетным pinned-приоритетом — INSERT OR IGNORE.
        val cursor = db.query("SELECT priority, enabled FROM app_rules WHERE packageName = 'com.example.app' AND channelId = ''")
        cursor.moveToFirst()
        try {
            org.junit.Assert.assertEquals("IMPORTANT", cursor.getString(0))
            org.junit.Assert.assertEquals(0, cursor.getInt(1))
        } finally {
            cursor.close()
        }
    }

    @Test
    fun `migration 5 to 6 moves existing app_affinity rows under the empty-string channelId sentinel`() {
        val dbV5 = helper.createDatabase(TEST_DB, 5)
        dbV5.execSQL(
            """
            INSERT INTO app_affinity (packageName, opens, dismissals, score, updatedAt)
            VALUES ('com.example.app', 3, 1, 0.75, 1000)
            """.trimIndent(),
        )
        dbV5.close()

        val db = helper.runMigrationsAndValidate(TEST_DB, 6, true, *Migrations.ALL)

        val cursor = db.query(
            "SELECT channelId, opens, dismissals, score, updatedAt FROM app_affinity WHERE packageName = 'com.example.app'",
        )
        cursor.moveToFirst()
        try {
            org.junit.Assert.assertEquals("", cursor.getString(0))
            org.junit.Assert.assertEquals(3, cursor.getInt(1))
            org.junit.Assert.assertEquals(1, cursor.getInt(2))
            org.junit.Assert.assertEquals(0.75, cursor.getDouble(3), 0.0001)
            org.junit.Assert.assertEquals(1000L, cursor.getLong(4))
        } finally {
            cursor.close()
        }
    }

    @Test
    fun `migration 12 to 13 preserves existing app_affinity rows with opens and dismissals as REAL`() {
        val dbV12 = helper.createDatabase(TEST_DB, 12)
        dbV12.execSQL(
            """
            INSERT INTO app_affinity (packageName, channelId, opens, dismissals, score, updatedAt)
            VALUES ('com.example.app', 'messages', 3, 1, 0.75, 1000)
            """.trimIndent(),
        )
        dbV12.close()

        val db = helper.runMigrationsAndValidate(TEST_DB, 13, true, *Migrations.ALL)

        val cursor = db.query(
            "SELECT opens, dismissals, score, updatedAt FROM app_affinity WHERE packageName = 'com.example.app' AND channelId = 'messages'",
        )
        cursor.moveToFirst()
        try {
            org.junit.Assert.assertEquals(3.0, cursor.getDouble(0), 0.0001)
            org.junit.Assert.assertEquals(1.0, cursor.getDouble(1), 0.0001)
            org.junit.Assert.assertEquals(0.75, cursor.getDouble(2), 0.0001)
            org.junit.Assert.assertEquals(1000L, cursor.getLong(3))
        } finally {
            cursor.close()
        }
    }

    @Test
    fun `migration 14 to 15 adds postedAt and packageName+postedAt indices without losing data`() {
        val dbV14 = helper.createDatabase(TEST_DB, 14)
        dbV14.execSQL(
            """
            INSERT INTO notifications (notificationKey, packageName, title, text, postedAt, isRead, isSystem)
            VALUES ('key-1', 'com.example.app', 'Title', 'Text', 1000, 0, 0)
            """.trimIndent(),
        )
        dbV14.close()

        val db = helper.runMigrationsAndValidate(TEST_DB, 15, true, *Migrations.ALL)

        val indexNames = mutableListOf<String>()
        val indexCursor = db.query("SELECT name FROM sqlite_master WHERE type = 'index' AND tbl_name = 'notifications'")
        try {
            while (indexCursor.moveToNext()) {
                indexNames.add(indexCursor.getString(0))
            }
        } finally {
            indexCursor.close()
        }
        org.junit.Assert.assertTrue(indexNames.contains("index_notifications_postedAt"))
        org.junit.Assert.assertTrue(indexNames.contains("index_notifications_packageName_postedAt"))

        val cursor = db.query("SELECT packageName, title, text FROM notifications WHERE notificationKey = 'key-1'")
        cursor.moveToFirst()
        try {
            org.junit.Assert.assertEquals("com.example.app", cursor.getString(0))
            org.junit.Assert.assertEquals("Title", cursor.getString(1))
            org.junit.Assert.assertEquals("Text", cursor.getString(2))
        } finally {
            cursor.close()
        }
    }

    @Test
    fun `migration 15 to 16 adds isFavorite defaulting to false without losing data`() {
        val dbV15 = helper.createDatabase(TEST_DB, 15)
        dbV15.execSQL(
            """
            INSERT INTO notifications (notificationKey, packageName, title, text, postedAt, isRead, isSystem)
            VALUES ('key-1', 'com.example.app', 'Title', 'Text', 1000, 0, 0)
            """.trimIndent(),
        )
        dbV15.close()

        val db = helper.runMigrationsAndValidate(TEST_DB, 16, true, *Migrations.ALL)

        val cursor = db.query("SELECT isFavorite FROM notifications WHERE notificationKey = 'key-1'")
        cursor.moveToFirst()
        try {
            org.junit.Assert.assertEquals(0, cursor.getInt(0))
        } finally {
            cursor.close()
        }
    }

    @Test
    fun `migration 16 to 17 seeds BANKING packages into critical_packages`() {
        helper.createDatabase(TEST_DB, 16).close()

        val db = helper.runMigrationsAndValidate(TEST_DB, 17, true, *Migrations.ALL)

        val cursor = db.query(
            "SELECT appType FROM critical_packages WHERE packageName = 'ru.alfabank.mobile.android'",
        )
        cursor.moveToFirst()
        try {
            org.junit.Assert.assertEquals("BANKING", cursor.getString(0))
        } finally {
            cursor.close()
        }
    }

    @Test
    fun `migration 17 to 18 extends BANKING packages`() {
        helper.createDatabase(TEST_DB, 17).close()

        val db = helper.runMigrationsAndValidate(TEST_DB, 18, true, *Migrations.ALL)

        val cursor = db.query(
            "SELECT appType FROM critical_packages WHERE packageName = 'ru.ozon.fintech.finance'",
        )
        cursor.moveToFirst()
        try {
            org.junit.Assert.assertEquals("BANKING", cursor.getString(0))
        } finally {
            cursor.close()
        }
    }

    @Test
    fun `migration 18 to 19 adds Sovcombank Halva package`() {
        helper.createDatabase(TEST_DB, 18).close()

        val db = helper.runMigrationsAndValidate(TEST_DB, 19, true, *Migrations.ALL)

        val cursor = db.query(
            "SELECT appType FROM critical_packages WHERE packageName = 'ru.sovcomcard.halva.v1'",
        )
        cursor.moveToFirst()
        try {
            org.junit.Assert.assertEquals("BANKING", cursor.getString(0))
        } finally {
            cursor.close()
        }
    }

    @Test
    fun `migration 19 to 20 adds isCallOrAlarmCategory defaulting to false without losing data`() {
        val dbV19 = helper.createDatabase(TEST_DB, 19)
        dbV19.execSQL(
            """
            INSERT INTO notifications (notificationKey, packageName, title, text, postedAt, isRead, isSystem, isFavorite)
            VALUES ('key-1', 'com.example.app', 'Title', 'Text', 1000, 0, 0, 0)
            """.trimIndent(),
        )
        dbV19.execSQL(
            """
            INSERT INTO notification_features (notificationId, hasSensitiveKeyword, hourOfDay)
            VALUES (1, 0, 12)
            """.trimIndent(),
        )
        dbV19.close()

        val db = helper.runMigrationsAndValidate(TEST_DB, 20, true, *Migrations.ALL)

        val cursor = db.query("SELECT isCallOrAlarmCategory FROM notification_features WHERE notificationId = 1")
        cursor.moveToFirst()
        try {
            org.junit.Assert.assertEquals(0, cursor.getInt(0))
        } finally {
            cursor.close()
        }
    }

    @Test
    fun `migration 20 to 21 adds notificationCategory defaulting to null without losing data`() {
        val dbV20 = helper.createDatabase(TEST_DB, 20)
        dbV20.execSQL(
            """
            INSERT INTO notifications (notificationKey, packageName, title, text, postedAt, isRead, isSystem, isFavorite)
            VALUES ('key-1', 'com.example.app', 'Title', 'Text', 1000, 0, 0, 0)
            """.trimIndent(),
        )
        dbV20.execSQL(
            """
            INSERT INTO notification_features (notificationId, hasSensitiveKeyword, hourOfDay, isCallOrAlarmCategory)
            VALUES (1, 0, 12, 0)
            """.trimIndent(),
        )
        dbV20.close()

        val db = helper.runMigrationsAndValidate(TEST_DB, 21, true, *Migrations.ALL)

        val cursor = db.query("SELECT notificationCategory FROM notification_features WHERE notificationId = 1")
        cursor.moveToFirst()
        try {
            org.junit.Assert.assertTrue(cursor.isNull(0))
        } finally {
            cursor.close()
        }
    }

    @Test
    fun `migration 22 to 23 seeds EMERGENCY packages into critical_packages`() {
        helper.createDatabase(TEST_DB, 22).close()

        val db = helper.runMigrationsAndValidate(TEST_DB, 23, true, *Migrations.ALL)

        val cursor = db.query(
            "SELECT appType FROM critical_packages WHERE packageName = 'com.android.cellbroadcastreceiver'",
        )
        cursor.moveToFirst()
        try {
            org.junit.Assert.assertEquals("EMERGENCY", cursor.getString(0))
        } finally {
            cursor.close()
        }
    }

    @Test
    fun `migration 24 to 25 creates an empty classifier_weights_pair table`() {
        helper.createDatabase(TEST_DB, 24).close()

        val db = helper.runMigrationsAndValidate(TEST_DB, 25, true, *Migrations.ALL)

        val cursor = db.query("SELECT COUNT(*) FROM classifier_weights_pair")
        cursor.moveToFirst()
        try {
            org.junit.Assert.assertEquals(0, cursor.getInt(0))
        } finally {
            cursor.close()
        }
    }

    @Test
    fun `migration 25 to 26 creates an empty app_blacklist_rules table and adds isBlacklisted defaulting to false`() {
        val dbV25 = helper.createDatabase(TEST_DB, 25)
        dbV25.execSQL(
            """
            INSERT INTO notifications (notificationKey, packageName, title, text, postedAt, isRead, isSystem, isFavorite, isWhitelisted)
            VALUES ('key-1', 'com.example.app', 'Title', 'Text', 1000, 0, 0, 0, 0)
            """.trimIndent(),
        )
        dbV25.close()

        val db = helper.runMigrationsAndValidate(TEST_DB, 26, true, *Migrations.ALL)

        val ruleCursor = db.query("SELECT COUNT(*) FROM app_blacklist_rules")
        ruleCursor.moveToFirst()
        try {
            org.junit.Assert.assertEquals(0, ruleCursor.getInt(0))
        } finally {
            ruleCursor.close()
        }

        val notificationCursor = db.query("SELECT isBlacklisted FROM notifications WHERE notificationKey = 'key-1'")
        notificationCursor.moveToFirst()
        try {
            org.junit.Assert.assertEquals(0, notificationCursor.getInt(0))
        } finally {
            notificationCursor.close()
        }
    }

    @Test
    fun `migration 26 to 27 adds textPattern defaulting to null on app_rules and app_blacklist_rules without losing data`() {
        val dbV26 = helper.createDatabase(TEST_DB, 26)
        dbV26.execSQL(
            """
            INSERT INTO app_rules (packageName, channelId, priority, enabled, createdAt)
            VALUES ('com.example.app', 'messages', 'IMPORTANT', 1, 1000)
            """.trimIndent(),
        )
        dbV26.execSQL(
            """
            INSERT INTO app_blacklist_rules (packageName, channelId, enabled, createdAt)
            VALUES ('com.example.spam', '', 1, 2000)
            """.trimIndent(),
        )
        dbV26.close()

        val db = helper.runMigrationsAndValidate(TEST_DB, 27, true, *Migrations.ALL)

        val ruleCursor = db.query(
            "SELECT textPattern FROM app_rules WHERE packageName = 'com.example.app' AND channelId = 'messages'",
        )
        ruleCursor.moveToFirst()
        try {
            org.junit.Assert.assertTrue(ruleCursor.isNull(0))
        } finally {
            ruleCursor.close()
        }

        val blacklistCursor = db.query(
            "SELECT textPattern FROM app_blacklist_rules WHERE packageName = 'com.example.spam' AND channelId = ''",
        )
        blacklistCursor.moveToFirst()
        try {
            org.junit.Assert.assertTrue(blacklistCursor.isNull(0))
        } finally {
            blacklistCursor.close()
        }
    }

    @Test
    fun `migration 27 to 28 renames app_rules to app_whitelist_rules without losing data`() {
        val dbV27 = helper.createDatabase(TEST_DB, 27)
        dbV27.execSQL(
            """
            INSERT INTO app_rules (packageName, channelId, priority, enabled, createdAt, textPattern)
            VALUES ('com.example.app', 'messages', 'IMPORTANT', 1, 1000, NULL)
            """.trimIndent(),
        )
        dbV27.close()

        val db = helper.runMigrationsAndValidate(TEST_DB, 28, true, *Migrations.ALL)

        val cursor = db.query(
            "SELECT priority, enabled FROM app_whitelist_rules WHERE packageName = 'com.example.app' AND channelId = 'messages'",
        )
        cursor.moveToFirst()
        try {
            org.junit.Assert.assertEquals("IMPORTANT", cursor.getString(0))
            org.junit.Assert.assertEquals(1, cursor.getInt(1))
        } finally {
            cursor.close()
        }

        try {
            db.query("SELECT 1 FROM app_rules").close()
            org.junit.Assert.fail("app_rules should have been renamed away")
        } catch (expected: android.database.sqlite.SQLiteException) {
            // ожидаемо: старое имя таблицы больше не существует
        }
    }

    @Test
    fun `migration 28 to 29 replaces the notificationId index with a composite notificationId+reasonCode+timestamp index`() {
        val dbV28 = helper.createDatabase(TEST_DB, 28)
        dbV28.execSQL(
            """
            INSERT INTO notifications (notificationKey, packageName, title, text, postedAt, isRead, isSystem, isFavorite, isWhitelisted, isBlacklisted)
            VALUES ('key-1', 'com.example.app', 'Title', 'Text', 1000, 0, 0, 0, 0, 0)
            """.trimIndent(),
        )
        dbV28.execSQL(
            """
            INSERT INTO notification_events (notificationId, eventType, timestamp, reasonCode)
            VALUES (1, 'POSTED', 1000, NULL), (1, 'DISMISSED', 2000, 4)
            """.trimIndent(),
        )
        dbV28.close()

        val db = helper.runMigrationsAndValidate(TEST_DB, 29, true, *Migrations.ALL)

        val indexNames = mutableListOf<String>()
        val indexCursor = db.query("SELECT name FROM sqlite_master WHERE type = 'index' AND tbl_name = 'notification_events'")
        try {
            while (indexCursor.moveToNext()) {
                indexNames.add(indexCursor.getString(0))
            }
        } finally {
            indexCursor.close()
        }
        org.junit.Assert.assertFalse(indexNames.contains("index_notification_events_notificationId"))
        org.junit.Assert.assertTrue(
            indexNames.contains("index_notification_events_notificationId_reasonCode_timestamp"),
        )

        val cursor = db.query("SELECT eventType, reasonCode FROM notification_events WHERE notificationId = 1 ORDER BY timestamp")
        try {
            org.junit.Assert.assertEquals(2, cursor.count)
            cursor.moveToFirst()
            org.junit.Assert.assertEquals("POSTED", cursor.getString(0))
            org.junit.Assert.assertTrue(cursor.isNull(1))
            cursor.moveToNext()
            org.junit.Assert.assertEquals("DISMISSED", cursor.getString(0))
            org.junit.Assert.assertEquals(4, cursor.getInt(1))
        } finally {
            cursor.close()
        }
    }

    @Test
    fun `migration 29 to 30 lets two rules share packageName plus channelId with different textPattern`() {
        val dbV29 = helper.createDatabase(TEST_DB, 29)
        dbV29.execSQL(
            """
            INSERT INTO app_whitelist_rules (packageName, channelId, priority, enabled, createdAt, textPattern) VALUES
                ('com.example.app', 'messages', 'IMPORTANT', 1, 1000, NULL),
                ('com.example.app', 'promo', 'LOW', 0, 2000, NULL)
            """.trimIndent(),
        )
        dbV29.execSQL(
            """
            INSERT INTO app_blacklist_rules (packageName, channelId, enabled, createdAt, textPattern)
            VALUES ('com.example.spam', '', 1, 3000, 'промо')
            """.trimIndent(),
        )
        dbV29.close()

        val db = helper.runMigrationsAndValidate(TEST_DB, 30, true, *Migrations.ALL)

        // Составной ключ (packageName, channelId) больше не PK — старые строки переносятся как есть.
        val whitelistCursor = db.query("SELECT priority, enabled, createdAt FROM app_whitelist_rules ORDER BY createdAt")
        try {
            org.junit.Assert.assertEquals(2, whitelistCursor.count)
            whitelistCursor.moveToFirst()
            org.junit.Assert.assertEquals("IMPORTANT", whitelistCursor.getString(0))
            org.junit.Assert.assertEquals(1, whitelistCursor.getInt(1))
            whitelistCursor.moveToNext()
            org.junit.Assert.assertEquals("LOW", whitelistCursor.getString(0))
            org.junit.Assert.assertEquals(0, whitelistCursor.getInt(1))
        } finally {
            whitelistCursor.close()
        }

        val blacklistCursor = db.query("SELECT textPattern FROM app_blacklist_rules WHERE packageName = 'com.example.spam'")
        blacklistCursor.moveToFirst()
        try {
            org.junit.Assert.assertEquals("промо", blacklistCursor.getString(0))
        } finally {
            blacklistCursor.close()
        }

        // Новая пара с тем же packageName+channelId, но другим textPattern больше не конфликтует
        // с уже перенесённой строкой — именно это раньше запрещал составной PRIMARY KEY.
        db.execSQL(
            """
            INSERT INTO app_whitelist_rules (packageName, channelId, priority, enabled, createdAt, textPattern)
            VALUES ('com.example.app', 'messages', 'IMPORTANT', 1, 4000, 'код')
            """.trimIndent(),
        )
        val countCursor = db.query(
            "SELECT COUNT(*) FROM app_whitelist_rules WHERE packageName = 'com.example.app' AND channelId = 'messages'",
        )
        countCursor.moveToFirst()
        try {
            org.junit.Assert.assertEquals(2, countCursor.getInt(0))
        } finally {
            countCursor.close()
        }
    }

    @Test
    fun `migration 30 to 31 merges app_whitelist_rules and app_blacklist_rules into app_rules with a kind discriminator`() {
        val dbV30 = helper.createDatabase(TEST_DB, 30)
        dbV30.execSQL(
            """
            INSERT INTO app_whitelist_rules (packageName, channelId, priority, enabled, createdAt, textPattern) VALUES
                ('com.example.app', 'messages', 'IMPORTANT', 1, 1000, NULL),
                ('com.example.app', 'promo', 'LOW', 0, 2000, NULL)
            """.trimIndent(),
        )
        dbV30.execSQL(
            """
            INSERT INTO app_blacklist_rules (packageName, channelId, enabled, createdAt, textPattern)
            VALUES ('com.example.spam', '', 1, 3000, 'промо')
            """.trimIndent(),
        )
        dbV30.close()

        val db = helper.runMigrationsAndValidate(TEST_DB, 31, true, *Migrations.ALL)

        val whitelistCursor = db.query(
            "SELECT priority, enabled, createdAt FROM app_rules WHERE kind = 'WHITELIST' ORDER BY createdAt",
        )
        try {
            org.junit.Assert.assertEquals(2, whitelistCursor.count)
            whitelistCursor.moveToFirst()
            org.junit.Assert.assertEquals("IMPORTANT", whitelistCursor.getString(0))
            org.junit.Assert.assertEquals(1, whitelistCursor.getInt(1))
            whitelistCursor.moveToNext()
            org.junit.Assert.assertEquals("LOW", whitelistCursor.getString(0))
            org.junit.Assert.assertEquals(0, whitelistCursor.getInt(1))
        } finally {
            whitelistCursor.close()
        }

        // BLACKLIST-строка получает 'IMPORTANT' как незначащий заполнитель — у старой
        // app_blacklist_rules такого столбца не было вовсе, а поле для BLACKLIST не используется.
        val blacklistCursor = db.query(
            "SELECT priority, enabled, textPattern FROM app_rules WHERE kind = 'BLACKLIST' AND packageName = 'com.example.spam'",
        )
        blacklistCursor.moveToFirst()
        try {
            org.junit.Assert.assertEquals("IMPORTANT", blacklistCursor.getString(0))
            org.junit.Assert.assertEquals(1, blacklistCursor.getInt(1))
            org.junit.Assert.assertEquals("промо", blacklistCursor.getString(2))
        } finally {
            blacklistCursor.close()
        }

        val countCursor = db.query("SELECT COUNT(*) FROM app_rules")
        countCursor.moveToFirst()
        try {
            org.junit.Assert.assertEquals(3, countCursor.getInt(0))
        } finally {
            countCursor.close()
        }

        // Старые раздельные таблицы удалены — обращение к ним должно упасть.
        try {
            db.query("SELECT 1 FROM app_whitelist_rules").close()
            org.junit.Assert.fail("app_whitelist_rules should have been dropped")
        } catch (expected: android.database.sqlite.SQLiteException) {
            // ожидаемо: таблицы больше нет
        }
        try {
            db.query("SELECT 1 FROM app_blacklist_rules").close()
            org.junit.Assert.fail("app_blacklist_rules should have been dropped")
        } catch (expected: android.database.sqlite.SQLiteException) {
            // ожидаемо: таблицы больше нет
        }
    }

    private companion object {
        const val TEST_DB = "migration-test"
    }
}
