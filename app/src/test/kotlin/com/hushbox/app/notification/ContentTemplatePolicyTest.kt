package com.hushbox.app.notification

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ContentTemplatePolicyTest {

    @Test
    fun `a channel with fewer than the minimum notifications is never high-entropy`() {
        assertFalse(ContentTemplatePolicy.isHighEntropy(total = 19, distinctTemplates = 19))
        assertFalse(ContentTemplatePolicy.isHighEntropy(total = 0, distinctTemplates = 0))
    }

    @Test
    fun `a channel of unique texts is high-entropy once it has enough samples`() {
        assertTrue(ContentTemplatePolicy.isHighEntropy(total = 20, distinctTemplates = 20))
        assertTrue(ContentTemplatePolicy.isHighEntropy(total = 40, distinctTemplates = 38))
    }

    @Test
    fun `a channel with a handful of repeating templates is not high-entropy`() {
        assertFalse(ContentTemplatePolicy.isHighEntropy(total = 20, distinctTemplates = 3))
        assertFalse(ContentTemplatePolicy.isHighEntropy(total = 200, distinctTemplates = 8))
    }

    @Test
    fun `already promoted templates stay tracked even in a high-entropy channel`() {
        assertTrue(
            ContentTemplatePolicy.shouldTrackTemplate(
                alreadyPromoted = true,
                notificationsWithThisTemplate = 1,
                totalInChannel = 50,
                distinctTemplates = 50,
            ),
        )
    }

    @Test
    fun `a first-seen fingerprint is not tracked`() {
        assertFalse(
            ContentTemplatePolicy.shouldTrackTemplate(
                alreadyPromoted = false,
                notificationsWithThisTemplate = 1,
                totalInChannel = 5,
                distinctTemplates = 5,
            ),
        )
    }

    @Test
    fun `a repeated fingerprint is tracked before the channel looks high-entropy`() {
        assertTrue(
            ContentTemplatePolicy.shouldTrackTemplate(
                alreadyPromoted = false,
                notificationsWithThisTemplate = 2,
                totalInChannel = 5,
                distinctTemplates = 2,
            ),
        )
    }

    @Test
    fun `unique telegram-like repeats are not tracked once the channel is high-entropy`() {
        assertFalse(
            ContentTemplatePolicy.shouldTrackTemplate(
                alreadyPromoted = false,
                notificationsWithThisTemplate = 2,
                totalInChannel = 30,
                distinctTemplates = 29,
            ),
        )
    }
}
