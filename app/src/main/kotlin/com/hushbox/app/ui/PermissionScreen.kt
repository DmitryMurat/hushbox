package com.hushbox.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun PermissionScreen(
    isAccessGranted: Boolean,
    onRequestAccess: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (isAccessGranted) {
                Text(
                    text = "Доступ к уведомлениям выдан. Hushbox фильтрует уведомления в фоне.",
                    style = MaterialTheme.typography.bodyLarge,
                )
            } else {
                Text(
                    text = "Hushbox нужен доступ к уведомлениям, чтобы сортировать их по важности. " +
                        "Мы не отправляем содержимое уведомлений на серверы — вся обработка " +
                        "происходит на устройстве.",
                    style = MaterialTheme.typography.bodyLarge,
                )
                Spacer(modifier = Modifier.padding(top = 16.dp))
                Button(onClick = onRequestAccess) {
                    Text("Открыть настройки доступа")
                }
            }
        }
    }
}
