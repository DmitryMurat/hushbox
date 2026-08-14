package com.hushbox.app.notification

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import java.util.concurrent.ConcurrentHashMap

/**
 * Отличает пакет самой ОС/предустановленного компонента (FLAG_SYSTEM, либо системное приложение,
 * обновлённое через Store — FLAG_UPDATED_SYSTEM_APP) от обычного стороннего приложения. Нужен,
 * чтобы не путать "недискардируемое системное уведомление" (isUnhideable) с "недискардируемым
 * статусом стороннего foreground-сервиса" (VPN, плеер, навигатор) — см. использование в
 * [HushboxNotificationListenerService.onNotificationPosted].
 *
 * Одних только флагов FLAG_SYSTEM/FLAG_UPDATED_SYSTEM_APP недостаточно: на многих устройствах
 * (Google Play Services, OEM-прошивки вроде ColorOS/OxygenOS) под ними ходят не только настоящие
 * компоненты ОС, но и обычные предустановленные приложения — Gmail, Chrome, Google Play, штатная
 * Погода и т.п. Поэтому дополнительно проверяется отсутствие launcher-активности: настоящие
 * компоненты ОС не запускаются с рабочего стола, а у обычных приложений, даже предустановленных
 * в /system, есть иконка и launcher-intent.
 *
 * Результат кэшируется в памяти: набор установленных пакетов меняется редко, а колбэк вызывается
 * на каждое уведомление.
 */
object SystemPackageResolver {
    private val cache = ConcurrentHashMap<String, Boolean>()

    fun isSystemPackage(context: Context, packageName: String): Boolean =
        cache.getOrPut(packageName) {
            try {
                val flags = context.packageManager.getApplicationInfo(packageName, 0).flags
                val hasSystemFlag = (flags and ApplicationInfo.FLAG_SYSTEM) != 0 ||
                    (flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
                hasSystemFlag && !hasLauncherActivity(context, packageName)
            } catch (e: PackageManager.NameNotFoundException) {
                false
            }
        }

    private fun hasLauncherActivity(context: Context, packageName: String): Boolean =
        context.packageManager.getLaunchIntentForPackage(packageName) != null
}
