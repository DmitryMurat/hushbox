package com.hushbox.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.hushbox.app.R

/** Экран «Обратная связь» (маршрут [com.hushbox.app.ui.nav.HushboxDestinations.FEEDBACK]) —
 * текстовый отзыв с опциональной анонимной диагностикой устройства, см. [FeedbackViewModel]. */
@Composable
fun FeedbackScreen(
    onMenuClick: () -> Unit,
    onFeedbackSent: () -> Unit,
    viewModel: FeedbackViewModel = hiltViewModel(),
) {
    var text by rememberSaveable { mutableStateOf("") }
    var includeDeviceStats by rememberSaveable { mutableStateOf(true) }
    val sendState by viewModel.sendState.collectAsState()
    val focusManager = LocalFocusManager.current
    val snackbarHostState = remember { SnackbarHostState() }
    val sentMessage = stringResource(R.string.feedback_sent)
    val errorMessage = stringResource(R.string.feedback_error)

    LaunchedEffect(sendState) {
        when (sendState) {
            FeedbackSendState.SENT -> {
                text = ""
                snackbarHostState.showSnackbar(sentMessage)
                viewModel.resetSendState()
                onFeedbackSent()
            }
            FeedbackSendState.ERROR -> {
                snackbarHostState.showSnackbar(errorMessage)
                viewModel.resetSendState()
            }
            else -> Unit
        }
    }

    ScreenScaffold(title = stringResource(R.string.screen_feedback), onMenuClick = onMenuClick) { paddingValues ->
        Box(modifier = Modifier.padding(paddingValues).fillMaxSize().imePadding()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(160.dp),
                placeholder = { Text(stringResource(R.string.feedback_hint)) },
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.feedback_include_device_stats),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text(
                        text = stringResource(R.string.feedback_include_device_stats_description),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Switch(checked = includeDeviceStats, onCheckedChange = { includeDeviceStats = it })
            }
            Button(
                onClick = {
                    focusManager.clearFocus()
                    viewModel.submitFeedback(text, includeDeviceStats)
                },
                // SENT остаётся заблокированной: пока показывается снекбар с благодарностью и не
                // произошёл переход назад на "О приложении", пользователь не должен видеть, как
                // кнопка на миг разблокируется.
                enabled = text.isNotBlank() &&
                    sendState != FeedbackSendState.SENDING &&
                    sendState != FeedbackSendState.SENT,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.action_send))
            }
        }
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp),
        ) { data ->
            Snackbar { Text(data.visuals.message) }
        }
        }
    }
}
