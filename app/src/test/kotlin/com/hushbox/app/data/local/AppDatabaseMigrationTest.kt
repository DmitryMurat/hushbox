package com.hushbox.app.data.local

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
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
    fun `migration 3 to 4 preserves existing rows and adds correctedPriority column`() {
        helper.createDatabase(TEST_DB, 3).apply {
            execSQL(
                "INSERT INTO notifications (id, notificationKey, packageName, title, text, postedAt, isRead) " +
                    "VALUES (1, 'key-1', 'com.example.app', 'Title', 'Text', 1000, 0)",
            )
            close()
        }

        val migrated = helper.runMigrationsAndValidate(TEST_DB, 4, true, *Migrations.ALL)
        val cursor = migrated.query("SELECT correctedPriority FROM notifications WHERE id = 1")
        cursor.use {
            assertTrue(it.moveToFirst())
            assertTrue(it.isNull(0))
        }
    }

    private companion object {
        const val TEST_DB = "migration-test"
    }
}
