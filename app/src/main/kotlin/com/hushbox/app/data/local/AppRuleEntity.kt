package com.hushbox.app.data.local

import androidx.room.Entity
import com.hushbox.app.notification.Priority

/**
 * Правило приоритета пользователя по пакету+каналу — жёсткий оверрайд обычной классификации,
 * который пользователь заводит вручную на экране «Правила» (в отличие от [CriticalPackageEntity],
 * который зашит продуктом). Составной ключ (packageName, channelId), как и в [AppAffinityEntity] —
 * приложение может слать одновременно важные и шумные каналы, и правило должно применяться только
 * к выбранному. `channelId == ""` — сентинел «Все каналы» этого пакета (см.
 * [AppAffinityEntity.UNKNOWN_CHANNEL_ID]).
 *
 * [priority] — форма правил всегда сохраняет `IMPORTANT`: выбор приоритета пользователю больше не
 * показывается, правило может только поднять уведомление до важного. `CRITICAL` пользователю через
 * правила не выдаётся, остаётся жёстким продуктовым оверрайдом ([CriticalPackageEntity]/`hasSensitiveKeyword`).
 * `LOW` в этом поле возможен только у правил, заведённых до отключения выбора приоритета — миграция
 * старых записей не делалась, поэтому чтение и [com.hushbox.app.data.repository.gateRulePriority]
 * по-прежнему обрабатывают и его.
 *
 * [textPattern] — необязательное доп. условие: правило применяется, только если заголовок или текст
 * уведомления содержат эту подстроку (регистронезависимо). `null` — прежнее поведение, правило
 * зависит только от пакета+канала.
 */
@Entity(tableName = "app_whitelist_rules", primaryKeys = ["packageName", "channelId"])
data class AppRuleEntity(
    val packageName: String,
    val channelId: String,
    val priority: Priority = Priority.IMPORTANT,
    val enabled: Boolean,
    val createdAt: Long,
    val textPattern: String? = null,
) {
    companion object {
        /** «Все каналы» этого пакета. */
        const val ALL_CHANNELS_ID = ""
    }
}
