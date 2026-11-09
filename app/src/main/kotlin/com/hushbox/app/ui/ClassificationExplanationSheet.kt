package com.hushbox.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hushbox.app.R
import com.hushbox.app.notification.ExplanationReason
import com.hushbox.app.notification.Priority
import com.hushbox.app.notification.UserFacingExplanation

/**
 * Bottom sheet «Почему здесь?» — шапка, чип вкладки и (кроме критичных) чип веса,
 * абзацы с буллетами; для скрытых/важных — подсказка про ручную коррекцию.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClassificationExplanationSheet(
    item: NotificationListItem,
    appLabel: String,
    onDismiss: () -> Unit,
) {
    val explanation = item.explanation ?: return
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val (iconBitmap, _) = rememberAppIcon(item.notification.packageName)
    val primaryReason = stringResource(explanationReasonRes(explanation.primary))
    val secondaryReason = explanation.secondary?.let { stringResource(explanationReasonRes(it)) }
    val reasonParagraph = if (secondaryReason == null) {
        primaryReason
    } else {
        "$primaryReason $secondaryReason"
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 28.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIconImage(icon = iconBitmap, size = 40.dp)
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = appLabel,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = item.resolvedTitle(
                            hiddenBySystem = stringResource(R.string.notification_title_hidden_by_system),
                            noTitle = stringResource(R.string.notification_no_title),
                        ),
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PriorityChip(priority = item.priority)
                // У критичных вес модели не влияет на вкладку — плашка только вводит в заблуждение.
                if (item.priority != Priority.CRITICAL) {
                    WeightChip(
                        priority = item.priority,
                        score = item.notification.scoreAfter ?: item.notification.score,
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = "• $reasonParagraph",
                style = MaterialTheme.typography.bodyMedium,
            )
            // Подсказка про ручную коррекцию — только там, где в меню есть зеркальный
            // пункт («в важные» / «в скрытые»). На Критичных и Системных его нет.
            val reclassifyHint = when (item.priority) {
                Priority.LOW -> stringResource(R.string.explain_hidden_reclassify_hint)
                Priority.IMPORTANT -> stringResource(
                    R.string.explain_important_reclassify_hint,
                    stringResource(R.string.action_mark_hidden),
                )
                else -> null
            }
            if (reclassifyHint != null) {
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "• $reclassifyHint",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = stringResource(R.string.explain_privacy_footer),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun PriorityChip(priority: Priority) {
    val label = stringResource(
        when (priority) {
            Priority.CRITICAL -> R.string.tab_critical
            Priority.IMPORTANT -> R.string.tab_important
            Priority.LOW -> R.string.tab_low
            Priority.SYSTEM -> R.string.tab_system
        },
    )
    ExplanationChip(text = label, color = explanationChipColor(priority))
}

@Composable
private fun WeightChip(priority: Priority, score: Double?) {
    ExplanationChip(
        text = stringResource(R.string.explain_weight, score.formatWeight()),
        color = explanationChipColor(priority),
    )
}

@Composable
private fun ExplanationChip(text: String, color: Color) {
    Surface(
        color = color,
        shape = MaterialTheme.shapes.small,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun explanationChipColor(priority: Priority): Color = when (priority) {
    // Полупрозрачный оверлей, чтобы плашка оставалась блеклой и на светлой, и на тёмной теме.
    Priority.IMPORTANT -> ImportantWeightChipColor
    Priority.LOW -> HiddenWeightChipColor
    else -> MaterialTheme.colorScheme.surfaceVariant
}

private fun Double?.formatWeight(): String = if (this == null) "—" else "%.2f".format(this)

private val ImportantWeightChipColor = Color(0xFF4CAF50).copy(alpha = 0.22f)
private val HiddenWeightChipColor = Color(0xFFEF5350).copy(alpha = 0.22f)

internal fun explanationVerdictRes(priority: Priority, explanation: UserFacingExplanation): Int =
    when (explanation.primary) {
        ExplanationReason.EMERGENCY,
        ExplanationReason.SENSITIVE_KEYWORD,
        ExplanationReason.CALL_OR_ALARM,
        ExplanationReason.CRITICAL_PACKAGE,
        -> R.string.explain_verdict_critical_protected
        ExplanationReason.SYSTEM_REDACTED_SMS -> R.string.explain_verdict_important_redacted_sms
        ExplanationReason.RULE_IMPORTANT -> R.string.explain_verdict_important_rule
        ExplanationReason.RULE_LOW -> R.string.explain_verdict_hidden_rule
        ExplanationReason.MANUAL_CORRECTION -> R.string.explain_verdict_manual
        ExplanationReason.LEARNING_IMPORTANT -> R.string.explain_verdict_important_learning
        ExplanationReason.LEARNING_HIDDEN -> R.string.explain_verdict_hidden_learning
        ExplanationReason.INSUFFICIENT_DATA -> R.string.explain_verdict_learning
        ExplanationReason.UNKNOWN -> R.string.explain_verdict_fallback
        ExplanationReason.OFTEN_OPENS,
        ExplanationReason.OFTEN_DISMISSES,
        -> when (priority) {
            Priority.IMPORTANT -> R.string.explain_verdict_important_learning
            Priority.LOW -> R.string.explain_verdict_hidden_learning
            else -> R.string.explain_verdict_fallback
        }
    }

internal fun explanationReasonRes(reason: ExplanationReason): Int = when (reason) {
    ExplanationReason.EMERGENCY -> R.string.explain_reason_emergency
    ExplanationReason.SENSITIVE_KEYWORD -> R.string.explain_reason_sensitive_keyword
    ExplanationReason.CALL_OR_ALARM -> R.string.explain_reason_call_or_alarm
    ExplanationReason.CRITICAL_PACKAGE -> R.string.explain_reason_critical_package
    ExplanationReason.SYSTEM_REDACTED_SMS -> R.string.explain_reason_system_redacted_sms
    ExplanationReason.RULE_IMPORTANT -> R.string.explain_reason_rule_important
    ExplanationReason.RULE_LOW -> R.string.explain_reason_rule_low
    ExplanationReason.MANUAL_CORRECTION -> R.string.explain_reason_manual
    ExplanationReason.LEARNING_IMPORTANT -> R.string.explain_reason_learning_important
    ExplanationReason.LEARNING_HIDDEN -> R.string.explain_reason_learning_hidden
    ExplanationReason.OFTEN_OPENS -> R.string.explain_reason_often_opens
    ExplanationReason.OFTEN_DISMISSES -> R.string.explain_reason_often_dismisses
    ExplanationReason.INSUFFICIENT_DATA -> R.string.explain_reason_insufficient_data
    ExplanationReason.UNKNOWN -> R.string.explain_reason_unknown
}
