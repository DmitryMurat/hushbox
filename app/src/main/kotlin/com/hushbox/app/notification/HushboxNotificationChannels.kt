package com.hushbox.app.notification

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.core.content.getSystemService
import com.hushbox.app.R

/**
 * Канал для ongoing-уведомления со сводкой в статус-баре (P1). IMPORTANCE_DEFAULT (не LOW),
 * чтобы система охотнее показывала развёрнутый InboxStyle со второй строкой (счётчик
 * непрочитанных скрытых) — при IMPORTANCE_LOW уведомление часто остаётся свёрнутым/уходит
 * в "Тихие", и вторая строка не видна. setOnlyAlertOnce(true) на самом уведомлении не даёт
 * звуку/вибрации срабатывать повторно при каждом обновлении счётчика.
 */
const val STATUS_CHANNEL_ID = "hushbox_status"

fun ensureStatusChannel(context: Context) {
    val channel = NotificationChannel(
        STATUS_CHANNEL_ID,
        context.getString(R.string.channel_status_name, context.getString(R.string.app_name)),
        NotificationManager.IMPORTANCE_DEFAULT,
    ).apply {
        description = context.getString(R.string.channel_status_description)
        setShowBadge(false)
    }
    context.getSystemService<NotificationManager>()?.createNotificationChannel(channel)
}
