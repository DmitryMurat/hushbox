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
    fun `categoryPrior delegates to the shared categoryPrior bucket function`() {
        val social = NotificationFeatureVector.from(feature(appCategory = ApplicationInfo.CATEGORY_SOCIAL), affinityScore = null)
        assertEquals(categoryPrior(ApplicationInfo.CATEGORY_SOCIAL), social.categoryPrior, 0.0001)

        val undefined = NotificationFeatureVector.from(feature(appCategory = ApplicationInfo.CATEGORY_UNDEFINED), affinityScore = null)
        assertEquals(0.0, undefined.categoryPrior, 0.0001)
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
