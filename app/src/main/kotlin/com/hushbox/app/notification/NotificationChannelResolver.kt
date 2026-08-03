package com.hushbox.app.notification

import android.app.NotificationChannel
import android.os.UserHandle

/**
 * У [android.service.notification.NotificationListenerService] нет метода для точечного
 * получения одного канала по id — есть только `getNotificationChannels(pkg, user)`,
 * возвращающий список, и существует он только как метод самого сервиса (не статический
 * PackageManager API). Поэтому извлечение канала оборачивается в интерфейс — сервис передаёт
 * лямбду на себя (ищущую нужный `channelId` в списке), а остальной код (экстрактор признаков,
 * тесты) не зависит от системного класса сервиса напрямую.
 */
fun interface NotificationChannelResolver {
    fun resolve(packageName: String, user: UserHandle, channelId: String?): NotificationChannel?
}
