package com.hushbox.app.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.PrimaryKey

/**
 * 1:1 c [NotificationEntity]. Отдельная таблица, чтобы новые признаки классификатора
 * (Фаза 2-3) добавлялись миграцией только сюда, не трогая основную таблицу уведомлений.
 */
@Entity(
    tableName = "notification_features",
    foreignKeys = [
        ForeignKey(
            entity = NotificationEntity::class,
            parentColumns = ["id"],
            childColumns = ["notificationId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class NotificationFeatureEntity(
    @PrimaryKey val notificationId: Long,
    val appCategory: Int?,
    val channelId: String?,
    val channelImportance: Int?,
    val hasSensitiveKeyword: Boolean,
    val hourOfDay: Int,
)
