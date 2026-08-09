package com.hushbox.app.ui

import android.content.Context
import androidx.core.content.edit
import com.hushbox.app.notification.Priority
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

private const val PREFS_NAME = "hushbox_navigation_state"
private const val KEY_LAST_ROUTE = "last_route"
private const val KEY_LAST_TAB_PRIORITY = "last_tab_priority"

/**
 * Последний открытый экран (маршрут HushboxDestinations) и, если это MAIN — последняя выбранная
 * вкладка. Нужно, чтобы при открытии приложения из шторки без непрочитанных «Скрытых» вернуться
 * туда, где пользователь был в прошлый раз, а не всегда на экран/вкладку по умолчанию.
 */
@Singleton
class LastScreenStore @Inject constructor(@ApplicationContext context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun setLastRoute(route: String) {
        prefs.edit { putString(KEY_LAST_ROUTE, route) }
    }

    fun getLastRoute(): String? = prefs.getString(KEY_LAST_ROUTE, null)

    fun setLastTabPriority(priority: Priority) {
        prefs.edit { putString(KEY_LAST_TAB_PRIORITY, priority.name) }
    }

    fun getLastTabPriority(): Priority? =
        prefs.getString(KEY_LAST_TAB_PRIORITY, null)?.let { runCatching { Priority.valueOf(it) }.getOrNull() }
}
