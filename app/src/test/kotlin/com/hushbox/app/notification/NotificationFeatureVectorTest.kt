package com.hushbox.app.notification

import android.app.NotificationManager
import android.content.pm.ApplicationInfo
import com.hushbox.app.data.local.NotificationFeatureEntity
import org.junit.Assert.assertEquals
import org.junit.Test

class NotificationFeatureVectorTest {

    @Test
    fun `bias is always 1_0`() {
        val vector = NotificationFeatureVector.from(feature(), affinityScore = null)
        assertEquals(1.0, vector.bias, 0.0001)
    }

    @Test
    fun `channelImportanceNorm divides by 5, or defaults to 0_5 when unknown`() {
        val known = NotificationFeatureVector.from(feature(channelImportance = NotificationManager.IMPORTANCE_HIGH), affinityScore = null)
        assertEquals(0.8, known.channelImportanceNorm, 0.0001)

        val unknown = NotificationFeatureVector.from(feature(channelImportance = null), affinityScore = null)
        assertEquals(0.5, unknown.channelImportanceNorm, 0.0001)
    }

    @Test
    fun `positive categoryPrior delegates to the shared categoryPrior bucket function`() {
        val productivity = NotificationFeatureVector.from(feature(appCategory = ApplicationInfo.CATEGORY_PRODUCTIVITY), affinityScore = null)
        assertEquals(categoryPrior(ApplicationInfo.CATEGORY_PRODUCTIVITY), productivity.categoryPrior, 0.0001)

        val undefined = NotificationFeatureVector.from(feature(appCategory = ApplicationInfo.CATEGORY_UNDEFINED), affinityScore = null)
        assertEquals(0.0, undefined.categoryPrior, 0.0001)
    }

    @Test
    fun `negative categoryPrior is gated until the app has been dismissed a few times`() {
        // Первое уведомление шумной категории (соцсети/игры/медиа/новости) не должно сразу
        // прятаться из-за категории — нужно накопить несколько смахиваний этого приложения.
        val freshApp = NotificationFeatureVector.from(
            feature(appCategory = ApplicationInfo.CATEGORY_SOCIAL),
            affinityScore = null,
            dismissals = 0,
        )
        assertEquals(0.0, freshApp.categoryPrior, 0.0001)

        val repeatedlyDismissed = NotificationFeatureVector.from(
            feature(appCategory = ApplicationInfo.CATEGORY_SOCIAL),
            affinityScore = null,
            dismissals = 2,
        )
        assertEquals(categoryPrior(ApplicationInfo.CATEGORY_SOCIAL), repeatedlyDismissed.categoryPrior, 0.0001)
    }

    @Test
    fun `affinityNorm passes through the provided score, or defaults to 0_5 when unknown`() {
        val known = NotificationFeatureVector.from(feature(), affinityScore = 0.75)
        assertEquals(0.75, known.affinityNorm, 0.0001)

        val unknown = NotificationFeatureVector.from(feature(), affinityScore = null)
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
