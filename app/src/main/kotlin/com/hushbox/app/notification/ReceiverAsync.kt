package com.hushbox.app.notification

import android.content.BroadcastReceiver
import kotlin.concurrent.thread

internal const val RECEIVER_THREAD_NAME = "hushbox-receiver"

/**
 * [BroadcastReceiver.onReceive] идёт на главном потоке. Резолв EntryPoint тянет
 * [com.hushbox.app.di.CoroutineModule.provideApplicationScope] (`Dispatchers` clinit) и
 * конструкторы сторов с `runBlocking` по DataStore — на холодном старте это ANR; к дампу main
 * часто уже снова в [android.os.MessageQueue.nativePollOnce].
 *
 * Работа выполняется на коротком фоне после [BroadcastReceiver.goAsync], чтобы система не
 * считала receiver завершённым до конца [block].
 */
internal fun BroadcastReceiver.goAsyncOffMain(block: () -> Unit) {
    val pendingResult = goAsync()
    thread(name = RECEIVER_THREAD_NAME, isDaemon = true) {
        try {
            block()
        } finally {
            pendingResult.finish()
        }
    }
}
