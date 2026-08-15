package com.hushbox.app.ui

import android.content.Context
import android.content.Intent
import android.provider.Settings

/** Диплинк на системный экран настроек звука уведомлений конкретного приложения/канала —
 * открывается по пункту меню "Отключить звук" на карточке уведомления (см. NotificationCard).
 * Android не даёт стороннему приложению программно заглушить чужой канал (см. обсуждение с
 * пользователем про архитектурные ограничения NotificationListenerService) — можно только
 * подвести пользователя максимально близко к нужному переключателю системными средствами.
 * Прокрутка к конкретному элементу списка ("Звук") на системном экране недоступна через
 * публичный API — ACTION_CHANNEL_NOTIFICATION_SETTINGS открывает экран канала, где переключатель
 * звука обычно виден сразу без скролла. */
object ChannelSoundSettings {

    /** Экран конкретного канала, если channelId известен, иначе общий экран уведомлений приложения. */
    fun buildIntent(packageName: String, channelId: String?): Intent =
        if (channelId != null) {
            Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                .putExtra(Settings.EXTRA_CHANNEL_ID, channelId)
        } else {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
        }

    // На части прошивок системный экран настроек канала может отсутствовать или быть недоступен
    // (см. аналогичную обработку в ManufacturerAutostart.launch) — в этом случае просто ничего
    // не делаем, пункт меню молча не сработает.
    fun launch(context: Context, packageName: String, channelId: String?) {
        val intent = buildIntent(packageName, channelId)
        try {
            context.startActivity(intent)
        } catch (_: SecurityException) {
        } catch (_: android.content.ActivityNotFoundException) {
        }
    }
}
