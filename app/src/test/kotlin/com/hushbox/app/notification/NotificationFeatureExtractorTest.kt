package com.hushbox.app.notification

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationFeatureExtractorTest {

    @Test
    fun `maps notificationId, appCategory, channelId and channelImportance straight through`() {
        val result = NotificationFeatureExtractor.extract(
            notificationId = 42L,
            appCategory = 3,
            channelId = "promo",
            channelImportance = 4,
            title = "New message",
            text = "Hey, are you free tonight?",
            postedAt = System.currentTimeMillis(),
        )

        assertEquals(42L, result.notificationId)
        assertEquals(3, result.appCategory)
        assertEquals("promo", result.channelId)
        assertEquals(4, result.channelImportance)
    }

    @Test
    fun `hasSensitiveKeyword delegates to SensitiveKeywordMatcher for matching text`() {
        val result = NotificationFeatureExtractor.extract(
            notificationId = 1L,
            appCategory = null,
            channelId = null,
            channelImportance = null,
            title = "Verification code",
            text = "Use 482910 to verify",
            postedAt = System.currentTimeMillis(),
        )

        assertTrue(result.hasSensitiveKeyword)
        assertTrue(SensitiveKeywordMatcher.matches("Verification code", "Use 482910 to verify"))
    }

    @Test
    fun `hasSensitiveKeyword delegates to SensitiveKeywordMatcher for non-matching text`() {
        val result = NotificationFeatureExtractor.extract(
            notificationId = 1L,
            appCategory = null,
            channelId = null,
            channelImportance = null,
            title = "New message",
            text = "Hey, are you free tonight?",
            postedAt = System.currentTimeMillis(),
        )

        assertFalse(result.hasSensitiveKeyword)
    }

    @Test
    fun `isCallOrAlarmCategory defaults to false and passes through when set`() {
        val default = NotificationFeatureExtractor.extract(
            notificationId = 1L,
            appCategory = null,
            channelId = null,
            channelImportance = null,
            title = null,
            text = null,
            postedAt = System.currentTimeMillis(),
        )
        assertFalse(default.isCallOrAlarmCategory)

        val callOrAlarm = NotificationFeatureExtractor.extract(
            notificationId = 1L,
            appCategory = null,
            channelId = null,
            channelImportance = null,
            title = null,
            text = null,
            postedAt = System.currentTimeMillis(),
            isCallOrAlarmCategory = true,
        )
        assertTrue(callOrAlarm.isCallOrAlarmCategory)
    }

    @Test
    fun `notificationCategory defaults to null and passes through when set`() {
        val default = NotificationFeatureExtractor.extract(
            notificationId = 1L,
            appCategory = null,
            channelId = null,
            channelImportance = null,
            title = null,
            text = null,
            postedAt = System.currentTimeMillis(),
        )
        assertEquals(null, default.notificationCategory)

        val withCategory = NotificationFeatureExtractor.extract(
            notificationId = 1L,
            appCategory = null,
            channelId = null,
            channelImportance = null,
            title = null,
            text = null,
            postedAt = System.currentTimeMillis(),
            notificationCategory = "alarm",
        )
        assertEquals("alarm", withCategory.notificationCategory)
    }

    @Test
    fun `hourOfDay delegates to the top-level hourOfDay function`() {
        val postedAt = System.currentTimeMillis()

        val result = NotificationFeatureExtractor.extract(
            notificationId = 1L,
            appCategory = null,
            channelId = null,
            channelImportance = null,
            title = null,
            text = null,
            postedAt = postedAt,
        )

        assertEquals(hourOfDay(postedAt), result.hourOfDay)
    }
}
