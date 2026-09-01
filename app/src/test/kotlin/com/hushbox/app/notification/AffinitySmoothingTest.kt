package com.hushbox.app.notification

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AffinitySmoothingTest {

    @Test
    fun `smoothedScore is neutral 0_5 with no events`() {
        assertEquals(0.5, AffinitySmoothing.smoothedScore(opens = 0.0, dismissals = 0.0), 0.0001)
    }

    @Test
    fun `smoothedScore does not jump to the extremes on a single event`() {
        // Сырое opens/(opens+dismissals) дало бы здесь 1.0 и 0.0 — сглаживание должно удержать
        // обе точки заметно ближе к нейтральным 0.5, чем сырое отношение.
        val singleOpen = AffinitySmoothing.smoothedScore(opens = 1.0, dismissals = 0.0)
        val singleDismiss = AffinitySmoothing.smoothedScore(opens = 0.0, dismissals = 1.0)

        assertTrue(singleOpen in 0.5..0.99)
        assertTrue(singleDismiss in 0.01..0.5)
    }

    @Test
    fun `smoothedScore converges toward the raw ratio as events accumulate`() {
        val fewEvents = AffinitySmoothing.smoothedScore(opens = 1.0, dismissals = 0.0)
        val manyEvents = AffinitySmoothing.smoothedScore(opens = 100.0, dismissals = 0.0)

        assertTrue(manyEvents > fewEvents)
        assertTrue(manyEvents > 0.99)
    }

    @Test
    fun `confidence is 0 with no events`() {
        assertEquals(0.0, AffinitySmoothing.confidence(opens = 0.0, dismissals = 0.0), 0.0001)
    }

    @Test
    fun `confidence grows monotonically with total events, from either opens or dismissals`() {
        val none = AffinitySmoothing.confidence(opens = 0.0, dismissals = 0.0)
        val fewOpens = AffinitySmoothing.confidence(opens = 2.0, dismissals = 0.0)
        val fewDismissals = AffinitySmoothing.confidence(opens = 0.0, dismissals = 2.0)
        val many = AffinitySmoothing.confidence(opens = 50.0, dismissals = 50.0)

        assertTrue(fewOpens > none)
        assertTrue(fewDismissals > none)
        assertEquals(fewOpens, fewDismissals, 0.0001) // общее число событий, не направление, определяет confidence
        assertTrue(many > fewOpens)
    }

    @Test
    fun `confidence approaches but never reaches 1`() {
        val nearlyMaxed = AffinitySmoothing.confidence(opens = 100_000.0, dismissals = 0.0)
        assertTrue(nearlyMaxed < 1.0)
        assertTrue(nearlyMaxed > 0.99)
    }

    @Test
    fun `disagreement is 1 when opens and dismissals are balanced and 0 at the extremes`() {
        assertEquals(1.0, AffinitySmoothing.disagreement(opens = 0.0, dismissals = 0.0), 0.0001)
        assertEquals(1.0, AffinitySmoothing.disagreement(opens = 10.0, dismissals = 10.0), 0.0001)
        assertEquals(0.0, AffinitySmoothing.disagreement(opens = 100.0, dismissals = 0.0), 0.0001)
        assertEquals(0.0, AffinitySmoothing.disagreement(opens = 0.0, dismissals = 100.0), 0.0001)
    }

    @Test
    fun `effectiveChannelConfidence is 0 for a perfectly mixed channel even after many events`() {
        assertEquals(
            0.0,
            AffinitySmoothing.effectiveChannelConfidence(opens = 20.0, dismissals = 20.0),
            0.0001,
        )
    }

    @Test
    fun `effectiveChannelConfidence stays high when the user always dismisses`() {
        val raw = AffinitySmoothing.confidence(opens = 0.0, dismissals = 20.0)
        val effective = AffinitySmoothing.effectiveChannelConfidence(opens = 0.0, dismissals = 20.0)
        assertTrue(effective > 0.7)
        assertTrue(effective <= raw)
    }
}
