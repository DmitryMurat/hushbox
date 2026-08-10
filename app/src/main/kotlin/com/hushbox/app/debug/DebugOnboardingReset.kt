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
 * MainActivity.onFinished) сам включает его обратно по завершении флоу. Реальные системные
 * разрешения (доступ к уведомлениям, POST_NOTIFICATIONS) этим не отзываются — приложение не может
 * само их отозвать, так что шаги онбординга для уже выданных доступов просто сразу покажут
 * состояние "выдано". Удалить перед релизом, когда онбординг обкатан.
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
