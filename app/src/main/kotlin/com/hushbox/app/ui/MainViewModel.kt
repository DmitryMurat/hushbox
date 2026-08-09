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
    fun recordRoute(route: String) = lastScreenStore.setLastRoute(route)
    fun recordTab(priority: Priority) = lastScreenStore.setLastTabPriority(priority)
}
