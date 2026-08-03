package com.hushbox.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hushbox.app.data.local.ClassifierWeightsEntity
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.notification.Explainability
import com.hushbox.app.notification.NotificationClassifier
import com.hushbox.app.notification.NotificationFeatureVector
import com.hushbox.app.notification.Priority
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class NotificationListItem(
    val notification: NotificationEntity,
    val priority: Priority,
    val affinityScore: Double?,
    val reasons: List<String>,
    val isPinned: Boolean,
)

@HiltViewModel
class NotificationListViewModel @Inject constructor(
    private val repository: NotificationRepository,
) : ViewModel() {

    val notifications: StateFlow<List<NotificationListItem>> = combine(
        repository.observeAll(),
        repository.observeAffinities(),
        repository.observeAppSettings(),
    ) { list, affinities, appSettings ->
        val affinityByPackage = affinities.associateBy { it.packageName }
        val pinnedByPackage = appSettings.associateBy { it.packageName }
        val weights = repository.getWeights()
        list.map {
            val affinity = affinityByPackage[it.packageName]
            it.toListItem(weights, affinity?.score, affinity?.dismissals ?: 0, pinnedByPackage[it.packageName]?.pinnedPriority)
        }
    }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private suspend fun NotificationEntity.toListItem(
        weights: ClassifierWeightsEntity,
        affinityScore: Double?,
        dismissals: Int,
        pinnedPriority: Priority?,
    ): NotificationListItem {
        val features = repository.getFeatures(id)

        if (features == null) {
            return NotificationListItem(
                notification = this,
                priority = pinnedPriority ?: Priority.IMPORTANT,
                affinityScore = affinityScore,
                reasons = emptyList(),
                isPinned = pinnedPriority != null,
            )
        }

        val priority = NotificationClassifier.classify(features, weights, affinityScore, pinnedPriority, dismissals)
        val reasons = if (pinnedPriority != null) {
            listOf("Задано вручную")
        } else if (features.hasSensitiveKeyword) {
            listOf("похоже на код подтверждения/OTP")
        } else {
            val vector = NotificationFeatureVector.from(features, affinityScore, dismissals)
            Explainability.topReasons(vector, weights)
        }
        return NotificationListItem(
            notification = this,
            priority = priority,
            affinityScore = affinityScore,
            reasons = reasons,
            isPinned = pinnedPriority != null,
        )
    }

    fun markRead(item: NotificationListItem) {
        viewModelScope.launch { repository.markRead(item.notification.id) }
    }

    fun setPinnedPriority(packageName: String, priority: Priority) {
        viewModelScope.launch { repository.setPinnedPriority(packageName, priority, System.currentTimeMillis()) }
    }

    fun clearPinnedPriority(packageName: String) {
        viewModelScope.launch { repository.clearPinnedPriority(packageName) }
    }

    fun clearAllEvents() {
        viewModelScope.launch { repository.clearAll() }
    }
}
