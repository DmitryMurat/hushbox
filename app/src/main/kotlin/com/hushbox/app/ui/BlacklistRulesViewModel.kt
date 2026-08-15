package com.hushbox.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hushbox.app.data.local.AppBlacklistRuleEntity
import com.hushbox.app.data.repository.AppBlacklistRuleRepository
import com.hushbox.app.data.repository.CriticalPackageRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Зеркало [RulesViewModel] для вкладки «Чёрный список» — без выбора приоритета, правила только скрывают. */
@HiltViewModel
class BlacklistRulesViewModel @Inject constructor(
    private val repository: AppBlacklistRuleRepository,
    private val criticalPackageRepository: CriticalPackageRepository,
) : ViewModel() {

    val rules: StateFlow<LoadState<List<AppBlacklistRuleEntity>>> = repository.observeRules()
        .stateInLoadable(viewModelScope)

    val availableApps: StateFlow<List<String>> = repository.observeDistinctPackagesForRules()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    suspend fun channelsFor(packageName: String): List<String> = repository.getChannelsSeenFor(packageName)

    /** Показать в форме предупреждение, что правило сможет скрыть уведомления критичного источника (см. [RuleFormSheet]). */
    suspend fun isCriticalPackage(packageName: String): Boolean = criticalPackageRepository.isCriticalPackage(packageName)

    /** Есть ли уже правило с такой парой приложение+канал, отличное от редактируемого (`original`). */
    suspend fun isDuplicate(original: AppBlacklistRuleEntity?, packageName: String, channelId: String): Boolean {
        if (original != null && original.packageName == packageName && original.channelId == channelId) return false
        return repository.ruleExists(packageName, channelId)
    }

    /**
     * `original` — редактируемое правило (его ключ и `enabled` переносятся на новую запись), либо
     * `null` при создании нового. Если пользователь в форме сменил приложение/канал, старая запись
     * удаляется отдельно — составной ключ (packageName, channelId) не позволяет "переехать" upsert'ом.
     */
    fun save(original: AppBlacklistRuleEntity?, packageName: String, channelId: String, textPattern: String? = null) {
        viewModelScope.launch {
            if (original != null && (original.packageName != packageName || original.channelId != channelId)) {
                repository.deleteRule(original.packageName, original.channelId)
            }
            repository.upsertRule(
                AppBlacklistRuleEntity(
                    packageName = packageName,
                    channelId = channelId,
                    enabled = original?.enabled ?: true,
                    createdAt = original?.createdAt ?: System.currentTimeMillis(),
                    textPattern = textPattern,
                ),
            )
        }
    }

    fun delete(rule: AppBlacklistRuleEntity) {
        viewModelScope.launch { repository.deleteRule(rule.packageName, rule.channelId) }
    }

    /** Отмена удаления (снэкбар "Отменить") — составной ключ (packageName, channelId), поэтому
     *  просто повторный upsert той же записи, без отдельного метода восстановления в DAO. */
    fun restore(rule: AppBlacklistRuleEntity) {
        viewModelScope.launch { repository.upsertRule(rule) }
    }

    fun setEnabled(rule: AppBlacklistRuleEntity, enabled: Boolean) {
        viewModelScope.launch { repository.setRuleEnabled(rule.packageName, rule.channelId, enabled) }
    }
}
