package com.hushbox.app.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.hushbox.app.notification.Priority

/** Различает, к какому из двух списков экрана «Правила» относится строка [AppRuleEntity] —
 *  белому (принудительное повышение приоритета) или чёрному (скрытие). Обе таблицы раньше
 *  существовали физически раздельно ([AppRuleDao] объединяет их в одну, дискриминируя по этому
 *  полю), поэтому большинство запросов DAO принимают [RuleKind] первым параметром. */
enum class RuleKind { WHITELIST, BLACKLIST }

/**
 * Правило приоритета/скрытия пользователя по пакету+каналу — жёсткий оверрайд обычной
 * классификации, который пользователь заводит вручную на экране «Правила» (в отличие от
 * [CriticalPackageEntity], который зашит продуктом). [kind] различает, к какому из двух списков
 * относится строка (см. [RuleKind]) — раньше это были две физически отдельные таблицы
 * (`app_whitelist_rules`/`app_blacklist_rules`) с почти идентичной структурой, теперь одна таблица
 * `app_rules`. `channelId == ""` — сентинел «Все каналы» этого пакета (см.
 * [AppAffinityEntity.UNKNOWN_CHANNEL_ID]).
 *
 * Ключ — суррогатный [id] (не составной (kind, packageName, channelId), как раньше у обеих
 * раздельных таблиц): для одного и того же пакета+канала может существовать несколько правил с
 * разным [textPattern] (например «общее» правило без текста и отдельное — под конкретный текст),
 * поэтому тройка kind+packageName+channelId сама по себе не уникальна, лишь индексирована для
 * быстрого поиска кандидатов ([AppRuleDao.findEnabledCandidates]).
 *
 * [priority] осмысленно только для `kind == WHITELIST` — форма правил белого списка всегда
 * сохраняет `IMPORTANT`: выбор приоритета пользователю больше не показывается, правило может
 * только поднять уведомление до важного. `CRITICAL` пользователю через правила не выдаётся,
 * остаётся жёстким продуктовым оверрайдом ([CriticalPackageEntity]/`hasSensitiveKeyword`). `LOW` в
 * этом поле возможен только у whitelist-правил, заведённых до отключения выбора приоритета —
 * миграция старых записей не делалась, поэтому чтение и
 * [com.hushbox.app.data.repository.gateRulePriority] по-прежнему обрабатывают и его. Для
 * `kind == BLACKLIST` строк правило только скрывает уведомление (см.
 * [NotificationEntity.isBlacklisted]), а [priority] — незначащий заполнитель (всегда `IMPORTANT`).
 *
 * [textPattern] — необязательное доп. условие: правило применяется, только если заголовок или текст
 * уведомления содержат эту подстроку (регистронезависимо). `null` — прежнее поведение, правило
 * зависит только от пакета+канала. [isNegated] инвертирует это условие («не содержит» вместо
 * «содержит»); на правило без [textPattern] не влияет.
 */
@Entity(tableName = "app_rules", indices = [Index(value = ["kind", "packageName", "channelId"])])
data class AppRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val kind: RuleKind,
    val packageName: String,
    val channelId: String,
    val priority: Priority = Priority.IMPORTANT,
    val enabled: Boolean,
    val createdAt: Long,
    val textPattern: String? = null,
    val isNegated: Boolean = false,
) {
    companion object {
        /** «Все каналы» этого пакета. */
        const val ALL_CHANNELS_ID = ""
    }
}
