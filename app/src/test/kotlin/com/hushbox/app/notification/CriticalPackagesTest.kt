package com.hushbox.app.notification

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CriticalPackagesTest {

    @Test
    fun `known calendar and alarm clock packages are critical`() {
        assertTrue(CriticalPackages.contains("com.google.android.calendar"))
        assertTrue(CriticalPackages.contains("com.coloros.alarmclock"))
        assertTrue(CriticalPackages.contains("com.google.android.deskclock"))
        assertTrue(CriticalPackages.contains("com.android.deskclock"))
        assertTrue(CriticalPackages.contains("com.sec.android.app.clockpackage"))
        assertTrue(CriticalPackages.contains("com.oneplus.deskclock"))
        assertTrue(CriticalPackages.contains("com.samsung.android.calendar"))
        assertTrue(CriticalPackages.contains("com.oneplus.calendar"))
        assertTrue(CriticalPackages.contains("com.android.calendar"))
    }

    @Test
    fun `unrelated or missing package names are not critical`() {
        assertFalse(CriticalPackages.contains("com.example.other"))
        assertFalse(CriticalPackages.contains(null))
    }
}
