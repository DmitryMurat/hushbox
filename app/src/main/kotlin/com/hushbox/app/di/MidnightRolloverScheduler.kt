package com.hushbox.app.di

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.content.getSystemService
import com.hushbox.app.notification.DateChangeReceiver
import com.hushbox.app.notification.ProcessingStateStore
import com.hushbox.app.permission.setExactAndAllowWhileIdleOrFallback
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

private const val MIDNIGHT_REQUEST_CODE = 1

/**
 * ACTION_DATE_CHANGED манифестному ресиверу в полночь часто не доходит: устройство спит, OEM
 * глотает implicit-broadcast, а сам интент не всегда в списке исключений фоновых ограничений
 * Android 8+. Без явного будильника экран «Сегодня», шторка и виджеты остаются на вчерашней
 * границе суток, пока не случится запись в таблицу notifications.
 *
 * [start] ставит [AlarmManager.setExactAndAllowWhileIdle] на ближайшую локальную полночь
 * (явный PendingIntent на [DateChangeReceiver] — не зависит от implicit-broadcast) и параллельно
 * ждёт ту же границу в процессе: listener держит процесс живым при включённом экране, и тогда
 * корутина срабатывает даже если точный будильник отозван.
 */
@Singleton
class MidnightRolloverScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val processingStateStore: ProcessingStateStore,
    @ApplicationScope private val applicationScope: CoroutineScope,
) {
    fun start() {
        reschedule()
        applicationScope.launch {
            while (true) {
                val waitMs = millisUntilNextMidnight()
                if (waitMs > 0L) delay(waitMs)
                context.sendBroadcast(Intent(context, DateChangeReceiver::class.java))
                // Секунда после границы, чтобы следующая итерация не получила нулевую задержку
                // и не зациклилась, если часы ещё показывают ровно полночь.
                delay(1_000)
            }
        }
    }

    /** Пересчитывает будильник на ближайшую локальную полночь — из [start], из
     *  [DateChangeReceiver] после срабатывания и из [ExactAlarmRescheduler] после выдачи
     *  точных будильников. */
    fun reschedule(
        nowMillis: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ) {
        val triggerAt = nextMidnightEpochMilli(nowMillis, zone)
        val alarmManager = context.getSystemService<AlarmManager>() ?: return
        // Без разрешения точных будильников — неточный fallback; живой процесс дополнительно
        // страхует корутина в [start].
        alarmManager.setExactAndAllowWhileIdleOrFallback(
            triggerAt,
            pendingIntent(),
            onExactDenied = processingStateStore::markExactAlarmPermissionNeeded,
        )
    }

    private fun pendingIntent(): PendingIntent {
        return PendingIntent.getBroadcast(
            context,
            MIDNIGHT_REQUEST_CODE,
            Intent(context, DateChangeReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}

/** Epoch ближайшей **следующей** полуночи в [zone]. Ровно в 00:00:00 это уже следующие сутки,
 *  а не «сейчас» — иначе только что сработавший будильник ставил бы себя в прошлое.
 *  `LocalDate.ofInstant` — API 34, поэтому `Instant.atZone().toLocalDate()` (есть с API 26). */
internal fun nextMidnightEpochMilli(nowMillis: Long, zone: ZoneId = ZoneId.systemDefault()): Long =
    Instant.ofEpochMilli(nowMillis)
        .atZone(zone)
        .toLocalDate()
        .plusDays(1)
        .atStartOfDay(zone)
        .toInstant()
        .toEpochMilli()

internal fun millisUntilNextMidnight(nowMillis: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): Long =
    (nextMidnightEpochMilli(nowMillis, zone) - nowMillis).coerceAtLeast(0L)
