package com.hushbox.app.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Явные миграции схемы БД начиная с version = 3. Версии 1 и 2 закрыты
 * fallbackToDestructiveMigrationFrom в [com.hushbox.app.di.DatabaseModule] —
 * для них исторические изменения схемы не задокументированы.
 *
 * При любом изменении сущностей в этой БД (добавление/удаление колонки,
 * новая таблица и т.п.) нужно поднять version в AppDatabase и добавить сюда
 * Migration с SQL, переносящим сохранённые оповещения и связанные данные
 * в новую структуру — не полагаться на fallbackToDestructiveMigration.
 */
object Migrations {
    /** Ручная коррекция классификации для конкретного оповещения (см. [NotificationEntity.correctedPriority]). */
    val MIGRATION_3_4: Migration = object : Migration(3, 4) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE notifications ADD COLUMN correctedPriority TEXT DEFAULT NULL")
        }
    }

    /** Сырой removal-reason (NotificationListenerService.REASON_*) для отображения на экране отладки. */
    val MIGRATION_4_5: Migration = object : Migration(4, 5) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE notification_events ADD COLUMN reasonCode INTEGER DEFAULT NULL")
        }
    }

    /**
     * `app_affinity`: ключ был только `packageName` — одно приложение усредняло в один score
     * все свои уведомления, даже когда часть каналов (например, "Сообщения") важна, а часть
     * ("Промо") — нет. Составной ключ (packageName, channelId) разделяет их. Старые агрегаты
     * переносим под sentinel channelId '' (пустая строка не встречается как реальный
     * NotificationChannel.getId()) — история не теряется, но по конкретным каналам счётчики
     * стартуют заново с нуля, так как ретроактивно неизвестно, к какому каналу относилось каждое
     * прошлое событие.
     */
    val MIGRATION_5_6: Migration = object : Migration(5, 6) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS app_affinity_new (
                    packageName TEXT NOT NULL,
                    channelId TEXT NOT NULL,
                    opens INTEGER NOT NULL,
                    dismissals INTEGER NOT NULL,
                    score REAL NOT NULL,
                    updatedAt INTEGER NOT NULL,
                    PRIMARY KEY(packageName, channelId)
                )
                """.trimIndent(),
            )
            db.execSQL(
                """
                INSERT INTO app_affinity_new (packageName, channelId, opens, dismissals, score, updatedAt)
                SELECT packageName, '', opens, dismissals, score, updatedAt FROM app_affinity
                """.trimIndent(),
            )
            db.execSQL("DROP TABLE app_affinity")
            db.execSQL("ALTER TABLE app_affinity_new RENAME TO app_affinity")
        }
    }

    /** Вес классификатора на момент постановки уведомления (см. [NotificationEntity.score]) — для экрана отладки. */
    val MIGRATION_6_7: Migration = object : Migration(6, 7) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE notifications ADD COLUMN score REAL DEFAULT NULL")
        }
    }

    /** Отмечает уведомления, которые Android не даёт скрыть (см. [NotificationEntity.isSystem]) — идут в отдельную вкладку "Системные". */
    val MIGRATION_7_8: Migration = object : Migration(7, 8) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE notifications ADD COLUMN isSystem INTEGER NOT NULL DEFAULT 0")
        }
    }

    val ALL: Array<Migration> = arrayOf(MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8)
}
