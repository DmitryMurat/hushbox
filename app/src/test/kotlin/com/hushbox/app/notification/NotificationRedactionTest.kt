package com.hushbox.app.notification

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationRedactionTest {

    @Test
    fun `both null is not hidden`() {
        assertFalse(NotificationRedaction.isHidden(null, null))
    }

    @Test
    fun `title exactly matches the marker`() {
        assertTrue(NotificationRedaction.isHidden("Sensitive notification content hidden", "some text"))
    }

    @Test
    fun `text exactly matches the marker`() {
        assertTrue(NotificationRedaction.isHidden("some title", "Sensitive notification content hidden"))
    }

    @Test
    fun `matches regardless of case`() {
        assertTrue(NotificationRedaction.isHidden("SENSITIVE NOTIFICATION CONTENT HIDDEN", null))
    }

    @Test
    fun `matches with leading and trailing whitespace`() {
        assertTrue(NotificationRedaction.isHidden("  Sensitive notification content hidden  ", null))
    }

    @Test
    fun `unrelated text is not hidden`() {
        assertFalse(NotificationRedaction.isHidden("New message", "Hey, are you free tonight?"))
    }

    @Test
    fun `marker only as a substring within a longer string does not count`() {
        assertFalse(NotificationRedaction.isHidden("Sensitive notification content hidden today", null))
        assertFalse(NotificationRedaction.isHidden(null, "prefix Sensitive notification content hidden"))
    }
}
