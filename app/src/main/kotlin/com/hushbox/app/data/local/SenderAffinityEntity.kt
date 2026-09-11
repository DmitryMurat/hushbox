package com.hushbox.app.data.local

import androidx.room.Entity

/**
 * Агрегат open/dismiss по отправителю SMS внутри пакета+канала — замена channel-affinity
 * при включённой «Обработке SMS». Ключ (packageName, channelId, senderId); [senderId] —
 * нормализованный title ([com.hushbox.app.notification.SmsSenderKey]).
 */
@Entity(tableName = "sender_affinity", primaryKeys = ["packageName", "channelId", "senderId"])
data class SenderAffinityEntity(
    val packageName: String,
    val channelId: String,
    val senderId: String,
    val opens: Double,
    val dismissals: Double,
    val score: Double,
    val updatedAt: Long,
)
