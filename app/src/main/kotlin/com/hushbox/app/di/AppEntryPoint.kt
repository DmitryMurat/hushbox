package com.hushbox.app.di

import android.content.Context
import com.google.firebase.FirebaseApp
import com.hushbox.app.backup.BackupSnapshotRunner
import com.hushbox.app.data.local.DatabaseKeyProvider
import com.hushbox.app.data.local.SqlCipherNative
import com.hushbox.app.data.repository.CriticalPackageRepository
import com.hushbox.app.notification.HushboxStatusNotifier
import com.hushbox.app.notification.NotificationRetentionRunner
import com.hushbox.app.notification.ProcessingStateStore
import com.hushbox.app.notification.QueuedImportantNotifier
import com.hushbox.app.notification.QuietModeStateStore
import dagger.hilt.EntryPoint
import dagger.hilt.EntryPoints
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlin.concurrent.thread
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
    fun databaseKeyProvider(): DatabaseKeyProvider
    fun retentionRunner(): NotificationRetentionRunner
    fun backupSnapshotRunner(): BackupSnapshotRunner
    fun snoozeAlarmScheduler(): SnoozeAlarmScheduler
    fun queuedImportantNotifier(): QueuedImportantNotifier
    fun quietModeScheduleEndScheduler(): QuietModeScheduleEndScheduler
    fun midnightRolloverScheduler(): MidnightRolloverScheduler
    fun quietModeStateStore(): QuietModeStateStore
    fun criticalPackageRepository(): CriticalPackageRepository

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
 * Сам [applicationScope] тоже резолвится не на вызывающем потоке: первый доступ к Dispatchers.IO
 * и лок Dagger DoubleCheck в [CoroutineModule.provideApplicationScope] на главном потоке давали ANR.
 * По той же причине сюда же вынесена [ProcessingStateStore.syncAutostartComponentState] — тоже
 * синхронный PackageManager IPC, который раньше выполнялся в конструкторе синглтона.
 *
 * initializeFirebase — FirebaseInitProvider в манифесте отключён (enabled=false, см.
 * AndroidManifest.xml), поэтому FirebaseApp.initializeApp() вызывается здесь же вручную, до
 * остальной работы: Firestore (FeedbackRepository) и Crashlytics (FirebaseCrashReporter)
 * требуют её отдельно.
 *
 * resetOnboardingIfDbKeyLost — после облачного/OEM-переноса на новое устройство обёрнутый ключ БД
 * не расшифровывается, БД пересоздаётся пустой (см. [DatabaseKeyProvider.consumeKeyLostFlag]), а
 * восстановленный из Auto Backup `hushbox_settings` при этом утверждает «онбординг пройден». Сбрасываем
 * только этот флаг — пользователь проходит онбординг заново и пере-выдаёт разрешение listener'а;
 * тему/язык/расписание тихого режима не трогаем.
 */
fun AppEntryPoint.startBackgroundWork(context: Context) {
    startBackgroundWorkOffCallerThread(context)
}

/**
 * [applicationScope] вызывается только внутри [schedule]. По умолчанию это поток [STARTUP_THREAD_NAME],
 * а не главный: иначе холодный старт стоит в `CoroutineModule.provideApplicationScope`.
 */
internal fun AppEntryPoint.startBackgroundWorkOffCallerThread(
    context: Context,
    schedule: (() -> Unit) -> Unit = ::scheduleOnStartupThread,
) {
    schedule {
        startBackgroundWork(
            scope = applicationScope(),
            initializeFirebase = { FirebaseApp.initializeApp(context) },
            resetOnboardingIfDbKeyLost = {
                resetOnboardingIfDbKeyLost(
                    consumeKeyLostFlag = { databaseKeyProvider().consumeKeyLostFlag() },
                    setOnboardingCompleted = { processingStateStore().setOnboardingCompleted(it) },
                )
            },
            // Прогрев critical_packages до binder-peek hide (SMS 9B) и первых lookup.
            warmCriticalPackageCache = { criticalPackageRepository().ensureCacheLoaded() },
            startStatusNotifier = { statusNotifier().start() },
            startRetentionRunner = { retentionRunner().start() },
            startBackupSnapshotRunner = { backupSnapshotRunner().start() },
            startSnoozeAlarmScheduler = { snoozeAlarmScheduler().start() },
            startQueuedImportantNotifier = { queuedImportantNotifier().start() },
            startQuietModeScheduleEndScheduler = { quietModeScheduleEndScheduler().start() },
            startMidnightRolloverScheduler = { midnightRolloverScheduler().start() },
            syncQuietModeSchedule = { quietModeStateStore().syncManualWithScheduleIfActive() },
            syncAutostartComponentState = { processingStateStore().syncAutostartComponentState() },
        )
    }
}

internal const val STARTUP_THREAD_NAME = "hushbox-start"

/** Короткий поток только чтобы уйти с главного до резолва scope. Дальше работу держит Dispatchers.IO. */
internal fun scheduleOnStartupThread(block: () -> Unit) {
    thread(name = STARTUP_THREAD_NAME, isDaemon = true, start = true, block = block)
}

/** Сброс онбординга при утрате ключа БД (см. KDoc [AppEntryPoint.startBackgroundWork]) —
 *  чистая функция от двух лямбд, чтобы протестировать «флаг стоит → онбординг сброшен, иначе не
 *  трогаем» без Keystore и Hilt-графа. */
internal fun resetOnboardingIfDbKeyLost(
    consumeKeyLostFlag: () -> Boolean,
    setOnboardingCompleted: (Boolean) -> Unit,
) {
    if (consumeKeyLostFlag()) setOnboardingCompleted(false)
}

/** Вынесено из [AppEntryPoint.startBackgroundWork] отдельной функцией, чтобы в юнит-тесте можно
 *  было подставить лёгкие фейковые лямбды вместо реальных Notifier/Runner (их конструкторы тянут
 *  за собой весь граф репозиториев и AppDatabase) и проверить именно факт отложенного запуска. */
internal fun startBackgroundWork(
    scope: CoroutineScope,
    initializeFirebase: () -> Unit,
    resetOnboardingIfDbKeyLost: () -> Unit,
    warmCriticalPackageCache: suspend () -> Unit = {},
    startStatusNotifier: () -> Unit,
    startRetentionRunner: () -> Unit,
    startBackupSnapshotRunner: () -> Unit,
    startSnoozeAlarmScheduler: () -> Unit,
    startQueuedImportantNotifier: () -> Unit,
    startQuietModeScheduleEndScheduler: () -> Unit,
    startMidnightRolloverScheduler: () -> Unit,
    syncQuietModeSchedule: () -> Unit,
    syncAutostartComponentState: () -> Unit,
) {
    if (!SqlCipherNative.isAvailable) return
    scope.launch {
        initializeFirebase()
        // До запуска runner'ов, конструирующих AppDatabase: consumeKeyLostFlag() сам разрешает
        // passphrase (и там же фиксирует утрату ключа), а сброс онбординга должен успеть до того,
        // как MainActivity выберет экран.
        resetOnboardingIfDbKeyLost()
        warmCriticalPackageCache()
        startStatusNotifier()
        startRetentionRunner()
        startBackupSnapshotRunner()
        startSnoozeAlarmScheduler()
        startQueuedImportantNotifier()
        startQuietModeScheduleEndScheduler()
        startMidnightRolloverScheduler()
        syncQuietModeSchedule()
        syncAutostartComponentState()
    }
}
