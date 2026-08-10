package com.hushbox.app.ui

import com.hushbox.app.data.repository.FeedbackRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private class FakeFeedbackRepository : FeedbackRepository {
    var lastText: String? = null
    var lastIncludeDeviceStats: Boolean? = null
    var shouldFail = false

    // Позволяет тесту заметить состояние SENDING до того, как submitFeedback завершится.
    val gate = CompletableDeferred<Unit>()

    override suspend fun submitFeedback(text: String, includeDeviceStats: Boolean) {
        gate.await()
        lastText = text
        lastIncludeDeviceStats = includeDeviceStats
        if (shouldFail) throw RuntimeException("network error")
    }
}

class FeedbackViewModelTest {

    private val mainDispatcher = StandardTestDispatcher()
    private lateinit var repository: FakeFeedbackRepository
    private lateinit var viewModel: FeedbackViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(mainDispatcher)
        repository = FakeFeedbackRepository()
        viewModel = FeedbackViewModel(repository)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `submitFeedback passes trimmed text and stats flag to repository`() = runTest {
        repository.gate.complete(Unit)

        viewModel.submitFeedback("  hello  ", includeDeviceStats = true)
        mainDispatcher.scheduler.advanceUntilIdle()

        assertEquals("hello", repository.lastText)
        assertEquals(true, repository.lastIncludeDeviceStats)
        assertEquals(FeedbackSendState.SENT, viewModel.sendState.value)
    }

    @Test
    fun `submitFeedback reports SENDING while the repository call is in flight`() = runTest {
        viewModel.submitFeedback("hello", includeDeviceStats = false)
        mainDispatcher.scheduler.runCurrent()

        assertEquals(FeedbackSendState.SENDING, viewModel.sendState.value)

        repository.gate.complete(Unit)
        mainDispatcher.scheduler.advanceUntilIdle()

        assertEquals(FeedbackSendState.SENT, viewModel.sendState.value)
    }

    @Test
    fun `submitFeedback reports ERROR when the repository call fails`() = runTest {
        repository.shouldFail = true
        repository.gate.complete(Unit)

        viewModel.submitFeedback("hello", includeDeviceStats = false)
        mainDispatcher.scheduler.advanceUntilIdle()

        assertEquals(FeedbackSendState.ERROR, viewModel.sendState.value)
    }

    @Test
    fun `submitFeedback ignores blank text`() = runTest {
        repository.gate.complete(Unit)

        viewModel.submitFeedback("   ", includeDeviceStats = true)
        mainDispatcher.scheduler.advanceUntilIdle()

        assertEquals(null, repository.lastText)
        assertEquals(FeedbackSendState.IDLE, viewModel.sendState.value)
    }

    @Test
    fun `resetSendState returns to IDLE`() = runTest {
        repository.gate.complete(Unit)
        viewModel.submitFeedback("hello", includeDeviceStats = false)
        mainDispatcher.scheduler.advanceUntilIdle()
        assertTrue(viewModel.sendState.value == FeedbackSendState.SENT)

        viewModel.resetSendState()

        assertEquals(FeedbackSendState.IDLE, viewModel.sendState.value)
    }
}
