package com.hushbox.app.notification

import java.util.Calendar

/** Час суток (0-23) в часовом поясе устройства — признак для классификатора и будущей персонализации. */
fun hourOfDay(epochMillis: Long): Int =
    Calendar.getInstance().apply { timeInMillis = epochMillis }.get(Calendar.HOUR_OF_DAY)
