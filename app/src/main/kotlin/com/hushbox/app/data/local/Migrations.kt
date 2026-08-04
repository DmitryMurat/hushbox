package com.hushbox.app.data.local

import androidx.room.migration.Migration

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
    val ALL: Array<Migration> = arrayOf()
}
