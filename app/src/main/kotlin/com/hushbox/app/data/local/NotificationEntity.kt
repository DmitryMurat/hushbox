package com.hushbox.app.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.hushbox.app.notification.Priority

@Entity(
    tableName = "notifications",
    indices = [
        Index(value = ["notificationKey"]),
        Index(value = ["postedAt"]),
        Index(value = ["packageName", "postedAt"]),
        Index(value = ["isFavorite", "postedAt"]),
    ],
)
data class NotificationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val notificationKey: String,
    val packageName: String,
    val title: String?,
    val text: String?,
    val postedAt: Long,
    val isRead: Boolean = false,
    /** Ручная коррекция классификации для этого конкретного оповещения, перекрывает классификатор. */
    val correctedPriority: Priority? = null,
    /**
     * Итоговый приоритет на момент постановки (результат
     * [com.hushbox.app.notification.NotificationClassifier.decidePostedNotification]) и после
     * ручной коррекции. SQL-агрегаты «скрытые за день» (виджет, график статистики) читают эту
     * колонку, а не сырой [score]: модельный скор не учитывает жёсткие оверрайды
     * (ключевые слова, звонок/будильник, критичный пакет).
     */
    val classifiedPriority: Priority? = null,
    /** Вес (вероятность "важно" от [com.hushbox.app.notification.OnlineLogisticRegression]) на момент постановки уведомления — для экрана отладки. */
    val score: Double? = null,
    /** Вес, пересчитанный сразу после последнего действия пользователя над этим уведомлением
     * (открытие/отклонение, перенос между IMPORTANT и LOW через меню на экране «Уведомления») —
     * фиксирует состояние модели непосредственно после реакции на это уведомление, в отличие от
     * [score], зафиксированного на момент постановки. Используется на экране отладки, чтобы
     * показывать последовательное изменение веса между уведомлениями. */
    val scoreAfter: Double? = null,
    /** Недискардируемое уведомление (FLAG_ONGOING_EVENT/FLAG_NO_CLEAR, см.
     * [com.hushbox.app.notification.isUnhideable]) от системного пакета ОС (см.
     * [com.hushbox.app.notification.SystemPackageResolver]) — не проходит классификацию, всегда
     * показывается во вкладке "Системные" с [com.hushbox.app.notification.Priority.SYSTEM].
     * Сторонний несмахиваемый статус (VPN и т.п.) пишется сюда только когда Hushbox его усыпил:
     * тогда карточка видна в «Скрытых» и «Истории», и перевод в «Важные» снимает snooze. */
    val isSystem: Boolean = false,
    /** Уведомление добавлено пользователем в избранное — исключается из ретеншна (см.
     * [com.hushbox.app.notification.NotificationRetentionRunner]) и доступно на отдельном экране. */
    val isFavorite: Boolean = false,
    /** Совпало с включённым IMPORTANT-правилом белого списка (см. [AppRuleEntity] с `kind == RuleKind.WHITELIST`)
     * на момент постановки — такие уведомления всегда сохраняются, но на главном экране
     * (вкладка «Уведомления») скрыты всегда, независимо от тумблера «Обработка правил»
     * (`processRuleNotifications`); в «Истории» показываются только когда тумблер включён; на
     * экране «Отладка» видны всегда. */
    val isWhitelisted: Boolean = false,
    /** Совпало с включённым правилом чёрного списка (см. [AppRuleEntity] с `kind == RuleKind.BLACKLIST`)
     * на момент постановки — такие уведомления всегда сохраняются, но на главном экране
     * (вкладка «Уведомления») скрыты всегда, независимо от тумблера «Обработка правил»; в
     * «Истории» показываются только когда тумблер включён; на экране «Отладка» видны всегда. */
    val isBlacklisted: Boolean = false,
    /** Момент (epoch millis), на который уведомление отложено пользователем через пункт меню
     * «Отложить уведомление» — `null`, если уведомление не отложено. Периодическая проверка
     * (см. `SnoozeCheckWorker`) показывает повторное системное уведомление, когда это время
     * наступает, и сбрасывает поле обратно в `null`. Повторно отложить уже отложенное уведомление
     * нельзя — пункт меню в этом случае только показывает уже выбранные дату/время. */
    val snoozedUntil: Long? = null,
    /** Путь к сохранённому превью изображения-вложения (фото/стикер), извлечённому из extras
     * уведомления (см. [com.hushbox.app.notification.NotificationAttachmentExtractor]) — `null`,
     * если приложение не вложило изображение в уведомление. Файл живёт синхронно с этой строкой:
     * удаляется вместе с ней (см. [com.hushbox.app.data.repository.NotificationRepositoryImpl]). */
    val attachmentPath: String? = null,
    /** Важное уведомление (Priority.IMPORTANT), приглушённое тихим режимом при включённой настройке
     * «Важные уведомления» (см. [com.hushbox.app.notification.QuietModeStateStore.queueImportantEnabled])
     * — ждёт повторного показа по завершении тихого режима (см.
     * [com.hushbox.app.notification.QueuedImportantNotifier]), который сбрасывает флаг обратно после показа. */
    val queuedForQuietMode: Boolean = false,
    /**
     * Рейтинговое скрытие усыплено в шторке и ещё можно вернуть до смены суток.
     * Не путать с [snoozedUntil] — то напоминание пользователя.
     */
    val ratingSnoozed: Boolean = false,
)
