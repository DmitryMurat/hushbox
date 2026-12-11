package com.hushbox.app.widget

import androidx.glance.appwidget.GlanceAppWidget

class HiddenCountWidgetReceiver : HushboxGlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = HiddenCountWidget()
}
