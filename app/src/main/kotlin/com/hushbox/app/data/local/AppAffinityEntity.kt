package com.hushbox.app.data.local

import androidx.room.Entity

/**
 * Агрегат implicit-поведения пользователя по паре пакет+канал — задел под Фазу 3
 * (онлайн-персонализация). Ключ составной (packageName, channelId), а не только packageName:
 * одно и то же приложение может слать и важные уведомления (например, канал "Сообщения"), и
 * шумные (канал "Промо"/рассылки) — агрегируя их в один score, мы бы усредняли поведение
 * пользователя по этим разнородным каналам вместо того, чтобы учиться на них раздельно.
 * `score` = opens / (opens + dismissals), без затухания на этом этапе (Фаза 2 только собирает
 * данные, использование в классификаторе — Фаза 3). Инкрементальная таблица, а не пересчёт по
 * всей истории `notification_events` при каждом обращении — история хранится вся (решение №10),
 * пересчёт по полной истории при каждом чтении не масштабируется.
 */
@Entity(tableName = "app_affinity", primaryKeys = ["packageName", "channelId"])
data class AppAffinityEntity(
    val packageName: String,
    val channelId: String,
    val opens: Int,
    val dismissals: Int,
    val score: Double,
    val updatedAt: Long,
) {
    companion object {
        /** Канал не определён (старый Android без NotificationChannel, либо неизвестен на момент миграции 5->6). */
        const val UNKNOWN_CHANNEL_ID = ""
    }
}
