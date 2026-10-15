package com.hushbox.app.ui.nav

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

/** Экраны, доступные из бокового меню — типизированные ключи Navigation 3 (см. MainScreen).
 * @Serializable нужен rememberNavBackStack — он сохраняет back stack через rememberSaveable
 * с полиморфной сериализацией NavKey. */
@Serializable
sealed interface HushboxDestination : NavKey {
    /** Строковый идентификатор — раньше был самим route Navigation-Compose, теперь используется
     * только для персиста последнего экрана в LastScreenStore (SharedPreferences хранит строки). */
    val routeId: String

    @Serializable data object Main : HushboxDestination { override val routeId = "main" }
    @Serializable data object Statistics : HushboxDestination { override val routeId = "statistics" }
    @Serializable data object Rules : HushboxDestination { override val routeId = "rules" }
    @Serializable data object History : HushboxDestination { override val routeId = "history" }
    @Serializable data object Favorites : HushboxDestination { override val routeId = "favorites" }
    @Serializable data object Settings : HushboxDestination { override val routeId = "settings" }
    @Serializable data object SettingsGeneral : HushboxDestination { override val routeId = "settings_general" }
    @Serializable data object SettingsNotifications : HushboxDestination { override val routeId = "settings_notifications" }
    @Serializable data object SettingsQuietMode : HushboxDestination { override val routeId = "settings_quiet_mode" }
    @Serializable data object SettingsWidgets : HushboxDestination { override val routeId = "settings_widgets" }
    @Serializable data object SettingsSecurity : HushboxDestination { override val routeId = "settings_security" }
    @Serializable data object Debug : HushboxDestination { override val routeId = "debug" }
    @Serializable data object About : HushboxDestination { override val routeId = "about" }
    @Serializable data object Feedback : HushboxDestination { override val routeId = "feedback" }

    companion object {
        fun fromRouteId(routeId: String?): HushboxDestination? = when (routeId) {
            Main.routeId -> Main
            Statistics.routeId -> Statistics
            Rules.routeId -> Rules
            History.routeId -> History
            Favorites.routeId -> Favorites
            Settings.routeId -> Settings
            SettingsGeneral.routeId -> SettingsGeneral
            SettingsNotifications.routeId -> SettingsNotifications
            SettingsQuietMode.routeId -> SettingsQuietMode
            SettingsWidgets.routeId -> SettingsWidgets
            SettingsSecurity.routeId -> SettingsSecurity
            Debug.routeId -> Debug
            About.routeId -> About
            Feedback.routeId -> Feedback
            else -> null
        }
    }
}
