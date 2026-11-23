package com.hushbox.app.di

import androidx.test.core.app.ApplicationProvider
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * [HushboxNotificationListenerService.onCreate][com.hushbox.app.notification.HushboxNotificationListenerService.onCreate]
 * получает все свои зависимости через [NotificationServiceEntryPoint.resolve] (система создаёт
 * NotificationListenerService напрямую, в обход Hilt-конструкторной инъекции) — если граф Hilt
 * сломан (отсутствующий binding, ошибка в модуле), это всплывёт только в рантайме прямо на
 * onCreate() реального сервиса, а не при компиляции. Этот тест резолвит граф так же, как это
 * делает сервис, — тем самым ловит регрессию DI, которую [HushboxNotificationListenerServiceLogicTest]
 * (чистая доменная логика без Hilt) в принципе не может увидеть.
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class)
class NotificationServiceEntryPointTest {

    @get:Rule
    val hiltRule = HiltAndroidRule(this)

    @Before
    fun setUp() {
        hiltRule.inject()
    }

    @Test
    fun `resolves every dependency HushboxNotificationListenerService needs on onCreate`() {
        val entryPoint = NotificationServiceEntryPoint.resolve(ApplicationProvider.getApplicationContext())

        assertNotNull(entryPoint.notificationRepository())
        assertNotNull(entryPoint.postedNotificationGate())
        assertNotNull(entryPoint.ingestionUseCase())
        assertNotNull(entryPoint.pendingListenerCancelStore())
        assertNotNull(entryPoint.crashReporter())
        assertNotNull(entryPoint.hideFastPath())
        assertNotNull(entryPoint.hideDecisionCache())
        assertNotNull(entryPoint.learnedHideSeeder())
        assertNotNull(entryPoint.hideDecisionSnapshotStore())
        assertNotNull(entryPoint.applicationScope())
        assertNotNull(entryPoint.hideCancelScope())
        assertNotNull(entryPoint.timeProvider())
        assertNotNull(entryPoint.processingStateStore())
        assertNotNull(entryPoint.quietModeStateStore())
        assertNotNull(entryPoint.statusNotifier())
        assertNotNull(entryPoint.cancellationBus())
        assertNotNull(entryPoint.queuedImportantNotifier())
        assertNotNull(entryPoint.quietModeScheduleEndScheduler())
        assertNotNull(entryPoint.midnightRolloverScheduler())
        assertNotNull(entryPoint.dateChangeSignal())
    }

    @Test
    fun `resolving the entry point twice returns the same singletons`() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val first = NotificationServiceEntryPoint.resolve(context)
        val second = NotificationServiceEntryPoint.resolve(context)

        // Каждый onCreate() системного сервиса резолвит граф заново (новый экземпляр сервиса) —
        // важно, чтобы это не создавало новые singleton-репозитории/БД-подключения каждый раз.
        assert(first.notificationRepository() === second.notificationRepository())
        assert(first.applicationScope() === second.applicationScope())
    }
}
