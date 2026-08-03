package com.hushbox.app.notification

import android.app.NotificationChannel
import android.os.UserHandle

/**
 * [android.service.notification.NotificationListenerService.getNotificationChannel] существует
 * только как метод самого сервиса (не статический PackageManager API), поэтому извлечение канала
 * оборачивается в интерфейс — сервис передаёт лямбду на себя, а остальной код (экстрактор
 * признаков, тесты) не зависит от системного класса сервиса напрямую.
 */
fun interface NotificationChannelResolver {
    fun resolve(packageName: String, user: UserHandle, channelId: String?): NotificationChannel?
}
