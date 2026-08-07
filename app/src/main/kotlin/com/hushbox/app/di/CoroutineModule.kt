package com.hushbox.app.di

import android.util.Log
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

@Module
@InstallIn(SingletonComponent::class)
object CoroutineModule {

    /**
     * Без CoroutineExceptionHandler необработанное исключение в любой корутине, запущенной на
     * этом scope (пайплайн перехвата в HushboxNotificationListenerService, HushboxStatusNotifier),
     * доходит до дефолтного обработчика потока и крашит весь процесс приложения — SupervisorJob
     * защищает только соседние корутины от отмены, а не от этого. Логируем и глотаем, чтобы сбой
     * при обработке одного уведомления не ронял процесс и не отключал перехват остальных.
     */
    private val applicationScopeExceptionHandler = CoroutineExceptionHandler { context, throwable ->
        Log.e("Hushbox", "Unhandled exception in applicationScope coroutine: $context", throwable)
    }

    @Provides
    @Singleton
    @ApplicationScope
    fun provideApplicationScope(): CoroutineScope =
        CoroutineScope(SupervisorJob() + Dispatchers.IO + applicationScopeExceptionHandler)
}
