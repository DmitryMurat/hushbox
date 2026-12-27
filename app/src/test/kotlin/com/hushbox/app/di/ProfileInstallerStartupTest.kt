package com.hushbox.app.di

import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class ProfileInstallerStartupTest {

    @Before
    fun setUp() {
        ProfileInstallerStartup.resetForTesting()
    }

    @After
    fun tearDown() {
        ProfileInstallerStartup.resetForTesting()
    }

    @Test
    fun `schedule runs writeProfile once after delay`() {
        val scheduledDelay = AtomicLong(-1L)
        val writeCalls = AtomicInteger()
        val app = RuntimeEnvironment.getApplication()

        ProfileInstallerStartup.schedule(
            context = app,
            postDelayed = { delayMs, action ->
                scheduledDelay.set(delayMs)
                action()
            },
            launch = { block -> block() },
            writeProfile = { writeCalls.incrementAndGet() },
        )

        assertEquals(PROFILE_INSTALLER_DELAY_MS, scheduledDelay.get())
        assertEquals(1, writeCalls.get())

        // Повторный вызов (пересоздание Activity) не должен планировать установку повторно.
        ProfileInstallerStartup.schedule(
            context = app,
            postDelayed = { _, action -> action() },
            launch = { block -> block() },
            writeProfile = { writeCalls.incrementAndGet() },
        )
        assertEquals(1, writeCalls.get())
    }

    @Test
    fun `schedule swallows writeProfile failures`() {
        val app = RuntimeEnvironment.getApplication()

        ProfileInstallerStartup.schedule(
            context = app,
            postDelayed = { _, action -> action() },
            launch = { block -> block() },
            writeProfile = { throw RuntimeException("boom") },
        )
    }
}
