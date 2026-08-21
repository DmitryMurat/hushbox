package com.hushbox.app.notification

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.glance.appwidget.updateAll
import com.hushbox.app.R
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.repository.AppWhitelistRuleRepository
import com.hushbox.app.data.repository.ClassifierDataRepository
import com.hushbox.app.data.repository.CriticalPackageRepository
import com.hushbox.app.data.repository.findEnabledRulePriorityInMemory
import com.hushbox.app.data.repository.gateRulePriority
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.di.ApplicationScope
import com.hushbox.app.ui.EXTRA_FROM_SHADE
import com.hushbox.app.ui.MainActivity
import com.hushbox.app.widget.HiddenCountWidget
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

internal const val STATUS_NOTIFICATION_ID = 1

/** Запас поверх «сегодня» с любым часовым поясом — точная граница «начала дня» всё равно
 * отфильтровывается в [HushboxStatusNotifier.countLow] по [java.time.LocalDate]; здесь достаточно
 * не грузить бесконечно растущую историю целиком. */
private const val STATUS_WINDOW_MS = 2 * 24 * 60 * 60 * 1000L

/** Жирная точка по центру строки — префикс к заголовку статус-уведомления, пока есть непрочитанные "Скрытые". */
private const val UNREAD_TITLE_MARKER = "●"

/** Сглаживает серию быстрых вставок/изменений в течение долей секунды (например, несколько
 * уведомлений от разных приложений почти одновременно) в один пересчёт [HushboxStatusNotifier.countLow]
 * вместо одного пересчёта на каждую промежуточную эмиссию [NotificationRepository.observeRecent]. */
private const val STATUS_DEBOUNCE_MS = 300L

/**
 * Application-scope наблюдатель (не привязан к жизненному циклу MainActivity, иначе счётчик не
 * обновлялся бы, пока приложение свёрнуто) — постоянная сводка непрочитанных по приоритету в
 * статус-баре. Обычное ongoing-уведомление, не foreground service (см. ARCHITECTURE.md, решение №23).
 */
@Singleton
class HushboxStatusNotifier @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: NotificationRepository,
    private val classifierDataRepository: ClassifierDataRepository,
    private val appWhitelistRuleRepository: AppWhitelistRuleRepository,
    private val criticalPackageRepository: CriticalPackageRepository,
    private val processingStateStore: ProcessingStateStore,
    @ApplicationScope private val applicationScope: CoroutineScope,
) {
    fun start() {
        applicationScope.launch {
            combine(
                repository.observeRecent(STATUS_WINDOW_MS),
                processingStateStore.enabled,
                processingStateStore.appLanguage,
            ) { notifications, enabled, _ -> notifications to enabled }
                .debounce(STATUS_DEBOUNCE_MS)
                .collect { (notifications, enabled) -> updateNotification(notifications, enabled) }
        }
    }

    /** Принудительный repost текущего снимка — например, если пользователь смахнул собственное уведомление вручную. */
    suspend fun refresh() {
        updateNotification(repository.observeRecent(STATUS_WINDOW_MS).first(), processingStateStore.enabled.value)
    }

    /** Есть ли хотя бы одно непрочитанное сегодняшнее уведомление с приоритетом «Скрытые» (LOW) —
     * используется при открытии приложения по тапу на статус-уведомление, чтобы решить, открывать
     * ли сразу вкладку «Скрытые» (см. MainActivity.resolveLaunchTarget). */
    suspend fun hasUnreadHidden(): Boolean = countLow(repository.observeRecent(STATUS_WINDOW_MS).first()).unread > 0

    /** Общее число сегодняшних уведомлений с приоритетом «Скрытые» (LOW), независимо от того,
     * прочитаны они или нет — используется виджетом главного экрана. */
    suspend fun countHiddenToday(): Int = countLow(repository.observeRecent(STATUS_WINDOW_MS).first()).today

    // internal, а не private — чтобы юнит-тест мог прогнать подсчёт по приоритетам и сборку
    // уведомления напрямую, без гонки с Flow из observeAll()/collect() в start().
    internal suspend fun updateNotification(notifications: List<NotificationEntity>, enabled: Boolean = true) {
        // Best-effort и не suspend-await здесь: GlanceAppWidgetManager внутри уходит на реальный
        // Dispatchers.IO (не виртуальный тестовый), поэтому await'ing прямо тут ломал бы
        // advanceUntilIdle() в тестах и — что важнее в проде — мог бы задержать/сорвать публикацию
        // самого статус-уведомления, если с виджетом что-то пойдёт не так. Виджет читает count
        // заново через AppEntryPoint при каждом updateAll — здесь достаточно попросить
        // перерисоваться. No-op, если на главном экране нет ни одного экземпляра виджета.
        applicationScope.launch { HiddenCountWidget().updateAll(context) }

        val manager = NotificationManagerCompat.from(context)
        if (!enabled) {
            manager.cancel(STATUS_NOTIFICATION_ID)
            return
        }

        val (lowToday, lowTodayUnread) = countLow(notifications)

        val contentIntent = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java)
                .putExtra(EXTRA_FROM_SHADE, true)
                .setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        // BroadcastReceiver, а не Activity — нажатие не должно открывать UI, только приостановить
        // перехват (см. NotificationDisableReceiver).
        val disableIntent = PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, NotificationDisableReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        // Локализованный контекст, а не @ApplicationContext — тот закеширован при старте процесса
        // (HushboxApp.attachBaseContext) и не подхватывает смену языка в Настройках без перезапуска.
        val localizedContext = processingStateStore.localizedContext()
        // Пересоздание канала с тем же ID — дешёвая идемпотентная операция, обновляющая его
        // название/описание (видны в "О уведомлении" → настройки канала) на актуальный язык.
        ensureStatusChannel(localizedContext)

        val summaryLine = localizedContext.resources.getQuantityString(R.plurals.status_hidden_today, lowToday, lowToday)
        val style = NotificationCompat.InboxStyle().addLine(summaryLine)
        if (lowTodayUnread > 0) {
            style.addLine(
                localizedContext.resources.getQuantityString(
                    R.plurals.status_tap_to_see_new,
                    lowTodayUnread,
                    lowTodayUnread,
                ),
            )
        }

        val baseTitle = localizedContext.getString(R.string.status_notification_title)
        val title = if (lowTodayUnread > 0) "$UNREAD_TITLE_MARKER $baseTitle" else baseTitle

        val notification = NotificationCompat.Builder(context, STATUS_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(summaryLine)
            .setStyle(style)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(contentIntent)
            .addAction(
                NotificationCompat.Action.Builder(
                    R.drawable.ic_notification,
                    localizedContext.getString(R.string.status_notification_action_disable),
                    disableIntent,
                ).build(),
            )
            .build()

        if (!manager.areNotificationsEnabled()) return
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        manager.notify(STATUS_NOTIFICATION_ID, notification)
    }

    private data class LowCounts(val today: Int, val unread: Int)

    private suspend fun countLow(notifications: List<NotificationEntity>): LowCounts {
        val startOfDayMillis = LocalDate.now(ZoneId.systemDefault())
            .atStartOfDay(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()
        val processRuleNotifications = processingStateStore.processRuleNotifications.value

        // Батч вместо запроса на каждое уведомление в цикле ниже: раньше на каждую строку уходило
        // до 4 отдельных suspend DAO-вызовов (2 на critical/emergency, 1 на features, 1 на правило) —
        // здесь то же самое одним запросом на весь список.
        val criticalPackages = criticalPackageRepository.observeCriticalPackages().first()
        val criticalPackageNames = criticalPackages.map { it.packageName }.toSet()
        val emergencyPackageNames = criticalPackages.filter { it.appType == CriticalAppType.EMERGENCY }.map { it.packageName }.toSet()
        val enabledWhitelistRules = appWhitelistRuleRepository.observeRules().first().filter { it.enabled }
        val featuresById = classifierDataRepository.getFeatures(notifications.map { it.id })

        var lowToday = 0
        var lowTodayUnread = 0
        for (notification in notifications) {
            if (notification.title.isNullOrBlank() && notification.text.isNullOrBlank()) continue
            // Системные (isUnhideable) не участвуют в счётчике сводки — с ними всё равно ничего
            // нельзя сделать, отдельная вкладка "Системные" не имеет соответствующего badge.
            if (notification.isSystem) continue
            if (notification.postedAt < startOfDayMillis) continue
            // Уведомления из белого и чёрного списков на главном экране скрыты целиком всегда (см.
            // NotificationFeedViewModel.notifications) — счётчик сводки не должен считать их
            // "Скрытыми", иначе шторка сообщает о непрочитанном, которого нет ни на одной вкладке.
            if (notification.isWhitelisted || notification.isBlacklisted) continue
            val isCriticalPackage = notification.packageName in criticalPackageNames
            val isEmergencyPackage = notification.packageName in emergencyPackageNames
            val features = featuresById[notification.id]
            val rawRulePriority = findEnabledRulePriorityInMemory(
                enabledWhitelistRules,
                notification.packageName,
                features?.channelId,
                notification.title,
                notification.text,
            )
            val rulePriority = gateRulePriority(rawRulePriority, processRuleNotifications)
            val priority = if (features == null) {
                notification.correctedPriority ?: rulePriority ?: Priority.IMPORTANT
            } else {
                // Тот же classifyFromScore, что и в NotificationFeedViewModel.toListItem — счётчик в
                // шторке должен всегда совпадать с тем, что видно во вкладках, а не считаться заново
                // по live-весам: иначе одна ручная коррекция могла бы задним числом сдвинуть и эти цифры.
                NotificationClassifier.classifyFromScore(
                    features,
                    notification.score,
                    rulePriority,
                    notification.correctedPriority,
                    isCriticalPackage = isCriticalPackage,
                    isEmergencyPackage = isEmergencyPackage,
                )
            }
            if (priority == Priority.LOW) {
                lowToday++
                if (!notification.isRead) lowTodayUnread++
            }
        }
        return LowCounts(lowToday, lowTodayUnread)
    }
}
