package com.hushbox.app.permission

import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.core.content.getSystemService
import androidx.core.net.toUri

/**
 * "Будильники и напоминания" (`SCHEDULE_EXACT_ALARM`) — общая для всего приложения проверка/запрос
 * этого разрешения, не завязанная на конкретную фичу (первый потребитель — отложенные уведомления,
 * см. [com.hushbox.app.notification.SnoozeAlarmScheduler], но нужен любой функции, которой важен
 * `AlarmManager.setExactAndAllowWhileIdle` день-в-день/минута-в-минуту).
 *
 * На Android 13+ (API 33+) это привилегия, которую пользователь включает вручную в системных
 * настройках — обычный runtime-диалог (`ActivityResultContracts.RequestPermission`) для неё не
 * работает, единственный путь — deep-link на экран настроек (см. [settingsIntent]).
 */
object ExactAlarmPermission {

    fun isGranted(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            context.getSystemService<AlarmManager>()?.canScheduleExactAlarms() == true

    /** Экран "Будильники и напоминания" для конкретного приложения — открывается, а не
     *  общесистемный список, чтобы пользователю не пришлось искать hushbox в нём вручную.
     *  ACTION_REQUEST_SCHEDULE_EXACT_ALARM появился в API 31 — вызывающая сторона показывает
     *  диалог с этим интентом только когда [isGranted] вернул false, а на API < 31 (S)
     *  [isGranted] всегда true, так что до сюда дело не доходит. */
    @Suppress("InlinedApi")
    fun settingsIntent(context: Context): Intent =
        Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, "package:${context.packageName}".toUri())
}
