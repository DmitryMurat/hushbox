package com.hushbox.app.debug

import android.content.Context
import android.util.Xml
import com.hushbox.app.BuildConfig
import com.hushbox.app.data.local.NotificationEntity
import java.io.File
import java.io.FileWriter
import java.io.StringWriter

/**
 * Отладочный экспорт уже накопленной в основной (SQLCipher-зашифрованной) БД истории уведомлений
 * в незашифрованный XML-файл на внешнем хранилище приложения — чтобы вытащить его через
 * `adb pull` без run-as/расшифровки, для разбора применимости персонализации по отправителю на
 * реальных уведомлениях конкретных приложений. Только debug-сборка ([BuildConfig.DEBUG]), по
 * кнопке на экране отладки — снепшот на момент нажатия, не непрерывный лог.
 *
 * Ограничение: только поля, которые реально сохраняются в [NotificationEntity]/
 * [com.hushbox.app.data.local.NotificationFeatureEntity] (пакет, канал, заголовок/текст, время) —
 * MessagingStyle/people/shortcutId исторически не сохранялись, их в экспорте нет и быть не может.
 */
object NotificationRawDumper {

    private const val HISTORY_FILE_NAME = "notification_history_dump.xml"

    /** Бросает исключение при неудаче (недоступно внешнее хранилище, ошибка записи) — вызывающая
     * сторона ([com.hushbox.app.ui.DebugNotificationsViewModel.exportHistoryDump]) сама решает, как
     * сообщить об этом пользователю, как и при отправке обратной связи (см. [FeedbackViewModel][com.hushbox.app.ui.FeedbackViewModel]). */
    fun exportHistory(context: Context, entries: List<Triple<String, String?, NotificationEntity>>) {
        if (!BuildConfig.DEBUG) return
        val file = historyFile(context) ?: error("External files dir unavailable")
        val writer = StringWriter()
        entries.forEach { (packageName, channelId, entity) ->
            writer.write(buildHistoryFragment(packageName, channelId, entity))
        }
        FileWriter(file, false).use { it.write(writer.toString()) }
    }

    private fun buildHistoryFragment(packageName: String, channelId: String?, entity: NotificationEntity): String {
        val writer = StringWriter()
        val serializer = Xml.newSerializer()
        serializer.setOutput(writer)
        serializer.startTag(null, "n")
        serializer.attribute(null, "pkg", packageName)
        serializer.attribute(null, "channel", channelId ?: "")
        serializer.attribute(null, "postedAt", entity.postedAt.toString())
        writeCdataTag(serializer, "title", entity.title)
        writeCdataTag(serializer, "text", entity.text)
        serializer.endTag(null, "n")
        serializer.flush()
        return writer.toString() + "\n"
    }

    private fun writeCdataTag(serializer: org.xmlpull.v1.XmlSerializer, tag: String, value: String?) {
        serializer.startTag(null, tag)
        if (value != null) serializer.cdsect(value)
        serializer.endTag(null, tag)
    }

    private fun historyFile(context: Context): File? = context.getExternalFilesDir(null)?.let { File(it, HISTORY_FILE_NAME) }
}
