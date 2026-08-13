package com.hushbox.app.di

import com.hushbox.app.data.repository.AppBlacklistRuleRepository
import com.hushbox.app.data.repository.AppRuleRepository
import com.hushbox.app.data.repository.CriticalPackageRepository
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.notification.HushboxStatusNotifier
import com.hushbox.app.notification.NotificationActionCache
import com.hushbox.app.notification.NotificationCancellationBus
import com.hushbox.app.notification.NotificationIngestionUseCase
import com.hushbox.app.notification.ProcessingStateStore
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
    fun criticalPackageRepository(): CriticalPackageRepository
    fun appRuleRepository(): AppRuleRepository
    fun appBlacklistRuleRepository(): AppBlacklistRuleRepository
    fun ingestionUseCase(): NotificationIngestionUseCase

    @ApplicationScope
    fun applicationScope(): CoroutineScope

    fun timeProvider(): TimeProvider

    fun processingStateStore(): ProcessingStateStore

    fun statusNotifier(): HushboxStatusNotifier

    fun cancellationBus(): NotificationCancellationBus

    fun notificationActionCache(): NotificationActionCache

    companion object {
        fun resolve(context: android.content.Context): NotificationServiceEntryPoint =
            EntryPoints.get(context.applicationContext, NotificationServiceEntryPoint::class.java)
    }
}
