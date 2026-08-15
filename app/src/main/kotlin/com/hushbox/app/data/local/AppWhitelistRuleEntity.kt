package com.hushbox.app.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.hushbox.app.notification.Priority

/**
 * Правило приоритета пользователя по пакету+каналу — жёсткий оверрайд обычной классификации,
 * который пользователь заводит вручную на экране «Правила» (в отличие от [CriticalPackageEntity],
 * который зашит продуктом). `channelId == ""` — сентинел «Все каналы» этого пакета (см.
 * [AppAffinityEntity.UNKNOWN_CHANNEL_ID]).
 *
 * Ключ — суррогатный [id] (не составной (packageName, channelId), как раньше): для одного и того
 * же пакета+канала может существовать несколько правил с разным [textPattern] (например «общее»
 * правило без текста и отдельное — под конкретный текст), поэтому пара packageName+channelId сама
 * по себе больше не уникальна, лишь индексирована для быстрого поиска кандидатов ([AppWhitelistRuleDao.findEnabledCandidates]).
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
@Entity(tableName = "app_whitelist_rules", indices = [Index(value = ["packageName", "channelId"])])
data class AppWhitelistRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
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
