package com.hushbox.app.notification

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Paint
import android.os.Build
import android.text.TextPaint
import android.util.Log
import android.util.LruCache
import android.util.TypedValue
import android.view.ContextThemeWrapper
import android.view.View
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.hushbox.app.R
import com.hushbox.app.data.local.DayCountRow
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.local.NotificationWithFeatures
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.di.ApplicationScope
import com.hushbox.app.ui.AppIconCache
import com.hushbox.app.ui.EXTRA_FROM_SHADE
import com.hushbox.app.ui.MainActivity
import com.hushbox.app.ui.fitWithin
import com.hushbox.app.ui.isDynamicLauncherIcon
import com.hushbox.app.ui.toLauncherIconBitmap
import com.hushbox.app.widget.WidgetUpdater
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.ceil
import kotlin.math.roundToInt

internal const val STATUS_NOTIFICATION_ID = 1

private const val LOG_TAG = "HushboxStatus"

/** Жирная точка перед названием в шапке стандартного шаблона, пока есть непрочитанные «Скрытые». */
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

    /**
     * [refresh] (прочитать все на «Скрытых») и коллектор Room в [start] вызывают
     * [updateNotification] одновременно. Перерисовка виджета — точка ожидания: более ранний
     * вызов успевает опубликовать шторку, затем более новый убирает из неё точку, а отставший
     * RemoteViews старого вызова рисует точку на виджете уже после этого.
     */
    private val updateMutex = Mutex()

    /** Иконки приложений для второй строки сводки. Ключ — пакет и размер в px. */
    private val appIconCache = LruCache<String, LoadedAppIcon>(24)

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
                    // Сбой одной пересборки не должен убивать коллектор: иначе новые
                    // «Скрытые» остаются в приложении, а шторка и виджет замирают до явного
                    // refresh («Прочитать все»).
                    try {
                        updateNotification(
                            tick.today,
                            tick.hiddenLowCountsByDay,
                            tick.earliestPostedAt,
                            tick.enabled,
                            tick.quietModeManualEnabled,
                            tick.ctx,
                        )
                    } catch (t: CancellationException) {
                        throw t
                    } catch (t: Exception) {
                        Log.e(LOG_TAG, "Сводка шторки и виджетов не обновилась", t)
                    }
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
    ) = updateMutex.withLock {
        val enrichment = ctx ?: enricher.enrichmentContext.value
        val startOfDayMillis = LocalDate.now(ZoneId.systemDefault())
            .atStartOfDay(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()
        // observeToday() уже ограничивает сутками; фильтр — страховка для прямых вызовов и тестов.
        val todayLow = hiddenLow(todayRows, enrichment).filter { it.postedAt >= startOfDayMillis }
        val summary = buildWidgetSummary(todayLow, hiddenLowCountsByPastDay, earliestPostedAt)
        cachedWidgetSummary = summary
        try {
            postStatusNotification(todayLow, enabled, quietModeManualEnabled)
        } catch (t: CancellationException) {
            throw t
        } catch (t: Exception) {
            Log.e(LOG_TAG, "Не удалось опубликовать сводку в шторке", t)
        }
        // Дожидаемся перерисовки виджетов уже после шторки (см. postStatusNotification выше) —
        // так их задержка не могла бы отсрочить публикацию самой сводки. WidgetUpdater —
        // интерфейс, а не прямой вызов Glance: в проде он suspend-ждёт реальную перерисовку (тот
        // же паттерн, что уже проверен в DateChangeReceiver с его goAsync()), а в тестах
        // подставляется no-op-реализация, чтобы не вешать advanceUntilIdle()/runTest на реальном
        // Dispatchers.IO внутри GlanceAppWidgetManager.
        // Ошибка виджета не должна отменять уже опубликованную шторку и следующий тик.
        try {
            widgetUpdater.updateAll()
        } catch (t: CancellationException) {
            throw t
        } catch (t: Exception) {
            Log.e(LOG_TAG, "Не удалось обновить виджеты", t)
        }
    }

    private suspend fun postStatusNotification(
        todayLow: List<NotificationEntity>,
        enabled: Boolean,
        quietModeManualEnabled: Boolean,
    ) {
        val lowToday = todayLow.size
        val lowTodayUnread = todayLow.count { !it.isRead }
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

        // isActiveNow() читается заново на каждую пересборку (а не пробрасывается параметром, как
        // quietModeManualEnabled для кнопки) — учитывает не только ручной флаг, но и расписание, которое
        // само по себе не эмитит события при пересечении границы часа.
        // Свёрнутый вид — стандартный шаблон: заголовок становится верхней строкой, имя сборки
        // появляется только при раскрытии. Точка в заголовке отмечает новые скрытые.
        val baseTitle = localizedContext.getString(
            if (quietModeStateStore.isActiveNow()) R.string.status_notification_title_quiet_mode_on else R.string.status_notification_title,
        )
        val title = if (lowTodayUnread > 0) "$UNREAD_TITLE_MARKER $baseTitle" else baseTitle

        val expanded = try {
            statusBodyViews(
                localizedContext,
                title,
                summaryLine,
                todayLow,
                disableIntent,
                quietModeToggleIntent,
                quietModeManualEnabled,
            )
        } catch (t: CancellationException) {
            throw t
        } catch (t: Exception) {
            Log.e(LOG_TAG, "Не удалось собрать строку новых уведомлений", t)
            statusBodyViews(
                localizedContext,
                title,
                summaryLine,
                emptyList(),
                disableIntent,
                quietModeToggleIntent,
                quietModeManualEnabled,
            )
        }

        val notification = statusNotification(
            title,
            summaryLine,
            expanded,
            contentIntent,
            disableIntent,
            quietModeToggleIntent,
            quietModeManualEnabled,
            localizedContext,
        )

        if (!manager.areNotificationsEnabled()) return
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        try {
            manager.notify(STATUS_NOTIFICATION_ID, notification)
        } catch (t: RuntimeException) {
            // Полноразмерные значки в RemoteViews роняют binder (TransactionTooLargeException).
            // Счётчик в тексте важнее строки иконок: публикуем сводку без них.
            Log.e(LOG_TAG, "Не удалось обновить сводку с иконками, повторяю без них", t)
            val plainExpanded = statusBodyViews(
                localizedContext,
                title,
                summaryLine,
                emptyList(),
                disableIntent,
                quietModeToggleIntent,
                quietModeManualEnabled,
            )
            manager.notify(
                STATUS_NOTIFICATION_ID,
                statusNotification(
                    title,
                    summaryLine,
                    plainExpanded,
                    contentIntent,
                    disableIntent,
                    quietModeToggleIntent,
                    quietModeManualEnabled,
                    localizedContext,
                ),
            )
        }
    }

    private fun statusNotification(
        title: String,
        summaryLine: String,
        expanded: RemoteViews,
        contentIntent: PendingIntent,
        disableIntent: PendingIntent,
        quietModeToggleIntent: PendingIntent,
        quietModeManualEnabled: Boolean,
        localizedContext: Context,
    ): android.app.Notification = NotificationCompat.Builder(context, STATUS_CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_notification)
        .setContentTitle(title)
        .setContentText(summaryLine)
        // Свёрнутый вид — стандартный шаблон (компактный зазор как у обычных уведомлений).
        // Кнопки «Отключить» / тихий режим вшиты в customBigContentView: DecoratedCustomViewStyle
        // на ColorOS раздувает свёрнутую карточку, а без стиля системные addAction не рисуются.
        .setCustomBigContentView(expanded)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setPriority(NotificationCompat.PRIORITY_LOW)
        .setContentIntent(contentIntent)
        // Дублируем в Notification.actions — для тестов, Wear и систем, где custom view недоступен.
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

    /**
     * Раскрытое тело: название, строка значков новых скрытых, счётчик за сегодня и кнопки действий.
     * Строка значков скрыта, пока непрочитанных «Скрытых» нет.
     */
    private fun statusBodyViews(
        localizedContext: Context,
        title: String,
        summaryLine: String,
        todayLow: List<NotificationEntity>,
        disableIntent: PendingIntent,
        quietModeToggleIntent: PendingIntent,
        quietModeManualEnabled: Boolean,
    ): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.status_notification_expanded)
        views.setTextViewText(R.id.status_title, title)
        views.setTextViewText(R.id.status_summary, summaryLine)
        views.setTextViewText(
            R.id.status_action_disable,
            localizedContext.getString(R.string.status_notification_action_disable),
        )
        views.setTextViewText(
            R.id.status_action_quiet_mode,
            localizedContext.getString(
                if (quietModeManualEnabled) {
                    R.string.status_notification_action_quiet_mode_off
                } else {
                    R.string.status_notification_action_quiet_mode_on
                },
            ),
        )
        // Системный accent текущей светлой/тёмной темы — как у обычных action-кнопок шторки.
        val actionColor = statusActionTextColor(context)
        views.setTextColor(R.id.status_action_disable, actionColor)
        views.setTextColor(R.id.status_action_quiet_mode, actionColor)
        views.setOnClickPendingIntent(R.id.status_action_disable, disableIntent)
        views.setOnClickPendingIntent(R.id.status_action_quiet_mode, quietModeToggleIntent)
        STATUS_APP_ICON_IDS.forEach { views.setViewVisibility(it, View.GONE) }
        views.setViewVisibility(R.id.status_new_overflow, View.GONE)

        val unreadPackages = unreadHiddenPackageNames(todayLow)
        if (unreadPackages.isEmpty()) {
            views.setViewVisibility(R.id.status_new_row, View.GONE)
            return views
        }

        views.setViewVisibility(R.id.status_new_row, View.VISIBLE)
        applyStatusChevronInset(views, localizedContext)
        val iconSizePx = localizedContext.resources.getDimensionPixelSize(R.dimen.status_notification_new_line_height)
        val loaded = unreadPackages.mapNotNull { loadAppIcon(localizedContext, it, iconSizePx) }
        val packageNames = loaded.map { it.packageName }
        views.setTextViewText(
            R.id.status_new_label,
            statusNewNotificationsLabel(localizedContext, packageNames.size),
        )
        val row = statusIconRowFor(localizedContext, packageNames)
        val iconGapPx = statusIconGapPx(statusLinePaint(localizedContext.resources))
        val byPackage = loaded.associateBy { it.packageName }
        row.packageNames.forEachIndexed { index, packageName ->
            val icon = byPackage[packageName] ?: return@forEachIndexed
            val viewId = STATUS_APP_ICON_IDS[index]
            views.setViewVisibility(viewId, View.VISIBLE)
            views.setImageViewBitmap(viewId, icon.bitmap)
            views.setContentDescription(viewId, icon.label)
            // Подпись уже заканчивается пробелом. Перед первой иконкой — только добавка,
            // между остальными зазор равен ширине пробела плюс общая добавка.
            val gapPx = if (index == 0) STATUS_LABEL_ICON_GAP_EXTRA_PX else iconGapPx
            applyStatusStartGap(views, viewId, gapPx, localizedContext)
        }
        if (row.overflow > 0) {
            views.setViewVisibility(R.id.status_new_overflow, View.VISIBLE)
            views.setTextViewText(R.id.status_new_overflow, STATUS_ICON_OVERFLOW_ELLIPSIS)
            if (row.packageNames.isNotEmpty()) {
                applyStatusStartGap(views, R.id.status_new_overflow, iconGapPx, localizedContext)
            }
        }
        return views
    }

    private fun loadAppIcon(context: Context, packageName: String, sizePx: Int): LoadedAppIcon? {
        val key = "$packageName@$sizePx"
        synchronized(appIconCache) {
            appIconCache.get(key)?.let { return it }
        }
        val owned = loadInstalledAppIcon(context, packageName, sizePx)
        val loaded = owned ?: cachedShadeIcon(packageName, sizePx) ?: return null
        val fittedBitmap = loaded.bitmap.fitWithin(sizePx)
        if (owned != null && fittedBitmap !== loaded.bitmap) loaded.bitmap.recycle()
        val fitted = loaded.copy(bitmap = fittedBitmap)
        synchronized(appIconCache) {
            appIconCache.put(key, fitted)
        }
        return fitted
    }

    private fun loadInstalledAppIcon(context: Context, packageName: String, sizePx: Int): LoadedAppIcon? {
        // Сначала общий кэш (память/диск/PM); если пусто — прямой PackageManager как раньше.
        val fromCache = try {
            AppIconCache.bitmapBlocking(context, packageName)
        } catch (t: CancellationException) {
            throw t
        } catch (t: Exception) {
            Log.e(LOG_TAG, "Не удалось загрузить значок $packageName из кэша", t)
            null
        }
        if (fromCache != null) {
            val label = runCatching {
                val pm = context.packageManager
                pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
            }.getOrDefault(packageName)
            val owned = fromCache.copy(fromCache.config ?: Bitmap.Config.ARGB_8888, false)
            return LoadedAppIcon(packageName = packageName, label = label, bitmap = owned)
        }
        val pm = context.packageManager
        val info = try {
            pm.getApplicationInfo(packageName, 0)
        } catch (e: PackageManager.NameNotFoundException) {
            return null
        }
        val bitmap = try {
            pm.getApplicationIcon(info).toLauncherIconBitmap(
                targetPx = sizePx,
                dynamic = isDynamicLauncherIcon(context, packageName),
            )
        } catch (e: PackageManager.NameNotFoundException) {
            return null
        } catch (t: CancellationException) {
            throw t
        } catch (t: Exception) {
            // Сбой одного значка не должен ронять всю сводку: иначе счётчик замирает.
            Log.e(LOG_TAG, "Не удалось загрузить значок $packageName", t)
            return null
        }
        return LoadedAppIcon(
            packageName = packageName,
            label = pm.getApplicationLabel(info).toString(),
            bitmap = bitmap,
        )
    }

    /** Снимок, снятый до snooze: пакет без лаунчера после усыпления уже не виден PackageManager. */
    private fun cachedShadeIcon(packageName: String, sizePx: Int): LoadedAppIcon? {
        val cached = ShadeAppIconCache.get(packageName) ?: return null
        if (sizePx <= 0) return null
        // Динамический значок больше не отдаём как есть: в шторке он всё равно рисуется
        // в слоте sizePx, а полноразмерный bitmap роняет notify.
        return LoadedAppIcon(
            packageName = packageName,
            label = cached.label,
            bitmap = cached.bitmap.fitWithin(sizePx),
        )
    }

    private data class LoadedAppIcon(
        val packageName: String,
        val label: String,
        val bitmap: Bitmap,
    )

    private data class StatusTick(
        val today: List<NotificationWithFeatures>,
        val hiddenLowCountsByDay: Map<LocalDate, Int>,
        val earliestPostedAt: Long?,
        val ctx: EnrichmentContext,
        val enabled: Boolean,
        val quietModeManualEnabled: Boolean,
    )
}

/** Столько слотов [R.id.status_app_icon_0]… в `status_notification_expanded.xml`. */
internal const val STATUS_APP_ICON_SLOT_COUNT = 8

private val STATUS_APP_ICON_IDS = intArrayOf(
    R.id.status_app_icon_0,
    R.id.status_app_icon_1,
    R.id.status_app_icon_2,
    R.id.status_app_icon_3,
    R.id.status_app_icon_4,
    R.id.status_app_icon_5,
    R.id.status_app_icon_6,
    R.id.status_app_icon_7,
).also { check(it.size == STATUS_APP_ICON_SLOT_COUNT) }

/**
 * Непрочитанные «Скрытые» — по одному пакету, от самого нового уведомления к более старым.
 * Повторные уведомления того же приложения не добавляют вторую иконку.
 */
internal fun unreadHiddenPackageNames(todayLow: List<NotificationEntity>): List<String> =
    todayLow.asSequence()
        .filter { !it.isRead }
        .sortedByDescending { it.postedAt }
        .map { it.packageName }
        .distinct()
        .toList()

internal data class StatusAppIconRow(
    val packageNames: List<String>,
    val overflow: Int,
)

/** Многоточие вместо иконок, которые уже не влезают в строку сводки. */
internal const val STATUS_ICON_OVERFLOW_ELLIPSIS = "…"

/**
 * Цвет текста кнопок раскрытой сводки: системный accent под текущий uiMode.
 * API 31+ — Material You `system_accent1_*`, раньше — `colorAccent` у DeviceDefault DayNight.
 */
internal fun statusActionTextColor(context: Context): Int {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val night = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
            Configuration.UI_MODE_NIGHT_YES
        val colorRes = if (night) {
            android.R.color.system_accent1_200
        } else {
            android.R.color.system_accent1_600
        }
        return context.getColor(colorRes)
    }
    val themeRes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        android.R.style.Theme_DeviceDefault_DayNight
    } else {
        val night = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
            Configuration.UI_MODE_NIGHT_YES
        if (night) android.R.style.Theme_DeviceDefault else android.R.style.Theme_DeviceDefault_Light
    }
    val themed = ContextThemeWrapper(context, themeRes)
    val value = TypedValue()
    if (!themed.theme.resolveAttribute(android.R.attr.colorAccent, value, true)) {
        return ContextCompat.getColor(context, android.R.color.holo_blue_light)
    }
    return if (value.resourceId != 0) {
        ContextCompat.getColor(themed, value.resourceId)
    } else {
        value.data
    }
}

/**
 * Какие иконки влезают во вторую строку сводки.
 * [budgetPx] — ширина строки без подписи и без добавки перед первой иконкой.
 * [iconGapPx] — зазор между иконками и перед многоточием.
 * Если следующая иконка выходит за [budgetPx] или за [maxSlots], хвост заменяется на «…»,
 * и под многоточие тоже резервируется место, чтобы строка не переносилась.
 */
internal fun statusAppIconRow(
    packageNames: List<String>,
    maxSlots: Int,
    budgetPx: Int,
    iconSizePx: Int,
    iconGapPx: Int,
    ellipsisWidthPx: Int,
): StatusAppIconRow {
    if (packageNames.isEmpty() || maxSlots <= 0 || iconSizePx <= 0) {
        return StatusAppIconRow(emptyList(), 0)
    }
    fun rowWidth(iconCount: Int, withEllipsis: Boolean): Int {
        var width = iconCount * iconSizePx
        if (iconCount > 1) width += (iconCount - 1) * iconGapPx
        if (withEllipsis) {
            if (iconCount > 0) width += iconGapPx
            width += ellipsisWidthPx
        }
        return width
    }
    val visibleCap = minOf(packageNames.size, maxSlots)
    if (packageNames.size <= maxSlots && rowWidth(visibleCap, withEllipsis = false) <= budgetPx) {
        return StatusAppIconRow(packageNames, 0)
    }
    for (count in visibleCap downTo 0) {
        if (rowWidth(count, withEllipsis = true) <= budgetPx) {
            return StatusAppIconRow(packageNames.take(count), packageNames.size - count)
        }
    }
    return StatusAppIconRow(emptyList(), 0)
}

/** Текст второй строки сводки: тем же кеглем меряем и пробел между иконками. */
internal fun statusLinePaint(resources: Resources): TextPaint =
    TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = resources.getDimension(R.dimen.status_notification_new_line_text)
    }

/** Ширина одного пробела в тексте второй строки плюс [STATUS_ICON_GAP_EXTRA_PX]. */
internal fun statusIconGapPx(paint: TextPaint): Int =
    paint.measureText(" ").roundToInt().coerceAtLeast(1) + STATUS_ICON_GAP_EXTRA_PX

/** Добавка к зазору между иконками сверх ширины пробела. */
internal const val STATUS_ICON_GAP_EXTRA_PX = 4

/** Добавка к пробелу после подписи «Новые:», перед первой иконкой. */
internal const val STATUS_LABEL_ICON_GAP_EXTRA_PX = 4

/**
 * Зазор в начале слота. На API 31+ это внешний отступ, иконка остаётся квадратом строки.
 * Ниже — paddingStart: RemoteViews ещё не умеет менять margin.
 */
private fun applyStatusStartGap(views: RemoteViews, viewId: Int, gapPx: Int, context: Context) {
    if (gapPx <= 0) return
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        views.setViewLayoutMargin(
            viewId,
            RemoteViews.MARGIN_START,
            gapPx.toFloat(),
            TypedValue.COMPLEX_UNIT_PX,
        )
    } else {
        val rtl = context.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
        if (rtl) views.setViewPadding(viewId, 0, 0, gapPx, 0)
        else views.setViewPadding(viewId, gapPx, 0, 0, 0)
    }
}

/** Полная подпись, пока иконок не больше этого числа. Дальше — короткая, чтобы влезло больше значков. */
internal const val STATUS_NEW_LABEL_FULL_MAX_ICONS = 4

/** «Новые уведомления:» до [STATUS_NEW_LABEL_FULL_MAX_ICONS] иконок включительно, иначе «Новые:». */
internal fun statusNewNotificationsLabel(context: Context, iconCount: Int): String {
    val resId = if (iconCount > STATUS_NEW_LABEL_FULL_MAX_ICONS) {
        R.string.status_new_notifications_label_short
    } else {
        R.string.status_new_notifications_label
    }
    return context.getString(resId)
}

/**
 * Сколько иконок влезает в строку при текущей ширине экрана.
 * Поля берутся из шаблона шторки, а не из константы под один экран: на более широком
 * экране влезает больше значков. Хвост, который не доходит до правого края шеврона, прячется,
 * на его месте — «…».
 */
internal fun statusIconRowFor(context: Context, packageNames: List<String>): StatusAppIconRow {
    val resources = context.resources
    val paint = statusLinePaint(resources)
    val labelWidth = ceil(
        paint.measureText(statusNewNotificationsLabel(context, packageNames.size)).toDouble(),
    ).toInt()
    val iconSizePx = resources.getDimensionPixelSize(R.dimen.status_notification_new_line_height)
    val iconGapPx = statusIconGapPx(paint)
    val contentWidthPx = statusIconRowContentWidthPx(resources)
    // Запас на расхождение TextPaint и реального TextView, чтобы последний значок не обрезало.
    val budgetPx = (contentWidthPx - labelWidth - iconGapPx - STATUS_LABEL_ICON_GAP_EXTRA_PX).coerceAtLeast(0)
    return statusAppIconRow(
        packageNames = packageNames,
        maxSlots = STATUS_APP_ICON_SLOT_COUNT,
        budgetPx = budgetPx,
        iconSizePx = iconSizePx,
        iconGapPx = iconGapPx,
        ellipsisWidthPx = ceil(paint.measureText(STATUS_ICON_OVERFLOW_ELLIPSIS).toDouble()).toInt(),
    )
}

/**
 * Ширина строки от левого края текста до правого края глифа шеврона.
 * Левый отступ шаблона уже включает колонку значка. Справа — поле карточки,
 * внутренний отступ контента и padding глифа кнопки разворота.
 */
internal fun statusIconRowContentWidthPx(resources: Resources): Int {
    val screenPx = resources.displayMetrics.widthPixels
    return (screenPx - statusShadeStartInsetPx(resources) - statusShadeEndInsetPx(resources) - statusChevronEndInsetPx(resources))
        .coerceAtLeast(0)
}

/** Левый край текста сводки относительно края экрана. */
internal fun statusShadeStartInsetPx(resources: Resources): Int =
    androidDimenPx(resources, "notification_2025_content_margin_start")
        ?: androidDimenPx(resources, "notification_content_margin_start")
        ?: 0

/** Правый край custom view относительно края экрана: поле карточки и отступ контента. */
internal fun statusShadeEndInsetPx(resources: Resources): Int {
    val cardPx = androidDimenPx(resources, "notification_2025_margin")
        ?: androidDimenPx(resources, "notification_content_margin")
        ?: 0
    val contentEndPx = androidDimenPx(resources, "notification_content_margin_end") ?: 0
    return cardPx + contentEndPx
}

/** Насколько глиф шеврона левее правого края custom view. */
internal fun statusChevronEndInsetPx(resources: Resources): Int =
    androidDimenPx(resources, "notification_2025_expand_button_horizontal_icon_padding")
        ?: androidDimenPx(resources, "notification_expand_button_icon_padding")
        ?: 0

private fun androidDimenPx(resources: Resources, name: String): Int? {
    val id = resources.getIdentifier(name, "dimen", "android")
    if (id == 0) return null
    return resources.getDimensionPixelSize(id)
}

/** «…» прижато к правому краю глифа шеврона, а не к краю карточки. */
private fun applyStatusChevronInset(views: RemoteViews, context: Context) {
    val insetPx = statusChevronEndInsetPx(context.resources)
    if (insetPx <= 0) return
    val rtl = context.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
    if (rtl) views.setViewPadding(R.id.status_new_row, insetPx, 0, 0, 0)
    else views.setViewPadding(R.id.status_new_row, 0, 0, insetPx, 0)
}

/** SQL-строки [NotificationDao.observeHiddenLowCountsByDay] (`YYYY-MM-DD` ISO) в карту по дням. */
private fun List<DayCountRow>.toDayMap(): Map<LocalDate, Int> =
    associate { LocalDate.parse(it.day) to it.count }
