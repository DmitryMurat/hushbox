package com.hushbox.app.widget

import android.content.Context
import com.hushbox.app.data.local.SqlCipherNative
import com.hushbox.app.di.AppEntryPoint
import com.hushbox.app.notification.WidgetSummary

/**
 * Сводка для Glance-виджетов. [AppEntryPoint.statusNotifier] конструирует AppDatabase —
 * при недоступном SQLCipher это [com.hushbox.app.data.local.DatabaseUnavailableException]
 * и падение процесса на APPWIDGET_UPDATE. Возвращаем [WidgetSummary.UNAVAILABLE], виджет
 * остаётся на экране и по тапу открывает [com.hushbox.app.ui.MainActivity] с экраном восстановления.
 */
internal suspend fun loadWidgetSummary(context: Context): WidgetSummary {
    if (!SqlCipherNative.ensureLoaded(context)) return WidgetSummary.UNAVAILABLE
    return AppEntryPoint.resolve(context).statusNotifier().widgetSummary()
}
