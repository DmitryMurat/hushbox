package com.hushbox.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import com.hushbox.app.notification.Priority
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

/** Записывает текущий экран/вкладку в [LastScreenStore] — см. MainActivity.resolveLaunchTarget. */
@HiltViewModel
class MainViewModel @Inject constructor(
    private val lastScreenStore: LastScreenStore,
) : ViewModel() {
    // Activity-scoped ViewModel переживает уход/возврат на экран «Уведомления» через drawer —
    // в отличие от pagerState внутри NotificationsScreen, чья composition полностью уничтожается при
    // переходах (см. navigateFromDrawer в MainScreen.kt, popUpTo(inclusive = true) без saveState).
    // Snapshot-state: NavDisplay кэширует NavEntry по back stack и не пересоздаёт лямбду контента,
    // поэтому TodayScreen читает эти поля внутри композиции, а не захваченный launchTarget.
    var lastTabPriority: Priority? by mutableStateOf(lastScreenStore.getLastTabPriority())
        private set

    /** Уникальный id последнего тапа по шторке — пока не [consumeShadeOpen], вкладка/скролл его видят. */
    var shadeOpenToken: Int? by mutableStateOf(null)
        private set

    /** Целевая вкладка этого тапа; `null`, если шторка открыла экран без переключения вкладки. */
    var shadeOpenPriority: Priority? by mutableStateOf(null)
        private set

    fun recordRoute(route: String) = lastScreenStore.setLastRoute(route)

    fun recordTab(priority: Priority) {
        lastTabPriority = priority
        lastScreenStore.setLastTabPriority(priority)
    }

    fun notifyShadeOpen(priority: Priority?, token: Int) {
        shadeOpenPriority = priority
        shadeOpenToken = token
    }

    fun consumeShadeOpen(token: Int) {
        if (shadeOpenToken == token) {
            shadeOpenToken = null
            shadeOpenPriority = null
        }
    }
}
