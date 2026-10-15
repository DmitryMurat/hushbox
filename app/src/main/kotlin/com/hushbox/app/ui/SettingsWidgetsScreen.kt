package com.hushbox.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.Typeface
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import android.graphics.Typeface as AndroidTypeface
import com.hushbox.app.R
import com.hushbox.app.widget.WIDGET_PALETTE
import com.hushbox.app.widget.WidgetFont
import com.hushbox.app.widget.widgetBackgroundAlpha
import kotlin.math.roundToInt

private enum class WidgetSettingsDialog { FONT, FONT_COLOR, ICON_COLOR, BACKGROUND, TRANSPARENCY }

/** Экран «Настройки → Виджеты»: шрифт, цвет текста, цвет фона и прозрачность фона.
 *  Одни и те же значения применяются к «Скрыто сегодня» и к «Цифровому детоксу». */
@Composable
fun SettingsWidgetsScreen(
    viewModel: SettingsWidgetsViewModel,
    onBackClick: () -> Unit,
) {
    val appearance by viewModel.appearance.collectAsState()
    var dialog by remember { mutableStateOf<WidgetSettingsDialog?>(null) }
    val font = WidgetFont.entries.firstOrNull { it.family == appearance.fontFamily } ?: WidgetFont.SANS

    ScreenScaffold(
        title = stringResource(R.string.settings_widgets_title),
        onMenuClick = onBackClick,
        showBackArrow = true,
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .padding(paddingValues)
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
        ) {
            SettingsClickableRow(
                title = stringResource(R.string.settings_widget_font_title),
                subtitle = stringResource(font.labelRes),
                trailing = { WidgetFontSample(font.family) },
                onClick = { dialog = WidgetSettingsDialog.FONT },
            )
            SettingsClickableRow(
                title = stringResource(R.string.settings_widget_font_color_title),
                subtitle = WidgetColorLabel(appearance.fontColorArgb),
                trailing = { WidgetColorSwatch(appearance.fontColorArgb) },
                onClick = { dialog = WidgetSettingsDialog.FONT_COLOR },
            )
            SettingsClickableRow(
                title = stringResource(R.string.settings_widget_icon_color_title),
                subtitle = WidgetColorLabel(appearance.iconColorArgb),
                trailing = { WidgetColorSwatch(appearance.iconColorArgb) },
                onClick = { dialog = WidgetSettingsDialog.ICON_COLOR },
            )
            SettingsClickableRow(
                title = stringResource(R.string.settings_widget_background_color_title),
                subtitle = WidgetColorLabel(appearance.backgroundColorArgb),
                trailing = { WidgetColorSwatch(appearance.backgroundColorArgb) },
                onClick = { dialog = WidgetSettingsDialog.BACKGROUND },
            )
            SettingsClickableRow(
                title = stringResource(R.string.settings_widget_transparency_title),
                subtitle = stringResource(R.string.settings_widget_transparency_value, appearance.transparencyPercent),
                trailing = {
                    WidgetTransparencySwatch(
                        backgroundArgb = appearance.backgroundColorArgb,
                        transparencyPercent = appearance.transparencyPercent,
                    )
                },
                onClick = { dialog = WidgetSettingsDialog.TRANSPARENCY },
            )
        }
    }

    when (dialog) {
        WidgetSettingsDialog.FONT -> SingleChoiceDialog(
            title = stringResource(R.string.settings_widget_font_title),
            options = WidgetFont.entries,
            selectedOption = font,
            label = { stringResource(it.labelRes) },
            onDismiss = { dialog = null },
            onSelect = { selected ->
                dialog = null
                if (selected.family != appearance.fontFamily) viewModel.setFontFamily(selected.family)
            },
        )
        WidgetSettingsDialog.FONT_COLOR -> WidgetColorDialog(
            title = stringResource(R.string.settings_widget_font_color_title),
            selectedArgb = appearance.fontColorArgb,
            onDismiss = { dialog = null },
            onSelect = { argb ->
                dialog = null
                if (argb != appearance.fontColorArgb) viewModel.setFontColor(argb)
            },
        )
        WidgetSettingsDialog.ICON_COLOR -> WidgetColorDialog(
            title = stringResource(R.string.settings_widget_icon_color_title),
            selectedArgb = appearance.iconColorArgb,
            onDismiss = { dialog = null },
            onSelect = { argb ->
                dialog = null
                if (argb != appearance.iconColorArgb) viewModel.setIconColor(argb)
            },
        )
        WidgetSettingsDialog.BACKGROUND -> WidgetColorDialog(
            title = stringResource(R.string.settings_widget_background_color_title),
            selectedArgb = appearance.backgroundColorArgb,
            onDismiss = { dialog = null },
            onSelect = { argb ->
                dialog = null
                if (argb != appearance.backgroundColorArgb) viewModel.setBackgroundColor(argb)
            },
        )
        WidgetSettingsDialog.TRANSPARENCY -> WidgetTransparencyDialog(
            backgroundArgb = appearance.backgroundColorArgb,
            initialPercent = appearance.transparencyPercent,
            onDismiss = { dialog = null },
            onSave = { percent ->
                dialog = null
                if (percent != appearance.transparencyPercent) viewModel.setTransparencyPercent(percent)
            },
        )
        null -> Unit
    }
}

@Composable
private fun WidgetFontSample(family: String) {
    val typeface = remember(family) { AndroidTypeface.create(family, AndroidTypeface.NORMAL) }
    Text(
        text = stringResource(R.string.settings_widget_font_sample),
        style = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily(Typeface(typeface))),
    )
}

private val CHECKER_LIGHT = Color(0xFFFFFFFF)
private val CHECKER_DARK = Color(0xFFBDBDBD)

/** Кружок цвета фона с выбранной альфой поверх шахматки — та же ячейка 24.dp, что у [WidgetColorSwatch]. */
@Composable
private fun WidgetTransparencySwatch(backgroundArgb: Int, transparencyPercent: Int) {
    Box(
        modifier = Modifier
            .size(24.dp)
            .clip(CircleShape)
            .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            CheckerRow(left = CHECKER_LIGHT, right = CHECKER_DARK)
            CheckerRow(left = CHECKER_DARK, right = CHECKER_LIGHT)
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(backgroundArgb).copy(alpha = widgetBackgroundAlpha(transparencyPercent))),
        )
    }
}

@Composable
private fun ColumnScope.CheckerRow(left: Color, right: Color) {
    Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
        Box(modifier = Modifier.weight(1f).fillMaxSize().background(left))
        Box(modifier = Modifier.weight(1f).fillMaxSize().background(right))
    }
}

@Composable
private fun WidgetColorSwatch(argb: Int) {
    Box(
        modifier = Modifier
            .size(24.dp)
            .clip(CircleShape)
            .background(Color(argb))
            .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape),
    )
}

@Composable
private fun WidgetColorLabel(argb: Int): String {
    val known = WIDGET_PALETTE.firstOrNull { it.argb == argb }
    return if (known != null) stringResource(known.labelRes) else String.format("#%06X", argb and 0xFFFFFF)
}

@Composable
private fun WidgetColorDialog(
    title: String,
    selectedArgb: Int,
    onDismiss: () -> Unit,
    onSelect: (Int) -> Unit,
) {
    AppDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, style = MaterialTheme.typography.headlineSmall) },
        buttons = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            WIDGET_PALETTE.chunked(5).forEach { row ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    row.forEach { option ->
                        val name = stringResource(option.labelRes)
                        val selected = option.argb == selectedArgb
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .border(
                                    width = if (selected) 3.dp else 1.dp,
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.outline
                                    },
                                    shape = CircleShape,
                                )
                                .clickable { onSelect(option.argb) }
                                .semantics { contentDescription = name },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(Color(option.argb)),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WidgetTransparencyDialog(
    backgroundArgb: Int,
    initialPercent: Int,
    onDismiss: () -> Unit,
    onSave: (Int) -> Unit,
) {
    var percent by remember { mutableIntStateOf(initialPercent.coerceIn(0, 100)) }
    AppDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_widget_transparency_title), style = MaterialTheme.typography.headlineSmall) },
        buttons = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
            TextButton(onClick = { onSave(percent) }) {
                Text(stringResource(R.string.action_save))
            }
        },
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.settings_widget_transparency_value, percent),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.weight(1f),
                )
                WidgetTransparencySwatch(backgroundArgb = backgroundArgb, transparencyPercent = percent)
            }
            Slider(
                value = percent.toFloat(),
                onValueChange = { percent = it.roundToInt().coerceIn(0, 100) },
                valueRange = 0f..100f,
            )
        }
    }
}
