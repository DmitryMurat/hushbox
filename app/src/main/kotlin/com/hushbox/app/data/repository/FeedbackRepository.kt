package com.hushbox.app.data.repository

import android.content.Context
import android.os.Build
import com.google.firebase.Timestamp
import com.google.firebase.firestore.FirebaseFirestore
import com.hushbox.app.BuildConfig
import com.hushbox.app.notification.ProcessingStateStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.tasks.await
import javax.inject.Inject
import javax.inject.Singleton

/** Анонимная диагностика устройства, прикладываемая к отзыву при включённом переключателе —
 * без какого-либо идентификатора пользователя или устройства, только агрегируемые параметры. */
private fun collectDeviceStats(context: Context, processingStateStore: ProcessingStateStore): Map<String, Any> {
    val displayMetrics = context.resources.displayMetrics
    return mapOf(
        "appVersionName" to BuildConfig.VERSION_NAME,
        "appVersionCode" to BuildConfig.VERSION_CODE,
        "androidSdkInt" to Build.VERSION.SDK_INT,
        "androidRelease" to Build.VERSION.RELEASE,
        "deviceManufacturer" to Build.MANUFACTURER,
        "deviceModel" to Build.MODEL,
        "appLanguage" to processingStateStore.appLanguage.value,
        "screenWidthPx" to displayMetrics.widthPixels,
        "screenHeightPx" to displayMetrics.heightPixels,
        "screenDensityDpi" to displayMetrics.densityDpi,
        "processingEnabled" to processingStateStore.enabled.value,
        "allowlistProcessingEnabled" to processingStateStore.allowlistProcessingEnabled.value,
        "criticalAppsProcessingEnabled" to processingStateStore.criticalAppsProcessingEnabled.value,
    )
}

interface FeedbackRepository {
    suspend fun submitFeedback(text: String, includeDeviceStats: Boolean)
}

@Singleton
class FeedbackRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val firestore: FirebaseFirestore,
    private val processingStateStore: ProcessingStateStore,
) : FeedbackRepository {

    override suspend fun submitFeedback(text: String, includeDeviceStats: Boolean) {
        val document = buildMap<String, Any> {
            put("text", text)
            put("timestamp", Timestamp.now())
            if (includeDeviceStats) {
                putAll(collectDeviceStats(context, processingStateStore))
            }
        }
        firestore.collection("feedback").add(document).await()
    }
}
