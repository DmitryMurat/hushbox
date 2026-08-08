package com.hushbox.app.data.local

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AffinityDecayTest {

    private val dayMs = 24 * 60 * 60 * 1000L

    @Test
    fun `factor is 1 when no time has elapsed`() {
        assertEquals(1.0, AffinityDecay.factor(previousUpdatedAt = 1_000, timestamp = 1_000), 0.0001)
    }

    @Test
    fun `factor is 0_5 after exactly one half-life`() {
        assertEquals(0.5, AffinityDecay.factor(previousUpdatedAt = 0, timestamp = 30 * dayMs), 0.0001)
    }

    @Test
    fun `factor is 0_25 after two half-lives`() {
        assertEquals(0.25, AffinityDecay.factor(previousUpdatedAt = 0, timestamp = 60 * dayMs), 0.0001)
    }

    @Test
    fun `factor decreases monotonically as elapsed time grows`() {
        val soon = AffinityDecay.factor(previousUpdatedAt = 0, timestamp = 1 * dayMs)
        val later = AffinityDecay.factor(previousUpdatedAt = 0, timestamp = 10 * dayMs)
        assertTrue(soon > later)
        assertTrue(later > 0.0)
    }

    @Test
    fun `a timestamp before previousUpdatedAt is treated as no elapsed time, not a boost`() {
        assertEquals(1.0, AffinityDecay.factor(previousUpdatedAt = 10_000, timestamp = 5_000), 0.0001)
    }
}
