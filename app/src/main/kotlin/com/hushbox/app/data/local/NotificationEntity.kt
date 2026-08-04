package com.hushbox.app.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.hushbox.app.notification.Priority

@Entity(
    tableName = "notifications",
    indices = [Index(value = ["notificationKey"])],
)
data class NotificationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val notificationKey: String,
    val packageName: String,
    val title: String?,
    val text: String?,
    val postedAt: Long,
    val isRead: Boolean = false,
    /** Ручная коррекция классификации для этого конкретного оповещения, перекрывает классификатор. */
    val correctedPriority: Priority? = null,
)
