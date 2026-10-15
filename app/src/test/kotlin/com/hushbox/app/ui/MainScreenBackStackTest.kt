package com.hushbox.app.ui

import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import com.hushbox.app.ui.nav.HushboxDestination
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Регрессия: NavDisplay падает с IllegalArgumentException("NavDisplay backstack cannot be
 * empty"), если onBack сработает повторно на стеке из одного экрана (двойной вызов жеста
 * "назад", predictive back, гонка с navigateFromDrawer). popUnlessLast() должен это предотвращать.
 */
class MainScreenBackStackTest {

    @Test
    fun `popUnlessLast does nothing when only one screen remains`() {
        val backStack = NavBackStack<NavKey>(HushboxDestination.Main)

        backStack.popUnlessLast()

        assertEquals(listOf(HushboxDestination.Main), backStack)
    }

    @Test
    fun `popUnlessLast removes the top screen when more than one remains`() {
        val backStack = NavBackStack<NavKey>(HushboxDestination.Main, HushboxDestination.Settings)

        backStack.popUnlessLast()

        assertEquals(listOf(HushboxDestination.Main), backStack)
    }

    @Test
    fun `popUnlessLast repeated calls never leave the backstack empty`() {
        val backStack = NavBackStack<NavKey>(HushboxDestination.Main, HushboxDestination.Settings)

        backStack.popUnlessLast()
        backStack.popUnlessLast()
        backStack.popUnlessLast()

        assertEquals(listOf(HushboxDestination.Main), backStack)
    }

    @Test
    fun `withParentChain seeds settings sub-screens with the Settings menu as their parent`() {
        assertEquals(
            listOf(HushboxDestination.Settings, HushboxDestination.SettingsGeneral),
            HushboxDestination.SettingsGeneral.withParentChain(),
        )
        assertEquals(
            listOf(HushboxDestination.Settings, HushboxDestination.SettingsNotifications),
            HushboxDestination.SettingsNotifications.withParentChain(),
        )
        assertEquals(
            listOf(HushboxDestination.Settings, HushboxDestination.SettingsWidgets),
            HushboxDestination.SettingsWidgets.withParentChain(),
        )
        assertEquals(
            listOf(HushboxDestination.Settings, HushboxDestination.SettingsSecurity),
            HushboxDestination.SettingsSecurity.withParentChain(),
        )
    }

    @Test
    fun `withParentChain seeds Feedback with About as its parent`() {
        assertEquals(listOf(HushboxDestination.About, HushboxDestination.Feedback), HushboxDestination.Feedback.withParentChain())
    }

    @Test
    fun `withParentChain leaves top-level destinations as a single element`() {
        assertEquals(listOf(HushboxDestination.Main), HushboxDestination.Main.withParentChain())
        assertEquals(listOf(HushboxDestination.Settings), HushboxDestination.Settings.withParentChain())
        assertEquals(listOf(HushboxDestination.About), HushboxDestination.About.withParentChain())
    }
}
