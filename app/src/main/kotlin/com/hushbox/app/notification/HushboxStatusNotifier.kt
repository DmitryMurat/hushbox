package com.hushbox.app.notification

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.hushbox.app.R
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.di.ApplicationScope
import com.hushbox.app.ui.EXTRA_TARGET_PRIORITY
import com.hushbox.app.ui.MainActivity
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

internal const val STATUS_NOTIFICATION_ID = 1

/**
 * Application-scope наблюдатель (не привязан к жизненному циклу MainActivity, иначе счётчик не
 * обновлялся бы, пока приложение свёрнуто) — постоянная сводка непрочитанных по приоритету в
 * статус-баре. Обычное ongoing-уведомление, не foreground service (см. ARCHITECTURE.md, решение №23).
 */
@Singleton
class HushboxStatusNotifier @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: NotificationRepository,
    private val processingStateStore: ProcessingStateStore,
    @ApplicationScope private val applicationScope: CoroutineScope,
) {
    fun start() {
        applicationScope.launch {
            combine(repository.observeAll(), processingStateStore.enabled) { notifications, enabled -> notifications to enabled }
                .collect { (notifications, enabled) -> updateNotification(notifications, enabled) }
        }
    }

    /** Принудительный repost текущего снимка — например, если пользователь смахнул собственное уведомление вручную. */
    suspend fun refresh() {
        updateNotification(repository.observeAll().first(), processingStateStore.enabled.value)
    }

    // internal, а не private — чтобы юнит-тест мог прогнать подсчёт по приоритетам и сборку
    // уведомления напрямую, без гонки с Flow из observeAll()/collect() в start().
    internal suspend fun updateNotification(notifications: List<NotificationEntity>, enabled: Boolean = true) {
        val manager = NotificationManagerCompat.from(context)
        if (!enabled) {
            manager.cancel(STATUS_NOTIFICATION_ID)
            return
        }

        var critical = 0
        var important = 0
        var low = 0
        for (notification in notifications) {
            if (notification.isRead) continue
            if (notification.title.isNullOrBlank() && notification.text.isNullOrBlank()) continue
            // Системные (isUnhideable) не участвуют в счётчике сводки — с ними всё равно ничего
            // нельзя сделать, отдельная вкладка "Системные" не имеет соответствующего badge.
            if (notification.isSystem) continue
            val pinnedPriority = repository.getPinnedPriority(notification.packageName)
            val isCriticalPackage = repository.isCriticalPackage(notification.packageName)
            val features = repository.getFeatures(notification.id)
            if (features == null) {
                when (notification.correctedPriority ?: pinnedPriority ?: Priority.IMPORTANT) {
                    Priority.CRITICAL -> critical++
                    Priority.IMPORTANT -> important++
                    Priority.LOW -> low++
                    Priority.SYSTEM -> Unit
                }
                continue
            }
            // Тот же classifyFromScore, что и в NotificationListViewModel.toListItem — счётчик в
            // шторке должен всегда совпадать с тем, что видно во вкладках, а не считаться заново
            // по live-весам: иначе одна ручная коррекция могла бы задним числом сдвинуть и эти цифры.
            when (
                NotificationClassifier.classifyFromScore(
                    features,
                    notification.score,
                    pinnedPriority,
                    notification.correctedPriority,
                    isCriticalPackage = isCriticalPackage,
                )
            ) {
                Priority.CRITICAL -> critical++
                Priority.IMPORTANT -> important++
                Priority.LOW -> low++
                Priority.SYSTEM -> Unit
            }
        }

        // Открываем первую вкладку, где есть непрочитанные, в порядке CRITICAL - IMPORTANT - LOW,
        // а не всегда CRITICAL — иначе если непрочитанное только в LOW, пользователь попадал бы
        // на пустую вкладку CRITICAL и не понимал, куда идти дальше.
        val targetPriority = when {
            critical > 0 -> Priority.CRITICAL
            important > 0 -> Priority.IMPORTANT
            low > 0 -> Priority.LOW
            else -> Priority.CRITICAL
        }
        val contentIntent = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).putExtra(EXTRA_TARGET_PRIORITY, targetPriority.name),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val notification = NotificationCompat.Builder(context, STATUS_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.app_name))
            .setContentText("🔴 $critical · 🟡 $important · 🟢 $low")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(contentIntent)
            .build()

        if (!manager.areNotificationsEnabled()) return
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        manager.notify(STATUS_NOTIFICATION_ID, notification)
    }
}
