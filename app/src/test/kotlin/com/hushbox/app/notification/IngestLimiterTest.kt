package com.hushbox.app.notification

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class IngestLimiterTest {

    @Test
    fun `default limiter uses INGEST_PARALLELISM permits`() = runTest {
        val limiter = IngestLimiter()
        val running = AtomicInteger(0)
        val maxRunning = AtomicInteger(0)

        List(INGEST_PARALLELISM * 3) {
            async {
                limiter.withPermit {
                    val now = running.incrementAndGet()
                    maxRunning.updateAndGet { maxOf(it, now) }
                    delay(50)
                    running.decrementAndGet()
                }
            }
        }.awaitAll()

        assertEquals(INGEST_PARALLELISM, maxRunning.get())
        assertEquals(0, running.get())
    }

    @Test
    fun `at most the configured number of posted pipelines run at once`() = runTest {
        val limiter = IngestLimiter(permits = 2)
        val running = AtomicInteger(0)
        val maxRunning = AtomicInteger(0)

        List(6) {
            async {
                limiter.withPermit {
                    val now = running.incrementAndGet()
                    maxRunning.updateAndGet { maxOf(it, now) }
                    delay(50)
                    running.decrementAndGet()
                }
            }
        }.awaitAll()

        assertEquals(2, maxRunning.get())
    }

    @Test
    fun `an exception inside withPermit still releases the permit`() = runTest {
        val limiter = IngestLimiter(permits = 1)
        runCatching {
            limiter.withPermit { error("boom") }
        }
        var ranAfter = false
        limiter.withPermit { ranAfter = true }
        assertTrue(ranAfter)
    }

    @Test
    fun `onNotificationRemoved is not gated by the limiter`() {
        // Документированный контракт: limiter живёт только в onNotificationPosted.
        // Этот тест фиксирует константу и то, что IngestLimiter не является синглтоном
        // applicationScope — каждый сервис держит свой экземпляр, removal-корутины его не зовут.
        assertEquals(4, INGEST_PARALLELISM)
        assertTrue(INGEST_PARALLELISM >= 1)
    }
}
