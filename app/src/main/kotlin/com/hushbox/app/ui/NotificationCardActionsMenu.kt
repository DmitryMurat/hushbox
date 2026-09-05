package com.hushbox.app.ui

import android.content.Intent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Snooze
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.hushbox.app.R
import com.hushbox.app.notification.Priority

/** Дополнительный сдвиг кнопки «⋮» вправо относительно правого края карточки. */
internal val NotificationCardMenuEndOffset = 12.dp

/**
 * Скрепка вложения (если есть) + пояснение «почему здесь» + выпадающее меню действий над
 * карточкой [item] — вынесено из [NotificationCard], который занимался и телом карточки, и этим
 * меню в одном composable. Состояние диалога вложения ([AttachmentViewerDialog]), sheet
 * пояснения и самого меню — локальные здесь же, а не подняты выше: наружу нужны только конечные
 * действия (колбэки), а не факт того, открыто ли меню.
 */
@Composable
internal fun NotificationCardActionsMenu(
    item: NotificationListItem,
    favoritesScreen: Boolean,
    showReclassifyAction: Boolean,
    onReclassifyClick: (target: Priority) -> Unit,
    onDeleteClick: () -> Unit,
    onAddToFavoritesClick: () -> Unit,
    onRemoveFromFavoritesClick: () -> Unit,
    onSnoozeClick: () -> Unit,
    modifier: Modifier = Modifier,
    showWhyAction: Boolean = true,
) {
    val notification = item.notification
    val context = LocalContext.current
    var showMenu by remember { mutableStateOf(false) }
    var showAttachment by remember { mutableStateOf(false) }
    var showWhySheet by remember { mutableStateOf(false) }
    val attachmentPath = notification.attachmentPath
    if (showAttachment && attachmentPath != null) {
        AttachmentViewerDialog(path = attachmentPath, onDismiss = { showAttachment = false })
    }
    if (showWhySheet && item.explanation != null) {
        val (_, appLabel) = rememberAppIcon(notification.packageName)
        ClassificationExplanationSheet(
            item = item,
            appLabel = appLabel,
            onDismiss = { showWhySheet = false },
        )
    }
    Row(modifier = modifier.offset(x = NotificationCardMenuEndOffset)) {
        if (attachmentPath != null) {
            // 40.dp вместо стандартных 48.dp у IconButton — вместе со вторым таким же
            // button'ом ниже даёт ровно 8+8=16.dp между значками (см. обсуждение с
            // пользователем), Row между ними без своего spacing.
            IconButton(onClick = { showAttachment = true }, modifier = Modifier.size(40.dp)) {
                Icon(
                    Icons.Filled.AttachFile,
                    // Уменьшена с дефолтных 24.dp — скрепка визуально выглядит крупнее MoreVert при одинаковом размере
                    modifier = Modifier.size(20.dp),
                    contentDescription = stringResource(R.string.cd_notification_attachment),
                )
            }
        }
        // Info слева от ⋮: «Сегодня» и «История»; на Избранном и для SYSTEM скрыто.
        if (showWhyAction && item.explanation != null) {
            IconButton(onClick = { showWhySheet = true }, modifier = Modifier.size(40.dp)) {
                Icon(
                    Icons.Outlined.Info,
                    modifier = Modifier.size(20.dp),
                    contentDescription = stringResource(R.string.cd_why_here),
                )
            }
        }
        Box {
            IconButton(onClick = { showMenu = true }, modifier = Modifier.size(40.dp)) {
                Icon(
                    Icons.Filled.MoreVert,
                    contentDescription = stringResource(R.string.cd_notification_actions),
                )
            }
            DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                if (item.priority != Priority.SYSTEM) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.action_open_app)) },
                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null) },
                        onClick = {
                            showMenu = false
                            // Точный contentIntent исходного уведомления убран (см. PLAN.md):
                            // на Android 14+ Background Activity Launch policy молча блокирует
                            // send() для чужого PendingIntent, без CanceledException — фоллбэк
                            // не срабатывал, и пункт меню иногда ничего не делал. Всегда просто
                            // открываем приложение.
                            context.packageManager.getLaunchIntentForPackage(notification.packageName)?.let {
                                context.startActivity(it)
                            }
                        },
                    )
                }
                // Экран "Избранное" убирает пункт целиком — там снятие пометки идёт через
                // отдельный пункт "Убрать из избранного" ниже. Пункт не меняет подпись и не
                // прячется при isFavorite: повторный клик по уже избранному уведомлению просто
                // покажет снэкбар "Уведомление уже в избранном" (см. onAddToFavoritesClick).
                if (!favoritesScreen) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.action_add_to_favorite)) },
                        leadingIcon = { Icon(Icons.Filled.Star, contentDescription = null) },
                        onClick = {
                            showMenu = false
                            onAddToFavoritesClick()
                        },
                    )
                }
                // Системные (Priority.SYSTEM) нельзя отложить — как и с остальными пунктами
                // меню, недоступными для них, ими нельзя управлять из hushbox: снуз всё равно
                // не смог бы снять уведомление из шторки на это время (см. correctPriority).
                if (!favoritesScreen && item.priority != Priority.SYSTEM) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.action_snooze)) },
                        leadingIcon = { Icon(Icons.Filled.Snooze, contentDescription = null) },
                        onClick = {
                            showMenu = false
                            onSnoozeClick()
                        },
                    )
                }
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.action_share)) },
                    leadingIcon = { Icon(Icons.Filled.Share, contentDescription = null) },
                    onClick = {
                        showMenu = false
                        val title = notification.title.orEmpty()
                        val text = notification.text.orEmpty()
                        val sendIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, "$title\n$text")
                        }
                        context.startActivity(Intent.createChooser(sendIntent, null))
                    },
                )
                // Системные (Priority.SYSTEM) не проходят классификацию и их нельзя скрыть из
                // шторки — с ними ничего нельзя сделать, кроме как убрать из списка Hushbox.
                if (item.priority != Priority.SYSTEM) {
                    // Экран "Избранное" показывает урезанное меню без реклассификации приоритета
                    // (см. вопрос про область ограничения в описании фичи "Избранное").
                    // Экран "История" тоже не показывает реклассификацию — там нет вкладок
                    // приоритета, к которым она привязана (showReclassifyAction = false).
                    // На вкладке "Критичные" пункты реклассификации не показываем —
                    // критичный приоритет задаётся жёстким оверрайдом пакета и не подлежит
                    // ручной коррекции. Скрытые → «в важные», важные → «в скрытые»;
                    // повторно в ту же вкладку не предлагаем. matchesRule — жёсткое
                    // правило allow/deny, его тоже нельзя перебить ручной коррекцией.
                    if (!favoritesScreen && showReclassifyAction && !item.matchesRule) {
                        when (item.priority) {
                            Priority.LOW -> DropdownMenuItem(
                                text = { Text(stringResource(R.string.action_mark_important)) },
                                leadingIcon = { Icon(Icons.Filled.Tune, contentDescription = null) },
                                onClick = {
                                    showMenu = false
                                    onReclassifyClick(Priority.IMPORTANT)
                                },
                            )
                            Priority.IMPORTANT -> DropdownMenuItem(
                                text = { Text(stringResource(R.string.action_mark_hidden)) },
                                leadingIcon = { Icon(Icons.Filled.Tune, contentDescription = null) },
                                onClick = {
                                    showMenu = false
                                    onReclassifyClick(Priority.LOW)
                                },
                            )
                            else -> Unit
                        }
                    }
                }
                // Экран "Сегодня" не показывает этот пункт — там снятие пометки не нужно
                // (см. упрощение работы с избранным), доступно только на экране "Избранное".
                if (favoritesScreen) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.action_remove_from_favorite)) },
                        leadingIcon = { Icon(Icons.Filled.StarBorder, contentDescription = null) },
                        onClick = {
                            showMenu = false
                            onRemoveFromFavoritesClick()
                        },
                    )
                }
                // Не показываем на "Избранном" — там подразумевается работа с уже отобранными
                // важными уведомлениями, глушить их звук не имеет смысла.
                if (!favoritesScreen) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.action_mute_sound)) },
                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.VolumeOff, contentDescription = null) },
                        onClick = {
                            showMenu = false
                            ChannelSoundSettings.launch(context, notification.packageName, item.channelId)
                        },
                    )
                }
                // Экран "Избранное" не показывает удаление уведомления целиком — там убрать
                // элемент из списка можно только через "Убрать из избранного" выше.
                if (!favoritesScreen) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.action_delete_from_list)) },
                        leadingIcon = { Icon(Icons.Filled.Delete, contentDescription = null) },
                        onClick = {
                            showMenu = false
                            onDeleteClick()
                        },
                    )
                }
            }
        }
    }
}
