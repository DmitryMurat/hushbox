package com.hushbox.app.security

import android.content.Context
import androidx.biometric.BiometricManager
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

internal const val BIOMETRIC_PROBE_THREAD = "hushbox-biometric"

/**
 * [BiometricManager.from] + [BiometricManager.canAuthenticate] — binder в системный сервис.
 * На ColorOS первый вызов с главного потока (композиция MainActivity / экран безопасности)
 * бывает долгим. Проба один раз на [BIOMETRIC_PROBE_THREAD], UI читает [available].
 * null — ещё не узнали; повторный вход в процесс подхватит смену отпечатка.
 */
internal object BiometricAvailability {
    private val started = AtomicBoolean(false)
    private val generation = AtomicInteger()
    private val _available = MutableStateFlow<Boolean?>(null)
    val available: StateFlow<Boolean?> = _available.asStateFlow()

    fun start(
        context: Context,
        query: (Context) -> Boolean = ::queryStrongBiometric,
        launch: (() -> Unit) -> Unit = { block ->
            thread(name = BIOMETRIC_PROBE_THREAD, isDaemon = true, start = true, block = block)
        },
    ) {
        if (!started.compareAndSet(false, true)) return
        val appContext = context.applicationContext
        val gen = generation.get()
        launch {
            val value = query(appContext)
            if (generation.get() == gen) _available.value = value
        }
    }

    internal fun resetForTesting() {
        generation.incrementAndGet()
        started.set(false)
        _available.value = null
    }
}

internal fun queryStrongBiometric(context: Context): Boolean =
    BiometricManager.from(context).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) ==
        BiometricManager.BIOMETRIC_SUCCESS
