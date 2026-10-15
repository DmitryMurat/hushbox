package com.hushbox.app.widget

import android.content.Context
import androidx.datastore.preferences.core.edit
import com.hushbox.app.data.local.hushboxSettingsDataStore
import com.hushbox.app.di.ApplicationScope
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import javax.inject.Inject
import javax.inject.Singleton

/** Общие настройки внешнего вида виджетов в [hushboxSettingsDataStore]. После записи просит
 *  [WidgetUpdater] перерисовать уже стоящие на экране экземпляры, не дожидаясь следующего скрытого
 *  уведомления. */
@Singleton
class WidgetAppearanceStore @Inject constructor(
    @ApplicationContext context: Context,
    @ApplicationScope private val scope: CoroutineScope,
    private val widgetUpdater: WidgetUpdater,
) {
    private val dataStore = context.hushboxSettingsDataStore
    private val initialPrefs = runBlocking { dataStore.data.first() }

    private val _appearance = MutableStateFlow(initialPrefs.toWidgetAppearance())
    val appearance: StateFlow<WidgetAppearance> = _appearance.asStateFlow()

    fun setFontFamily(family: String) {
        if (WidgetFont.entries.none { it.family == family }) return
        update { it.copy(fontFamily = family) }
    }

    fun setFontColor(argb: Int) = update { it.copy(fontColorArgb = argb) }

    fun setIconColor(argb: Int) = update { it.copy(iconColorArgb = argb) }

    fun setBackgroundColor(argb: Int) = update { it.copy(backgroundColorArgb = argb) }

    /** Полная замена, один раз на восстановление бэкапа — без промежуточных перерисовок виджета. */
    fun replace(appearance: WidgetAppearance) {
        val resolved = resolveWidgetAppearance(
            fontFamily = appearance.fontFamily,
            fontColorArgb = appearance.fontColorArgb,
            iconColorArgb = appearance.iconColorArgb,
            backgroundColorArgb = appearance.backgroundColorArgb,
            transparencyPercent = appearance.transparencyPercent,
        )
        update { resolved }
    }

    fun setTransparencyPercent(percent: Int) =
        update { it.copy(transparencyPercent = percent.coerceIn(0, 100)) }

    private fun update(transform: (WidgetAppearance) -> WidgetAppearance) {
        val next = transform(_appearance.value)
        if (next == _appearance.value) return
        _appearance.value = next
        scope.launch {
            dataStore.edit { it.writeWidgetAppearance(next) }
            widgetUpdater.updateAll()
        }
    }
}
