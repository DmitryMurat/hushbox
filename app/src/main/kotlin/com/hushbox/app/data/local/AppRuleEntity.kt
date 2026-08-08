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
 * [priority] — только `IMPORTANT`/`LOW`: `CRITICAL` пользователю через правила не выдаётся,
 * остаётся жёстким продуктовым оверрайдом ([CriticalPackageEntity]/`hasSensitiveKeyword`). `LOW`
 * здесь — ровно то же, что раньше делал отдельный (ныне удалённый) `AppSettingsEntity.pinnedPriority`
 * на уровне всего пакета: скрывает из системной шторки, оставляя видимым в «Скрытые» — никакого
 * «настоящего мьюта» (не сохранять/не показывать вовсе) через правила не бывает.
 */
@Entity(tableName = "app_rules", primaryKeys = ["packageName", "channelId"])
data class AppRuleEntity(
    val packageName: String,
    val channelId: String,
    val priority: Priority = Priority.IMPORTANT,
    val enabled: Boolean,
    val createdAt: Long,
) {
    companion object {
        /** «Все каналы» этого пакета. */
        const val ALL_CHANNELS_ID = ""
    }
}
