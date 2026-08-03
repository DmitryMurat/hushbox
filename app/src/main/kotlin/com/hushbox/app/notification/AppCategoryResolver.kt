package com.hushbox.app.notification

import android.content.Context
import android.content.pm.PackageManager

/**
 * Резолвит `ApplicationInfo.category`, задекларированный разработчиком приложения-источника.
 * `CATEGORY_UNDEFINED` (-1) — частый и ожидаемый случай (многие разработчики его не проставляют),
 * это не ошибка резолва и хранится как есть. `null` возвращается только если приложение уже
 * не установлено (например, удалено между постановкой уведомления и обработкой).
 */
object AppCategoryResolver {
    fun resolve(context: Context, packageName: String): Int? =
        try {
            context.packageManager.getApplicationInfo(packageName, 0).category
        } catch (e: PackageManager.NameNotFoundException) {
            null
        }
}
