package com.hushbox.app.notification

import android.content.Context
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalDateTime
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

private const val PREFS_NAME = "hushbox_settings"
private const val KEY_QUIET_MODE_MANUAL_ENABLED = "quiet_mode_manual_enabled"
private const val KEY_QUIET_MODE_MANUAL_UNTIL = "quiet_mode_manual_until"
private const val KEY_QUIET_MODE_SCHEDULE_ENABLED = "quiet_mode_schedule_enabled"
private const val KEY_QUIET_MODE_SCHEDULE_START_MINUTE = "quiet_mode_schedule_start_minute"
private const val KEY_QUIET_MODE_SCHEDULE_END_MINUTE = "quiet_mode_schedule_end_minute"
private const val KEY_QUIET_MODE_SCHEDULE_DAYS_MASK = "quiet_mode_schedule_days_mask"
private const val KEY_QUIET_MODE_SCHEDULE_SUPPRESSED_UNTIL = "quiet_mode_schedule_suppressed_until"
private const val KEY_QUIET_MODE_RESPECT_WHITELIST = "quiet_mode_respect_whitelist"
private const val KEY_QUIET_MODE_SYNC_SYSTEM = "quiet_mode_sync_system"
private const val KEY_QUIET_MODE_QUEUE_IMPORTANT = "quiet_mode_queue_important"

/** Маска всех 7 дней недели — дефолт расписания тихого режима до первого явного выбора пользователем (см.
 *  [QuietModeStateStore.scheduleDaysMask]). Бит i — (DayOfWeek.value - 1), т.е. бит 0 = понедельник. */
const val QUIET_MODE_ALL_DAYS_MASK = 0b1111111

/** 22:00 в минутах от начала суток — дефолтное начало расписания "тихих часов". */
private const val DEFAULT_SCHEDULE_START_MINUTE = 22 * 60

/** 08:00 в минутах от начала суток — дефолтный конец расписания "тихих часов". */
private const val DEFAULT_SCHEDULE_END_MINUTE = 8 * 60

/**
 * Настройки функции "Тихий режим" — SharedPreferences-стор по тому же паттерну, что и
 * [ProcessingStateStore]. Два источника активности: ручной тумблер (с опциональным
 * таймером истечения) и одно повторяющееся расписание "тихих часов" (набор дней недели + время
 * начала/конца, может переходить через полночь). Итоговое состояние — [isActiveNow]: обычно
 * ручной флаг и расписание складываются по ИЛИ, но явное выключение кнопкой во время активного
 * окна расписания дополнительно подавляет расписание до конца этого окна (см. [toggleManual],
 * [suppressScheduleUntilWindowEnds]) — иначе ручной флаг не мог бы реально выключить то, что уже
 * включено расписанием.
 *
 * Область действия тихого режима (что именно приглушается, пока активен) определяется вызывающей стороной —
 * см. [NotificationIngestionUseCase.ingest]: критичные уведомления (звонки/будильники/экстренные)
 * всегда проходят, whitelist-уведомления пропускаются, если включён [respectWhitelist].
 */
@Singleton
class QuietModeStateStore @Inject constructor(
    @ApplicationContext private val context: Context,
    private val hideDecisionCache: HideDecisionCache = HideDecisionCache(),
) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun invalidateHideCache() {
        hideDecisionCache.invalidateAll()
    }

    private val _manualEnabled = MutableStateFlow(prefs.getBoolean(KEY_QUIET_MODE_MANUAL_ENABLED, false))
    val manualEnabled: StateFlow<Boolean> = _manualEnabled.asStateFlow()

    /** 0 — бессрочно (пока не выключат вручную), иначе epoch millis, до которого действует ручное включение.
     *  Наружу не отдаётся: единственный потребитель — [isManualActiveNow] (автоистечение). */
    private val _manualUntil = MutableStateFlow(prefs.getLong(KEY_QUIET_MODE_MANUAL_UNTIL, 0L))

    /** Включает ручной тихий режим ([untilMillis] == null — бессрочно, до явного [disableManual]). */
    fun enableManual(untilMillis: Long? = null) {
        prefs.edit {
            putBoolean(KEY_QUIET_MODE_MANUAL_ENABLED, true)
            putLong(KEY_QUIET_MODE_MANUAL_UNTIL, untilMillis ?: 0L)
        }
        _manualEnabled.value = true
        _manualUntil.value = untilMillis ?: 0L
        invalidateHideCache()
    }

    fun disableManual() {
        val wasEnabled = _manualEnabled.value
        prefs.edit { putBoolean(KEY_QUIET_MODE_MANUAL_ENABLED, false) }
        _manualEnabled.value = false
        invalidateHideCache()
        if (wasEnabled) _manualQuietModeEnded.tryEmit(Unit)
    }

    /** Кнопка "Включить тихий режим"/"Выключить тихий режим" в сводке статус-бара (см. [QuietModeToggleReceiver]) —
     *  включает бессрочно, выключает если уже включён. Ручной флаг и расписание объединяются через
     *  [isActiveNow] по ИЛИ, поэтому простого disableManual() недостаточно, чтобы реально выключить
     *  тихий режим, пока идёт окно расписания — [isScheduleActiveNow] всё равно вернёт true. Явное
     *  нажатие "выключить" в этом случае дополнительно подавляет расписание до конца текущего окна
     *  (см. [suppressScheduleUntilWindowEnds]), иначе кнопка выглядела бы полностью нерабочей. */
    fun toggleManual(now: LocalDateTime = LocalDateTime.now()) {
        if (_manualEnabled.value) {
            if (isScheduleActiveNow(now)) suppressScheduleUntilWindowEnds(now)
            disableManual()
        } else {
            enableManual(untilMillis = null)
        }
    }

    private val _scheduleEnabled = MutableStateFlow(prefs.getBoolean(KEY_QUIET_MODE_SCHEDULE_ENABLED, false))
    val scheduleEnabled: StateFlow<Boolean> = _scheduleEnabled.asStateFlow()

    fun setScheduleEnabled(value: Boolean) {
        prefs.edit { putBoolean(KEY_QUIET_MODE_SCHEDULE_ENABLED, value) }
        _scheduleEnabled.value = value
        invalidateHideCache()
    }

    /** Тумблер "Расписание тихих часов" на экране Настроек (см. [SettingsQuietModeViewModel]) —
     *  в отличие от голого [setScheduleEnabled] (используется и как внутренний сеттер, и в тестах
     *  для настройки сценария без побочных эффектов), это точка входа именно для реального
     *  переключения пользователем: должна сразу же отразиться на эффективном состоянии тихого
     *  режима, а не только на будущих проверках [isActiveNow] — иначе включение расписания
     *  посреди уже наступившего окна не включало бы тихий режим немедленно, а выключение не
     *  гасило бы его, если он был активен только за счёт расписания. */
    fun setScheduleEnabledByUser(value: Boolean, now: LocalDateTime = LocalDateTime.now()) {
        setScheduleEnabled(value)
        if (value) {
            // Пользователь только что осознанно включил расписание — старое подавление от
            // предыдущего окна не должно его блокировать (см. suppressScheduleUntilWindowEnds).
            clearScheduleSuppression()
            syncManualWithScheduleIfActive(now)
        } else if (_manualEnabled.value && _manualUntil.value != 0L) {
            // Ручной флаг синхронизирован именно с расписанием (see syncManualWithScheduleIfActive —
            // отличается от бессрочного explicit-включения кнопкой by untilMillis != 0), значит тихий
            // режим сейчас активен только благодаря расписанию — гасим его вместе с расписанием.
            disableManual()
        }
    }

    // Минуты от начала суток (0..1439, кратно 60 — экран Настроек выбирает только целый час).
    // scheduleEndMinute < scheduleStartMinute означает переход через полночь (напр. 23:00–07:00).
    private val _scheduleStartMinute = MutableStateFlow(prefs.getInt(KEY_QUIET_MODE_SCHEDULE_START_MINUTE, DEFAULT_SCHEDULE_START_MINUTE))
    val scheduleStartMinute: StateFlow<Int> = _scheduleStartMinute.asStateFlow()

    private val _scheduleEndMinute = MutableStateFlow(prefs.getInt(KEY_QUIET_MODE_SCHEDULE_END_MINUTE, DEFAULT_SCHEDULE_END_MINUTE))
    val scheduleEndMinute: StateFlow<Int> = _scheduleEndMinute.asStateFlow()

    fun setScheduleWindow(startMinute: Int, endMinute: Int) {
        prefs.edit {
            putInt(KEY_QUIET_MODE_SCHEDULE_START_MINUTE, startMinute)
            putInt(KEY_QUIET_MODE_SCHEDULE_END_MINUTE, endMinute)
        }
        _scheduleStartMinute.value = startMinute
        _scheduleEndMinute.value = endMinute
        invalidateHideCache()
    }

    // Бит i = (DayOfWeek.value - 1) — расписание активно в этот день недели.
    private val _scheduleDaysMask = MutableStateFlow(prefs.getInt(KEY_QUIET_MODE_SCHEDULE_DAYS_MASK, QUIET_MODE_ALL_DAYS_MASK))
    val scheduleDaysMask: StateFlow<Int> = _scheduleDaysMask.asStateFlow()

    fun setScheduleDaysMask(mask: Int) {
        prefs.edit { putInt(KEY_QUIET_MODE_SCHEDULE_DAYS_MASK, mask) }
        _scheduleDaysMask.value = mask
        invalidateHideCache()
    }

    // Тумблер "Не глушить белый список" на экране Настроек → Тихий режим. По умолчанию включено —
    // правила белого списка (AppRuleEntity/RuleKind.WHITELIST) уже явно помечены пользователем как
    // важные для себя, и тихий режим не должен их перекрывать без явного отключения этой опции.
    private val _respectWhitelist = MutableStateFlow(prefs.getBoolean(KEY_QUIET_MODE_RESPECT_WHITELIST, true))
    val respectWhitelist: StateFlow<Boolean> = _respectWhitelist.asStateFlow()

    fun setRespectWhitelist(value: Boolean) {
        prefs.edit { putBoolean(KEY_QUIET_MODE_RESPECT_WHITELIST, value) }
        _respectWhitelist.value = value
        invalidateHideCache()
    }

    // Тумблер "Синхронизация с DND" — при включении, изменение системного Interruption Filter
    // (см. HushboxNotificationListenerService.onInterruptionFilterChanged) зеркалируется в ручной
    // тихий режим Hushbox. Однонаправленно: Hushbox только читает системный DND, но не включает его
    // сам (это требует отдельного разрешения ACCESS_NOTIFICATION_POLICY).
    private val _syncSystemDnd = MutableStateFlow(prefs.getBoolean(KEY_QUIET_MODE_SYNC_SYSTEM, false))
    val syncSystemDnd: StateFlow<Boolean> = _syncSystemDnd.asStateFlow()

    fun setSyncSystemDnd(value: Boolean) {
        prefs.edit { putBoolean(KEY_QUIET_MODE_SYNC_SYSTEM, value) }
        _syncSystemDnd.value = value
    }

    // Тумблер "Важные уведомления" — при включении, важные уведомления (Priority.IMPORTANT),
    // приглушённые тихим режимом, не пропадают безвозвратно, а копятся и показываются все разом
    // по завершении тихого режима (см. QueuedImportantNotifier, помечающий их в
    // NotificationIngestionUseCase.ingest через NotificationEntity.queuedForQuietMode). По
    // умолчанию выключено — это дополнительное, не всегда желаемое поведение поверх обычного
    // приглушения.
    private val _queueImportantEnabled = MutableStateFlow(prefs.getBoolean(KEY_QUIET_MODE_QUEUE_IMPORTANT, false))
    val queueImportantEnabled: StateFlow<Boolean> = _queueImportantEnabled.asStateFlow()

    fun setQueueImportantEnabled(value: Boolean) {
        prefs.edit { putBoolean(KEY_QUIET_MODE_QUEUE_IMPORTANT, value) }
        _queueImportantEnabled.value = value
    }

    // Событие "ручной тихий режим только что закончился" — эмитится из disableManual(), единой
    // точки, где ручной режим переходит в выключенное состояние (явное выключение кнопкой/тумблером
    // и автоистечение таймера в isManualActiveNow() идут через один и тот же метод). Слушает
    // QueuedImportantNotifier, чтобы показать накопленные важные уведомления — сам стор не тянет
    // зависимости на репозиторий/уведомления, чтобы остаться простым SharedPreferences-хранилищем.
    // replay = 1 (а не extraBufferCapacity) — событие не должно теряться, если оно приходит раньше,
    // чем QueuedImportantNotifier.start() успевает подписаться (например, ресивер разбудил только
    // что созданный процесс приложения): поздний подписчик всё равно получит последнее событие.
    // showQueuedIfEnabled() идемпотентен (очередь уже пуста при повторном срабатывании), поэтому
    // повторная доставка того же события безопасна.
    private val _manualQuietModeEnded = MutableSharedFlow<Unit>(replay = 1)
    val manualQuietModeEnded: SharedFlow<Unit> = _manualQuietModeEnded.asSharedFlow()

    /** До какого момента (epoch millis, 0 — не подавлено) расписание игнорируется в [isActiveNow],
     *  даже если формально попадает в своё окно — см. [suppressScheduleUntilWindowEnds]. */
    private val _scheduleSuppressedUntil = MutableStateFlow(prefs.getLong(KEY_QUIET_MODE_SCHEDULE_SUPPRESSED_UNTIL, 0L))

    /** true, если тихий режим активен прямо сейчас — по ручному тумблеру (с учётом истечения
     *  таймера) или по повторяющемуся расписанию (если оно не подавлено явным выключением, см.
     *  [isScheduleSuppressedNow]). Синхронная проверка (без DAO/suspend) — вызывается
     *  на каждое поступающее уведомление в [NotificationIngestionUseCase.ingest]. */
    fun isActiveNow(now: LocalDateTime = LocalDateTime.now()): Boolean =
        isManualActiveNow(now) || (!isScheduleSuppressedNow(now) && isScheduleActiveNow(now))

    private fun isManualActiveNow(now: LocalDateTime): Boolean {
        if (!_manualEnabled.value) return false
        val until = _manualUntil.value
        if (until == 0L) return true
        val nowMillis = now.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        if (nowMillis >= until) {
            // Таймер истёк — снимаем ручной флаг сразу же, иначе UI (кнопка в шторке, тумблер в
            // Настройках) показывал бы "включено" бесконечно после истечения срока.
            disableManual()
            return false
        }
        return true
    }

    /** Если текущее время попадает в окно повторяющегося расписания, а ручной флаг ещё не
     *  установлен — включает его с истечением ровно в момент конца текущего окна расписания.
     *  Нужно потому, что [isActiveNow] уже и так учитывает расписание, но код, читающий именно
     *  [manualEnabled] напрямую (кнопка тихого режима в сводке статус-бара, см.
     *  [HushboxStatusNotifier]), без этого показывал бы «выключено» до первого входящего
     *  уведомления. Вызывается на старте приложения и при включении/выключении обработки
     *  уведомлений (см. AppEntryPoint.startBackgroundWork, SettingsViewModel.setProcessingEnabled,
     *  NotificationDisableReceiver). Истечение через [untilMillis], а не бессрочно — иначе после
     *  конца окна расписания ручной флаг остался бы включённым навсегда. */
    fun syncManualWithScheduleIfActive(now: LocalDateTime = LocalDateTime.now()) {
        if (_manualEnabled.value) return
        if (isScheduleSuppressedNow(now)) return
        if (!isScheduleActiveNow(now)) return
        val untilMillis = nextScheduleEndMillis(now)
        enableManual(untilMillis)
    }

    /** Подавляет расписание до конца его текущего окна — вызывается, когда пользователь явно
     *  нажимает "выключить тихий режим" (см. [toggleManual]), пока расписание всё ещё активно.
     *  Без этого [isActiveNow] игнорировал бы disableManual() и продолжал бы считать тихий режим
     *  включённым за счёт одного только расписания, а [syncManualWithScheduleIfActive] на следующем
     *  старте приложения тут же включил бы ручной флаг обратно — то самое "приложение всегда
     *  стартует в тихом режиме", даже если пользователь только что явно его выключил. */
    private fun suppressScheduleUntilWindowEnds(now: LocalDateTime) {
        val untilMillis = nextScheduleEndMillis(now)
        prefs.edit { putLong(KEY_QUIET_MODE_SCHEDULE_SUPPRESSED_UNTIL, untilMillis) }
        _scheduleSuppressedUntil.value = untilMillis
        invalidateHideCache()
    }

    private fun clearScheduleSuppression() {
        if (_scheduleSuppressedUntil.value == 0L) return
        prefs.edit { putLong(KEY_QUIET_MODE_SCHEDULE_SUPPRESSED_UNTIL, 0L) }
        _scheduleSuppressedUntil.value = 0L
        invalidateHideCache()
    }

    /** true, пока действует подавление из [suppressScheduleUntilWindowEnds] — самоочищается по
     *  истечении [_scheduleSuppressedUntil], поэтому на следующее окно расписания (или на
     *  следующий день) уже не переносится. */
    private fun isScheduleSuppressedNow(now: LocalDateTime): Boolean {
        val until = _scheduleSuppressedUntil.value
        if (until == 0L) return false
        val nowMillis = now.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        if (nowMillis >= until) {
            clearScheduleSuppression()
            return false
        }
        return true
    }

    /** Ближайший момент конца текущего окна расписания в epoch millis — вызывается только когда
     *  уже известно, что [now] внутри окна (см. [syncManualWithScheduleIfActive]), поэтому
     *  достаточно определить, относится ли текущий момент к "сегодняшней" половине интервала
     *  (конец — сегодня в [scheduleEndMinute]) или к "хвосту" после полуночи от вчерашнего начала
     *  (конец — тоже сегодня, т.к. полночь уже пройдена) либо к обычному интервалу без перехода
     *  через полночь (конец всегда сегодня). Единственный случай, когда конец — "завтра": переход
     *  через полночь и текущее время ещё в вечерней половине (nowMinute >= startMinute). */
    private fun nextScheduleEndMillis(now: LocalDateTime): Long {
        val startMinute = _scheduleStartMinute.value
        val endMinute = _scheduleEndMinute.value
        val nowMinute = now.hour * 60 + now.minute
        val crossesMidnight = startMinute > endMinute
        val endToday = !crossesMidnight || nowMinute < endMinute
        var end = now.withHour(endMinute / 60).withMinute(endMinute % 60).withSecond(0).withNano(0)
        if (!endToday) end = end.plusDays(1)
        return end.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    }

    private fun isScheduleActiveNow(now: LocalDateTime): Boolean {
        if (!_scheduleEnabled.value) return false
        val startMinute = _scheduleStartMinute.value
        val endMinute = _scheduleEndMinute.value
        val nowMinute = now.hour * 60 + now.minute
        val todayBit = dayBit(now.dayOfWeek.value)
        return if (startMinute <= endMinute) {
            (_scheduleDaysMask.value and todayBit) != 0 && nowMinute in startMinute until endMinute
        } else {
            // Переход через полночь (напр. 23:00–07:00): "сегодняшняя" половина интервала
            // проверяется по дню начала, "утренний хвост" — по дню, начавшемуся вчера.
            val activeFromToday = (_scheduleDaysMask.value and todayBit) != 0 && nowMinute >= startMinute
            val yesterdayBit = dayBit(((now.dayOfWeek.value - 1 + 6) % 7) + 1)
            val activeFromYesterday = (_scheduleDaysMask.value and yesterdayBit) != 0 && nowMinute < endMinute
            activeFromToday || activeFromYesterday
        }
    }

    private fun dayBit(isoDayOfWeek: Int): Int = 1 shl (isoDayOfWeek - 1)
}
