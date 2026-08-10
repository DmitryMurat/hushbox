package com.hushbox.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hushbox.app.data.repository.FeedbackRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class FeedbackSendState { IDLE, SENDING, SENT, ERROR }

@HiltViewModel
class FeedbackViewModel @Inject constructor(
    private val repository: FeedbackRepository,
) : ViewModel() {

    private val _sendState = MutableStateFlow(FeedbackSendState.IDLE)
    val sendState: StateFlow<FeedbackSendState> = _sendState.asStateFlow()

    fun submitFeedback(text: String, includeDeviceStats: Boolean) {
        if (text.isBlank() || _sendState.value == FeedbackSendState.SENDING) return
        _sendState.value = FeedbackSendState.SENDING
        viewModelScope.launch {
            _sendState.value = try {
                repository.submitFeedback(text.trim(), includeDeviceStats)
                FeedbackSendState.SENT
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                FeedbackSendState.ERROR
            }
        }
    }

    fun resetSendState() {
        _sendState.value = FeedbackSendState.IDLE
    }
}
