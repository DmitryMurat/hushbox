package com.hushbox.app.widget

import android.content.Context
import androidx.glance.appwidget.updateAll
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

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
    override suspend fun updateAll() {
        HiddenCountWidget().updateAll(context)
        HushboxSummaryWidget().updateAll(context)
    }
}
