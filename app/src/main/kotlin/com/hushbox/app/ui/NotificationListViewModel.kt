package com.hushbox.app.ui

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hushbox.app.data.local.AppAffinityEntity
import com.hushbox.app.data.local.ClassifierWeightsEntity
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.notification.AppCategoryResolver
import com.hushbox.app.notification.Explainability
import com.hushbox.app.notification.NotificationClassifier
import com.hushbox.app.notification.NotificationFeatureVector
import com.hushbox.app.notification.Priority
import com.hushbox.app.notification.removalReasonName
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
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
    val appCategory: Int?,
    /** Имя последнего NotificationListenerService.REASON_* (см. [removalReasonName]) — только для экрана отладки. */
    val removalReasonLabel: String?,
)

@HiltViewModel
class NotificationListViewModel @Inject constructor(
    private val repository: NotificationRepository,
    @ApplicationContext private val context: Context,
) : ViewModel() {

    val notifications: StateFlow<List<NotificationListItem>> = combine(
        repository.observeAll(),
        repository.observeAffinities(),
        repository.observeAppSettings(),
        repository.observeEvents(),
    ) { list, affinities, appSettings, events ->
        val affinityByKey = affinities.associateBy { it.packageName to it.channelId }
        val pinnedByPackage = appSettings.associateBy { it.packageName }
        val lastReasonByNotificationId = events
            .filter { it.reasonCode != null }
            .groupBy { it.notificationId }
            .mapValues { (_, events) -> events.maxBy { it.timestamp }.reasonCode }
        val weights = repository.getWeights()
        list
            .filter { !it.title.isNullOrBlank() || !it.text.isNullOrBlank() }
            .map {
                it.toListItem(
                    weights,
                    affinityByKey,
                    pinnedByPackage[it.packageName]?.pinnedPriority,
                    removalReasonName(lastReasonByNotificationId[it.id]),
                )
            }
    }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private suspend fun NotificationEntity.toListItem(
        weights: ClassifierWeightsEntity,
        affinityByKey: Map<Pair<String, String>, AppAffinityEntity>,
        pinnedPriority: Priority?,
        removalReasonLabel: String?,
    ): NotificationListItem {
        val features = repository.getFeatures(id)
        val appCategory = AppCategoryResolver.resolve(context, packageName)
        val channelId = features?.channelId ?: AppAffinityEntity.UNKNOWN_CHANNEL_ID
        val affinity = affinityByKey[packageName to channelId]
        val affinityScore = affinity?.score
        val dismissals = affinity?.dismissals ?: 0

        if (features == null) {
            return NotificationListItem(
                notification = this,
                priority = correctedPriority ?: pinnedPriority ?: Priority.IMPORTANT,
                affinityScore = affinityScore,
                reasons = emptyList(),
                isPinned = correctedPriority != null || pinnedPriority != null,
                appCategory = appCategory,
                removalReasonLabel = removalReasonLabel,
            )
        }

        val priority = NotificationClassifier.classify(features, weights, affinityScore, pinnedPriority, dismissals, correctedPriority)
        val originalReasons = if (pinnedPriority != null) {
            listOf("Задано вручную")
        } else if (features.hasSensitiveKeyword) {
            listOf("похоже на код подтверждения/OTP")
        } else {
            val vector = NotificationFeatureVector.from(features, affinityScore, dismissals)
            Explainability.topReasons(vector, weights)
        }
        val reasons = if (correctedPriority != null) {
            originalReasons + "категория изменена пользователем"
        } else {
            originalReasons
        }
        return NotificationListItem(
            notification = this,
            priority = priority,
            affinityScore = affinityScore,
            reasons = reasons,
            isPinned = correctedPriority != null || pinnedPriority != null,
            appCategory = appCategory,
            removalReasonLabel = removalReasonLabel,
        )
    }

    fun markRead(item: NotificationListItem) {
        viewModelScope.launch { repository.markRead(item.notification.id) }
    }

    fun markAllRead() {
        viewModelScope.launch { repository.markAllRead() }
    }

    fun delete(item: NotificationListItem) {
        viewModelScope.launch { repository.delete(item.notification.id) }
    }

    fun correctPriority(item: NotificationListItem, priority: Priority) {
        viewModelScope.launch {
            repository.correctPriority(item.notification.id, item.notification.packageName, priority, System.currentTimeMillis())
        }
    }

    fun revertCorrection(item: NotificationListItem) {
        val correctedPriority = item.notification.correctedPriority ?: return
        viewModelScope.launch {
            repository.revertCorrection(item.notification.id, item.notification.packageName, correctedPriority, System.currentTimeMillis())
        }
    }
}
