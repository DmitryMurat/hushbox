package com.hushbox.app.notification

import com.hushbox.app.data.local.NotificationFeatureEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UserFacingExplanationResolverTest {

    private fun features(
        hasSensitiveKeyword: Boolean = false,
        isCallOrAlarmCategory: Boolean = false,
        systemRedactedSensitive: Boolean = false,
    ) = NotificationFeatureEntity(
        notificationId = 1L,
        appCategory = null,
        channelId = "ch",
        channelImportance = 3,
        hasSensitiveKeyword = hasSensitiveKeyword,
        hourOfDay = 12,
        isCallOrAlarmCategory = isCallOrAlarmCategory,
        systemRedactedSensitive = systemRedactedSensitive,
    )

    @Test
    fun `SYSTEM returns null`() {
        assertNull(
            UserFacingExplanationResolver.resolve(
                priority = Priority.SYSTEM,
                correctedPriority = null,
                rulePriority = null,
                isEmergencyPackage = false,
                isCriticalPackage = false,
                features = features(),
                opens = 0.0,
                dismissals = 0.0,
            ),
        )
    }

    @Test
    fun `emergency wins over everything else`() {
        val result = UserFacingExplanationResolver.resolve(
            priority = Priority.CRITICAL,
            correctedPriority = Priority.IMPORTANT,
            rulePriority = Priority.LOW,
            isEmergencyPackage = true,
            isCriticalPackage = true,
            features = features(hasSensitiveKeyword = true),
            opens = 10.0,
            dismissals = 0.0,
        )
        assertEquals(ExplanationReason.EMERGENCY, result!!.primary)
        assertTrue(result.isProtection)
    }

    @Test
    fun `manual correction wins over rule and keywords`() {
        val result = UserFacingExplanationResolver.resolve(
            priority = Priority.IMPORTANT,
            correctedPriority = Priority.IMPORTANT,
            rulePriority = Priority.LOW,
            isEmergencyPackage = false,
            isCriticalPackage = false,
            features = features(hasSensitiveKeyword = true),
            opens = 0.0,
            dismissals = 0.0,
        )
        assertEquals(ExplanationReason.MANUAL_CORRECTION, result!!.primary)
    }

    @Test
    fun `blacklist rule is explained`() {
        val result = UserFacingExplanationResolver.resolve(
            priority = Priority.LOW,
            correctedPriority = null,
            rulePriority = Priority.LOW,
            isEmergencyPackage = false,
            isCriticalPackage = false,
            features = features(),
            opens = 0.0,
            dismissals = 0.0,
        )
        assertEquals(ExplanationReason.RULE_LOW, result!!.primary)
    }

    @Test
    fun `allowlist rule is explained`() {
        val result = UserFacingExplanationResolver.resolve(
            priority = Priority.IMPORTANT,
            correctedPriority = null,
            rulePriority = Priority.IMPORTANT,
            isEmergencyPackage = false,
            isCriticalPackage = false,
            features = features(hasSensitiveKeyword = true),
            opens = 0.0,
            dismissals = 0.0,
        )
        assertEquals(ExplanationReason.RULE_IMPORTANT, result!!.primary)
    }

    @Test
    fun `call or alarm is protection`() {
        val result = UserFacingExplanationResolver.resolve(
            priority = Priority.CRITICAL,
            correctedPriority = null,
            rulePriority = null,
            isEmergencyPackage = false,
            isCriticalPackage = false,
            features = features(isCallOrAlarmCategory = true),
            opens = 0.0,
            dismissals = 0.0,
        )
        assertEquals(ExplanationReason.CALL_OR_ALARM, result!!.primary)
        assertTrue(result.isProtection)
    }

    @Test
    fun `critical package seed is protection`() {
        val result = UserFacingExplanationResolver.resolve(
            priority = Priority.CRITICAL,
            correctedPriority = null,
            rulePriority = null,
            isEmergencyPackage = false,
            isCriticalPackage = true,
            features = features(),
            opens = 0.0,
            dismissals = 0.0,
        )
        assertEquals(ExplanationReason.CRITICAL_PACKAGE, result!!.primary)
        assertTrue(result.isProtection)
    }

    @Test
    fun `frequent dismissals explain hidden learning`() {
        val result = UserFacingExplanationResolver.resolve(
            priority = Priority.LOW,
            correctedPriority = null,
            rulePriority = null,
            isEmergencyPackage = false,
            isCriticalPackage = false,
            features = features(),
            opens = 1.0,
            dismissals = 20.0,
        )
        assertEquals(ExplanationReason.LEARNING_HIDDEN, result!!.primary)
        assertEquals(ExplanationReason.OFTEN_DISMISSES, result.secondary)
    }

    @Test
    fun `sensitive keyword is protection`() {
        val result = UserFacingExplanationResolver.resolve(
            priority = Priority.CRITICAL,
            correctedPriority = null,
            rulePriority = null,
            isEmergencyPackage = false,
            isCriticalPackage = false,
            features = features(hasSensitiveKeyword = true),
            opens = 0.0,
            dismissals = 0.0,
        )
        assertEquals(ExplanationReason.SENSITIVE_KEYWORD, result!!.primary)
        assertTrue(result.isProtection)
    }

    @Test
    fun `system-redacted notification explains a hide rule instead of the sensitive floor`() {
        val hidden = UserFacingExplanationResolver.resolve(
            priority = Priority.LOW,
            correctedPriority = null,
            rulePriority = Priority.LOW,
            isEmergencyPackage = false,
            isCriticalPackage = false,
            features = features(systemRedactedSensitive = true),
            opens = 0.0,
            dismissals = 20.0,
        )
        assertEquals(ExplanationReason.RULE_LOW, hidden!!.primary)

        val kept = UserFacingExplanationResolver.resolve(
            priority = Priority.IMPORTANT,
            correctedPriority = null,
            rulePriority = null,
            isEmergencyPackage = false,
            isCriticalPackage = false,
            features = features(systemRedactedSensitive = true),
            opens = 0.0,
            dismissals = 0.0,
        )
        assertEquals(ExplanationReason.SYSTEM_REDACTED_SMS, kept!!.primary)
        assertTrue(kept.isProtection)
    }

    @Test
    fun `insufficient affinity data uses learning placeholder`() {
        val result = UserFacingExplanationResolver.resolve(
            priority = Priority.LOW,
            correctedPriority = null,
            rulePriority = null,
            isEmergencyPackage = false,
            isCriticalPackage = false,
            features = features(),
            opens = 0.0,
            dismissals = 0.0,
        )
        assertEquals(ExplanationReason.INSUFFICIENT_DATA, result!!.primary)
    }

    @Test
    fun `frequent opens adds secondary habit signal`() {
        val result = UserFacingExplanationResolver.resolve(
            priority = Priority.IMPORTANT,
            correctedPriority = null,
            rulePriority = null,
            isEmergencyPackage = false,
            isCriticalPackage = false,
            features = features(),
            opens = 20.0,
            dismissals = 1.0,
        )
        assertEquals(ExplanationReason.LEARNING_IMPORTANT, result!!.primary)
        assertEquals(ExplanationReason.OFTEN_OPENS, result.secondary)
    }

    @Test
    fun `missing features yields UNKNOWN`() {
        val result = UserFacingExplanationResolver.resolve(
            priority = Priority.IMPORTANT,
            correctedPriority = null,
            rulePriority = null,
            isEmergencyPackage = false,
            isCriticalPackage = false,
            features = null,
            opens = 0.0,
            dismissals = 0.0,
        )
        assertEquals(ExplanationReason.UNKNOWN, result!!.primary)
    }
}
