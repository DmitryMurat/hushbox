package com.hushbox.app.di

import android.util.Log
import com.hushbox.app.crash.CrashReporter
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Qualifier
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class ApplicationScope

/**
 * Корутины до `cancelNotification` на posted-пути — не делят очередь с persist/JPEG на
 * общем [Dispatchers.IO] ([ApplicationScope]).
 */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class HideCancelScope

@Module
@InstallIn(SingletonComponent::class)
object CoroutineModule {

    /**
     * Без CoroutineExceptionHandler необработанное исключение в любой корутине, запущенной на
     * этом scope (пайплайн перехвата в HushboxNotificationListenerService, HushboxStatusNotifier),
     * доходит до дефолтного обработчика потока и крашит весь процесс приложения — SupervisorJob
     * защищает только соседние корутины от отмены, а не от этого. Логируем, отправляем в
     * [CrashReporter] и глотаем, чтобы сбой при обработке одного уведомления не ронял процесс,
     * не отключал перехват остальных и был виден удалённо, а не только по репортам пользователей.
     */
    private fun applicationScopeExceptionHandler(crashReporter: CrashReporter) =
        CoroutineExceptionHandler { context, throwable ->
            Log.e("Hushbox", "Unhandled exception in applicationScope coroutine: $context", throwable)
            crashReporter.recordException(throwable)
        }

    @Provides
    @Singleton
    @ApplicationScope
    fun provideApplicationScope(crashReporter: CrashReporter): CoroutineScope =
        CoroutineScope(SupervisorJob() + Dispatchers.IO + applicationScopeExceptionHandler(crashReporter))

    @Provides
    @Singleton
    @HideCancelScope
    fun provideHideCancelScope(crashReporter: CrashReporter): CoroutineScope =
        CoroutineScope(
            SupervisorJob() +
                Dispatchers.Default.limitedParallelism(4, "hide-cancel") +
                applicationScopeExceptionHandler(crashReporter),
        )
}
