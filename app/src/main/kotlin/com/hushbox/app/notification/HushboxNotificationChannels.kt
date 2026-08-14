package com.hushbox.app.notification

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.core.content.getSystemService
import com.hushbox.app.R

/**
 * Канал для ongoing-уведомления со сводкой в статус-баре (P1). IMPORTANCE_LOW, чтобы
 * уведомление по умолчанию попадало в раздел "Тихие" шторки, а не всплывало наверх
 * как обычное. setOnlyAlertOnce(true) на самом уведомлении не даёт звуку/вибрации
 * срабатывать повторно при каждом обновлении счётчика.
 */
const val STATUS_CHANNEL_ID = "hushbox_status"

fun ensureStatusChannel(context: Context) {
    val channel = NotificationChannel(
        STATUS_CHANNEL_ID,
        context.getString(R.string.channel_status_name),
        NotificationManager.IMPORTANCE_LOW,
    ).apply {
        description = context.getString(R.string.channel_status_description)
        setShowBadge(false)
    }
    context.getSystemService<NotificationManager>()?.createNotificationChannel(channel)
}
