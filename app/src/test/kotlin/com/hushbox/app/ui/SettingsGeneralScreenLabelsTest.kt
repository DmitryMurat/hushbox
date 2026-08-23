package com.hushbox.app.ui

import com.hushbox.app.R
import com.hushbox.app.notification.THEME_DARK
import com.hushbox.app.notification.THEME_LIGHT
import com.hushbox.app.notification.THEME_SYSTEM
import org.junit.Assert.assertEquals
import org.junit.Test

class SettingsGeneralScreenLabelsTest {

    @Test
    fun `themeLabelRes maps each stored theme to its label`() {
        assertEquals(R.string.theme_system, themeLabelRes(THEME_SYSTEM))
        assertEquals(R.string.theme_light, themeLabelRes(THEME_LIGHT))
        assertEquals(R.string.theme_dark, themeLabelRes(THEME_DARK))
    }

    @Test
    fun `themeLabelRes falls back to system for an unknown value`() {
        assertEquals(R.string.theme_system, themeLabelRes("unknown"))
    }
}
