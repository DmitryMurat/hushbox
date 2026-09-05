package com.hushbox.app.ui

import com.hushbox.app.R
import com.hushbox.app.notification.ExplanationReason
import com.hushbox.app.notification.Priority
import com.hushbox.app.notification.UserFacingExplanation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Маппинг [ExplanationReason] → string resources: полнота `when` и отсутствие «дырявых» id.
 */
@RunWith(RobolectricTestRunner::class)
class ExplanationStringMappingTest {

    @Test
    fun `every ExplanationReason has a non-zero reason string resource`() {
        for (reason in ExplanationReason.entries) {
            val resId = explanationReasonRes(reason)
            assertNotEquals("missing reason string for $reason", 0, resId)
        }
    }

    @Test
    fun `primary reasons map to expected verdict resources`() {
        val cases = listOf(
            ExplanationReason.EMERGENCY to R.string.explain_verdict_critical_protected,
            ExplanationReason.SENSITIVE_KEYWORD to R.string.explain_verdict_critical_protected,
            ExplanationReason.CALL_OR_ALARM to R.string.explain_verdict_critical_protected,
            ExplanationReason.CRITICAL_PACKAGE to R.string.explain_verdict_critical_protected,
            ExplanationReason.RULE_IMPORTANT to R.string.explain_verdict_important_rule,
            ExplanationReason.RULE_LOW to R.string.explain_verdict_hidden_rule,
            ExplanationReason.MANUAL_CORRECTION to R.string.explain_verdict_manual,
            ExplanationReason.LEARNING_IMPORTANT to R.string.explain_verdict_important_learning,
            ExplanationReason.LEARNING_HIDDEN to R.string.explain_verdict_hidden_learning,
            ExplanationReason.INSUFFICIENT_DATA to R.string.explain_verdict_learning,
            ExplanationReason.UNKNOWN to R.string.explain_verdict_fallback,
        )
        for ((reason, expected) in cases) {
            assertEquals(
                reason.name,
                expected,
                explanationVerdictRes(Priority.IMPORTANT, UserFacingExplanation(reason)),
            )
        }
    }

    @Test
    fun `habit secondary as primary falls back by tab priority`() {
        assertEquals(
            R.string.explain_verdict_important_learning,
            explanationVerdictRes(Priority.IMPORTANT, UserFacingExplanation(ExplanationReason.OFTEN_OPENS)),
        )
        assertEquals(
            R.string.explain_verdict_hidden_learning,
            explanationVerdictRes(Priority.LOW, UserFacingExplanation(ExplanationReason.OFTEN_DISMISSES)),
        )
        assertEquals(
            R.string.explain_verdict_fallback,
            explanationVerdictRes(Priority.CRITICAL, UserFacingExplanation(ExplanationReason.OFTEN_OPENS)),
        )
    }

    @Test
    fun `reason resources match known string ids`() {
        assertEquals(R.string.explain_reason_emergency, explanationReasonRes(ExplanationReason.EMERGENCY))
        assertEquals(R.string.explain_reason_rule_low, explanationReasonRes(ExplanationReason.RULE_LOW))
        assertEquals(R.string.explain_reason_often_dismisses, explanationReasonRes(ExplanationReason.OFTEN_DISMISSES))
        assertEquals(R.string.explain_reason_unknown, explanationReasonRes(ExplanationReason.UNKNOWN))
    }
}
