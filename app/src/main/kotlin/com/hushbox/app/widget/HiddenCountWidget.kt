package com.hushbox.app.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.padding
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.hushbox.app.R
import com.hushbox.app.di.AppEntryPoint
import com.hushbox.app.ui.EXTRA_FROM_SHADE
import com.hushbox.app.ui.MainActivity

/** Виджет 1x1 главного экрана — число сегодняшних «Скрытых» уведомлений на фоне фирменного
 * щита (см. [com.hushbox.app.notification.HushboxStatusNotifier.countHiddenToday]). */
class HiddenCountWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val count = AppEntryPoint.resolve(context).statusNotifier().countHiddenToday()
        provideContent {
            WidgetContent(count)
        }
    }
}

@Composable
private fun WidgetContent(count: Int) {
    val context = LocalContext.current
    // Тот же Intent, что и у тапа по статус-уведомлению (HushboxStatusNotifier.updateNotification) —
    // FLAG_ACTIVITY_NEW_TASK обязателен здесь: клик по виджету стартует Activity не из контекста
    // самой Activity, а из виджет-хоста лаунчера.
    val openAppIntent = Intent(context, MainActivity::class.java)
        .putExtra(EXTRA_FROM_SHADE, true)
        .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)

    // Полный размер ячейки — только зона клика (как площадь тапа под иконкой приложения);
    // сам синий щит рисуется с отступом внутри неё, а не во всю ширину виджета — иначе он
    // визуально крупнее соседних иконок, у которых вокруг глифа всегда есть поле.
    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            .clickable(actionStartActivity(openAppIntent)),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = GlanceModifier
                .fillMaxSize()
                .padding(6.dp)
                .background(Color(0xFF032EFA)),
            contentAlignment = Alignment.Center,
        ) {
            Image(
                provider = ImageProvider(R.drawable.ic_widget_shield),
                contentDescription = null,
                modifier = GlanceModifier.fillMaxSize(),
            )
            Text(
                text = count.toString(),
                style = TextStyle(
                    color = ColorProvider(Color.White),
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                ),
                modifier = GlanceModifier.fillMaxWidth(),
            )
        }
    }
}
