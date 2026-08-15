package com.hushbox.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hushbox.app.data.local.AppWhitelistRuleEntity
import com.hushbox.app.data.repository.AppWhitelistRuleRepository
import com.hushbox.app.notification.Priority
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class RulesViewModel @Inject constructor(
    private val repository: AppWhitelistRuleRepository,
) : ViewModel() {

    val rules: StateFlow<LoadState<List<AppWhitelistRuleEntity>>> = repository.observeRules()
        .stateInLoadable(viewModelScope)

    val availableApps: StateFlow<List<String>> = repository.observeDistinctPackagesForRules()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    suspend fun channelsFor(packageName: String): List<String> = repository.getChannelsSeenFor(packageName)

    /** Есть ли уже правило с такими же приложение+канал+текст, отличное от редактируемого (`original`). */
    suspend fun isDuplicate(original: AppWhitelistRuleEntity?, packageName: String, channelId: String, textPattern: String?): Boolean =
        repository.ruleExists(packageName, channelId, textPattern, excludeId = original?.id ?: 0)

    /**
     * `original` — редактируемое правило (его `id`/`enabled` переносятся на новую запись), либо
     * `null` при создании нового. `id` — суррогатный PK ([AppWhitelistRuleEntity.id]), поэтому смена
     * приложения/канала/текста у существующего правила — обычный upsert по тому же id, без отдельного
     * удаления старой записи. Приоритет правилам белого списка больше не выбирается — они всегда
     * поднимают уведомление до IMPORTANT.
     */
    fun save(original: AppWhitelistRuleEntity?, packageName: String, channelId: String, textPattern: String? = null) {
        viewModelScope.launch {
            repository.upsertRule(
                AppWhitelistRuleEntity(
                    id = original?.id ?: 0,
                    packageName = packageName,
                    channelId = channelId,
                    priority = Priority.IMPORTANT,
                    enabled = original?.enabled ?: true,
                    createdAt = original?.createdAt ?: System.currentTimeMillis(),
                    textPattern = textPattern,
                ),
            )
        }
    }

    fun delete(rule: AppWhitelistRuleEntity) {
        viewModelScope.launch { repository.deleteRule(rule.id) }
    }

    /** Отмена удаления (снэкбар "Отменить") — повторный upsert той же записи (тот же id) без
     *  отдельного метода восстановления в DAO. */
    fun restore(rule: AppWhitelistRuleEntity) {
        viewModelScope.launch { repository.upsertRule(rule) }
    }

    fun setEnabled(rule: AppWhitelistRuleEntity, enabled: Boolean) {
        viewModelScope.launch { repository.setRuleEnabled(rule.id, enabled) }
    }
}
