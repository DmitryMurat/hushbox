package com.hushbox.app.data.local

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.platform.app.InstrumentationRegistry
import com.hushbox.app.notification.NotificationTemplateFingerprint
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Страхует правило из [com.hushbox.app.di.DatabaseModule]: любое изменение схемы обязано
 * сопровождаться Migration в [Migrations.ALL], а не полагаться на destructive fallback. Этот тест
 * проверяет, что реальные Migration-объекты действительно переводят БД в целевую версию с ожидаемой
 * схемой.
 *
 * История версий 3..30 схлопнута (см. класс-докстринг [Migrations]) — тесты на них удалены вместе с
 * самими Migration-объектами, т.к. ни одна установка приложения, кроме устройств разработчика (уже
 * находящихся на version 30+), никогда не существовала. [MIGRATION_30_31] — единственная реальная
 * миграция, оставлена и покрыта тестом ниже.
 *
 * Когда появится следующая миграция (например, 31 -> 32), добавьте здесь тест, который создаёт БД
 * версии 31 через [helper], вставляет строку в старом формате и вызывает
 * `helper.runMigrationsAndValidate(TEST_DB, 32, true, *Migrations.ALL)`, затем проверяет, что данные
 * читаются в новом формате.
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

    @Test
    fun `migration 31 to 32 adds nullable scoreAfter column preserving existing rows`() {
        val dbV31 = helper.createDatabase(TEST_DB, 31)
        dbV31.execSQL(
            """
            INSERT INTO notifications
                (notificationKey, packageName, title, text, postedAt, isRead, score, isSystem, isFavorite, isWhitelisted, isBlacklisted)
            VALUES
                ('key-1', 'com.example.app', 'Заголовок', 'Текст', 1000, 0, 0.42, 0, 0, 0, 0)
            """.trimIndent(),
        )
        dbV31.close()

        val db = helper.runMigrationsAndValidate(TEST_DB, 32, true, *Migrations.ALL)

        val cursor = db.query("SELECT score, scoreAfter FROM notifications WHERE notificationKey = 'key-1'")
        try {
            cursor.moveToFirst()
            org.junit.Assert.assertEquals(0.42, cursor.getDouble(0), 0.0001)
            org.junit.Assert.assertTrue("scoreAfter should be NULL for pre-existing rows", cursor.isNull(1))
        } finally {
            cursor.close()
        }
    }

    @Test
    fun `migration 32 to 33 adds nullable snoozedUntil column preserving existing rows`() {
        val dbV32 = helper.createDatabase(TEST_DB, 32)
        dbV32.execSQL(
            """
            INSERT INTO notifications
                (notificationKey, packageName, title, text, postedAt, isRead, score, scoreAfter, isSystem, isFavorite, isWhitelisted, isBlacklisted)
            VALUES
                ('key-1', 'com.example.app', 'Заголовок', 'Текст', 1000, 0, 0.42, 0.5, 0, 0, 0, 0)
            """.trimIndent(),
        )
        dbV32.close()

        val db = helper.runMigrationsAndValidate(TEST_DB, 33, true, *Migrations.ALL)

        val cursor = db.query("SELECT scoreAfter, snoozedUntil FROM notifications WHERE notificationKey = 'key-1'")
        try {
            cursor.moveToFirst()
            org.junit.Assert.assertEquals(0.5, cursor.getDouble(0), 0.0001)
            org.junit.Assert.assertTrue("snoozedUntil should be NULL for pre-existing rows", cursor.isNull(1))
        } finally {
            cursor.close()
        }
    }

    @Test
    fun `migration 33 to 34 adds nullable attachmentPath column preserving existing rows`() {
        val dbV33 = helper.createDatabase(TEST_DB, 33)
        dbV33.execSQL(
            """
            INSERT INTO notifications
                (notificationKey, packageName, title, text, postedAt, isRead, score, scoreAfter, isSystem, isFavorite, isWhitelisted, isBlacklisted, snoozedUntil)
            VALUES
                ('key-1', 'com.example.app', 'Заголовок', 'Текст', 1000, 0, 0.42, 0.5, 0, 0, 0, 0, NULL)
            """.trimIndent(),
        )
        dbV33.close()

        val db = helper.runMigrationsAndValidate(TEST_DB, 34, true, *Migrations.ALL)

        val cursor = db.query("SELECT snoozedUntil, attachmentPath FROM notifications WHERE notificationKey = 'key-1'")
        try {
            cursor.moveToFirst()
            org.junit.Assert.assertTrue("snoozedUntil should stay NULL for pre-existing rows", cursor.isNull(0))
            org.junit.Assert.assertTrue("attachmentPath should be NULL for pre-existing rows", cursor.isNull(1))
        } finally {
            cursor.close()
        }
    }

    @Test
    fun `migration 34 to 35 adds an isFavorite,postedAt index preserving existing rows`() {
        val dbV34 = helper.createDatabase(TEST_DB, 34)
        dbV34.execSQL(
            """
            INSERT INTO notifications
                (notificationKey, packageName, title, text, postedAt, isRead, score, scoreAfter, isSystem, isFavorite, isWhitelisted, isBlacklisted, snoozedUntil, attachmentPath)
            VALUES
                ('key-1', 'com.example.app', 'Заголовок', 'Текст', 1000, 0, 0.42, 0.5, 0, 1, 0, 0, NULL, NULL)
            """.trimIndent(),
        )
        dbV34.close()

        val db = helper.runMigrationsAndValidate(TEST_DB, 35, true, *Migrations.ALL)

        val indexCursor = db.query(
            "SELECT 1 FROM sqlite_master WHERE type = 'index' AND name = 'index_notifications_isFavorite_postedAt'",
        )
        try {
            org.junit.Assert.assertEquals(1, indexCursor.count)
        } finally {
            indexCursor.close()
        }

        val cursor = db.query("SELECT isFavorite FROM notifications WHERE notificationKey = 'key-1'")
        try {
            cursor.moveToFirst()
            org.junit.Assert.assertEquals(1, cursor.getInt(0))
        } finally {
            cursor.close()
        }
    }

    @Test
    fun `migration 35 to 36 adds a nullable ruleId column and index preserving existing rows`() {
        val dbV35 = helper.createDatabase(TEST_DB, 35)
        dbV35.execSQL(
            """
            INSERT INTO notifications
                (notificationKey, packageName, title, text, postedAt, isRead, score, scoreAfter, isSystem, isFavorite, isWhitelisted, isBlacklisted, snoozedUntil, attachmentPath)
            VALUES
                ('key-1', 'com.example.app', 'Заголовок', 'Текст', 1000, 0, 0.42, 0.5, 0, 0, 0, 0, NULL, NULL)
            """.trimIndent(),
        )
        dbV35.execSQL(
            """
            INSERT INTO notification_events (notificationId, eventType, timestamp) VALUES (1, 'POSTED', 1000)
            """.trimIndent(),
        )
        dbV35.close()

        val db = helper.runMigrationsAndValidate(TEST_DB, 36, true, *Migrations.ALL)

        val indexCursor = db.query(
            "SELECT 1 FROM sqlite_master WHERE type = 'index' AND name = 'index_notification_events_ruleId_timestamp'",
        )
        try {
            org.junit.Assert.assertEquals(1, indexCursor.count)
        } finally {
            indexCursor.close()
        }

        val cursor = db.query("SELECT ruleId FROM notification_events WHERE notificationId = 1")
        try {
            cursor.moveToFirst()
            org.junit.Assert.assertTrue("ruleId should be NULL for pre-existing rows", cursor.isNull(0))
        } finally {
            cursor.close()
        }
    }

    @Test
    fun `migration 36 to 37 adds a non-null queuedForQuietMode column defaulting to false`() {
        val dbV36 = helper.createDatabase(TEST_DB, 36)
        dbV36.execSQL(
            """
            INSERT INTO notifications
                (notificationKey, packageName, title, text, postedAt, isRead, score, scoreAfter, isSystem, isFavorite, isWhitelisted, isBlacklisted, snoozedUntil, attachmentPath)
            VALUES
                ('key-1', 'com.example.app', 'Заголовок', 'Текст', 1000, 0, 0.42, 0.5, 0, 0, 0, 0, NULL, NULL)
            """.trimIndent(),
        )
        dbV36.close()

        val db = helper.runMigrationsAndValidate(TEST_DB, 37, true, *Migrations.ALL)

        val cursor = db.query("SELECT queuedForQuietMode FROM notifications WHERE notificationKey = 'key-1'")
        try {
            cursor.moveToFirst()
            org.junit.Assert.assertEquals(0, cursor.getInt(0))
        } finally {
            cursor.close()
        }
    }

    @Test
    fun `migration 38 to 39 adds template columns and content_affinity without rewriting old features`() {
        val dbV38 = helper.createDatabase(TEST_DB, 38)
        dbV38.execSQL(
            """
            INSERT INTO notifications
                (notificationKey, packageName, title, text, postedAt, isRead, score, scoreAfter, isSystem, isFavorite, isWhitelisted, isBlacklisted, snoozedUntil, attachmentPath, queuedForQuietMode)
            VALUES
                ('key-1', 'ru.ozon.app.android', 'Заказ', 'оплачен', 1000, 0, 0.42, NULL, 0, 0, 0, 0, NULL, NULL, 0)
            """.trimIndent(),
        )
        dbV38.execSQL(
            """
            INSERT INTO notification_features
                (notificationId, appCategory, channelId, channelImportance, hasSensitiveKeyword, hourOfDay, isCallOrAlarmCategory, notificationCategory)
            VALUES
                (1, NULL, 'push', 3, 0, 12, 0, NULL)
            """.trimIndent(),
        )
        dbV38.close()

        val db = helper.runMigrationsAndValidate(TEST_DB, 39, true, *Migrations.ALL)

        val featureCursor = db.query("SELECT templateId, templatePreview, channelId FROM notification_features WHERE notificationId = 1")
        try {
            featureCursor.moveToFirst()
            org.junit.Assert.assertTrue("templateId should be NULL for pre-existing rows", featureCursor.isNull(0))
            org.junit.Assert.assertTrue("templatePreview should be NULL for pre-existing rows", featureCursor.isNull(1))
            org.junit.Assert.assertEquals("push", featureCursor.getString(2))
        } finally {
            featureCursor.close()
        }

        val tableCursor = db.query(
            "SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = 'content_affinity'",
        )
        try {
            org.junit.Assert.assertEquals(1, tableCursor.count)
        } finally {
            tableCursor.close()
        }

        val indexCursor = db.query(
            "SELECT 1 FROM sqlite_master WHERE type = 'index' AND name = 'index_notification_features_channelId_templateId'",
        )
        try {
            org.junit.Assert.assertEquals(1, indexCursor.count)
        } finally {
            indexCursor.close()
        }
    }

    @Test
    fun `migration 39 to 40 backfills classifiedPriority from overrides rather than raw score`() {
        val dbV39 = helper.createDatabase(TEST_DB, 39)
        dbV39.execSQL(
            "INSERT INTO critical_packages (packageName, appType) VALUES ('com.google.android.calendar', 'CALENDAR')",
        )
        dbV39.execSQL(
            "INSERT INTO critical_packages (packageName, appType) VALUES ('com.android.deskclock', 'CLOCK')",
        )
        insertV39Notification(dbV39, key = "system", isSystem = 1, score = 0.1)
        insertV39Notification(dbV39, key = "corrected-low", score = 0.9, correctedPriority = "LOW")
        insertV39Notification(dbV39, key = "keyword", score = 0.1)
        insertV39Notification(dbV39, key = "call-alarm", score = 0.1)
        insertV39Notification(dbV39, key = "calendar", packageName = "com.google.android.calendar", score = 0.1)
        insertV39Notification(dbV39, key = "clock", packageName = "com.android.deskclock", score = 0.1)
        insertV39Notification(dbV39, key = "true-low", score = 0.2)
        insertV39Notification(dbV39, key = "true-important", score = 0.8)
        insertV39Notification(dbV39, key = "null-score", score = null)
        dbV39.execSQL(
            """
            INSERT INTO notification_features
                (notificationId, appCategory, channelId, channelImportance, hasSensitiveKeyword, hourOfDay, isCallOrAlarmCategory, notificationCategory)
            VALUES
                ((SELECT id FROM notifications WHERE notificationKey = 'keyword'), NULL, 'ch', 3, 1, 12, 0, NULL),
                ((SELECT id FROM notifications WHERE notificationKey = 'call-alarm'), NULL, 'ch', 3, 0, 12, 1, 'alarm')
            """.trimIndent(),
        )
        dbV39.close()

        val db = helper.runMigrationsAndValidate(TEST_DB, 40, true, *Migrations.ALL)

        assertClassifiedPriority(db, "system", "SYSTEM")
        assertClassifiedPriority(db, "corrected-low", "LOW")
        assertClassifiedPriority(db, "keyword", "CRITICAL")
        assertClassifiedPriority(db, "call-alarm", "CRITICAL")
        assertClassifiedPriority(db, "calendar", "CRITICAL")
        // CLOCK не критичный оверрайд: без isSystem остаётся оценка по score.
        assertClassifiedPriority(db, "clock", "LOW")
        assertClassifiedPriority(db, "true-low", "LOW")
        assertClassifiedPriority(db, "true-important", "IMPORTANT")
        assertClassifiedPriority(db, "null-score", "IMPORTANT")
    }

    @Test
    fun `migration 40 to 41 seeds additional critical packages without changing schema`() {
        val dbV40 = helper.createDatabase(TEST_DB, 40)
        dbV40.execSQL(
            "INSERT INTO critical_packages (packageName, appType) VALUES ('com.google.android.calendar', 'CALENDAR')",
        )
        dbV40.close()

        val db = helper.runMigrationsAndValidate(TEST_DB, 41, true, *Migrations.ALL)

        val calendarCursor = db.query(
            "SELECT appType FROM critical_packages WHERE packageName = 'com.google.android.calendar'",
        )
        try {
            org.junit.Assert.assertTrue(calendarCursor.moveToFirst())
            org.junit.Assert.assertEquals("CALENDAR", calendarCursor.getString(0))
        } finally {
            calendarCursor.close()
        }

        val seededCursor = db.query(
            "SELECT appType FROM critical_packages WHERE packageName IN " +
                "('ru.rshb.dbo', 'com.oplus.dialer', 'com.android.messaging') ORDER BY packageName",
        )
        try {
            org.junit.Assert.assertEquals(3, seededCursor.count)
            seededCursor.moveToFirst()
            org.junit.Assert.assertEquals("SMS", seededCursor.getString(0))
            seededCursor.moveToNext()
            org.junit.Assert.assertEquals("PHONE", seededCursor.getString(0))
            seededCursor.moveToNext()
            org.junit.Assert.assertEquals("BANKING", seededCursor.getString(0))
        } finally {
            seededCursor.close()
        }
    }

    @Test
    fun `migration 41 to 42 seeds authenticator packages without changing schema`() {
        val dbV41 = helper.createDatabase(TEST_DB, 41)
        dbV41.execSQL(
            "INSERT INTO critical_packages (packageName, appType) VALUES ('com.google.android.calendar', 'CALENDAR')",
        )
        dbV41.close()

        val db = helper.runMigrationsAndValidate(TEST_DB, 42, true, *Migrations.ALL)

        val calendarCursor = db.query(
            "SELECT appType FROM critical_packages WHERE packageName = 'com.google.android.calendar'",
        )
        try {
            org.junit.Assert.assertTrue(calendarCursor.moveToFirst())
            org.junit.Assert.assertEquals("CALENDAR", calendarCursor.getString(0))
        } finally {
            calendarCursor.close()
        }

        val seededCursor = db.query(
            "SELECT appType FROM critical_packages WHERE packageName IN " +
                "('com.google.android.apps.authenticator2', 'com.azure.authenticator', 'ru.yandex.key') " +
                "ORDER BY packageName",
        )
        try {
            org.junit.Assert.assertEquals(3, seededCursor.count)
            seededCursor.moveToFirst()
            org.junit.Assert.assertEquals("AUTH", seededCursor.getString(0))
            seededCursor.moveToNext()
            org.junit.Assert.assertEquals("AUTH", seededCursor.getString(0))
            seededCursor.moveToNext()
            org.junit.Assert.assertEquals("AUTH", seededCursor.getString(0))
        } finally {
            seededCursor.close()
        }
    }

    @Test
    fun `migration 42 to 43 recomputes template fingerprints and clears content affinity`() {
        val dbV42 = helper.createDatabase(TEST_DB, 42)
        dbV42.execSQL(
            """
            INSERT INTO notifications
                (notificationKey, packageName, title, text, postedAt, isRead, correctedPriority, classifiedPriority, score, scoreAfter, isSystem, isFavorite, isWhitelisted, isBlacklisted, snoozedUntil, attachmentPath, queuedForQuietMode)
            VALUES
                ('pickup-1', 'ru.ozon.app.android', 'Товары в пункте выдачи',
                 'Заберите их до воскресенья, 20 сентября, до 22:00. К оплате при получении — 211 ₽.',
                 1000, 0, NULL, 'LOW', 0.2, NULL, 0, 0, 0, 0, NULL, NULL, 0)
            """.trimIndent(),
        )
        dbV42.execSQL(
            """
            INSERT INTO notification_features
                (notificationId, appCategory, channelId, channelImportance, hasSensitiveKeyword, hourOfDay, isCallOrAlarmCategory, notificationCategory, templateId, templatePreview)
            VALUES
                (1, NULL, 'push', 3, 0, 12, 0, NULL, 'old-digits-only', 'товары в пункте выдачи заберите их до воскресенья, # сентября, до #')
            """.trimIndent(),
        )
        dbV42.execSQL(
            """
            INSERT INTO content_affinity
                (packageName, channelId, templateId, preview, opens, dismissals, score, updatedAt)
            VALUES
                ('ru.ozon.app.android', 'push', 'old-digits-only', 'товары в пункте выдачи', 0, 2, 0.1, 1000)
            """.trimIndent(),
        )
        dbV42.close()

        val db = helper.runMigrationsAndValidate(TEST_DB, 43, true, *Migrations.ALL)
        val expected = NotificationTemplateFingerprint.from(
            "Товары в пункте выдачи",
            "Заберите их до воскресенья, 20 сентября, до 22:00. К оплате при получении — 211 ₽.",
        )

        val featureCursor = db.query("SELECT templateId, templatePreview FROM notification_features WHERE notificationId = 1")
        try {
            org.junit.Assert.assertTrue(featureCursor.moveToFirst())
            org.junit.Assert.assertEquals(expected.templateId, featureCursor.getString(0))
            org.junit.Assert.assertEquals(expected.preview, featureCursor.getString(1))
        } finally {
            featureCursor.close()
        }

        val affinityCursor = db.query("SELECT COUNT(*) FROM content_affinity")
        try {
            org.junit.Assert.assertTrue(affinityCursor.moveToFirst())
            org.junit.Assert.assertEquals(0, affinityCursor.getInt(0))
        } finally {
            affinityCursor.close()
        }
    }

    @Test
    fun `migration 43 to 44 recomputes fingerprints so english date words collapse`() {
        val dbV43 = helper.createDatabase(TEST_DB, 43)
        dbV43.execSQL(
            """
            INSERT INTO notifications
                (notificationKey, packageName, title, text, postedAt, isRead, correctedPriority, classifiedPriority, score, scoreAfter, isSystem, isFavorite, isWhitelisted, isBlacklisted, snoozedUntil, attachmentPath, queuedForQuietMode)
            VALUES
                ('pickup-en', 'com.amazon.mShop.android.shopping', 'Your order is ready',
                 'Pick it up by Sunday, September 20, until 10:00 PM.',
                 1000, 0, NULL, 'LOW', 0.2, NULL, 0, 0, 0, 0, NULL, NULL, 0)
            """.trimIndent(),
        )
        dbV43.execSQL(
            """
            INSERT INTO notification_features
                (notificationId, appCategory, channelId, channelImportance, hasSensitiveKeyword, hourOfDay, isCallOrAlarmCategory, notificationCategory, templateId, templatePreview)
            VALUES
                (1, NULL, 'push', 3, 0, 12, 0, NULL, 'old-english-dates', 'your order is ready pick it up by sunday, #, until #')
            """.trimIndent(),
        )
        dbV43.execSQL(
            """
            INSERT INTO content_affinity
                (packageName, channelId, templateId, preview, opens, dismissals, score, updatedAt)
            VALUES
                ('com.amazon.mShop.android.shopping', 'push', 'old-english-dates', 'your order is ready', 0, 2, 0.1, 1000)
            """.trimIndent(),
        )
        dbV43.close()

        val db = helper.runMigrationsAndValidate(TEST_DB, 44, true, *Migrations.ALL)
        val expected = NotificationTemplateFingerprint.from(
            "Your order is ready",
            "Pick it up by Sunday, September 20, until 10:00 PM.",
        )

        val featureCursor = db.query("SELECT templateId, templatePreview FROM notification_features WHERE notificationId = 1")
        try {
            org.junit.Assert.assertTrue(featureCursor.moveToFirst())
            org.junit.Assert.assertEquals(expected.templateId, featureCursor.getString(0))
            org.junit.Assert.assertEquals(expected.preview, featureCursor.getString(1))
        } finally {
            featureCursor.close()
        }

        val affinityCursor = db.query("SELECT COUNT(*) FROM content_affinity")
        try {
            org.junit.Assert.assertTrue(affinityCursor.moveToFirst())
            org.junit.Assert.assertEquals(0, affinityCursor.getInt(0))
        } finally {
            affinityCursor.close()
        }
    }

    @Test
    fun `migration 45 to 46 adds systemRedactedSensitive defaulting existing rows to 0`() {
        val dbV45 = helper.createDatabase(TEST_DB, 45)
        dbV45.execSQL(
            """
            INSERT INTO notifications
                (notificationKey, packageName, title, text, postedAt, isRead, isSystem, isFavorite, isWhitelisted, isBlacklisted, queuedForQuietMode)
            VALUES
                ('key-1', 'com.example.app', 'Title', 'Text', 1000, 0, 0, 0, 0, 0, 0)
            """.trimIndent(),
        )
        dbV45.execSQL(
            """
            INSERT INTO notification_features
                (notificationId, hasSensitiveKeyword, hourOfDay, isCallOrAlarmCategory)
            VALUES
                (1, 0, 12, 0)
            """.trimIndent(),
        )
        dbV45.close()

        val db = helper.runMigrationsAndValidate(TEST_DB, 46, true, *Migrations.ALL)
        val cursor = db.query("SELECT systemRedactedSensitive FROM notification_features WHERE notificationId = 1")
        try {
            org.junit.Assert.assertTrue(cursor.moveToFirst())
            org.junit.Assert.assertEquals(0, cursor.getInt(0))
        } finally {
            cursor.close()
        }
    }

    @Test
    fun `migration 46 to 47 recomputes fingerprints so quoted spans collapse`() {
        val title = "Истекает срок размещения"
        val text = "Завтра объявление «Диван угловой» опубликуется заново автоматически. " +
            "Если предложение неактуально, снимите его с публикации"
        val dbV46 = helper.createDatabase(TEST_DB, 46)
        dbV46.execSQL(
            """
            INSERT INTO notifications
                (notificationKey, packageName, title, text, postedAt, isRead, correctedPriority, classifiedPriority, score, scoreAfter, isSystem, isFavorite, isWhitelisted, isBlacklisted, snoozedUntil, attachmentPath, queuedForQuietMode)
            VALUES
                ('listing-1', 'com.avito.android', ?, ?,
                 1000, 0, NULL, 'LOW', 0.2, NULL, 0, 0, 0, 0, NULL, NULL, 0)
            """.trimIndent(),
            arrayOf(title, text),
        )
        dbV46.execSQL(
            """
            INSERT INTO notification_features
                (notificationId, appCategory, channelId, channelImportance, hasSensitiveKeyword, hourOfDay, isCallOrAlarmCategory, notificationCategory, templateId, templatePreview)
            VALUES
                (1, NULL, 'push', 3, 0, 12, 0, NULL, 'old-with-title', 'истекает срок размещения # объявление «диван угловой»')
            """.trimIndent(),
        )
        dbV46.execSQL(
            """
            INSERT INTO content_affinity
                (packageName, channelId, templateId, preview, opens, dismissals, score, updatedAt)
            VALUES
                ('com.avito.android', 'push', 'old-with-title', 'истекает срок размещения', 0, 2, 0.1, 1000)
            """.trimIndent(),
        )
        dbV46.close()

        val db = helper.runMigrationsAndValidate(TEST_DB, 47, true, *Migrations.ALL)
        val expected = NotificationTemplateFingerprint.from(title, text)

        val featureCursor = db.query("SELECT templateId, templatePreview FROM notification_features WHERE notificationId = 1")
        try {
            org.junit.Assert.assertTrue(featureCursor.moveToFirst())
            org.junit.Assert.assertEquals(expected.templateId, featureCursor.getString(0))
            org.junit.Assert.assertEquals(expected.preview, featureCursor.getString(1))
        } finally {
            featureCursor.close()
        }

        val affinityCursor = db.query("SELECT COUNT(*) FROM content_affinity")
        try {
            org.junit.Assert.assertTrue(affinityCursor.moveToFirst())
            org.junit.Assert.assertEquals(0, affinityCursor.getInt(0))
        } finally {
            affinityCursor.close()
        }
    }

    @Test
    fun `migration 48 to 49 adds ratingSnoozed defaulting existing rows to 0`() {
        val dbV48 = helper.createDatabase(TEST_DB, 48)
        dbV48.execSQL(
            """
            INSERT INTO notifications
                (notificationKey, packageName, title, text, postedAt, isRead, isSystem, isFavorite, isWhitelisted, isBlacklisted, queuedForQuietMode)
            VALUES
                ('key-1', 'com.example.app', 'Title', 'Text', 1000, 0, 0, 0, 0, 0, 0)
            """.trimIndent(),
        )
        dbV48.close()

        val db = helper.runMigrationsAndValidate(TEST_DB, 49, true, *Migrations.ALL)
        val cursor = db.query("SELECT ratingSnoozed FROM notifications WHERE notificationKey = 'key-1'")
        try {
            org.junit.Assert.assertTrue(cursor.moveToFirst())
            org.junit.Assert.assertEquals(0, cursor.getInt(0))
        } finally {
            cursor.close()
        }
    }

    private fun insertV39Notification(
        db: androidx.sqlite.db.SupportSQLiteDatabase,
        key: String,
        packageName: String = "com.example.app",
        isSystem: Int = 0,
        score: Double?,
        correctedPriority: String? = null,
    ) {
        val scoreSql = score?.toString() ?: "NULL"
        val correctedSql = correctedPriority?.let { "'$it'" } ?: "NULL"
        db.execSQL(
            """
            INSERT INTO notifications
                (notificationKey, packageName, title, text, postedAt, isRead, correctedPriority, score, scoreAfter, isSystem, isFavorite, isWhitelisted, isBlacklisted, snoozedUntil, attachmentPath, queuedForQuietMode)
            VALUES
                ('$key', '$packageName', 'Title', 'Text', 1000, 0, $correctedSql, $scoreSql, NULL, $isSystem, 0, 0, 0, NULL, NULL, 0)
            """.trimIndent(),
        )
    }

    private fun assertClassifiedPriority(db: androidx.sqlite.db.SupportSQLiteDatabase, key: String, expected: String) {
        val cursor = db.query("SELECT classifiedPriority FROM notifications WHERE notificationKey = '$key'")
        try {
            org.junit.Assert.assertTrue(cursor.moveToFirst())
            org.junit.Assert.assertEquals(expected, cursor.getString(0))
        } finally {
            cursor.close()
        }
    }

    private companion object {
        const val TEST_DB = "migration-test"
    }
}
