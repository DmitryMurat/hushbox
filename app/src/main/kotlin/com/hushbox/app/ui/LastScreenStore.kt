package com.hushbox.app.ui

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.hushbox.app.data.local.hushboxNavigationStateDataStore
import com.hushbox.app.di.ApplicationScope
import com.hushbox.app.notification.Priority
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import javax.inject.Inject
import javax.inject.Singleton

private val KEY_LAST_ROUTE = stringPreferencesKey("last_route")
private val KEY_LAST_TAB_PRIORITY = stringPreferencesKey("last_tab_priority")

/**
 * Последний открытый экран (routeId HushboxDestination) и, если это MAIN — последняя выбранная
 * вкладка. Нужно, чтобы при открытии приложения из шторки без непрочитанных «Скрытых» вернуться
 * туда, где пользователь был в прошлый раз, а не всегда на экран/вкладку по умолчанию.
 * Синхронный API поверх DataStore: кеш в памяти, инициализация через runBlocking, запись — async.
 */
@Singleton
class LastScreenStore @Inject constructor(
    @ApplicationContext context: Context,
    @ApplicationScope private val scope: CoroutineScope,
) {
    private val dataStore = context.hushboxNavigationStateDataStore
    private val initialPrefs = runBlocking { dataStore.data.first() }

    private var cachedLastRoute: String? = initialPrefs[KEY_LAST_ROUTE]
    private var cachedLastTabPriority: Priority? =
        initialPrefs[KEY_LAST_TAB_PRIORITY]?.let { runCatching { Priority.valueOf(it) }.getOrNull() }

    fun setLastRoute(route: String) {
        cachedLastRoute = route
        scope.launch { dataStore.edit { it[KEY_LAST_ROUTE] = route } }
    }

    fun getLastRoute(): String? = cachedLastRoute

    fun setLastTabPriority(priority: Priority) {
        cachedLastTabPriority = priority
        scope.launch { dataStore.edit { it[KEY_LAST_TAB_PRIORITY] = priority.name } }
    }

    fun getLastTabPriority(): Priority? = cachedLastTabPriority

    /** Перечитывает in-memory кеш из DataStore — для изоляции Robolectric-тестов после сброса prefs. */
    internal fun reloadFromDataStore() {
        val prefs = runBlocking { dataStore.data.first() }
        cachedLastRoute = prefs[KEY_LAST_ROUTE]
        cachedLastTabPriority = prefs[KEY_LAST_TAB_PRIORITY]?.let {
            runCatching { Priority.valueOf(it) }.getOrNull()
        }
    }
}
