package com.hushbox.app.data.repository

import android.content.Context
import android.os.Build
import com.google.firebase.Timestamp
import com.google.firebase.firestore.FirebaseFirestore
import com.hushbox.app.BuildConfig
import com.hushbox.app.backup.BackupSettingsStore
import com.hushbox.app.notification.ProcessingStateStore
import com.hushbox.app.notification.RetentionStore
import com.hushbox.app.security.AppLockStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.tasks.await
import javax.inject.Inject
import javax.inject.Singleton

/** Анонимная диагностика устройства, прикладываемая к отзыву при включённом переключателе —
 * без какого-либо идентификатора пользователя или устройства, только агрегируемые параметры. */
internal fun collectDeviceStats(
    context: Context,
    processingStateStore: ProcessingStateStore,
    retentionStore: RetentionStore,
    appLockStore: AppLockStore,
    backupSettingsStore: BackupSettingsStore,
): Map<String, Any> {
    val displayMetrics = context.resources.displayMetrics
    return mapOf(
        "appVersionName" to BuildConfig.VERSION_NAME,
        "appVersionCode" to BuildConfig.VERSION_CODE,
        "androidSdkInt" to Build.VERSION.SDK_INT,
        "androidRelease" to Build.VERSION.RELEASE,
        "deviceManufacturer" to Build.MANUFACTURER,
        "deviceModel" to Build.MODEL,
        "appLanguage" to processingStateStore.appLanguage.value,
        "appTheme" to processingStateStore.appTheme.value,
        "screenWidthPx" to displayMetrics.widthPixels,
        "screenHeightPx" to displayMetrics.heightPixels,
        "screenDensityDpi" to displayMetrics.densityDpi,
        "processingEnabled" to processingStateStore.enabled.value,
        "processRuleNotifications" to processingStateStore.processRuleNotifications.value,
        "autostartEnabled" to processingStateStore.autostartEnabled.value,
        "showReadNotifications" to processingStateStore.showReadNotifications.value,
        "retentionDays" to retentionStore.retentionDays.value,
        "lockEnabled" to appLockStore.lockEnabled.value,
        "biometricEnabled" to appLockStore.biometricEnabled.value,
        "lockTimeoutMinutes" to appLockStore.lockTimeoutMinutes.value,
        "backupIntervalHours" to backupSettingsStore.intervalHours.value,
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
    private val retentionStore: RetentionStore,
    private val appLockStore: AppLockStore,
    private val backupSettingsStore: BackupSettingsStore,
) : FeedbackRepository {

    override suspend fun submitFeedback(text: String, includeDeviceStats: Boolean) {
        val document = buildMap<String, Any> {
            put("text", text)
            put("timestamp", Timestamp.now())
            if (includeDeviceStats) {
                putAll(
                    collectDeviceStats(
                        context,
                        processingStateStore,
                        retentionStore,
                        appLockStore,
                        backupSettingsStore,
                    ),
                )
            }
        }
        firestore.collection("feedback").add(document).await()
    }
}
