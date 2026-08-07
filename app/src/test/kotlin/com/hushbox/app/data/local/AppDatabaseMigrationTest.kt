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

    private companion object {
        const val TEST_DB = "migration-test"
    }
}
