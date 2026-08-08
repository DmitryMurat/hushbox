package com.hushbox.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp

/** Иконка и отображаемое имя приложения — пока асинхронная загрузка из [AppIconCache] не
 * завершилась, содержит уже закэшированное значение (если есть). */
data class AppIconState(val icon: ImageBitmap?, val label: String)

/** Догружает иконку/лейбл приложения по [packageName] из [AppIconCache]. `packageName == null`
 * оставляет [AppIconState.icon] пустым и не запускает загрузку — используется там, где строка
 * относится не к конкретному приложению (например, «Все приложения»). */
@Composable
fun rememberAppIcon(packageName: String?): AppIconState {
    val context = LocalContext.current
    var icon by remember(packageName) { mutableStateOf(packageName?.let(AppIconCache::peekIcon)) }
    var label by remember(packageName) { mutableStateOf(packageName?.let { AppIconCache.peekLabel(it) ?: it }.orEmpty()) }
    if (packageName != null) {
        LaunchedEffect(packageName) {
            icon = AppIconCache.icon(context, packageName)
            label = AppIconCache.label(context, packageName)
        }
    }
    return AppIconState(icon, label)
}

/** Значок приложения: [icon], если уже загружен, иначе заглушка. */
@Composable
fun AppIconImage(icon: ImageBitmap?, size: Dp, modifier: Modifier = Modifier) {
    if (icon != null) {
        Image(bitmap = icon, contentDescription = null, modifier = modifier.size(size))
    } else {
        Icon(Icons.Filled.Apps, contentDescription = null, modifier = modifier.size(size))
    }
}
