package com.hushbox.app.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.util.Log
import androidx.glance.ExperimentalGlanceApi
import androidx.glance.GlanceId
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.compose
import androidx.glance.appwidget.updateAll
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

private const val LOG_TAG = "GlanceWidgetUpdater"

/** Абстракция над перерисовкой виджетов главного экрана — вынесена интерфейсом, чтобы
 *  [HushboxStatusNotifier][com.hushbox.app.notification.HushboxStatusNotifier] мог дождаться её
 *  результата напрямую (suspend, без orphan-корутины), а юнит-тесты подставляли no-op-реализацию:
 *  настоящая [GlanceWidgetUpdater] уходит на реальный Dispatchers.IO внутри Glance, что вешает
 *  advanceUntilIdle()/runTest на виртуальном тестовом диспетчере. */
interface WidgetUpdater {
    suspend fun updateAll()
}

@Singleton
class GlanceWidgetUpdater @Inject constructor(
    @ApplicationContext private val context: Context,
) : WidgetUpdater {
    /**
     * Быстрый прямой путь ([refreshNow]), полностью в обход `WorkManager`-сессии Glance: на
     * некоторых прошивках (замечено на ColorOS) стандартный `GlanceAppWidget.updateAll()` ставит
     * перерисовку в очередь `WorkManager`-джобы (`SessionWorker`), которую ОС может придержать на
     * десятки секунд, даже если процесс приложения жив и сам вызов [updateAll] возвращается мгновенно.
     * Штатный `updateAll()` вызывается только как fallback при сбое [refreshNow] — раньше он шёл
     * следом всегда и на каждое событие пушил второй самостоятельный RemoteViews на тот же инстанс,
     * из-за чего лаунчер дважды переинфлейтил вьюху подряд (видно мигание). Раньше [refreshNow]
     * компоновал через `runComposition()` без явных `AppWidgetOptions`, из-за чего Glance иногда
     * брал не текущий размер виджета, а какой-то дефолт — виджет 1x4 рендерился уже реальной
     * ширины. Теперь размер читается напрямую из [AppWidgetManager.getAppWidgetOptions] и передаётся
     * в композицию явно — тем самым fallback больше не нужен как подстраховка по ширине.
     */
    override suspend fun updateAll() {
        try {
            refreshNow()
        } catch (e: Exception) {
            Log.e(LOG_TAG, "refreshNow failed, falling back to the regular updateAll()", e)
            HiddenCountWidget().updateAll(context)
            HushboxSummaryWidget().updateAll(context)
        }
    }

    /** Прогоняет composition каждого закреплённого инстанса виджета через
     *  [androidx.glance.appwidget.compose] с явно переданными текущими `AppWidgetOptions` и пушит
     *  готовый `RemoteViews` в систему напрямую через [AppWidgetManager.updateAppWidget] — тот же
     *  класс вызова (прямой Binder IPC в `AppWidgetService`), что уже мгновенно обновляет
     *  статус-уведомление через `NotificationManagerCompat.notify()`, поэтому не зависит от того,
     *  придерживает ли ОС фоновые `WorkManager`-джобы приложения. `compose`/`updateAppWidget` —
     *  main-thread-only API. */
    private suspend fun refreshNow() = withContext(Dispatchers.Main) {
        val glanceManager = GlanceAppWidgetManager(context)
        val appWidgetManager = AppWidgetManager.getInstance(context)
        refreshInstances(HiddenCountWidget(), glanceManager, appWidgetManager)
        refreshInstances(HushboxSummaryWidget(), glanceManager, appWidgetManager)
    }

    @OptIn(ExperimentalGlanceApi::class)
    private suspend fun <T : GlanceAppWidget> refreshInstances(
        widget: T,
        glanceManager: GlanceAppWidgetManager,
        appWidgetManager: AppWidgetManager,
    ) {
        val ids: List<GlanceId> = glanceManager.getGlanceIds(widget.javaClass)
        for (id in ids) {
            val appWidgetId = glanceManager.getAppWidgetId(id)
            val options = appWidgetManager.getAppWidgetOptions(appWidgetId)
            val remoteViews = widget.compose(context, id, options = options)
            appWidgetManager.updateAppWidget(appWidgetId, remoteViews)
        }
    }
}
