package com.hushbox.app.widget

import androidx.glance.appwidget.GlanceAppWidget

class HushboxSummaryWidgetReceiver : HushboxGlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = HushboxSummaryWidget()
}
