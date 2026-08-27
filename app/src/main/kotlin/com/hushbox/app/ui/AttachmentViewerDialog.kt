package com.hushbox.app.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.hushbox.app.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private sealed interface AttachmentImageState {
    data object Loading : AttachmentImageState
    data class Loaded(val bitmap: ImageBitmap) : AttachmentImageState
    data object Failed : AttachmentImageState
}

/**
 * Полноэкранный просмотр превью вложения уведомления (см. [com.hushbox.app.notification.NotificationAttachmentExtractor]) —
 * открывается по тапу на значок вложения в [NotificationCard]. Свой экран в приложении, а не
 * системный просмотрщик через `Intent.ACTION_VIEW` — приватнее, не палится стороннему приложению,
 * какой файл открывают.
 *
 * Декод файла — на [Dispatchers.IO] через [produceState], а не в `remember` на потоке композиции:
 * файл ≤1024px, но синхронный `BitmapFactory.decodeFile` при открытии всё равно давал бы кадр
 * джанка. Пока идёт декод — крутилка.
 */
@Composable
fun AttachmentViewerDialog(path: String, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val state by produceState<AttachmentImageState>(AttachmentImageState.Loading, path) {
            value = withContext(Dispatchers.IO) {
                BitmapFactory.decodeFile(path)?.asImageBitmap()
                    ?.let { AttachmentImageState.Loaded(it) }
                    ?: AttachmentImageState.Failed
            }
        }
        Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
            when (val current = state) {
                AttachmentImageState.Loading -> CircularProgressIndicator(
                    color = Color.White,
                    modifier = Modifier.align(Alignment.Center),
                )
                is AttachmentImageState.Loaded -> Image(
                    bitmap = current.bitmap,
                    // null: сама картинка — не отдельный интерактивный элемент, а содержимое экрана;
                    // кнопка, открывшая его (см. NotificationCard), уже несёт описание действия.
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
                AttachmentImageState.Failed -> Text(
                    text = stringResource(R.string.msg_attachment_unavailable),
                    color = Color.White,
                    modifier = Modifier.align(Alignment.Center).padding(24.dp),
                )
            }
            IconButton(onClick = onDismiss, modifier = Modifier.align(Alignment.TopEnd).padding(8.dp)) {
                Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.action_close), tint = Color.White)
            }
        }
    }
}
