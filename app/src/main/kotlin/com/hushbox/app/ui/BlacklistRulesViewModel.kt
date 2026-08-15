package com.hushbox.app.ui

import com.hushbox.app.data.local.AppRuleEntity
import com.hushbox.app.data.local.RuleKind
import com.hushbox.app.data.repository.AppBlacklistRuleRepository
import com.hushbox.app.data.repository.CriticalPackageRepository
import com.hushbox.app.notification.Priority
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

/** ViewModel вкладки «Чёрный список» — без выбора приоритета, правила только скрывают, остальная
 *  логика общая с [RulesViewModel] — см. [BaseRuleViewModel]. */
@HiltViewModel
class BlacklistRulesViewModel @Inject constructor(
    repository: AppBlacklistRuleRepository,
    private val criticalPackageRepository: CriticalPackageRepository,
) : BaseRuleViewModel(repository, RuleKind.BLACKLIST) {

    /** Незначащий заполнитель — [AppRuleEntity.priority] не используется для BLACKLIST-строк. */
    override fun priorityFor(original: AppRuleEntity?): Priority = Priority.IMPORTANT

    /** Показать в форме предупреждение, что правило сможет скрыть уведомления критичного источника (см. [RuleFormSheet]). */
    suspend fun isCriticalPackage(packageName: String): Boolean = criticalPackageRepository.isCriticalPackage(packageName)
}
