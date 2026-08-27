package com.hushbox.app.notification

import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationCancellationBusTest {

    @Test
    fun `delivers every requested cancel while the collector keeps up`() = runTest {
        val bus = NotificationCancellationBus()
        val received = mutableListOf<String>()
        val job = launch { bus.cancellations.collect { received += it } }
        runCurrent()

        repeat(10) { bus.requestCancel("key-$it") }
        advanceUntilIdle()
        job.cancel()

        assertEquals((0 until 10).map { "key-$it" }, received)
    }

    @Test
    fun `a burst past the buffer size drops the oldest request, never the newest`() = runTest {
        val bus = NotificationCancellationBus()
        val received = mutableListOf<String>()

        // Медленный коллектор: подписан, но паркуется на delay между элементами — пока он спит,
        // 200 синхронных requestCancel уходят в буфер (64, DROP_OLDEST) и часть старых вытесняется.
        val job = launch {
            bus.cancellations.collect {
                received += it
                delay(1)
            }
        }
        runCurrent()

        repeat(200) { bus.requestCancel("key-$it") }
        advanceUntilIdle()
        job.cancel()

        assertTrue("что-то было вытеснено — иначе тест не проверяет overflow", received.size < 200)
        assertTrue("удержан хотя бы буфер целиком", received.size >= 64)
        assertTrue("самый свежий запрос обязан дойти", "key-199" in received)
        assertFalse("старые запросы вытеснены", "key-50" in received)
        assertEquals("порядок сохранён", received.sortedBy { it.removePrefix("key-").toInt() }, received)
    }
}
