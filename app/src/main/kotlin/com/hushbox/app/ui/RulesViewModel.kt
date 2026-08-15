package com.hushbox.app.ui

import com.hushbox.app.data.local.AppRuleEntity
import com.hushbox.app.data.local.RuleKind
import com.hushbox.app.data.repository.AppWhitelistRuleRepository
import com.hushbox.app.notification.Priority
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

/** ViewModel вкладки «Белый список» — правила приоритета всегда поднимают уведомление до
 *  IMPORTANT (приоритет пользователю больше не выбирается), остальная логика общая с
 *  [BlacklistRulesViewModel] — см. [BaseRuleViewModel]. */
@HiltViewModel
class RulesViewModel @Inject constructor(
    repository: AppWhitelistRuleRepository,
) : BaseRuleViewModel(repository, RuleKind.WHITELIST) {

    override fun priorityFor(original: AppRuleEntity?): Priority = Priority.IMPORTANT
}
