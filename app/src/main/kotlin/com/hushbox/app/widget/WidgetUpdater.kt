package com.hushbox.app.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.util.Log
import androidx.glance.ExperimentalGlanceApi
import androidx.glance.GlanceId
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.runComposition
import androidx.glance.appwidget.updateAll
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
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
     * Быстрый прямой путь ([refreshNow]), в обход `WorkManager`-сессии Glance: на некоторых
     * прошивках (замечено на ColorOS) стандартный `GlanceAppWidget.updateAll()` ставит перерисовку
     * в очередь `WorkManager`-джобы (`SessionWorker`), которую ОС может придержать на десятки
     * секунд, даже если процесс приложения жив и сам вызов [updateAll] возвращается мгновенно.
     * Штатный `updateAll()` вызывается ТОЛЬКО если [refreshNow] упал — иначе он почти сразу следом
     * пушит второй, полностью самостоятельный RemoteViews на тот же инстанс, и лаунчер дважды
     * переинфлейтит вьюху подряд — на реальном устройстве это заметно мигает (см. лог: пары
     * updateAppWidget с разницей 20-60мс на один и тот же appWidgetId). [refreshNow] не поддерживает
     * ресайз/lambda-actions/list views при разовом вызове, но это уже закрыто отдельным механизмом
     * Glance (onAppWidgetOptionsChanged в receiver'е), не завязанным на наши вызовы [updateAll].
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
     *  [androidx.glance.appwidget.runComposition] и пушит готовый `RemoteViews` в систему напрямую
     *  через [AppWidgetManager.updateAppWidget] — тот же класс вызова (прямой Binder IPC в
     *  `AppWidgetService`), что уже мгновенно обновляет статус-уведомление через
     *  `NotificationManagerCompat.notify()`, поэтому не зависит от того, придерживает ли ОС фоновые
     *  `WorkManager`-джобы приложения. `runComposition`/`updateAppWidget` — main-thread-only API. */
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
            val remoteViews = widget.runComposition(context, id).first()
            appWidgetManager.updateAppWidget(glanceManager.getAppWidgetId(id), remoteViews)
        }
    }
}
