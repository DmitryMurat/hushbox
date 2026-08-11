package com.hushbox.app.notification

import com.hushbox.app.data.local.ClassifierWeightsEntity
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OnlineLogisticRegressionTest {

    private val zeroWeights = ClassifierWeightsEntity(wBias = 0.0, wChannelImportance = 0.0, wCategoryPrior = 0.0, wAffinity = 0.0, updatedAt = 0)

    @Test
    fun `predict with all-zero weights is exactly 0_5 regardless of the vector`() {
        val vector = FeatureVector(bias = 1.0, channelImportanceNorm = 0.8, categoryPrior = 1.0, affinityNorm = 0.9)
        assertEquals(0.5, OnlineLogisticRegression.predict(vector, zeroWeights), 0.0001)
    }

    @Test
    fun `predict matches a hand-computed sigmoid for known weights`() {
        val vector = FeatureVector(bias = 1.0, channelImportanceNorm = 0.6, categoryPrior = 0.0, affinityNorm = 0.5)
        val weights = ClassifierWeightsEntity(wBias = -1.0, wChannelImportance = 2.0, wCategoryPrior = 1.0, wAffinity = 0.0, updatedAt = 0)
        // z = -1.0 + 2.0*0.6 + 1.0*0 + 0.0*0.5 = 0.2
        val expected = 1.0 / (1.0 + Math.exp(-0.2))
        assertEquals(expected, OnlineLogisticRegression.predict(vector, weights), 0.0001)
    }

    @Test
    fun `update moves wChannelImportance the least, wAffinity the most, for an equal-sized error`() {
        // Один и тот же вклад признака (1.0) во всех четырёх слотах по очереди — сравниваем чистый
        // эффект learning rate без интерференции от остальных весов.
        val channelStep = OnlineLogisticRegression.update(
            vector = FeatureVector(bias = 0.0, channelImportanceNorm = 1.0, categoryPrior = 0.0, affinityNorm = 0.0),
            weights = zeroWeights,
            label = 1,
            timestamp = 1_000,
        )
        val categoryStep = OnlineLogisticRegression.update(
            vector = FeatureVector(bias = 0.0, channelImportanceNorm = 0.0, categoryPrior = 1.0, affinityNorm = 0.0),
            weights = zeroWeights,
            label = 1,
            timestamp = 1_000,
        )
        val affinityStep = OnlineLogisticRegression.update(
            vector = FeatureVector(bias = 0.0, channelImportanceNorm = 0.0, categoryPrior = 0.0, affinityNorm = 1.0),
            weights = zeroWeights,
            label = 1,
            timestamp = 1_000,
        )

        // predicted (все веса 0) = 0.5, error = 1 - 0.5 = 0.5
        assertEquals(0.01, channelStep.wChannelImportance, 0.0001) // 0.02 * 0.5
        assertEquals(0.05, categoryStep.wCategoryPrior, 0.0001) // 0.1 * 0.5
        assertEquals(0.1, affinityStep.wAffinity, 0.0001) // 0.2 * 0.5
        assertTrue(affinityStep.wAffinity > categoryStep.wCategoryPrior)
        assertTrue(categoryStep.wCategoryPrior > channelStep.wChannelImportance)
    }

    @Test
    fun `update moves the weight toward matching a negative label`() {
        val vector = FeatureVector(bias = 1.0, channelImportanceNorm = 1.0, categoryPrior = 0.0, affinityNorm = 0.0)

        val updated = OnlineLogisticRegression.update(vector, zeroWeights, label = 0, timestamp = 1_000)

        // error = 0 - 0.5 = -0.5, wChannelImportance += 0.02 * -0.5 * 1.0 = -0.01
        assertEquals(-0.01, updated.wChannelImportance, 0.0001)
    }

    @Test
    fun `update with learningRateMultiplier scales the step proportionally`() {
        val vector = FeatureVector(bias = 1.0, channelImportanceNorm = 0.0, categoryPrior = 0.0, affinityNorm = 0.0)

        val defaultStep = OnlineLogisticRegression.update(vector, zeroWeights, label = 1, timestamp = 1_000)
        val tripledStep = OnlineLogisticRegression.update(vector, zeroWeights, label = 1, timestamp = 1_000, learningRateMultiplier = 3.0)

        assertEquals(defaultStep.wBias * 3.0, tripledStep.wBias, 0.0001)
    }

    @Test
    fun `update clamps weights to the configured range`() {
        val vector = FeatureVector(bias = 1.0, channelImportanceNorm = 0.0, categoryPrior = 0.0, affinityNorm = 0.0)
        val nearMaxWeights = zeroWeights.copy(wBias = 9.9)

        val updated = OnlineLogisticRegression.update(vector, nearMaxWeights, label = 1, timestamp = 1_000, learningRateMultiplier = 1_000_000.0)

        assertEquals(10.0, updated.wBias, 0.0001)
    }

    @Test
    fun `repeated updates on a consistent example converge the prediction toward the label`() {
        val vector = FeatureVector(bias = 1.0, channelImportanceNorm = 0.0, categoryPrior = 1.0, affinityNorm = 0.0)
        var weights = zeroWeights

        repeat(1_000) {
            weights = OnlineLogisticRegression.update(vector, weights, label = 1, timestamp = 0)
        }

        val finalPrediction = OnlineLogisticRegression.predict(vector, weights)
        assertTrue("expected prediction close to 1, was $finalPrediction", abs(1.0 - finalPrediction) < 0.01)
    }
}
