package com.hushbox.app.ui

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.notification.NotificationAttachmentStore
import com.hushbox.app.notification.Priority
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/**
 * Значок вложения слева от кнопки-меню (три точки, см. TabNotificationScreen.kt) — показывается
 * только когда у уведомления есть сохранённое превью ([NotificationEntity.attachmentPath]), и по
 * тапу открывает полноэкранный просмотр ([AttachmentViewerDialog]).
 */
@RunWith(RobolectricTestRunner::class)
class NotificationCardAttachmentIconTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleItem(attachmentPath: String?) = NotificationListItem(
        notification = NotificationEntity(
            id = 1,
            notificationKey = "key-1",
            packageName = "com.example.app",
            title = "Title",
            text = "Text",
            postedAt = 0,
            attachmentPath = attachmentPath,
        ),
        priority = Priority.IMPORTANT,
        affinityScore = null,
        reasons = emptyList(),
        isPinned = false,
        appCategory = null,
        channelImportance = null,
        removalReasonLabel = null,
        channelId = null,
    )

    private fun setCard(attachmentPath: String?) {
        composeRule.setContent {
            NotificationCard(
                item = sampleItem(attachmentPath = attachmentPath),
                onClick = {},
                onReclassifyClick = {},
                onDeleteClick = {},
            )
        }
    }

    @Test
    fun `attachment icon is shown when the notification has a saved attachment`() {
        setCard(attachmentPath = "/data/data/com.hushbox.app/files/attachments/abc.jpg")

        composeRule.onNodeWithContentDescription("Open attachment").assertExists()
    }

    @Test
    fun `attachment icon is hidden when the notification has no attachment`() {
        setCard(attachmentPath = null)

        composeRule.onNodeWithContentDescription("Open attachment").assertDoesNotExist()
    }

    @Test
    fun `tapping the attachment icon opens the full-screen viewer`() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val file = File(NotificationAttachmentStore.dir(context), "abc.jpg")
        file.writeBytes(byteArrayOf(1, 2, 3))
        setCard(attachmentPath = file.absolutePath)

        composeRule.onNodeWithContentDescription("Open attachment").performClick()

        // Только диалог просмотра несёт кнопку "Закрыть" — её появление и значит, что диалог открылся.
        composeRule.onNodeWithContentDescription("Close").assertExists()
    }

    // Ветку "файл отсутствует на диске" (BitmapFactory.decodeFile == null -> текст-заглушка,
    // см. AttachmentViewerDialog) здесь не тестируем: Robolectric-шэдоу BitmapFactory.decodeFile
    // не воспроизводит реальный сбой декодирования для несуществующего пути — по умолчанию он
    // всегда успешно "декодирует" фиктивный Bitmap независимо от того, существует ли файл, так что
    // такой тест проверял бы поведение шэдоу, а не приложения.
}
