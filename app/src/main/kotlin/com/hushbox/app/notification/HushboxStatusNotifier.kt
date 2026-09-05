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
import com.hushbox.app.data.local.DayCountRow
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.local.NotificationWithFeatures
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.di.ApplicationScope
import com.hushbox.app.ui.EXTRA_FROM_SHADE
import com.hushbox.app.ui.MainActivity
import com.hushbox.app.widget.WidgetUpdater
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

internal const val STATUS_NOTIFICATION_ID = 1

/** Жирная точка по центру строки — префикс к заголовку статус-уведомления, пока есть непрочитанные "Скрытые". */
private const val UNREAD_TITLE_MARKER = "●"

/** Сглаживает серию быстрых вставок/изменений в течение долей секунды (например, несколько
 * уведомлений от разных приложений почти одновременно) в один пересчёт сводки
 * вместо одного пересчёта на каждую промежуточную эмиссию источников. */
private const val STATUS_DEBOUNCE_MS = 300L

/** Ширина скользящего окна для сравнения "сегодня/вчера" и среднего за это же число дней
 *  (виджет 1x4 «Цифровой детокс», см. [HushboxStatusNotifier.widgetSummary]) — с запасом в
 *  двое суток поверх, чтобы граница дня по [LocalDate] не терялась из-за часового пояса. */
private const val WIDGET_SUMMARY_AVERAGE_DAYS = 7L
private const val WIDGET_SUMMARY_WINDOW_MS = (WIDGET_SUMMARY_AVERAGE_DAYS + 2) * 24 * 60 * 60 * 1000L
private const val NOISY_DAY_THRESHOLD_MULTIPLIER = 1.2

/** Узкий контракт для принудительного пересчёта сводки шторки и виджетов — вынесен интерфейсом,
 *  чтобы [NotificationCardActionsUseCase] мог запросить немедленный [refresh] после массового
 *  прочтения «Скрытых», не тянув за собой весь [HushboxStatusNotifier] в тестах. */
fun interface StatusNotifierRefresher {
    suspend fun refresh()
}

/**
 * Application-scope наблюдатель (не привязан к жизненному циклу MainActivity, иначе счётчик не
 * обновлялся бы, пока приложение свёрнуто) — постоянная сводка непрочитанных по приоритету в
 * статус-баре. Обычное ongoing-уведомление, не foreground service (см. ARCHITECTURE.md, решение №23).
 */
@Singleton
class HushboxStatusNotifier @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: NotificationRepository,
    private val enricher: NotificationEnricher,
    private val processingStateStore: ProcessingStateStore,
    private val quietModeStateStore: QuietModeStateStore,
    private val widgetUpdater: WidgetUpdater,
    @ApplicationScope private val applicationScope: CoroutineScope,
    private val dateChangeSignal: DateChangeSignal = DateChangeSignal(),
) : StatusNotifierRefresher {
    /**
     * Снимок [WidgetSummary], посчитанный в [updateNotification]. Виджеты читают его вместо
     * повторного [widgetSummary] на каждый `provideGlance`. Пишется только из [updateNotification] —
     * прямые вызовы [widgetSummary]/[countHiddenToday]/[hasUnreadHidden] при пустом кэше считают
     * заново из БД, чтобы не отдавать устаревший тик.
     */
    @Volatile
    private var cachedWidgetSummary: WidgetSummary? = null

    @OptIn(FlowPreview::class)
    fun start() {
        applicationScope.launch {
            combine(
                // Шторке нужны только сегодняшние LOW — их считаем точно через toListItem по
                // календарным суткам (маленький список), а не по 9-дневному окну виджета.
                // flatMapLatest на DateChangeSignal — иначе после полуночи Room держал бы
                // вчерашний observeToday() до первой записи в notifications, и следующий тик
                // combine (язык, тихий режим) затёр бы свежий refresh() вчерашними данными.
                dateChangeSignal.events.onStart { emit(Unit) }.flatMapLatest { repository.observeToday() },
                // Виджету 1x4 нужны дневные счётчики за ~9 суток — это дешёвый SQL COUNT/GROUP BY
                // по classifiedPriority = LOW (см. NotificationDao.observeHiddenLowCountsByDay), а не
                // enrichment каждой строки за все 9 дней.
                repository.observeHiddenLowCountsByDay(WIDGET_SUMMARY_WINDOW_MS),
                repository.observeEarliestPostedAt(WIDGET_SUMMARY_WINDOW_MS),
                enricher.enrichmentContext,
                combine(
                    processingStateStore.enabled,
                    processingStateStore.appLanguage,
                    quietModeStateStore.manualEnabled,
                ) { enabled, _, quietModeManualEnabled -> enabled to quietModeManualEnabled },
            ) { today, hiddenLowByDay, earliestPostedAt, ctx, (enabled, quietModeManualEnabled) ->
                StatusTick(today, hiddenLowByDay.toDayMap(), earliestPostedAt, ctx, enabled, quietModeManualEnabled)
            }
                .debounce(STATUS_DEBOUNCE_MS)
                .collect { tick ->
                    updateNotification(
                        tick.today,
                        tick.hiddenLowCountsByDay,
                        tick.earliestPostedAt,
                        tick.enabled,
                        tick.quietModeManualEnabled,
                        tick.ctx,
                    )
                }
        }
    }

    /** Принудительный repost текущего снимка — например, если пользователь смахнул собственное уведомление вручную. */
    override suspend fun refresh() {
        updateNotification(
            repository.observeToday().first(),
            repository.observeHiddenLowCountsByDay(WIDGET_SUMMARY_WINDOW_MS).first().toDayMap(),
            repository.observeEarliestPostedAt(WIDGET_SUMMARY_WINDOW_MS).first(),
            processingStateStore.enabled.value,
            quietModeStateStore.manualEnabled.value,
        )
    }

    /** Есть ли хотя бы одно непрочитанное сегодняшнее уведомление с приоритетом «Скрытые» (LOW) —
     * используется при открытии приложения по тапу на статус-уведомление, чтобы решить, открывать
     * ли сразу вкладку «Скрытые» (см. MainActivity.resolveLaunchTarget). */
    suspend fun hasUnreadHidden(): Boolean = widgetSummary().hasUnreadToday

    /** Общее число сегодняшних уведомлений с приоритетом «Скрытые» (LOW), независимо от того,
     * прочитаны они или нет — используется виджетом главного экрана. */
    suspend fun countHiddenToday(): Int = widgetSummary().hiddenToday

    /** Сводка для виджета «Цифровой детокс» (1x4) — сегодняшний счёт "Скрытых" (то же
     *  определение, что и [countHiddenToday]), оценка сэкономленного времени и сравнение с
     *  историей пользователя. [WidgetSummary.changeVsYesterdayPercent], [WidgetSummary.isNoisyDay]
     *  и [WidgetSummary.calmStreakDays] — `null`, пока в истории меньше [WIDGET_SUMMARY_AVERAGE_DAYS]
     *  дней: на такой короткой выборке сравнение шумит и вводит в заблуждение, поэтому виджет в
     *  этом случае показывает нейтральное состояние вместо цифры.
     *
     *  После [updateNotification] возвращает уже посчитанный снимок (оба виджета и шторка делят
     *  один проход [NotificationEnricher.toListItem]). Без кэша считает из БД — так
     *  [countHiddenToday]/[hasUnreadHidden] в тестах и до первого тика `start()` не читают
     *  устаревший снимок. */
    suspend fun widgetSummary(): WidgetSummary {
        cachedWidgetSummary?.let { return it }
        return computeWidgetSummary()
    }

    // internal, а не private — чтобы юнит-тест мог прогнать подсчёт по приоритетам и сборку
    // уведомления напрямую, без гонки с Flow из observeToday()/collect() в start().
    //
    // [todayRows] — уведомления текущих календарных суток (JOIN features), проходят через
    // [NotificationEnricher.toListItem] точно так же, как лента. [hiddenLowCountsByPastDay] —
    // SQL-счётчики classifiedPriority = LOW по дням для истории виджета 1x4; сегодняшний день
    // берётся из точного подсчёта, а не из этой карты. Пустая карта / `null` в [earliestPostedAt]
    // трактуются как «истории недостаточно» (нейтральная сводка) — это путь shade-ориентированных
    // тестов.
    internal suspend fun updateNotification(
        todayRows: List<NotificationWithFeatures>,
        hiddenLowCountsByPastDay: Map<LocalDate, Int> = emptyMap(),
        earliestPostedAt: Long? = null,
        enabled: Boolean = true,
        quietModeManualEnabled: Boolean = false,
        ctx: EnrichmentContext? = null,
    ) {
        val enrichment = ctx ?: enricher.enrichmentContext.value
        val startOfDayMillis = LocalDate.now(ZoneId.systemDefault())
            .atStartOfDay(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()
        // observeToday() уже ограничивает сутками; фильтр — страховка для прямых вызовов и тестов.
        val todayLow = hiddenLow(todayRows, enrichment).filter { it.postedAt >= startOfDayMillis }
        val summary = buildWidgetSummary(todayLow, hiddenLowCountsByPastDay, earliestPostedAt)
        cachedWidgetSummary = summary
        postStatusNotification(todayLow.size, todayLow.count { !it.isRead }, enabled, quietModeManualEnabled)
        // Дожидаемся перерисовки виджетов уже после шторки (см. postStatusNotification выше) —
        // так их задержка не могла бы отсрочить публикацию самой сводки. WidgetUpdater —
        // интерфейс, а не прямой вызов Glance: в проде он suspend-ждёт реальную перерисовку (тот
        // же паттерн, что уже проверен в DateChangeReceiver с его goAsync()), а в тестах
        // подставляется no-op-реализация, чтобы не вешать advanceUntilIdle()/runTest на реальном
        // Dispatchers.IO внутри GlanceAppWidgetManager.
        widgetUpdater.updateAll()
    }

    private suspend fun postStatusNotification(
        lowToday: Int,
        lowTodayUnread: Int,
        enabled: Boolean,
        quietModeManualEnabled: Boolean,
    ) {
        val manager = NotificationManagerCompat.from(context)
        if (!enabled) {
            manager.cancel(STATUS_NOTIFICATION_ID)
            return
        }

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

    /** Путь без кэша [cachedWidgetSummary]: сегодняшние LOW — точно через [hiddenLow], история
     *  дней — SQL по classifiedPriority, как в [start]. */
    private suspend fun computeWidgetSummary(): WidgetSummary {
        val ctx = enricher.enrichmentContext.value
        val todayLow = hiddenLow(repository.observeToday().first(), ctx)
        return buildWidgetSummary(
            todayLow,
            repository.observeHiddenLowCountsByDay(WIDGET_SUMMARY_WINDOW_MS).first().toDayMap(),
            repository.observeEarliestPostedAt(WIDGET_SUMMARY_WINDOW_MS).first(),
        )
    }

    /**
     * [todayLow] — точный список сегодняшних «Скрытых» (уже прошли [hiddenLow]).
     * [hiddenLowCountsByPastDay] — SQL-счётчики classifiedPriority = LOW по дням окна виджета;
     * значение за сегодня из карты игнорируется и заменяется точным `todayLow.size`, чтобы цифра
     * «сегодня» на виджете 1x4 совпадала со шторкой. [earliestPostedAt] — самое раннее уведомление
     * в окне (для гейта «истории достаточно» и нижней границы серии спокойных дней).
     */
    private fun buildWidgetSummary(
        todayLow: List<NotificationEntity>,
        hiddenLowCountsByPastDay: Map<LocalDate, Int>,
        earliestPostedAt: Long?,
    ): WidgetSummary {
        val zoneId = ZoneId.systemDefault()
        val today = LocalDate.now(zoneId)
        val hiddenToday = todayLow.size
        val hasUnreadToday = todayLow.any { !it.isRead }
        // Прошлые дни — из SQL по classifiedPriority, сегодня — из точного подсчёта.
        val countsByDay = hiddenLowCountsByPastDay + (today to hiddenToday)
        val timeSavedMs = hiddenToday * TIME_SAVED_PER_HIDDEN_NOTIFICATION_MS

        val earliestDay = earliestPostedAt?.let { Instant.ofEpochMilli(it).atZone(zoneId).toLocalDate() }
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
            hiddenToday == 0 && hiddenYesterday > 0 -> null
            hiddenYesterday == 0 && hiddenToday == 0 -> 0
            hiddenYesterday == 0 -> 100
            else -> (((hiddenToday - hiddenYesterday).toDouble() / hiddenYesterday) * 100).roundToInt()
        }
        val averageOverWindow = (1..WIDGET_SUMMARY_AVERAGE_DAYS)
            .map { daysAgo -> countsByDay[today.minusDays(daysAgo)] ?: 0 }
            .average()
        val noisyThreshold = averageOverWindow * NOISY_DAY_THRESHOLD_MULTIPLIER
        val isNoisyDay = hiddenToday > noisyThreshold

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

    /** Уведомления из [rows], классифицированные как "Скрытые" (приоритет [Priority.LOW]) —
     *  тот же [NotificationEnricher.toListItem], что лента/история, плюс те же фильтры сводки
     *  (пустой текст, system, whitelist/blacklist). Features уже в JOIN строки. */
    private fun hiddenLow(
        rows: List<NotificationWithFeatures>,
        ctx: EnrichmentContext,
    ): List<NotificationEntity> =
        rows.mapNotNull { row ->
            val notification = row.notification
            if (notification.title.isNullOrBlank() && notification.text.isNullOrBlank()) return@mapNotNull null
            if (notification.isSystem) return@mapNotNull null
            if (notification.isWhitelisted || notification.isBlacklisted) return@mapNotNull null
            if (enricher.toListItem(notification, ctx, row.features).priority == Priority.LOW) {
                notification
            } else {
                null
            }
        }

    private data class StatusTick(
        val today: List<NotificationWithFeatures>,
        val hiddenLowCountsByDay: Map<LocalDate, Int>,
        val earliestPostedAt: Long?,
        val ctx: EnrichmentContext,
        val enabled: Boolean,
        val quietModeManualEnabled: Boolean,
    )
}

/** SQL-строки [NotificationDao.observeHiddenLowCountsByDay] (`YYYY-MM-DD` ISO) в карту по дням. */
private fun List<DayCountRow>.toDayMap(): Map<LocalDate, Int> =
    associate { LocalDate.parse(it.day) to it.count }
