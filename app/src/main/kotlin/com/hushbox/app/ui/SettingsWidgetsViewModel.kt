package com.hushbox.app.ui

import androidx.lifecycle.ViewModel
import com.hushbox.app.widget.WidgetAppearance
import com.hushbox.app.widget.WidgetAppearanceStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

/** Экран «Настройки → Виджеты» — обёртка над [WidgetAppearanceStore]. */
@HiltViewModel
class SettingsWidgetsViewModel @Inject constructor(
    private val widgetAppearanceStore: WidgetAppearanceStore,
) : ViewModel() {

    val appearance: StateFlow<WidgetAppearance> = widgetAppearanceStore.appearance

    fun setFontFamily(family: String) = widgetAppearanceStore.setFontFamily(family)

    fun setFontColor(argb: Int) = widgetAppearanceStore.setFontColor(argb)

    fun setIconColor(argb: Int) = widgetAppearanceStore.setIconColor(argb)

    fun setBackgroundColor(argb: Int) = widgetAppearanceStore.setBackgroundColor(argb)

    fun setTransparencyPercent(percent: Int) = widgetAppearanceStore.setTransparencyPercent(percent)
}
