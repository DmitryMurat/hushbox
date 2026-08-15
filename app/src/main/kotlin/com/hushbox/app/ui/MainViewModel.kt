package com.hushbox.app.ui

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
    var lastTabPriority: Priority? = lastScreenStore.getLastTabPriority()
        private set

    fun recordRoute(route: String) = lastScreenStore.setLastRoute(route)

    fun recordTab(priority: Priority) {
        lastTabPriority = priority
        lastScreenStore.setLastTabPriority(priority)
    }
}
