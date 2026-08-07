package com.hushbox.app.notification

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.core.content.getSystemService
import com.hushbox.app.R

/** Тихий канал для ongoing-уведомления со сводкой в статус-баре (P1) — не должен жужжать при каждом обновлении счётчика. */
const val STATUS_CHANNEL_ID = "hushbox_status"

fun ensureStatusChannel(context: Context) {
    val channel = NotificationChannel(
        STATUS_CHANNEL_ID,
        context.getString(R.string.channel_status_name, context.getString(R.string.app_name)),
        NotificationManager.IMPORTANCE_LOW,
    ).apply {
        description = context.getString(R.string.channel_status_description)
        setShowBadge(false)
    }
    context.getSystemService<NotificationManager>()?.createNotificationChannel(channel)
}
