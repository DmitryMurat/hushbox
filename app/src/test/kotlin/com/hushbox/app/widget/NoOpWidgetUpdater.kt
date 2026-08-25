package com.hushbox.app.widget

/** Тестовый двойник [WidgetUpdater] — реальный [GlanceWidgetUpdater] уходит на настоящий
 *  Dispatchers.IO внутри Glance, что вешает advanceUntilIdle()/runTest на виртуальном тестовом
 *  диспетчере (см. HushboxStatusNotifier.updateNotification). */
object NoOpWidgetUpdater : WidgetUpdater {
    override suspend fun updateAll() = Unit
}
