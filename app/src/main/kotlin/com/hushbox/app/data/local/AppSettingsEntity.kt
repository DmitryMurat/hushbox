package com.hushbox.app.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.hushbox.app.notification.Priority

/**
 * Ручной оверрайд приоритета по пакету. Только фильтрует вывод классификатора (вариант A) —
 * не влияет на affinity/веса, обучение SGD продолжает идти как обычно на реальных open/dismiss.
 */
@Entity(tableName = "app_settings")
data class AppSettingsEntity(
    @PrimaryKey val packageName: String,
    val pinnedPriority: Priority,
    val updatedAt: Long,
)
