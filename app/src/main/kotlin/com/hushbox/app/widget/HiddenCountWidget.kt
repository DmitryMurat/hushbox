package com.hushbox.app.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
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
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import com.hushbox.app.R
import com.hushbox.app.notification.WidgetSummary
import com.hushbox.app.ui.EXTRA_FROM_SHADE
import com.hushbox.app.ui.MainActivity

// Доля ширины виджета, оставляемая прозрачной с каждой стороны (10% слева/справа/сверху/снизу) —
// сам щит рисуется в центральных 80% отведённого пространства.
private const val WIDGET_BORDER_FRACTION = 0.1f
// Почти не влияет на выбор шрифта на практике — только страховка от вырожденного near-0
// значения на аномально маленьких размерах. НЕ поднимать: раньше 14f перебивал более строгий
// расчёт по ширине на узких 1x1/1x2 и три цифры переставали влезать (см. фидбэк с реального
// устройства) — по ширине гарантия помещения трёх цифр важнее минимальной читаемости.
private const val FONT_SIZE_MIN_SP = 8f
private const val FONT_SIZE_MAX_SP = 34f
// Фиксированный радиус скругления в dp, одинаковый по обеим осям независимо от формы виджета
// (1x1, 1x2, 2x1) — задаётся модификатором GlanceModifier.cornerRadius на реальном фоне, а не
// геометрией растягиваемого drawable, иначе при непропорциональном ресайзе радиус визуально
// эллиптически искажался бы по более длинной оси.
private const val WIDGET_CORNER_RADIUS_DP = 12f
// Отступ щита от верхней и нижней границ синего прямоугольника — по 10% высоты с каждой стороны.
private const val SHIELD_VERTICAL_MARGIN_FRACTION = 0.1f
// Насколько цифра приподнимается вверх от центра синего прямоугольника — доля его высоты.
// Было 0.1f, затем 0.05f, по фидбэку сдвинули ещё чуть ниже.
private const val TEXT_RAISE_FRACTION = 0.025f
// Точка непрочитанных «Скрытых» рисуется тем же UNREAD_TITLE_MARKER-символом, что и в шторке
// (см. HushboxStatusNotifier) — общий текстовый маркер для обоих мест.
private const val UNREAD_DOT_MARKER = "●"
// Точка теперь рисуется мельче цифры — иначе на 1x1 она выглядела непропорционально крупной.
private const val UNREAD_DOT_SIZE_DIVISOR = 1.5f
// Сдвиг точки вверх от середины отрезка [фон-число] — доля этого отрезка. По фидбэку с реального
// устройства чистая середина визуально садилась на нижний контур щита, слишком низко.
private const val UNREAD_DOT_UPWARD_SHIFT_FRACTION = 0.3f

/** Виджет 1x1 главного экрана — число сегодняшних «Скрытых» уведомлений на фоне фирменного
 * щита (см. [com.hushbox.app.notification.HushboxStatusNotifier.countHiddenToday]). */
class HiddenCountWidget : GlanceAppWidget() {
    // Пересобирает композицию на каждое изменение размера при ресайзе (а не фиксированный
    // набор заранее заданных размеров, как SizeMode.Responsive) — нужно, чтобы шрифт числа
    // отслеживал реальные dp виджета через LocalSize, а не только один снимок на 1x1.
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val summary = loadWidgetSummary(context)
        val appearance = loadWidgetAppearance(context)
        provideContent {
            WidgetContent(summary, appearance)
        }
    }
}

/** Прозрачная граница — единая для обеих осей, посчитанная как WIDGET_BORDER_FRACTION от
 * меньшей стороны виджета. Раздельный расчёт (доля от своей же оси отдельно по ширине и
 * отдельно по высоте) давал на 1x2/2x1 заметно разные по dp отступы сверху/снизу и по бокам,
 * так как эти виджеты не квадратные — одна ось в 2 раза больше другой. Общий отступ от меньшей
 * стороны устраняет асимметрию ценой того, что на вытянутой оси остаётся больше прозрачного
 * поля по краям (фон уже не растягивается на всю доступную длинную сторону). */
internal fun computeWidgetBorderDp(shortDimensionDp: Float): Float = shortDimensionDp * WIDGET_BORDER_FRACTION

/** Реальные dp одной "ячейки" на конкретном лаунчере оказались заметно больше стандартных
 * 40dp (см. коммит с отладочным логом) — формула от доли меньшей стороны в лоб быстро
 * становилась слишком крупной уже на 1x1. Вместо этого считаем от двух независимых
 * ограничений по уже вычтенным прозрачным границам (см. [computeWidgetBorderDp]):
 *  - по ширине — жёсткая гарантия, что три цифры ("999") влезут не обрезаясь;
 *  - по высоте — более сдержанный множитель, чтобы на компактных размерах цифра не
 *    выглядела раздутой (визуально совпадает со старым фиксированным 20sp на 1x1).
 * Итоговый шрифт — минимум из них, финально ограниченный сверху FONT_SIZE_MAX_SP. */
internal fun computeWidgetFontSizeSp(availableWidthDp: Float, availableHeightDp: Float): Float {
    // Делитель 3.0 — предельно консервативная оценка (реальные цифры уже него, ~0.6-0.7 кегля),
    // но 0.62 и 0.7 на практике всё равно давали обрезание на реальном устройстве (лог с реальным
    // рендером RemoteViews это подтвердил) — раз помещение трёх цифр обязательно, гарантия
    // важнее точности: делитель = "ширина цифры равна кеглю" не оставляет шанса на переполнение.
    val widthBasedMax = availableWidthDp / 3f
    val heightBasedMax = availableHeightDp * 0.3f
    return minOf(widthBasedMax, heightBasedMax, FONT_SIZE_MAX_SP).coerceAtLeast(FONT_SIZE_MIN_SP)
}

/** Сторона квадратного щита: заполняет высоту синего прямоугольника за вычетом отступа
 * SHIELD_VERTICAL_MARGIN_FRACTION сверху и снизу, но не шире доступной ширины (иначе на
 * вытянутых по горизонтали формах, 2x1, щит вылез бы за боковые границы синего). */
internal fun computeWidgetShieldSideDp(availableWidthDp: Float, availableHeightDp: Float): Float {
    val heightBasedSide = availableHeightDp * (1f - 2 * SHIELD_VERTICAL_MARGIN_FRACTION)
    return heightBasedSide.coerceAtMost(availableWidthDp)
}

/** Нижний padding текста, дающий визуальный подъём цифры на TEXT_RAISE_FRACTION высоты щита вверх
 * от его центра: при Alignment.Center внутри Box увеличение нижнего отступа на 2*shift сдвигает
 * центр содержимого вверх ровно на shift (см. вывод в комментарии к вызову). Считаем от стороны
 * щита [shieldSideDp], а не от высоты синего прямоугольника — на вытянутых формах (1x2) щит
 * заметно меньше высоты фона (см. computeWidgetShieldSideDp), и подъём, посчитанный от фона,
 * уводил цифру далеко вверх от центра самого щита. */
internal fun computeWidgetTextBottomPaddingDp(shieldSideDp: Float): Float =
    2f * shieldSideDp * TEXT_RAISE_FRACTION

/** Верхний padding точки "непрочитано". Точка ставится на отрезке между нижней границей
 * закрашенного фона виджета и нижней границей выводимого числа, но не строго по центру — по
 * фидбэку чистая середина визуально садилась на нижний контур щита, поэтому точка приподнята от
 * середины этого отрезка вверх на [UNREAD_DOT_UPWARD_SHIFT_FRACTION] его длины. Оба ориентира
 * считаются как смещение вверх от центра синего прямоугольника (та же точка отсчёта, что и у
 * [computeWidgetTextBottomPaddingDp]):
 *  - нижняя граница фона — фон и число центрированы в одном родительском Box, поэтому это просто
 *    -availableHeightDp/2;
 *  - нижняя граница числа — оценивается как центр числа (см. [computeWidgetTextBottomPaddingDp])
 *    минус половина кегля [digitFontSizeSp] (кегль ≈ высота цифры).
 * Итоговое положение переводится в top padding по тому же приёму удвоения сдвига, что и у самой
 * цифры: при Alignment.Center увеличение верхнего отступа элемента на 2*shift сдвигает его центр
 * вниз ровно на shift. */
internal fun computeUnreadDotTopPaddingDp(
    availableHeightDp: Float,
    shieldSideDp: Float,
    digitFontSizeSp: Float,
): Float {
    val backgroundBottomEdgeOffsetDp = -availableHeightDp / 2f
    val digitBottomEdgeOffsetDp = shieldSideDp * TEXT_RAISE_FRACTION - digitFontSizeSp / 2f
    val segmentLengthDp = digitBottomEdgeOffsetDp - backgroundBottomEdgeOffsetDp
    val positionOffsetDp = backgroundBottomEdgeOffsetDp +
        (0.5f + UNREAD_DOT_UPWARD_SHIFT_FRACTION) * segmentLengthDp
    return -2f * positionOffsetDp
}

@Composable
private fun WidgetContent(summary: WidgetSummary, appearance: WidgetAppearance) {
    val count = summary.hiddenToday
    val hasUnread = summary.hasUnreadToday
    val context = LocalContext.current
    // Тот же Intent, что и у тапа по статус-уведомлению (HushboxStatusNotifier.updateNotification) —
    // FLAG_ACTIVITY_NEW_TASK обязателен здесь: клик по виджету стартует Activity не из контекста
    // самой Activity, а из виджет-хоста лаунчера.
    val openAppIntent = Intent(context, MainActivity::class.java)
        .putExtra(EXTRA_FROM_SHADE, true)
        .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)

    val widgetWidthDp = LocalSize.current.width.value
    val widgetHeightDp = LocalSize.current.height.value
    // Единый отступ от меньшей стороны для обеих осей (см. computeWidgetBorderDp) — иначе на
    // 1x2/2x1 отступы по ширине и высоте отличались бы в разы, так как эти формы не квадратные.
    val borderDp = computeWidgetBorderDp(minOf(widgetWidthDp, widgetHeightDp))
    val availableWidthDp = (widgetWidthDp - 2 * borderDp).coerceAtLeast(1f)
    val availableHeightDp = (widgetHeightDp - 2 * borderDp).coerceAtLeast(1f)
    val fontSize = computeWidgetFontSizeSp(availableWidthDp, availableHeightDp).sp
    // Щит — единственный элемент, которому нельзя растягиваться непропорционально (в отличие от
    // фона), поэтому его сторона — квадрат с отступом сверху/снизу от синего прямоугольника.
    val shieldSideDp = computeWidgetShieldSideDp(availableWidthDp, availableHeightDp)
    val textBottomPaddingDp = computeWidgetTextBottomPaddingDp(shieldSideDp)

    // Полный размер ячейки — зона клика (как площадь тапа под иконкой приложения). Отступ до
    // синего фона задан явным .size(availableWidth, availableHeight) вместо GlanceModifier.padding —
    // некоторые OEM-лаунчеры (замечено на ColorOS) сбрасывают padding контейнера с фоном при
    // инфлейте RemoteViews и растягивают фон на всю ячейку, а явный размер вложенного Box они не трогают.
    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            .clickable(actionStartActivity(openAppIntent)),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = GlanceModifier
                .size(availableWidthDp.dp, availableHeightDp.dp)
                .cornerRadius(WIDGET_CORNER_RADIUS_DP.dp)
                .background(appearance.backgroundColor()),
        ) {}
        Image(
            provider = ImageProvider(R.drawable.ic_widget_shield),
            contentDescription = null,
            modifier = GlanceModifier.size(shieldSideDp.dp),
            colorFilter = ColorFilter.tint(appearance.iconColorProvider()),
        )
        Text(
            text = count.toString(),
            style = TextStyle(
                color = appearance.contentColorProvider(),
                fontSize = fontSize,
                fontWeight = FontWeight.Bold,
                fontFamily = appearance.glanceFontFamily(),
                textAlign = TextAlign.Center,
            ),
            modifier = GlanceModifier
                .fillMaxWidth()
                .padding(bottom = textBottomPaddingDp.dp),
        )
        if (hasUnread) {
            Text(
                text = UNREAD_DOT_MARKER,
                style = TextStyle(
                    color = appearance.contentColorProvider(),
                    // Размер точки берётся из того же шрифта, что и цифра (уменьшенный в
                    // UNREAD_DOT_SIZE_DIVISOR раз), — так он автоматически масштабируется вместе
                    // с ней при ресайзе виджета.
                    fontSize = (fontSize.value / UNREAD_DOT_SIZE_DIVISOR).sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = appearance.glanceFontFamily(),
                    textAlign = TextAlign.Center,
                ),
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .padding(top = computeUnreadDotTopPaddingDp(availableHeightDp, shieldSideDp, fontSize.value).dp),
            )
        }
    }
}
