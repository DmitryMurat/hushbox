package com.hushbox.app.di

import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Регрессия: applicationScope раньше не имел CoroutineExceptionHandler, и необработанное
 * исключение в любой его корутине (пайплайн перехвата, HushboxStatusNotifier) доходило до
 * дефолтного обработчика потока и крашило процесс — SupervisorJob защищает только соседние
 * корутины от отмены, а не от самого исключения.
 */
@RunWith(RobolectricTestRunner::class)
class CoroutineModuleTest {

    @Test
    fun `applicationScope has an exception handler installed`() {
        val scope = CoroutineModule.provideApplicationScope()

        assertNotNull(scope.coroutineContext[CoroutineExceptionHandler])
    }

    @Test
    fun `an exception in one coroutine is contained and does not cancel sibling coroutines`() {
        val scope = CoroutineModule.provideApplicationScope()

        kotlinx.coroutines.runBlocking {
            scope.launch { throw IllegalStateException("boom") }.join()

            // If the exception had propagated past the handler, the scope's own Job would be
            // cancelled and this sibling coroutine would never run its body.
            var sawCompletion = false
            scope.launch { sawCompletion = true }.join()

            assertTrue(sawCompletion)
        }
        assertTrue(scope.coroutineContext[Job]!!.isActive)
    }
}
