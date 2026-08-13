package com.hushbox.app.data.local

import androidx.room.Entity

/**
 * Правило скрытия уведомлений по пакету+каналу — зеркало [AppRuleEntity], но вместо
 * принудительного повышения приоритета просто помечает уведомление как скрытое
 * (см. [NotificationEntity.isBlacklisted]). Составной ключ (packageName, channelId),
 * `channelId == ""` — сентинел «Все каналы» этого пакета (см. [AppRuleEntity.ALL_CHANNELS_ID]).
 */
@Entity(tableName = "app_blacklist_rules", primaryKeys = ["packageName", "channelId"])
data class AppBlacklistRuleEntity(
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
