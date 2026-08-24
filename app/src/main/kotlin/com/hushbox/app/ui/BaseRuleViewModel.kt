package com.hushbox.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hushbox.app.data.local.AppRuleEntity
import com.hushbox.app.data.local.RuleKind
import com.hushbox.app.data.repository.AppRuleRepository
import com.hushbox.app.notification.Priority
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Общая логика вкладок «Белый список»/«Чёрный список» экрана «Правила» ([RulesViewModel]/
 * [BlacklistRulesViewModel]) — единственное, чем они отличаются, это [kind] (какой список правил
 * читать/писать через [repository]) и [priorityFor] (какой [Priority] проставлять при сохранении:
 * для белого списка всегда `IMPORTANT`, для чёрного — незначащий заполнитель, см.
 * [AppRuleEntity.priority]).
 */
abstract class BaseRuleViewModel(
    private val repository: AppRuleRepository,
    private val kind: RuleKind,
) : ViewModel() {

    val rules: StateFlow<LoadState<List<AppRuleEntity>>> = repository.observeRules()
        .stateInLoadable(viewModelScope)

    val availableApps: StateFlow<List<String>> = repository.observeDistinctPackagesForRules()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    suspend fun channelsFor(packageName: String): List<String> = repository.getChannelsSeenFor(packageName)

    /** Есть ли уже правило с такими же приложение+канал+текст+инверсия, отличное от редактируемого (`original`). */
    suspend fun isDuplicate(original: AppRuleEntity?, packageName: String, channelId: String, textPattern: String?, isNegated: Boolean = false): Boolean =
        repository.ruleExists(packageName, channelId, textPattern, isNegated, excludeId = original?.id ?: 0)

    /** Приоритет, который проставляется при сохранении — см. класс-докстринг. */
    protected abstract fun priorityFor(original: AppRuleEntity?): Priority

    /**
     * `original` — редактируемое правило (его `id`/`enabled` переносятся на новую запись), либо
     * `null` при создании нового. `id` — суррогатный PK ([AppRuleEntity.id]), поэтому смена
     * приложения/канала/текста у существующего правила — обычный upsert по тому же id, без отдельного
     * удаления старой записи.
     */
    fun save(original: AppRuleEntity?, packageName: String, channelId: String, textPattern: String? = null, isNegated: Boolean = false) {
        viewModelScope.launch {
            repository.upsertRule(
                AppRuleEntity(
                    id = original?.id ?: 0,
                    kind = kind,
                    packageName = packageName,
                    channelId = channelId,
                    priority = priorityFor(original),
                    enabled = original?.enabled ?: true,
                    createdAt = original?.createdAt ?: System.currentTimeMillis(),
                    textPattern = textPattern,
                    isNegated = isNegated,
                ),
            )
        }
    }

    fun delete(rule: AppRuleEntity) {
        viewModelScope.launch { repository.deleteRule(rule.id) }
    }

    /** Отмена удаления (снэкбар "Отменить") — повторный upsert той же записи (тот же id) без
     *  отдельного метода восстановления в DAO. */
    fun restore(rule: AppRuleEntity) {
        viewModelScope.launch { repository.upsertRule(rule) }
    }

    fun setEnabled(rule: AppRuleEntity, enabled: Boolean) {
        viewModelScope.launch { repository.setRuleEnabled(rule.id, enabled) }
    }
}
