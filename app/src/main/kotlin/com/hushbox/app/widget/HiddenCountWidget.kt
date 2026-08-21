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
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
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

private const val WIDGET_PADDING_DP = 6f
// Почти не влияет на выбор шрифта на практике — только страховка от вырожденного near-0
// значения на аномально маленьких размерах. НЕ поднимать: раньше 14f перебивал более строгий
// расчёт по ширине на узких 1x1/1x2 и три цифры переставали влезать (см. фидбэк с реального
// устройства) — по ширине гарантия помещения трёх цифр важнее минимальной читаемости.
private const val FONT_SIZE_MIN_SP = 8f
private const val FONT_SIZE_MAX_SP = 34f

/** Виджет 1x1 главного экрана — число сегодняшних «Скрытых» уведомлений на фоне фирменного
 * щита (см. [com.hushbox.app.notification.HushboxStatusNotifier.countHiddenToday]). */
class HiddenCountWidget : GlanceAppWidget() {
    // Пересобирает композицию на каждое изменение размера при ресайзе (а не фиксированный
    // набор заранее заданных размеров, как SizeMode.Responsive) — нужно, чтобы шрифт числа
    // отслеживал реальные dp виджета через LocalSize, а не только один снимок на 1x1.
    override val sizeMode = SizeMode.Exact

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

    // Реальные dp одной "ячейки" на конкретном лаунчере оказались заметно больше стандартных
    // 40dp (см. коммит с отладочным логом) — формула от доли меньшей стороны в лоб быстро
    // становилась слишком крупной уже на 1x1. Вместо этого считаем от двух независимых
    // ограничений после вычета внутренних отступов (WIDGET_PADDING с обеих сторон):
    //  - по ширине — жёсткая гарантия, что три цифры ("999") влезут не обрезаясь;
    //  - по высоте — более сдержанный множитель, чтобы на компактных размерах цифра не
    //    выглядела раздутой (визуально совпадает со старым фиксированным 20sp на 1x1).
    // Итоговый шрифт — минимум из них, финально ограниченный сверху FONT_SIZE_MAX_SP.
    val availableWidth = (LocalSize.current.width.value - 2 * WIDGET_PADDING_DP).coerceAtLeast(1f)
    val availableHeight = (LocalSize.current.height.value - 2 * WIDGET_PADDING_DP).coerceAtLeast(1f)
    // Делитель 3.0 — предельно консервативная оценка (реальные цифры уже него, ~0.6-0.7 кегля),
    // но 0.62 и 0.7 на практике всё равно давали обрезание на реальном устройстве (лог с реальным
    // рендером RemoteViews это подтвердил) — раз помещение трёх цифр обязательно, гарантия
    // важнее точности: делитель = "ширина цифры равна кеглю" не оставляет шанса на переполнение.
    val widthBasedMax = availableWidth / 3f
    val heightBasedMax = availableHeight * 0.3f
    val fontSize = minOf(widthBasedMax, heightBasedMax, FONT_SIZE_MAX_SP).coerceAtLeast(FONT_SIZE_MIN_SP).sp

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
                .padding(WIDGET_PADDING_DP.dp)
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
                    fontSize = fontSize,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                ),
                modifier = GlanceModifier.fillMaxWidth(),
            )
        }
    }
}
