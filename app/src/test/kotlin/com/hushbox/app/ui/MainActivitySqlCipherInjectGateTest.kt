package com.hushbox.app.ui

import com.hushbox.app.di.ExactAlarmRescheduler
import dagger.Lazy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.ParameterizedType

/**
 * Регрессия Crashlytics: прямой `@Inject ExactAlarmRescheduler` в MainActivity резолвил
 * AppDatabase уже в `super.onCreate()` (Hilt inject) и ронял процесс
 * [com.hushbox.app.data.local.DatabaseUnavailableException] до DatabaseUnavailableScreen.
 * Поля, транзитивно тянущие БД, обязаны быть `dagger.Lazy`.
 */
class MainActivitySqlCipherInjectGateTest {

    @Test
    fun `exactAlarmRescheduler is dagger Lazy so inject does not open AppDatabase`() {
        val field = MainActivity::class.java.getDeclaredField("exactAlarmRescheduler")
        assertEquals(Lazy::class.java, field.type)
        val generic = field.genericType as ParameterizedType
        assertEquals(ExactAlarmRescheduler::class.java, generic.actualTypeArguments[0])
    }

    @Test
    fun `launchTargetResolver stays dagger Lazy`() {
        val field = MainActivity::class.java.getDeclaredField("launchTargetResolver")
        assertEquals(Lazy::class.java, field.type)
        assertTrue(field.genericType is ParameterizedType)
    }
}
