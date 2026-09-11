package com.hushbox.app.di

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * После выдачи `SCHEDULE_EXACT_ALARM` переставляет будильники, которые могли уйти в неточный
 * fallback, пока разрешения не было.
 */
@Singleton
class ExactAlarmRescheduler @Inject constructor(
    private val snoozeAlarmScheduler: SnoozeAlarmScheduler,
    private val quietModeScheduleEndScheduler: QuietModeScheduleEndScheduler,
    private val midnightRolloverScheduler: MidnightRolloverScheduler,
    @ApplicationScope private val applicationScope: CoroutineScope,
) {
    fun rescheduleAll() {
        quietModeScheduleEndScheduler.reschedule()
        midnightRolloverScheduler.reschedule()
        applicationScope.launch { snoozeAlarmScheduler.rescheduleAllPending() }
    }
}
