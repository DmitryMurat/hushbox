package com.hushbox.app.notification

import android.content.Context
import android.content.pm.PackageManager
import java.util.concurrent.ConcurrentHashMap

/**
 * Резолвит `ApplicationInfo.category`, задекларированный разработчиком приложения-источника.
 * `CATEGORY_UNDEFINED` (-1) — частый и ожидаемый случай (многие разработчики его не проставляют),
 * это не ошибка резолва и хранится как есть. `null` возвращается только если приложение уже
 * не установлено (например, удалено между постановкой уведомления и обработкой).
 *
 * Результат кэшируется в памяти по packageName (аналогично [com.hushbox.app.ui.AppIconCache]):
 * `resolve` вызывается на каждое входящее уведомление в сервисе и на каждый элемент списка
 * в UI, а `PackageManager.getApplicationInfo` — относительно дорогой binder-вызов, при этом
 * категория пакета за время жизни процесса практически не меняется.
 */
object AppCategoryResolver {
    // ConcurrentHashMap не допускает null-значений, а "не установлено" — валидный кэшируемый
    // результат, поэтому для него используется сентинел вместо самой Map<String, Int?>.
    private const val NOT_INSTALLED = Int.MIN_VALUE
    private val cache = ConcurrentHashMap<String, Int>()

    fun resolve(context: Context, packageName: String): Int? {
        cache[packageName]?.let { return if (it == NOT_INSTALLED) null else it }
        val category = try {
            context.packageManager.getApplicationInfo(packageName, 0).category
        } catch (e: PackageManager.NameNotFoundException) {
            null
        }
        cache[packageName] = category ?: NOT_INSTALLED
        return category
    }
}
