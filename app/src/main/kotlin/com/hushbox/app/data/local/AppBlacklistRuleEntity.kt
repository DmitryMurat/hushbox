package com.hushbox.app.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Правило скрытия уведомлений по пакету+каналу — зеркало [AppRuleEntity], но вместо
 * принудительного повышения приоритета просто помечает уведомление как скрытое
 * (см. [NotificationEntity.isBlacklisted]). `channelId == ""` — сентинел «Все каналы» этого пакета
 * (см. [AppRuleEntity.ALL_CHANNELS_ID]).
 *
 * Ключ — суррогатный [id] (не составной (packageName, channelId), как раньше) — см. комментарий у
 * [AppRuleEntity.id]: для одного пакета+канала может быть несколько правил с разным [textPattern].
 *
 * [textPattern] — необязательное доп. условие: правило применяется, только если заголовок или текст
 * уведомления содержат эту подстроку (регистронезависимо). `null` — прежнее поведение, правило
 * зависит только от пакета+канала.
 */
@Entity(tableName = "app_blacklist_rules", indices = [Index(value = ["packageName", "channelId"])])
data class AppBlacklistRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val packageName: String,
    val channelId: String,
    val enabled: Boolean,
    val createdAt: Long,
    val textPattern: String? = null,
) {
    companion object {
        /** «Все каналы» этого пакета. */
        const val ALL_CHANNELS_ID = ""
    }
}
