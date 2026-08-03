package com.hushbox.app.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Агрегат implicit-поведения пользователя по пакету — задел под Фазу 3 (онлайн-персонализация).
 * `score` = opens / (opens + dismissals), без затухания на этом этапе (Фаза 2 только собирает
 * данные, использование в классификаторе — Фаза 3). Инкрементальная таблица, а не пересчёт по
 * всей истории `notification_events` при каждом обращении — история хранится вся (решение №10),
 * пересчёт по полной истории при каждом чтении не масштабируется.
 */
@Entity(tableName = "app_affinity")
data class AppAffinityEntity(
    @PrimaryKey val packageName: String,
    val opens: Int,
    val dismissals: Int,
    val score: Double,
    val updatedAt: Long,
)
