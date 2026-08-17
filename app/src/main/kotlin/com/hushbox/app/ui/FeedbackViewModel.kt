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

@HiltViewModel
class FeedbackViewModel @Inject constructor(
    private val repository: FeedbackRepository,
) : ViewModel() {

    private val _sendState = MutableStateFlow(AsyncOpState.IDLE)
    val sendState: StateFlow<AsyncOpState> = _sendState.asStateFlow()

    fun submitFeedback(text: String, includeDeviceStats: Boolean) {
        if (text.isBlank() || _sendState.value == AsyncOpState.IN_PROGRESS) return
        _sendState.value = AsyncOpState.IN_PROGRESS
        viewModelScope.launch {
            _sendState.value = try {
                repository.submitFeedback(text.trim(), includeDeviceStats)
                AsyncOpState.SUCCESS
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AsyncOpState.ERROR
            }
        }
    }

    fun resetSendState() {
        _sendState.value = AsyncOpState.IDLE
    }
}
