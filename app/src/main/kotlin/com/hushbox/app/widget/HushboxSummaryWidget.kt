package com.hushbox.app.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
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
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.hushbox.app.R
import com.hushbox.app.di.AppEntryPoint
import com.hushbox.app.notification.WidgetSummary
import com.hushbox.app.ui.EXTRA_FROM_SHADE
import com.hushbox.app.ui.MainActivity
import kotlin.math.abs
import kotlin.math.roundToLong

private const val WIDGET_CORNER_RADIUS_DP = 16f
private const val VALUE_FONT_SIZE_SP = 18f
// Нижняя граница кегля числа: как FONT_SIZE_MIN_SP у 1x1, страховка на вырожденно узких размерах.
private const val VALUE_FONT_SIZE_MIN_SP = 8f
private const val LABEL_FONT_SIZE_SP = 10f
private const val ICON_SIZE_DP = 20f
private const val VALUE_ICON_SPACING_DP = 4f
private const val HORIZONTAL_PADDING_DP = 10f
// То же значение "есть непрочитанное скрытое", что и UNREAD_TITLE_MARKER в HushboxStatusNotifier
// (шторка), но точка рисуется отдельной фигурой, а не текстовым символом внутри строки подписи —
// вписанный в текст глиф "●" на реальных лаунчерах садился на базовую линию шрифта и визуально
// оказывался ниже середины строки относительно кириллических букв без выносных элементов.
private const val UNREAD_DOT_SIZE_DP = 5f
private const val UNREAD_DOT_SPACING_DP = 3f
internal val CALM_COLOR = Color(0xFF032EFA)
internal val NOISY_COLOR = Color(0xFFFF3D00)

/** Виджет 1x4 «Цифровой детокс» главного экрана — четыре показателя эффективности фильтрации
 * (скрыто сегодня / сэкономлено времени / изменение к вчера / серия спокойных дней подряд, см.
 * [WidgetSummary]). Ширину нельзя изменить (resizeMode "vertical" в widget_summary_info.xml —
 * ровно 4 ячейки); при вертикальном ресайзе высота синего прямоугольника не растёт вместе с
 * виджетом, растягивается только прозрачная зона клика вокруг него, см. [SummaryWidgetContent]. */
class HushboxSummaryWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val summary = AppEntryPoint.resolve(context).statusNotifier().widgetSummary()
        provideContent {
            SummaryWidgetContent(summary)
        }
    }
}

/** Естественная высота одной ячейки на этом лаунчере — ширина виджета (4 ячейки), делённая на 4,
 * тот же порядок величины, что и реальная сторона квадратного виджета 1x1 на том же лаунчере.
 * Возвращаемое значение капает высоту фона: при вертикальном ресайзе (resizeMode "vertical" в
 * widget_summary_info.xml) растягивается только прозрачная зона клика вокруг Box
 * (contentAlignment.Center в [SummaryWidgetContent]), а сам синий прямоугольник остаётся такого
 * же размера, как на 1x1, а не раздувается вместе с виджетом. */
internal fun computeSummaryContentHeightDp(widgetWidthDp: Float, widgetHeightDp: Float): Float {
    val naturalCellHeightDp = widgetWidthDp / 4f
    return minOf(widgetHeightDp, naturalCellHeightDp)
}

/** "′" — общепринятый символ минут в обозначении длительности (как в таймере матча, "90′"), не
 * завязан на язык интерфейса в отличие от текстовой подписи "мин"/"min". */
internal fun formatMinutesSavedText(timeSavedMs: Long): String = "${(timeSavedMs / 60_000.0).roundToLong()}′"

internal fun formatStreakText(calmStreakDays: Int?): String = calmStreakDays?.toString() ?: "—"

internal fun formatChangeText(changeVsYesterdayPercent: Int?): String =
    changeVsYesterdayPercent?.let { percent -> "${abs(percent)}%" } ?: "—"

/** Ширина одной из четырёх колонок внутри синего прямоугольника (после горизонтального padding). */
internal fun computeSummarySegmentWidthDp(availableWidthDp: Float): Float =
    ((availableWidthDp - 2 * HORIZONTAL_PADDING_DP) / 4f).coerceAtLeast(1f)

/** Кегль числа рядом с иконкой: [valueCharCount] символов обязаны влезть в колонку.
 *  Делитель 1.0 — та же консервативная оценка, что у [computeWidgetFontSizeSp] («ширина символа
 *  равна кеглю»): на 1x4 «116%» (4 символа) при фиксированных 18sp вылезало за колонку. */
internal fun computeSummaryValueFontSizeSp(segmentWidthDp: Float, valueCharCount: Int): Float {
    val charCount = valueCharCount.coerceAtLeast(1)
    val textBudgetDp = (segmentWidthDp - ICON_SIZE_DP - VALUE_ICON_SPACING_DP).coerceAtLeast(1f)
    return minOf(textBudgetDp / charCount, VALUE_FONT_SIZE_SP).coerceAtLeast(VALUE_FONT_SIZE_MIN_SP)
}

internal fun selectTrendIconRes(changeVsYesterdayPercent: Int?): Int = when {
    changeVsYesterdayPercent == null -> R.drawable.ic_widget_mode_standby
    changeVsYesterdayPercent > 0 -> R.drawable.ic_widget_trend_up
    changeVsYesterdayPercent < 0 -> R.drawable.ic_widget_trend_down
    else -> R.drawable.ic_widget_mode_standby
}

/** Шумный день больше не красит фон виджета: подсветка — оранжевый акцент третьего блока
 *  (иконка тренда, процент и подпись «Тренд»). */
internal fun selectTrendAccentColor(isNoisyDay: Boolean?): Color =
    if (isNoisyDay == true) NOISY_COLOR else Color.White

@Composable
private fun SummaryWidgetContent(summary: WidgetSummary) {
    val context = LocalContext.current
    val openAppIntent = Intent(context, MainActivity::class.java)
        .putExtra(EXTRA_FROM_SHADE, true)
        .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)

    // Та же логика прозрачной границы, что и у HiddenCountWidget (computeWidgetBorderDp) — единый
    // отступ для обеих осей от МЕНЬШЕЙ стороны виджета, а не раздельно от своей же оси: на 1x4
    // высота на порядок меньше ширины, и раздельный расчёт съедал бы 20% доступной ширины на
    // отступы, вместо того чтобы фон растягивался почти на всю ширину ячейки.
    val widgetWidthDp = LocalSize.current.width.value
    val widgetHeightDp = LocalSize.current.height.value
    val cappedHeightDp = computeSummaryContentHeightDp(widgetWidthDp, widgetHeightDp)
    val borderDp = computeWidgetBorderDp(minOf(widgetWidthDp, cappedHeightDp))
    val availableWidthDp = (widgetWidthDp - 2 * borderDp).coerceAtLeast(1f)
    val availableHeightDp = (cappedHeightDp - 2 * borderDp).coerceAtLeast(1f)

    val minutesSavedText = formatMinutesSavedText(summary.timeSavedMs)
    val streakText = formatStreakText(summary.calmStreakDays)
    val changeText = formatChangeText(summary.changeVsYesterdayPercent)
    val trendIconRes = selectTrendIconRes(summary.changeVsYesterdayPercent)
    val trendAccentColor = selectTrendAccentColor(summary.isNoisyDay)
    val longestValueLength = maxOf(
        summary.hiddenToday.toString().length,
        minutesSavedText.length,
        changeText.length,
        streakText.length,
    )
    val valueFontSizeSp = computeSummaryValueFontSizeSp(
        computeSummarySegmentWidthDp(availableWidthDp),
        longestValueLength,
    )

    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            .clickable(actionStartActivity(openAppIntent)),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = GlanceModifier
                .size(availableWidthDp.dp, availableHeightDp.dp)
                .cornerRadius(WIDGET_CORNER_RADIUS_DP.dp)
                .background(CALM_COLOR)
                .padding(horizontal = HORIZONTAL_PADDING_DP.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SummarySegment(
                R.drawable.ic_widget_material_shield,
                summary.hiddenToday.toString(),
                context.getString(R.string.widget_summary_metric_hidden),
                GlanceModifier.defaultWeight(),
                valueFontSizeSp = valueFontSizeSp,
                hasUnreadDot = summary.hasUnreadToday,
            )
            SummarySegment(
                R.drawable.ic_widget_clock,
                minutesSavedText,
                context.getString(R.string.widget_summary_metric_saved),
                GlanceModifier.defaultWeight(),
                valueFontSizeSp = valueFontSizeSp,
            )
            SummarySegment(
                trendIconRes,
                changeText,
                context.getString(R.string.widget_summary_metric_trend),
                GlanceModifier.defaultWeight(),
                valueFontSizeSp = valueFontSizeSp,
                accentColor = trendAccentColor,
            )
            SummarySegment(
                R.drawable.ic_widget_streak,
                streakText,
                context.getString(R.string.widget_summary_metric_streak),
                GlanceModifier.defaultWeight(),
                valueFontSizeSp = valueFontSizeSp,
            )
        }
    }
}

/** [modifier] — ширина в 1/4 виджета (defaultWeight на вызывающей стороне); пара иконка+число
 *  центрируется внутри неё Box'ом, а не просто идёт от левого края Row — иначе при выравнивании
 *  по ширине с соседними блоками пары визуально прижимались бы к своим внутренним границам
 *  вместо равномерного распределения по всей ширине виджета. Под парой — короткая подпись
 *  метрики (одно слово, локализуется через строковый ресурс). */
@Composable
private fun SummarySegment(
    iconRes: Int,
    value: String,
    label: String,
    modifier: GlanceModifier,
    valueFontSizeSp: Float,
    hasUnreadDot: Boolean = false,
    accentColor: Color = Color.White,
) {
    val accent = ColorProvider(accentColor)
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Image(
                    provider = ImageProvider(iconRes),
                    contentDescription = null,
                    modifier = GlanceModifier.size(ICON_SIZE_DP.dp),
                    colorFilter = ColorFilter.tint(accent),
                )
                Text(
                    text = value,
                    style = TextStyle(
                        color = accent,
                        fontSize = valueFontSizeSp.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                    ),
                    maxLines = 1,
                    modifier = GlanceModifier.padding(start = VALUE_ICON_SPACING_DP.dp),
                )
            }
            // Точка "непрочитано" — отдельная фигура, а не символ внутри строки label: так её
            // положение задаётся размером и Alignment.CenterVertically самого Row, а не базовой
            // линией шрифта подписи (см. комментарий у UNREAD_DOT_SIZE_DP).
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (hasUnreadDot) {
                    Box(
                        modifier = GlanceModifier
                            .size(UNREAD_DOT_SIZE_DP.dp)
                            .cornerRadius((UNREAD_DOT_SIZE_DP / 2f).dp)
                            .background(Color.White),
                    ) {}
                    Spacer(modifier = GlanceModifier.size(UNREAD_DOT_SPACING_DP.dp))
                }
                Text(
                    text = label,
                    style = TextStyle(
                        color = accent,
                        fontSize = LABEL_FONT_SIZE_SP.sp,
                        textAlign = TextAlign.Center,
                    ),
                )
            }
        }
    }
}
