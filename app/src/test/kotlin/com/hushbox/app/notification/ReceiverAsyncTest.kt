package com.hushbox.app.notification

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class ReceiverAsyncTest {

    @Test
    fun `goAsyncOffMain runs the block off the calling thread`() {
        val caller = Thread.currentThread()
        val ranOn = AtomicReference<Thread>()
        val done = CountDownLatch(1)
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                goAsyncOffMain {
                    ranOn.set(Thread.currentThread())
                    done.countDown()
                }
            }
        }

        receiver.onReceive(RuntimeEnvironment.getApplication(), Intent())

        assertTrue(done.await(5, TimeUnit.SECONDS))
        assertNotEquals(caller, ranOn.get())
        assertEquals(RECEIVER_THREAD_NAME, ranOn.get().name)
    }
}
