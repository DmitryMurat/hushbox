package com.hushbox.app.data.local

import androidx.room.Entity

/**
 * Агрегат implicit-поведения по тройке пакет+канал+шаблон текста. Строка появляется только после
 * второго совпадения того же [templateId] в окне истории (см.
 * [com.hushbox.app.notification.ContentTemplatePolicy]) — уникальные тексты (чат, разовая
 * рассылка) сюда не попадают. Счётчики и decay такие же, как у [AppAffinityEntity].
 */
@Entity(tableName = "content_affinity", primaryKeys = ["packageName", "channelId", "templateId"])
data class ContentAffinityEntity(
    val packageName: String,
    val channelId: String,
    val templateId: String,
    val preview: String,
    val opens: Double,
    val dismissals: Double,
    val score: Double,
    val updatedAt: Long,
)
