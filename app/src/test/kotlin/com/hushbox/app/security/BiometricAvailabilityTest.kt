package com.hushbox.app.security

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class BiometricAvailabilityTest {

    @Before
    fun setUp() {
        BiometricAvailability.resetForTesting()
    }

    @After
    fun tearDown() {
        BiometricAvailability.resetForTesting()
    }

    @Test
    fun `probe runs once off the caller and publishes the result`() {
        val caller = Thread.currentThread()
        val probedOn = AtomicReference<Thread>()
        val calls = AtomicInteger()
        val done = CountDownLatch(1)

        BiometricAvailability.start(
            context = RuntimeEnvironment.getApplication(),
            query = {
                calls.incrementAndGet()
                probedOn.set(Thread.currentThread())
                true
            },
            launch = { block ->
                thread(name = BIOMETRIC_PROBE_THREAD, isDaemon = true) {
                    block()
                    done.countDown()
                }
            },
        )

        assertTrue(done.await(5, TimeUnit.SECONDS))
        assertEquals(1, calls.get())
        assertNotEquals(caller, probedOn.get())
        assertEquals(BIOMETRIC_PROBE_THREAD, probedOn.get().name)
        assertEquals(true, BiometricAvailability.available.value)

        BiometricAvailability.start(
            context = RuntimeEnvironment.getApplication(),
            query = {
                calls.incrementAndGet()
                false
            },
        )
        assertEquals(1, calls.get())
        assertEquals(true, BiometricAvailability.available.value)
    }

    @Test
    fun `a late probe from a reset generation does not publish`() {
        val release = CountDownLatch(1)
        val started = CountDownLatch(1)
        val finished = CountDownLatch(1)
        BiometricAvailability.start(
            context = RuntimeEnvironment.getApplication(),
            query = {
                started.countDown()
                assertTrue(release.await(5, TimeUnit.SECONDS))
                true
            },
            launch = { block ->
                thread(isDaemon = true) {
                    block()
                    finished.countDown()
                }
            },
        )
        assertTrue(started.await(5, TimeUnit.SECONDS))
        BiometricAvailability.resetForTesting()
        release.countDown()
        assertTrue(finished.await(5, TimeUnit.SECONDS))
        assertEquals(null, BiometricAvailability.available.value)
    }
}
