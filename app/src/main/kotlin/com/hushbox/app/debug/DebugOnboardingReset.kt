package com.hushbox.app.debug

import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.edit
import com.hushbox.app.BuildConfig
import com.hushbox.app.notification.ProcessingStateStore

private const val PREFS_NAME = "hushbox_debug"
private const val KEY_LAST_UPDATE_TIME = "last_update_time"

/**
 * ВРЕМЕННЫЙ помощник для отладки онбординга: работает только в debug-сборках. lastUpdateTime
 * пакета меняется при каждой переустановке apk (в т.ч. через Android Studio/Gradle), даже если
 * versionCode не менялся — на этом и определяем "новую установку" в рамках одной разработческой
 * сессии, чтобы после каждой пересборки заново проходить весь флоу онбординга. Вместе с флагом
 * онбординга сбрасывается и processing_enabled — так же, как реальный первый запуск, где
 * пользователь ещё не подтвердил обработку уведомлений; экран онбординга (см.
 * MainActivity.onFinished) сам включает его обратно по завершении флоу.
 *
 * Доступ к уведомлениям (NotificationListenerService) и POST_NOTIFICATIONS этим НЕ отзываются —
 * это принципиально невозможно сделать из кода самого приложения: список разрешённых слушателей
 * (Settings.Secure.ENABLED_NOTIFICATION_LISTENERS) доступен на запись только системе/shell, а не
 * обычному приложению — это осознанная граница безопасности Android, а не недоработка. Toggle
 * компонента сервиса (disable → enable) лишь форсирует rebind, но не убирает пакет из этого
 * списка, поэтому такой трюк не подходит. Единственный способ сбросить оба доступа при отладке —
 * shell-команда с хоста перед/после переустановки:
 *   adb shell cmd notification disallow_listener com.hushbox.app/.notification.HushboxNotificationListenerService
 *   adb shell pm revoke com.hushbox.app android.permission.POST_NOTIFICATIONS
 * Их нужно гонять отдельно от установки apk, руками или скриптом на компьютере разработчика.
 *
 * Удалить перед релизом, когда онбординг обкатан.
 */
fun resetOnboardingOnEachDebugInstall(context: Context, processingStateStore: ProcessingStateStore) {
    if (!BuildConfig.DEBUG) return
    val lastUpdateTime = try {
        context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
    } catch (e: PackageManager.NameNotFoundException) {
        return
    }
    val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    val storedUpdateTime = prefs.getLong(KEY_LAST_UPDATE_TIME, -1L)
    if (storedUpdateTime == lastUpdateTime) return
    processingStateStore.setOnboardingCompleted(false)
    processingStateStore.setEnabled(false)
    prefs.edit { putLong(KEY_LAST_UPDATE_TIME, lastUpdateTime) }
}
