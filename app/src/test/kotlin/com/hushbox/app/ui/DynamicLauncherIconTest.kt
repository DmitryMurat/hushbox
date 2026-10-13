package com.hushbox.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DynamicLauncherIconTest {

    @Test
    fun `clock package is dynamic`() {
        assertTrue(
            isDynamicLauncherIcon(
                packageName = "com.example.clock",
                clockPackage = "com.example.clock",
                calendarPackage = "com.example.calendar",
                dynamicIconMetadata = false,
            ),
        )
    }

    @Test
    fun `calendar package is dynamic`() {
        assertTrue(
            isDynamicLauncherIcon(
                packageName = "com.example.calendar",
                clockPackage = "com.example.clock",
                calendarPackage = "com.example.calendar",
                dynamicIconMetadata = false,
            ),
        )
    }

    @Test
    fun `package with dynamic_icons metadata is dynamic`() {
        assertTrue(
            isDynamicLauncherIcon(
                packageName = "com.example.other",
                clockPackage = "com.example.clock",
                calendarPackage = "com.example.calendar",
                dynamicIconMetadata = true,
            ),
        )
    }

    @Test
    fun `unrelated package is not dynamic`() {
        assertFalse(
            isDynamicLauncherIcon(
                packageName = "com.example.other",
                clockPackage = "com.example.clock",
                calendarPackage = "com.example.calendar",
                dynamicIconMetadata = false,
            ),
        )
    }

    @Test
    fun `blank package is not dynamic`() {
        assertFalse(
            isDynamicLauncherIcon(
                packageName = "",
                clockPackage = "",
                calendarPackage = null,
                dynamicIconMetadata = false,
            ),
        )
    }
}
