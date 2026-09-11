package com.hushbox.app.notification

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SmsSenderKeyTest {

    @Test
    fun `null and blank titles yield null sender key`() {
        assertNull(SmsSenderKey.fromTitle(null))
        assertNull(SmsSenderKey.fromTitle(""))
        assertNull(SmsSenderKey.fromTitle("   "))
    }

    @Test
    fun `trims surrounding whitespace without changing case`() {
        assertEquals("MegaFon", SmsSenderKey.fromTitle("  MegaFon  "))
        assertEquals("SUNLIGHT", SmsSenderKey.fromTitle("SUNLIGHT"))
    }
}
