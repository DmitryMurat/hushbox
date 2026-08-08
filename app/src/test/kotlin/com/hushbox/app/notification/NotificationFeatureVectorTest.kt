package com.hushbox.app.notification

import android.app.NotificationManager
import android.content.pm.ApplicationInfo
import com.hushbox.app.data.local.NotificationFeatureEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationFeatureVectorTest {

    @Test
    fun `bias is always 1_0`() {
        val vector = NotificationFeatureVector.from(feature())
        assertEquals(1.0, vector.bias, 0.0001)
    }

    @Test
    fun `channelImportanceNorm divides by 5, or defaults to 0_5 when unknown`() {
        val known = NotificationFeatureVector.from(feature(channelImportance = NotificationManager.IMPORTANCE_HIGH))
        assertEquals(0.8, known.channelImportanceNorm, 0.0001)

        val unknown = NotificationFeatureVector.from(feature(channelImportance = null))
        assertEquals(0.5, unknown.channelImportanceNorm, 0.0001)
    }

    @Test
    fun `positive categoryPrior delegates to the shared categoryPrior bucket function`() {
        val productivity = NotificationFeatureVector.from(feature(appCategory = ApplicationInfo.CATEGORY_PRODUCTIVITY))
        assertEquals(categoryPrior(ApplicationInfo.CATEGORY_PRODUCTIVITY), productivity.categoryPrior, 0.0001)

        val undefined = NotificationFeatureVector.from(feature(appCategory = ApplicationInfo.CATEGORY_UNDEFINED))
        assertEquals(0.0, undefined.categoryPrior, 0.0001)
    }

    @Test
    fun `negative categoryPrior fades in smoothly with confidence, not a binary threshold`() {
        // Первое уведомление шумной категории (соцсети/игры/медиа/новости) не должно сразу
        // прятаться из-за категории — нужна накопленная статистика по этой паре приложение+канал.
        val freshApp = NotificationFeatureVector.from(
            feature(appCategory = ApplicationInfo.CATEGORY_SOCIAL),
            opens = 0.0,
            dismissals = 0.0,
        )
        assertEquals(0.0, freshApp.categoryPrior, 0.0001)

        // По мере накопления событий (не только смахиваний — открытий тоже) декларируемая
        // категория проявляется всё сильнее, но никогда резким скачком.
        val someHistory = NotificationFeatureVector.from(
            feature(appCategory = ApplicationInfo.CATEGORY_SOCIAL),
            opens = 0.0,
            dismissals = 2.0,
        )
        val expectedConfidence = AffinitySmoothing.confidence(0.0, 2.0)
        assertEquals(categoryPrior(ApplicationInfo.CATEGORY_SOCIAL) * expectedConfidence, someHistory.categoryPrior, 0.0001)
        assertTrue(someHistory.categoryPrior < 0.0)
        assertTrue(someHistory.categoryPrior > categoryPrior(ApplicationInfo.CATEGORY_SOCIAL))
    }

    @Test
    fun `positive categoryPrior is never gated by confidence`() {
        val withHistory = NotificationFeatureVector.from(
            feature(appCategory = ApplicationInfo.CATEGORY_PRODUCTIVITY),
            opens = 0.0,
            dismissals = 5.0,
        )
        assertEquals(categoryPrior(ApplicationInfo.CATEGORY_PRODUCTIVITY), withHistory.categoryPrior, 0.0001)
    }

    @Test
    fun `channelImportanceNorm blends toward smoothed affinity as confidence grows`() {
        val fresh = NotificationFeatureVector.from(feature(channelImportance = NotificationManager.IMPORTANCE_HIGH))
        assertEquals(0.8, fresh.channelImportanceNorm, 0.0001)

        // Заявленный высокий приоритет канала, но пользователь стабильно его смахивает —
        // эффективная важность канала должна сдвигаться в сторону низкого affinity, а не
        // оставаться равной декларации.
        val consistentlyDismissed = NotificationFeatureVector.from(
            feature(channelImportance = NotificationManager.IMPORTANCE_HIGH),
            opens = 0.0,
            dismissals = 10.0,
        )
        assertTrue(consistentlyDismissed.channelImportanceNorm < 0.8)
    }

    @Test
    fun `affinityNorm delegates to AffinitySmoothing given the opens+dismissals counts`() {
        val withHistory = NotificationFeatureVector.from(feature(), opens = 3.0, dismissals = 1.0)
        assertEquals(AffinitySmoothing.smoothedScore(3.0, 1.0), withHistory.affinityNorm, 0.0001)

        val unknown = NotificationFeatureVector.from(feature())
        assertEquals(0.5, unknown.affinityNorm, 0.0001)
    }

    private fun feature(appCategory: Int? = null, channelImportance: Int? = null) = NotificationFeatureEntity(
        notificationId = 1,
        appCategory = appCategory,
        channelId = null,
        channelImportance = channelImportance,
        hasSensitiveKeyword = false,
        hourOfDay = 12,
    )
}
