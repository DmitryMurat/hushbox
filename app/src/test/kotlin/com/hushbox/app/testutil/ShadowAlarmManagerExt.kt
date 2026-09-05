package com.hushbox.app.testutil

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowAlarmManager

internal fun Context.shadowAlarmManager(): ShadowAlarmManager =
    shadowOf(getSystemService(AlarmManager::class.java))

/**
 * [ShadowAlarmManager.getNextScheduledAlarm] deprecated и ещё снимает будильник с очереди —
 * для проверки достаточно peek.
 */
internal fun ShadowAlarmManager.peekNext(): ShadowAlarmManager.ScheduledAlarm? =
    peekNextScheduledAlarm()

internal fun ShadowAlarmManager.scheduledTriggerAtMs(): List<Long> =
    scheduledAlarms.map { it.triggerAtMs }

/** Геттера вместо deprecated field `operation` в Robolectric 4.16 нет. */
@Suppress("DEPRECATION")
internal val ShadowAlarmManager.ScheduledAlarm.pendingIntent: PendingIntent?
    get() = operation
