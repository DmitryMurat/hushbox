package com.hushbox.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hushbox.app.data.local.AppRuleEntity
import com.hushbox.app.data.repository.AppRuleRepository
import com.hushbox.app.notification.Priority
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class RulesViewModel @Inject constructor(
    private val repository: AppRuleRepository,
) : ViewModel() {

    val rules: StateFlow<LoadState<List<AppRuleEntity>>> = repository.observeRules()
        .stateInLoadable(viewModelScope)

    val availableApps: StateFlow<List<String>> = repository.observeDistinctPackagesForRules()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    suspend fun channelsFor(packageName: String): List<String> = repository.getChannelsSeenFor(packageName)

    /** Есть ли уже правило с такой парой приложение+канал, отличное от редактируемого (`original`). */
    suspend fun isDuplicate(original: AppRuleEntity?, packageName: String, channelId: String): Boolean {
        if (original != null && original.packageName == packageName && original.channelId == channelId) return false
        return repository.ruleExists(packageName, channelId)
    }

    /**
     * `original` — редактируемое правило (его ключ и `enabled` переносятся на новую запись), либо
     * `null` при создании нового. Если пользователь в форме сменил приложение/канал, старая запись
     * удаляется отдельно — составной ключ (packageName, channelId) не позволяет "переехать" upsert'ом.
     * Приоритет правилам белого списка больше не выбирается — они всегда поднимают уведомление до IMPORTANT.
     */
    fun save(original: AppRuleEntity?, packageName: String, channelId: String, textPattern: String? = null) {
        viewModelScope.launch {
            if (original != null && (original.packageName != packageName || original.channelId != channelId)) {
                repository.deleteRule(original.packageName, original.channelId)
            }
            repository.upsertRule(
                AppRuleEntity(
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

    fun delete(rule: AppRuleEntity) {
        viewModelScope.launch { repository.deleteRule(rule.packageName, rule.channelId) }
    }

    /** Отмена удаления (снэкбар "Отменить") — составной ключ (packageName, channelId), поэтому
     *  просто повторный upsert той же записи, без отдельного метода восстановления в DAO. */
    fun restore(rule: AppRuleEntity) {
        viewModelScope.launch { repository.upsertRule(rule) }
    }

    fun setEnabled(rule: AppRuleEntity, enabled: Boolean) {
        viewModelScope.launch { repository.setRuleEnabled(rule.packageName, rule.channelId, enabled) }
    }
}
