package com.hushbox.app.data.local

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SqlCipherNativeTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        SqlCipherNative.resetForTesting()
    }

    @After
    fun tearDown() {
        SqlCipherNative.resetForTesting()
    }

    @Test
    fun `ensureLoaded succeeds on the first working strategy`() {
        var calls = 0
        SqlCipherNative.loadStrategiesForTesting = listOf(
            "first" to { calls++ },
            "second" to { error("should not run") },
        )

        assertTrue(SqlCipherNative.ensureLoaded(context))
        assertTrue(SqlCipherNative.isAvailable)
        assertEquals(1, calls)
    }

    @Test
    fun `ensureLoaded is idempotent after success`() {
        var calls = 0
        SqlCipherNative.loadStrategiesForTesting = listOf("only" to { calls++ })

        assertTrue(SqlCipherNative.ensureLoaded(context))
        assertTrue(SqlCipherNative.ensureLoaded(context))
        assertEquals(1, calls)
    }

    @Test
    fun `ensureLoaded tries strategies in order until one succeeds`() {
        val attempts = mutableListOf<String>()
        SqlCipherNative.loadStrategiesForTesting = listOf(
            "first" to { attempts += "first"; throw UnsatisfiedLinkError("first failed") },
            "second" to { attempts += "second" },
        )

        assertTrue(SqlCipherNative.ensureLoaded(context))
        assertEquals(listOf("first", "second"), attempts)
    }

    @Test
    fun `ensureLoaded caches failure and does not retry strategies`() {
        var calls = 0
        val failure = UnsatisfiedLinkError("all failed")
        SqlCipherNative.loadStrategiesForTesting = listOf(
            "only" to {
                calls++
                throw failure
            },
        )

        assertFalse(SqlCipherNative.ensureLoaded(context))
        assertFalse(SqlCipherNative.ensureLoaded(context))
        assertEquals(1, calls)
        assertSame(failure, SqlCipherNative.lastFailure)
    }

    @Test
    fun `markUnavailableForTesting blocks subsequent loads`() {
        SqlCipherNative.markUnavailableForTesting()
        SqlCipherNative.loadStrategiesForTesting = listOf("would_succeed" to { /* noop */ })

        assertFalse(SqlCipherNative.ensureLoaded(context))
        assertFalse(SqlCipherNative.isAvailable)
    }
}
