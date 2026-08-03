package com.hushbox.app.data.local

import org.junit.Assert.assertEquals
import org.junit.Test

class ConvertersTest {

    private val converters = Converters()

    @Test
    fun `every event type round-trips through its string representation`() {
        NotificationEventType.entries.forEach { type ->
            val stored = converters.fromEventType(type)
            assertEquals(type, converters.toEventType(stored))
        }
    }
}
