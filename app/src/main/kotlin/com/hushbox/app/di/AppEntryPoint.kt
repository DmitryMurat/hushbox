package com.hushbox.app.di

import android.content.Context
import com.google.firebase.FirebaseApp
import com.hushbox.app.backup.BackupSnapshotRunner
import com.hushbox.app.notification.HushboxStatusNotifier
import com.hushbox.app.notification.NotificationRetentionRunner
import com.hushbox.app.notification.ProcessingStateStore
import com.hushbox.app.notification.QueuedImportantNotifier
import com.hushbox.app.notification.QuietModeStateStore
import dagger.hilt.EntryPoint
import dagger.hilt.EntryPoints
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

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
    fun snoozeAlarmScheduler(): SnoozeAlarmScheduler
    fun queuedImportantNotifier(): QueuedImportantNotifier
    fun quietModeScheduleEndScheduler(): QuietModeScheduleEndScheduler
    fun quietModeStateStore(): QuietModeStateStore

    @ApplicationScope
    fun applicationScope(): CoroutineScope

    companion object {
        fun resolve(context: android.content.Context): AppEntryPoint =
            EntryPoints.get(context.applicationContext, AppEntryPoint::class.java)
    }
}

/**
 * statusNotifier()/retentionRunner()/backupSnapshotRunner() при первом обращении конструируют
 * AppDatabase (см. DatabaseModule.provideAppDatabase) — а это синхронные Keystore-операции и
 * файловый I/O миграции БД. Вызов этих аксессоров запускается внутри applicationScope (IO), а не
 * напрямую из Application.onCreate(), чтобы не блокировать главный поток на холодном старте.
 * По той же причине сюда же вынесена [ProcessingStateStore.syncAutostartComponentState] — тоже
 * синхронный PackageManager IPC, который раньше выполнялся в конструкторе синглтона.
 *
 * initializeFirebase — FirebaseInitProvider удалён из манифеста (см. AndroidManifest.xml),
 * поэтому FirebaseApp.initializeApp() вызывается здесь же вручную, до остальной работы: Firestore
 * (FeedbackRepository) и Crashlytics (FirebaseCrashReporter) требуют её отдельно.
 */
fun AppEntryPoint.startBackgroundWork(context: Context) {
    startBackgroundWork(
        scope = applicationScope(),
        initializeFirebase = { FirebaseApp.initializeApp(context) },
        startStatusNotifier = { statusNotifier().start() },
        startRetentionRunner = { retentionRunner().start() },
        startBackupSnapshotRunner = { backupSnapshotRunner().start() },
        startSnoozeAlarmScheduler = { snoozeAlarmScheduler().start() },
        startQueuedImportantNotifier = { queuedImportantNotifier().start() },
        startQuietModeScheduleEndScheduler = { quietModeScheduleEndScheduler().start() },
        syncQuietModeSchedule = { quietModeStateStore().syncManualWithScheduleIfActive() },
        syncAutostartComponentState = { processingStateStore().syncAutostartComponentState() },
    )
}

/** Вынесено из [AppEntryPoint.startBackgroundWork] отдельной функцией, чтобы в юнит-тесте можно
 *  было подставить лёгкие фейковые лямбды вместо реальных Notifier/Runner (их конструкторы тянут
 *  за собой весь граф репозиториев и AppDatabase) и проверить именно факт отложенного запуска. */
internal fun startBackgroundWork(
    scope: CoroutineScope,
    initializeFirebase: () -> Unit,
    startStatusNotifier: () -> Unit,
    startRetentionRunner: () -> Unit,
    startBackupSnapshotRunner: () -> Unit,
    startSnoozeAlarmScheduler: () -> Unit,
    startQueuedImportantNotifier: () -> Unit,
    startQuietModeScheduleEndScheduler: () -> Unit,
    syncQuietModeSchedule: () -> Unit,
    syncAutostartComponentState: () -> Unit,
) {
    scope.launch {
        initializeFirebase()
        startStatusNotifier()
        startRetentionRunner()
        startBackupSnapshotRunner()
        startSnoozeAlarmScheduler()
        startQueuedImportantNotifier()
        startQuietModeScheduleEndScheduler()
        syncQuietModeSchedule()
        syncAutostartComponentState()
    }
}
