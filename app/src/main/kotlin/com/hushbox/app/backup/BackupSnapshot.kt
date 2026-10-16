package com.hushbox.app.backup

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.hushbox.app.widget.DEFAULT_WIDGET_BACKGROUND_ARGB
import com.hushbox.app.widget.DEFAULT_WIDGET_TRANSPARENCY_PERCENT
import com.hushbox.app.widget.WidgetFont

/**
 * Снимок пользовательских данных для резервного копирования — правила, веса классификатора,
 * накопленная affinity (канал, отправитель SMS, шаблон) и настройки, но не зашифрованная БД
 * целиком (см. [BackupSnapshotSerializer] и причину исключения `hushbox.db` из Android Auto Backup
 * в `data_extraction_rules.xml`). [schemaVersion] — на случай, если формат снапшота придётся менять
 * несовместимо; текущие читатели/писатели работают только с [CURRENT_SCHEMA_VERSION].
 */
data class BackupSnapshot(
    val schemaVersion: Int,
    val createdAt: Long,
    val whitelistRules: List<WhitelistRuleSnapshot>,
    val blacklistRules: List<BlacklistRuleSnapshot>,
    val classifierWeights: WeightsSnapshot?,
    val classifierWeightsPairs: List<WeightsPairSnapshot>,
    val settings: SettingsSnapshot,
    val favorites: List<FavoriteNotificationSnapshot>,
    val contentAffinities: List<ContentAffinitySnapshot> = emptyList(),
    /** Накопленные opens/dismissals канала. Пустой список у старых бэкапов без этого поля. */
    val appAffinities: List<AppAffinitySnapshot> = emptyList(),
    /** Накопленные opens/dismissals отправителя SMS. Пустой список у старых бэкапов без этого поля. */
    val senderAffinities: List<SenderAffinitySnapshot> = emptyList(),
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION = 1

        /** Верхняя граница размера расшифрованного JSON снапшота, который парсит
         *  [BackupSnapshotSerializer.fromJson] — щит от намеренно раздутого/повреждённого файла
         *  до того, как он вообще попадёт в `org.json`. 32 МБ с большим запасом покрывают снапшот
         *  с тысячами избранных уведомлений и base64-вложениями; больше — уже подозрительно. */
        const val MAX_JSON_BYTES = 32 * 1024 * 1024

        /** Верхняя граница на количество правил/пар весов/affinity/избранных в одном снапшоте — защита от
         *  снапшота с абсурдным числом записей (случайная порча файла или намеренная атака), а не
         *  ограничение обычного использования. */
        const val MAX_LIST_SIZE = 20_000

        /** Допустимый диапазон [SettingsSnapshot.retentionDays] — тот же, что и UI выбора срока
         *  хранения на экране «Настройки» (см. `RetentionStore`), с запасом на оба края. */
        val RETENTION_DAYS_RANGE = 1..3650

        /** Допустимый диапазон [SettingsSnapshot.backupIntervalHours] — [BACKUP_INTERVAL_MANUAL] (0)
         *  как легаси-сентинел «выключено» плюс любой разумный интервал вплоть до месяца. */
        val BACKUP_INTERVAL_HOURS_RANGE = 0..(24 * 31)
    }
}

/** Зеркало [com.hushbox.app.data.local.AppRuleEntity] с `kind == RuleKind.WHITELIST` (таблица `app_rules`). */
data class WhitelistRuleSnapshot(
    val packageName: String,
    val channelId: String,
    val priority: String,
    val enabled: Boolean,
    val createdAt: Long,
    val textPattern: String?,
)

/** Зеркало [com.hushbox.app.data.local.AppRuleEntity] с `kind == RuleKind.BLACKLIST`. */
data class BlacklistRuleSnapshot(
    val packageName: String,
    val channelId: String,
    val enabled: Boolean,
    val createdAt: Long,
    val textPattern: String?,
)

/** Зеркало singleton-таблицы [com.hushbox.app.data.local.ClassifierWeightsEntity]. */
data class WeightsSnapshot(
    val wBias: Double,
    val wChannelImportance: Double,
    val wCategoryPrior: Double,
    val wAffinity: Double,
    val updatedAt: Long,
)

/** Зеркало [com.hushbox.app.data.local.ClassifierWeightsPairEntity]. */
data class WeightsPairSnapshot(
    val packageName: String,
    val channelId: String,
    val wBias: Double,
    val wChannelImportance: Double,
    val wCategoryPrior: Double,
    val wAffinity: Double,
    val updateCount: Int,
    val updatedAt: Long,
)

/** Зеркало [com.hushbox.app.data.local.AppAffinityEntity]. */
data class AppAffinitySnapshot(
    val packageName: String,
    val channelId: String,
    val opens: Double,
    val dismissals: Double,
    val score: Double,
    val updatedAt: Long,
)

/** Зеркало [com.hushbox.app.data.local.SenderAffinityEntity]. */
data class SenderAffinitySnapshot(
    val packageName: String,
    val channelId: String,
    val senderId: String,
    val opens: Double,
    val dismissals: Double,
    val score: Double,
    val updatedAt: Long,
)

/** Зеркало [com.hushbox.app.data.local.ContentAffinityEntity]. */
data class ContentAffinitySnapshot(
    val packageName: String,
    val channelId: String,
    val templateId: String,
    val preview: String,
    val opens: Double,
    val dismissals: Double,
    val score: Double,
    val updatedAt: Long,
)

/** Подмножество [com.hushbox.app.notification.RetentionStore]/[com.hushbox.app.notification.ProcessingStateStore]/
 *  [com.hushbox.app.backup.BackupSettingsStore]/[com.hushbox.app.widget.WidgetAppearanceStore],
 *  которое имеет смысл переносить между установками — без PIN/биометрии
 *  ([com.hushbox.app.security.AppLockStore]) и разовых UI-флагов (онбординг, последний открытый
 *  экран). [appLanguage] — null, если пользователь ни разу не выбирал язык явно
 *  (см. [com.hushbox.app.notification.resolveEffectiveLanguage]); в этом случае язык при
 *  восстановлении не переносится и остаётся выведенным из системной локали на целевом устройстве.
 *  Поля виджета имеют дефолт текущего вида, чтобы старый файл без этих ключей восстанавливался. */
data class SettingsSnapshot(
    val retentionDays: Int,
    val processRuleNotifications: Boolean,
    val smsProcessingEnabled: Boolean = true,
    val appLanguage: String?,
    val processingEnabled: Boolean,
    val autostartEnabled: Boolean,
    val backupIntervalHours: Int,
    val widgetFontFamily: String = WidgetFont.SANS.family,
    val widgetFontColorArgb: Int = Color.White.toArgb(),
    val widgetIconColorArgb: Int = Color.White.toArgb(),
    val widgetBackgroundColorArgb: Int = DEFAULT_WIDGET_BACKGROUND_ARGB,
    val widgetTransparencyPercent: Int = DEFAULT_WIDGET_TRANSPARENCY_PERCENT,
)

/** Зеркало [com.hushbox.app.data.local.NotificationEntity] с `isFavorite == true` — единственная
 *  часть содержимого уведомлений, которая попадает в бэкап (обычная история и БД целиком
 *  сознательно исключены, см. комментарий у [BackupSnapshot]). [attachmentBase64] — содержимое
 *  файла превью-вложения (см. [com.hushbox.app.notification.NotificationAttachmentStore]), если
 *  оно у уведомления есть; при восстановлении файл пересоздаётся на диске из этих байт. */
data class FavoriteNotificationSnapshot(
    val notificationKey: String,
    val packageName: String,
    val title: String?,
    val text: String?,
    val postedAt: Long,
    val correctedPriority: String?,
    val attachmentBase64: String?,
)
