package com.hushbox.app.data.local

import androidx.room.Entity

/**
 * Правило-«allowlist»: уведомления пакета+канала должны всегда показываться, минуя обычную
 * классификацию — жёсткий оверрайд, который пользователь заводит вручную на экране «Правила»
 * (в отличие от [CriticalPackageEntity], который зашит продуктом). Составной ключ
 * (packageName, channelId), как и в [AppAffinityEntity] — приложение может слать одновременно
 * важные и шумные каналы, и правило должно применяться только к выбранному. `channelId == ""`
 * — сентинел «Все каналы» этого пакета (см. [AppAffinityEntity.UNKNOWN_CHANNEL_ID]).
 */
@Entity(tableName = "app_rules", primaryKeys = ["packageName", "channelId"])
data class AppRuleEntity(
    val packageName: String,
    val channelId: String,
    val enabled: Boolean,
    val createdAt: Long,
) {
    companion object {
        /** «Все каналы» этого пакета. */
        const val ALL_CHANNELS_ID = ""
    }
}
