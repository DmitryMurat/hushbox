package com.hushbox.app.notification

import org.junit.Assert.assertEquals
import org.junit.Test

class RatingShadeTest {

    @Test
    fun `first visible LOW is stored and listed as IMPORTANT`() {
        val action = ratingShadeAction(
            modelPriority = Priority.LOW,
            isBlacklisted = false,
            quietModeMuted = false,
            userDismissals = 0.0,
        )
        val stored = storedPriorityForShade(Priority.LOW, action)

        assertEquals(ShadeAction.LEAVE, action)
        assertEquals(Priority.IMPORTANT, stored)
        assertEquals(
            Priority.IMPORTANT,
            listPriorityForShade(
                scorePriority = Priority.LOW,
                correctedPriority = null,
                rulePriority = null,
                classifiedPriority = stored,
            ),
        )
    }

    @Test
    fun `LOW after a dismissal stays hidden in the list`() {
        val action = ratingShadeAction(
            modelPriority = Priority.LOW,
            isBlacklisted = false,
            quietModeMuted = false,
            userDismissals = 1.0,
        )
        val stored = storedPriorityForShade(Priority.LOW, action)

        assertEquals(ShadeAction.SNOOZE, action)
        assertEquals(Priority.LOW, stored)
        assertEquals(
            Priority.LOW,
            listPriorityForShade(
                scorePriority = Priority.LOW,
                correctedPriority = null,
                rulePriority = null,
                classifiedPriority = stored,
            ),
        )
    }

    @Test
    fun `a live LOW rule is not promoted by an IMPORTANT shade snapshot`() {
        assertEquals(
            Priority.LOW,
            listPriorityForShade(
                scorePriority = Priority.LOW,
                correctedPriority = null,
                rulePriority = Priority.LOW,
                classifiedPriority = Priority.IMPORTANT,
            ),
        )
    }

    @Test
    fun `a rating-snoozed notification stays hidden even if classifiedPriority is stale IMPORTANT`() {
        assertEquals(
            Priority.LOW,
            listPriorityForShade(
                scorePriority = Priority.LOW,
                correctedPriority = null,
                rulePriority = null,
                classifiedPriority = Priority.IMPORTANT,
                ratingSnoozed = true,
            ),
        )
    }
}
