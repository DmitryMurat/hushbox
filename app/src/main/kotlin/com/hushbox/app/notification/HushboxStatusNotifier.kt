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
import com.hushbox.app.widget.WidgetUpdater
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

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

/** Ширина скользящего окна для сравнения "сегодня/вчера" и среднего за это же число дней
 *  (виджет 1x4 «Цифровой детокс», см. [HushboxStatusNotifier.widgetSummary]) — с запасом в
 *  двое суток поверх, как и [STATUS_WINDOW_MS], чтобы граница дня по [LocalDate] не терялась
 *  из-за часового пояса. */
private const val WIDGET_SUMMARY_AVERAGE_DAYS = 7L
private const val WIDGET_SUMMARY_WINDOW_MS = (WIDGET_SUMMARY_AVERAGE_DAYS + 2) * 24 * 60 * 60 * 1000L
private const val NOISY_DAY_THRESHOLD_MULTIPLIER = 1.2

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
    private val quietModeStateStore: QuietModeStateStore,
    private val widgetUpdater: WidgetUpdater,
    @ApplicationScope private val applicationScope: CoroutineScope,
) {
    fun start() {
        applicationScope.launch {
            combine(
                repository.observeRecent(STATUS_WINDOW_MS),
                processingStateStore.enabled,
                processingStateStore.appLanguage,
                quietModeStateStore.manualEnabled,
            ) { notifications, enabled, _, quietModeManualEnabled -> Triple(notifications, enabled, quietModeManualEnabled) }
                .debounce(STATUS_DEBOUNCE_MS)
                .collect { (notifications, enabled, quietModeManualEnabled) -> updateNotification(notifications, enabled, quietModeManualEnabled) }
        }
    }

    /** Принудительный repost текущего снимка — например, если пользователь смахнул собственное уведомление вручную. */
    suspend fun refresh() {
        updateNotification(
            repository.observeRecent(STATUS_WINDOW_MS).first(),
            processingStateStore.enabled.value,
            quietModeStateStore.manualEnabled.value,
        )
    }

    /** Есть ли хотя бы одно непрочитанное сегодняшнее уведомление с приоритетом «Скрытые» (LOW) —
     * используется при открытии приложения по тапу на статус-уведомление, чтобы решить, открывать
     * ли сразу вкладку «Скрытые» (см. MainActivity.resolveLaunchTarget). */
    suspend fun hasUnreadHidden(): Boolean = countLow(repository.observeRecent(STATUS_WINDOW_MS).first()).unread > 0

    /** Общее число сегодняшних уведомлений с приоритетом «Скрытые» (LOW), независимо от того,
     * прочитаны они или нет — используется виджетом главного экрана. */
    suspend fun countHiddenToday(): Int = countLow(repository.observeRecent(STATUS_WINDOW_MS).first()).today

    /** Сводка для виджета «Цифровой детокс» (1x4) — сегодняшний счёт "Скрытых" (то же
     *  определение, что и [countHiddenToday]), оценка сэкономленного времени и сравнение с
     *  историей пользователя. [WidgetSummary.changeVsYesterdayPercent], [WidgetSummary.isNoisyDay]
     *  и [WidgetSummary.calmStreakDays] — `null`, пока в истории меньше [WIDGET_SUMMARY_AVERAGE_DAYS]
     *  дней: на такой короткой выборке сравнение шумит и вводит в заблуждение, поэтому виджет в
     *  этом случае показывает нейтральное состояние вместо цифры. */
    suspend fun widgetSummary(): WidgetSummary {
        val notifications = repository.observeRecent(WIDGET_SUMMARY_WINDOW_MS).first()
        val zoneId = ZoneId.systemDefault()
        val today = LocalDate.now(zoneId)
        // Классифицируем один раз и берём из того же списка и группировку по дням, и признак
        // непрочитанности за сегодня — чтобы точка на виджете 1x4 совпадала по определению
        // "непрочитанного" с точкой в шторке (см. UNREAD_TITLE_MARKER).
        val lowNotifications = classifyLow(notifications)
        val countsByDay = lowNotifications
            .groupingBy { Instant.ofEpochMilli(it.postedAt).atZone(zoneId).toLocalDate() }
            .eachCount()
        val hiddenToday = countsByDay[today] ?: 0
        val hasUnreadToday = lowNotifications.any {
            Instant.ofEpochMilli(it.postedAt).atZone(zoneId).toLocalDate() == today && !it.isRead
        }
        val timeSavedMs = hiddenToday * TIME_SAVED_PER_HIDDEN_NOTIFICATION_MS

        val earliestDay = notifications.minOfOrNull { Instant.ofEpochMilli(it.postedAt).atZone(zoneId).toLocalDate() }
        val hasEnoughHistory = earliestDay != null &&
            ChronoUnit.DAYS.between(earliestDay, today) >= WIDGET_SUMMARY_AVERAGE_DAYS
        if (!hasEnoughHistory) {
            return WidgetSummary(
                hiddenToday,
                timeSavedMs,
                changeVsYesterdayPercent = null,
                isNoisyDay = null,
                calmStreakDays = null,
                hasUnreadToday = hasUnreadToday,
            )
        }

        val yesterday = today.minusDays(1)
        val hiddenYesterday = countsByDay[yesterday] ?: 0
        val changeVsYesterdayPercent = when {
            // Сегодня ещё не пришло ни одного скрытого уведомления — "-100%" тут было бы
            // артефактом только что начавшихся суток, а не реальным падением тренда.
            hiddenToday == 0 && hiddenYesterday > 0 -> null
            hiddenYesterday == 0 && hiddenToday == 0 -> 0
            hiddenYesterday == 0 -> 100
            else -> (((hiddenToday - hiddenYesterday).toDouble() / hiddenYesterday) * 100).roundToInt()
        }
        val averageOverWindow = (1..WIDGET_SUMMARY_AVERAGE_DAYS)
            .map { daysAgo -> countsByDay[today.minusDays(daysAgo)] ?: 0 }
            .average()
        // "Шумным" считается день, где скрытых уведомлений на NOISY_DAY_THRESHOLD_MULTIPLIER
        // больше среднего за неделю — небольшие колебания вокруг среднего не должны красить
        // виджет оранжевым, иначе цвет мигал бы туда-сюда почти каждый день.
        val noisyThreshold = averageOverWindow * NOISY_DAY_THRESHOLD_MULTIPLIER
        val isNoisyDay = hiddenToday > noisyThreshold

        // Серия "спокойных" дней подряд, считая с вчера назад, относительно того же
        // noisyThreshold, что и isNoisyDay (не пересчитывается заново на каждый день серии —
        // упрощение ради одного прохода по уже собранным countsByDay). Обрывается на границе
        // earliestDay — за её пределами данных просто нет, а не "день был спокойным".
        var calmStreakDays = 0
        var streakDay = yesterday
        while (!streakDay.isBefore(earliestDay)) {
            val count = countsByDay[streakDay] ?: 0
            if (count > noisyThreshold) break
            calmStreakDays++
            streakDay = streakDay.minusDays(1)
        }

        return WidgetSummary(hiddenToday, timeSavedMs, changeVsYesterdayPercent, isNoisyDay, calmStreakDays, hasUnreadToday)
    }

    // internal, а не private — чтобы юнит-тест мог прогнать подсчёт по приоритетам и сборку
    // уведомления напрямую, без гонки с Flow из observeAll()/collect() в start().
    internal suspend fun updateNotification(notifications: List<NotificationEntity>, enabled: Boolean = true, quietModeManualEnabled: Boolean = false) {
        postStatusNotification(notifications, enabled, quietModeManualEnabled)
        // Дожидаемся перерисовки виджетов уже после шторки (см. postStatusNotification выше) —
        // так их задержка не могла бы отсрочить публикацию самой сводки. WidgetUpdater —
        // интерфейс, а не прямой вызов Glance: в проде он suspend-ждёт реальную перерисовку (тот
        // же паттерн, что уже проверен в DateChangeReceiver с его goAsync()), а в тестах
        // подставляется no-op-реализация, чтобы не вешать advanceUntilIdle()/runTest на реальном
        // Dispatchers.IO внутри GlanceAppWidgetManager.
        widgetUpdater.updateAll()
    }

    private suspend fun postStatusNotification(notifications: List<NotificationEntity>, enabled: Boolean, quietModeManualEnabled: Boolean) {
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

        // Тот же паттерн для кнопки "Включить тихий режим"/"Выключить тихий режим" (см. QuietModeToggleReceiver) —
        // requestCode 1, чтобы не переиспользовать PendingIntent кнопки "Отключить" (requestCode 0).
        val quietModeToggleIntent = PendingIntent.getBroadcast(
            context,
            1,
            Intent(context, QuietModeToggleReceiver::class.java),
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

        // isActiveNow() читается заново на каждую пересборку (а не пробрасывается параметром, как
        // quietModeManualEnabled для кнопки) — учитывает не только ручной флаг, но и расписание, которое
        // само по себе не эмитит события при пересечении границы часа.
        val baseTitle = localizedContext.getString(
            if (quietModeStateStore.isActiveNow()) R.string.status_notification_title_quiet_mode_on else R.string.status_notification_title,
        )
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
            .addAction(
                NotificationCompat.Action.Builder(
                    R.drawable.ic_notification,
                    localizedContext.getString(
                        if (quietModeManualEnabled) R.string.status_notification_action_quiet_mode_off else R.string.status_notification_action_quiet_mode_on,
                    ),
                    quietModeToggleIntent,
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
        // Отфильтровываем по дню до классификации (не после) — экономит enrichment на уведомлениях
        // старше сегодняшнего дня в двухдневном окне STATUS_WINDOW_MS.
        val today = classifyLow(notifications.filter { it.postedAt >= startOfDayMillis })
        return LowCounts(today.size, today.count { !it.isRead })
    }

    /** Уведомления из [notifications], классифицированные как "Скрытые" (приоритет [Priority.LOW]) —
     *  общая часть для [countLow] (сегодняшняя сводка в шторке) и [widgetSummary] (история и
     *  непрочитанность для виджета 1x4), чтобы оба места всегда совпадали в определении "скрыто". */
    private suspend fun classifyLow(notifications: List<NotificationEntity>): List<NotificationEntity> {
        val processRuleNotifications = processingStateStore.processRuleNotifications.value

        // Батч вместо запроса на каждое уведомление в цикле ниже: раньше на каждую строку уходило
        // до 4 отдельных suspend DAO-вызовов (2 на critical/emergency, 1 на features, 1 на правило) —
        // здесь то же самое одним запросом на весь список.
        val criticalPackages = criticalPackageRepository.observeCriticalPackages().first()
        val criticalPackageNames = criticalPackages.map { it.packageName }.toSet()
        val emergencyPackageNames = criticalPackages.filter { it.appType == CriticalAppType.EMERGENCY }.map { it.packageName }.toSet()
        val enabledWhitelistRules = appWhitelistRuleRepository.observeRules().first().filter { it.enabled }
        val featuresById = classifierDataRepository.getFeatures(notifications.map { it.id })

        return notifications.filter { notification ->
            if (notification.title.isNullOrBlank() && notification.text.isNullOrBlank()) return@filter false
            // Системные (isUnhideable) не участвуют в счётчике сводки — с ними всё равно ничего
            // нельзя сделать, отдельная вкладка "Системные" не имеет соответствующего badge.
            if (notification.isSystem) return@filter false
            // Уведомления из белого и чёрного списков на главном экране скрыты целиком всегда (см.
            // NotificationFeedViewModel.notifications) — счётчик сводки не должен считать их
            // "Скрытыми", иначе шторка сообщает о непрочитанном, которого нет ни на одной вкладке.
            if (notification.isWhitelisted || notification.isBlacklisted) return@filter false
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
            priority == Priority.LOW
        }
    }
}
