package com.hushbox.app.notification

import android.app.NotificationManager
import android.content.pm.ApplicationInfo
import com.hushbox.app.data.local.NotificationFeatureEntity
import org.junit.Assert.assertEquals
import org.junit.Test

class NotificationClassifierTest {

    @Test
    fun `sensitive keyword always wins regardless of category or channel`() {
        val features = feature(
            appCategory = ApplicationInfo.CATEGORY_GAME,
            channelImportance = NotificationManager.IMPORTANCE_MIN,
            hasSensitiveKeyword = true,
        )
        assertEquals(Priority.CRITICAL, NotificationClassifier.classify(features))
    }

    @Test
    fun `high and default channel importance map to IMPORTANT`() {
        assertEquals(
            Priority.IMPORTANT,
            NotificationClassifier.classify(feature(channelImportance = NotificationManager.IMPORTANCE_HIGH)),
        )
        assertEquals(
            Priority.IMPORTANT,
            NotificationClassifier.classify(feature(channelImportance = NotificationManager.IMPORTANCE_MAX)),
        )
        assertEquals(
            Priority.IMPORTANT,
            NotificationClassifier.classify(feature(channelImportance = NotificationManager.IMPORTANCE_DEFAULT)),
        )
    }

    @Test
    fun `low, min and none channel importance map to LOW`() {
        assertEquals(
            Priority.LOW,
            NotificationClassifier.classify(feature(channelImportance = NotificationManager.IMPORTANCE_LOW)),
        )
        assertEquals(
            Priority.LOW,
            NotificationClassifier.classify(feature(channelImportance = NotificationManager.IMPORTANCE_MIN)),
        )
        assertEquals(
            Priority.LOW,
            NotificationClassifier.classify(feature(channelImportance = NotificationManager.IMPORTANCE_NONE)),
        )
    }

    @Test
    fun `falls back to app category when channel importance is unknown`() {
        assertEquals(
            Priority.LOW,
            NotificationClassifier.classify(
                feature(channelImportance = null, appCategory = ApplicationInfo.CATEGORY_SOCIAL),
            ),
        )
        assertEquals(
            Priority.IMPORTANT,
            NotificationClassifier.classify(
                feature(channelImportance = null, appCategory = ApplicationInfo.CATEGORY_PRODUCTIVITY),
            ),
        )
    }

    @Test
    fun `undefined category and unknown channel default to IMPORTANT, not LOW`() {
        assertEquals(
            Priority.IMPORTANT,
            NotificationClassifier.classify(
                feature(channelImportance = null, appCategory = ApplicationInfo.CATEGORY_UNDEFINED),
            ),
        )
        assertEquals(
            Priority.IMPORTANT,
            NotificationClassifier.classify(feature(channelImportance = null, appCategory = null)),
        )
    }

    private fun feature(
        appCategory: Int? = null,
        channelImportance: Int? = null,
        hasSensitiveKeyword: Boolean = false,
    ) = NotificationFeatureEntity(
        notificationId = 1,
        appCategory = appCategory,
        channelId = null,
        channelImportance = channelImportance,
        hasSensitiveKeyword = hasSensitiveKeyword,
        hourOfDay = 12,
    )
}
