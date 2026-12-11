package com.hushbox.app.di

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class WorkManagerStartupTest {

    @Before
    fun setUp() {
        WorkManagerStartup.resetForTesting()
    }

    @After
    fun tearDown() {
        WorkManagerStartup.resetForTesting()
    }

    @Test
    fun `initialize runs the provider once and unblocks waiters`() {
        val calls = AtomicInteger()
        val done = CountDownLatch(1)
        thread(name = "waiter") {
            WorkManagerStartup.awaitReady()
            done.countDown()
        }

        WorkManagerStartup.initialize(RuntimeEnvironment.getApplication()) {
            calls.incrementAndGet()
        }

        assertTrue(done.await(5, TimeUnit.SECONDS))
        assertEquals(1, calls.get())
        assertTrue(WorkManagerStartup.isReady)

        WorkManagerStartup.initialize(RuntimeEnvironment.getApplication()) {
            calls.incrementAndGet()
        }
        assertEquals(1, calls.get())
    }

    @Test
    fun `awaitReady refuses the main thread`() {
        assertThrows(IllegalStateException::class.java) {
            WorkManagerStartup.awaitReady()
        }
    }
}
