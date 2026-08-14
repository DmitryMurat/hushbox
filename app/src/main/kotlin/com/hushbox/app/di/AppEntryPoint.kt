package com.hushbox.app.di

import com.hushbox.app.backup.BackupSnapshotRunner
import com.hushbox.app.notification.HushboxStatusNotifier
import com.hushbox.app.notification.NotificationRetentionRunner
import com.hushbox.app.notification.ProcessingStateStore
import dagger.hilt.EntryPoint
import dagger.hilt.EntryPoints
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/**
 * Hilt не выполняет member injection в Application автоматически (в отличие от Activity/Service
 * через @AndroidEntryPoint) — тот же паттерн EntryPoint, что и в [NotificationServiceEntryPoint].
 */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface AppEntryPoint {
    fun statusNotifier(): HushboxStatusNotifier
    fun processingStateStore(): ProcessingStateStore
    fun retentionRunner(): NotificationRetentionRunner
    fun backupSnapshotRunner(): BackupSnapshotRunner

    companion object {
        fun resolve(context: android.content.Context): AppEntryPoint =
            EntryPoints.get(context.applicationContext, AppEntryPoint::class.java)
    }
}
