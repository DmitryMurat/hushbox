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

    val ALL: Array<Migration> = arrayOf(MIGRATION_3_4, MIGRATION_4_5)
}
