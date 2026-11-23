package com.hushbox.app.di

import com.hushbox.app.data.repository.ClassifierDataRepository
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.notification.QuietModeStateStore
import com.hushbox.app.notification.ClassifierFeedbackUseCase
import com.hushbox.app.notification.DateChangeSignal
import com.hushbox.app.notification.HushboxStatusNotifier
import com.hushbox.app.notification.NotificationCancellationBus
import com.hushbox.app.notification.NotificationEventRecorder
import com.hushbox.app.notification.NotificationIngestionUseCase
import com.hushbox.app.notification.PendingListenerCancelStore
import com.hushbox.app.notification.HideDecisionCache
import com.hushbox.app.notification.NotificationHideFastPath
import com.hushbox.app.notification.PostedNotificationGate
import com.hushbox.app.notification.ProcessingStateStore
import com.hushbox.app.notification.QueuedImportantNotifier
import com.hushbox.app.crash.CrashReporter
import dagger.hilt.EntryPoint
import dagger.hilt.EntryPoints
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope

/**
 * NotificationListenerService создаётся системой напрямую, а не через Hilt-граф,
 * поэтому получает зависимости через EntryPoint вместо конструкторной инъекции.
 */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface NotificationServiceEntryPoint {
    fun notificationRepository(): NotificationRepository
    fun notificationEventRecorder(): NotificationEventRecorder
    fun postedNotificationGate(): PostedNotificationGate
    fun ingestionUseCase(): NotificationIngestionUseCase
    fun pendingListenerCancelStore(): PendingListenerCancelStore
    fun crashReporter(): CrashReporter
    fun hideFastPath(): NotificationHideFastPath
    fun hideDecisionCache(): HideDecisionCache
    fun hideDecisionSnapshotStore(): com.hushbox.app.notification.HideDecisionSnapshotStore
    fun learnedHideSeeder(): com.hushbox.app.notification.LearnedHideSeeder
    fun criticalPackageRepository(): com.hushbox.app.data.repository.CriticalPackageRepository
    fun classifierDataRepository(): ClassifierDataRepository
    fun classifierFeedback(): ClassifierFeedbackUseCase

    @ApplicationScope
    fun applicationScope(): CoroutineScope

    @HideCancelScope
    fun hideCancelScope(): CoroutineScope

    fun timeProvider(): TimeProvider

    fun processingStateStore(): ProcessingStateStore

    fun quietModeStateStore(): QuietModeStateStore

    fun statusNotifier(): HushboxStatusNotifier

    fun dateChangeSignal(): DateChangeSignal

    fun cancellationBus(): NotificationCancellationBus

    fun queuedImportantNotifier(): QueuedImportantNotifier
    fun quietModeScheduleEndScheduler(): QuietModeScheduleEndScheduler
    fun midnightRolloverScheduler(): MidnightRolloverScheduler

    companion object {
        fun resolve(context: android.content.Context): NotificationServiceEntryPoint =
            EntryPoints.get(context.applicationContext, NotificationServiceEntryPoint::class.java)
    }
}
