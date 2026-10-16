package com.hushbox.app.widget

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.glance.text.FontFamily
import androidx.glance.unit.ColorProvider
import com.hushbox.app.R
import com.hushbox.app.data.local.hushboxSettingsDataStore
import kotlinx.coroutines.flow.first

/** Системные гарнитуры, которые виджет умеет поставить через [android.text.style.TypefaceSpan].
 *  Свой файл шрифта в RemoteViews не подключается — лаунчер рисует виджет не в процессе приложения. */
enum class WidgetFont(val family: String, val labelRes: Int) {
    SANS("sans-serif", R.string.widget_font_sans),
    CONDENSED("sans-serif-condensed", R.string.widget_font_condensed),
    SERIF("serif", R.string.widget_font_serif),
    MONOSPACE("monospace", R.string.widget_font_monospace),
    CURSIVE("cursive", R.string.widget_font_cursive),
}

/** Голубой кружок палитры: второй ряд, третий справа. Дефолтный фон обоих виджетов. */
internal const val DEFAULT_WIDGET_BACKGROUND_ARGB = 0xFF039BE5.toInt()

/** 0 — фон непрозрачный, 100 — фон полностью прозрачный. */
internal const val DEFAULT_WIDGET_TRANSPARENCY_PERCENT = 60

/** Общая палитра для цвета текста и фона. Порядок — сетка диалога по 5 кружков:
 *  нейтральные, синие, зелёно-жёлтые, тёплые. Дефолт виджета — голубой фон, белые текст
 *  и иконки, Roboto, прозрачность [DEFAULT_WIDGET_TRANSPARENCY_PERCENT]%. */
data class WidgetPaletteColor(val argb: Int, val labelRes: Int)

val WIDGET_PALETTE: List<WidgetPaletteColor> = listOf(
    WidgetPaletteColor(Color.White.toArgb(), R.string.widget_color_white),
    WidgetPaletteColor(0xFFE0E0E0.toInt(), R.string.widget_color_light_gray),
    WidgetPaletteColor(0xFF9E9E9E.toInt(), R.string.widget_color_gray),
    WidgetPaletteColor(0xFF1C1C1E.toInt(), R.string.widget_color_graphite),
    WidgetPaletteColor(Color.Black.toArgb(), R.string.widget_color_black),
    WidgetPaletteColor(CALM_COLOR.toArgb(), R.string.widget_color_blue),
    WidgetPaletteColor(0xFF0D47A1.toInt(), R.string.widget_color_navy),
    WidgetPaletteColor(DEFAULT_WIDGET_BACKGROUND_ARGB, R.string.widget_color_sky),
    WidgetPaletteColor(0xFF00ACC1.toInt(), R.string.widget_color_cyan),
    WidgetPaletteColor(0xFF00897B.toInt(), R.string.widget_color_teal),
    WidgetPaletteColor(0xFF2E7D32.toInt(), R.string.widget_color_green),
    WidgetPaletteColor(0xFF7CB342.toInt(), R.string.widget_color_lime),
    WidgetPaletteColor(0xFFF9A825.toInt(), R.string.widget_color_yellow),
    WidgetPaletteColor(0xFFFF8F00.toInt(), R.string.widget_color_amber),
    WidgetPaletteColor(NOISY_COLOR.toArgb(), R.string.widget_color_orange),
    WidgetPaletteColor(0xFFD32F2F.toInt(), R.string.widget_color_red),
    WidgetPaletteColor(0xFFE91E63.toInt(), R.string.widget_color_pink),
    WidgetPaletteColor(0xFF6A1B9A.toInt(), R.string.widget_color_purple),
    WidgetPaletteColor(0xFF6D4C41.toInt(), R.string.widget_color_brown),
    WidgetPaletteColor(0xFFD7CCC8.toInt(), R.string.widget_color_beige),
)

private val KEY_WIDGET_FONT = stringPreferencesKey("widget_font_family")
private val KEY_WIDGET_FONT_COLOR = intPreferencesKey("widget_font_color")
private val KEY_WIDGET_ICON_COLOR = intPreferencesKey("widget_icon_color")
private val KEY_WIDGET_BACKGROUND_COLOR = intPreferencesKey("widget_background_color")
private val KEY_WIDGET_TRANSPARENCY = intPreferencesKey("widget_transparency_percent")

/** Внешний вид обоих виджетов. [transparencyPercent] 0 — фон непрозрачный, 100 — фон полностью
 *  прозрачный; альфа не применяется к тексту и иконкам, иначе цифры пропадают вместе с фоном.
 *  [iconColorArgb] красится отдельно от [fontColorArgb]: щит, иконки метрик. Точка непрочитанного
 *  остаётся цветом шрифта. */
data class WidgetAppearance(
    val fontFamily: String = WidgetFont.SANS.family,
    val fontColorArgb: Int = Color.White.toArgb(),
    val iconColorArgb: Int = Color.White.toArgb(),
    val backgroundColorArgb: Int = DEFAULT_WIDGET_BACKGROUND_ARGB,
    val transparencyPercent: Int = DEFAULT_WIDGET_TRANSPARENCY_PERCENT,
)

internal fun resolveWidgetAppearance(
    fontFamily: String?,
    fontColorArgb: Int?,
    iconColorArgb: Int?,
    backgroundColorArgb: Int?,
    transparencyPercent: Int?,
): WidgetAppearance {
    val font = WidgetFont.entries.firstOrNull { it.family == fontFamily }?.family
        ?: WidgetFont.SANS.family
    return WidgetAppearance(
        fontFamily = font,
        fontColorArgb = fontColorArgb ?: Color.White.toArgb(),
        iconColorArgb = iconColorArgb ?: Color.White.toArgb(),
        backgroundColorArgb = backgroundColorArgb ?: DEFAULT_WIDGET_BACKGROUND_ARGB,
        transparencyPercent = (transparencyPercent ?: DEFAULT_WIDGET_TRANSPARENCY_PERCENT).coerceIn(0, 100),
    )
}

internal fun Preferences.toWidgetAppearance(): WidgetAppearance = resolveWidgetAppearance(
    fontFamily = this[KEY_WIDGET_FONT],
    fontColorArgb = this[KEY_WIDGET_FONT_COLOR],
    iconColorArgb = this[KEY_WIDGET_ICON_COLOR],
    backgroundColorArgb = this[KEY_WIDGET_BACKGROUND_COLOR],
    transparencyPercent = this[KEY_WIDGET_TRANSPARENCY],
)

/** 0% прозрачности → альфа 1, 100% → альфа 0. Значение вне диапазона зажимается. */
internal fun widgetBackgroundAlpha(transparencyPercent: Int): Float =
    (100 - transparencyPercent.coerceIn(0, 100)) / 100f

internal fun WidgetAppearance.backgroundColor(): Color =
    Color(backgroundColorArgb).copy(alpha = widgetBackgroundAlpha(transparencyPercent))

internal fun WidgetAppearance.contentColor(): Color = Color(fontColorArgb)

internal fun WidgetAppearance.contentColorProvider(): ColorProvider = ColorProvider(contentColor())

internal fun WidgetAppearance.iconColor(): Color = Color(iconColorArgb)

internal fun WidgetAppearance.iconColorProvider(): ColorProvider = ColorProvider(iconColor())

internal fun WidgetAppearance.glanceFontFamily(): FontFamily = FontFamily(fontFamily)

internal fun MutablePreferences.writeWidgetAppearance(appearance: WidgetAppearance) {
    this[KEY_WIDGET_FONT] = appearance.fontFamily
    this[KEY_WIDGET_FONT_COLOR] = appearance.fontColorArgb
    this[KEY_WIDGET_ICON_COLOR] = appearance.iconColorArgb
    this[KEY_WIDGET_BACKGROUND_COLOR] = appearance.backgroundColorArgb
    this[KEY_WIDGET_TRANSPARENCY] = appearance.transparencyPercent
}

internal suspend fun loadWidgetAppearance(context: Context): WidgetAppearance =
    try {
        context.hushboxSettingsDataStore.data.first().toWidgetAppearance()
    } catch (_: Exception) {
        WidgetAppearance()
    }
