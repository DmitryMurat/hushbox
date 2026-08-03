package com.hushbox.app.notification

import com.hushbox.app.data.local.ClassifierWeightsEntity
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExplainabilityTest {

    @Test
    fun `ranks contributions by absolute value, largest first`() {
        val vector = FeatureVector(bias = 1.0, channelImportanceNorm = 0.1, categoryPrior = 1.0, affinityNorm = 0.0)
        val weights = ClassifierWeightsEntity(
            wBias = 0.0,
            wChannelImportance = 10.0, // contribution = 1.0
            wCategoryPrior = 5.0, // contribution = 5.0 - largest
            wAffinity = 100.0, // contribution = 0.0 (affinityNorm is 0)
            updatedAt = 0,
        )

        val ranked = Explainability.explain(vector, weights)

        assertEquals("категория приложения", ranked.first().label)
        assertTrue(abs(ranked[0].contribution) >= abs(ranked[1].contribution))
        assertTrue(abs(ranked[1].contribution) >= abs(ranked[2].contribution))
    }

    @Test
    fun `topReasons labels positive contributions as vazhno and negative as nevazhno`() {
        val vector = FeatureVector(bias = 1.0, channelImportanceNorm = 1.0, categoryPrior = -1.0, affinityNorm = 0.5)
        val weights = ClassifierWeightsEntity(
            wBias = 0.0,
            wChannelImportance = 5.0, // positive contribution
            wCategoryPrior = 5.0, // categoryPrior is -1.0, so contribution is negative
            wAffinity = 0.0,
            updatedAt = 0,
        )

        val reasons = Explainability.topReasons(vector, weights, limit = 2)

        assertEquals(2, reasons.size)
        assertTrue(reasons.any { it.contains("важность канала") && it.endsWith("важно") })
        assertTrue(reasons.any { it.contains("категория приложения") && it.endsWith("неважно") })
    }

    @Test
    fun `bias is never part of the explanation`() {
        val vector = FeatureVector(bias = 1.0, channelImportanceNorm = 0.0, categoryPrior = 0.0, affinityNorm = 0.0)
        val weights = ClassifierWeightsEntity(wBias = 999.0, wChannelImportance = 0.0, wCategoryPrior = 0.0, wAffinity = 0.0, updatedAt = 0)

        val ranked = Explainability.explain(vector, weights)

        assertEquals(3, ranked.size)
        assertTrue(ranked.none { it.label.contains("bias", ignoreCase = true) })
    }
}
