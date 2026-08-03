package com.hushbox.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.notification.NotificationClassifier
import com.hushbox.app.notification.Priority
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

data class NotificationListItem(
    val notification: NotificationEntity,
    val priority: Priority,
    val affinityScore: Double?,
)

@HiltViewModel
class NotificationListViewModel @Inject constructor(
    private val repository: NotificationRepository,
) : ViewModel() {

    val notifications: StateFlow<List<NotificationListItem>> = repository.observeAll()
        .map { list -> list.map { it.toListItem() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private suspend fun NotificationEntity.toListItem(): NotificationListItem {
        val features = repository.getFeatures(id)
        val priority = features?.let { NotificationClassifier.classify(it) } ?: Priority.IMPORTANT
        val affinityScore = repository.getAffinity(packageName)?.score
        return NotificationListItem(notification = this, priority = priority, affinityScore = affinityScore)
    }
}
