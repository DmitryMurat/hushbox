package com.hushbox.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.hushbox.app.R
import com.hushbox.app.data.local.AppRuleEntity

/**
 * Форма добавления/редактирования правила. `original` — редактируемая запись (`null` при
 * создании нового правила). `initial` задаёт приложение/канал, с которых форма открывается уже
 * заполненной — используется и для редактирования, и для предзаполнения из карточки оповещения
 * (см. [RulePrefill]).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RuleFormSheet(
    viewModel: RulesViewModel,
    original: AppRuleEntity?,
    initial: RulePrefill?,
    onDismiss: () -> Unit,
    onSave: (packageName: String, channelId: String) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState()
    val availableApps by viewModel.availableApps.collectAsState()

    var selectedPackage by remember { mutableStateOf(initial?.packageName) }
    var selectedChannel by remember { mutableStateOf(initial?.channelId) }
    var seenChannels by remember { mutableStateOf<List<String>>(emptyList()) }
    var appQuery by remember { mutableStateOf("") }
    var isDuplicate by remember { mutableStateOf(false) }

    LaunchedEffect(selectedPackage) {
        val packageName = selectedPackage
        seenChannels = if (packageName != null) viewModel.channelsFor(packageName) else emptyList()
    }

    LaunchedEffect(selectedPackage, selectedChannel) {
        val packageName = selectedPackage
        val channelId = selectedChannel
        isDuplicate = if (packageName != null && channelId != null) {
            viewModel.isDuplicate(original, packageName, channelId)
        } else {
            false
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
            Text(
                text = if (original != null) stringResource(R.string.rule_form_title_edit) else stringResource(R.string.rule_form_title_new),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(bottom = 12.dp),
            )

            Text(stringResource(R.string.label_naming), style = MaterialTheme.typography.labelLarge)
            val currentPackage = selectedPackage
            if (currentPackage == null) {
                AppPicker(
                    apps = availableApps,
                    query = appQuery,
                    onQueryChange = { appQuery = it },
                    onSelect = { packageName ->
                        selectedPackage = packageName
                        selectedChannel = null
                        appQuery = ""
                    },
                )
            } else {
                SelectedRow(
                    label = AppIconCache.peekLabel(currentPackage) ?: currentPackage,
                    packageName = currentPackage,
                    onChangeClick = {
                        selectedPackage = null
                        selectedChannel = null
                    },
                )
            }

            if (currentPackage != null) {
                Text(stringResource(R.string.label_channel), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 16.dp))
                val currentChannel = selectedChannel
                if (currentChannel == null) {
                    ChannelPicker(
                        channels = seenChannels,
                        onSelect = { channelId -> selectedChannel = channelId },
                    )
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(channelDisplayLabel(currentChannel), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                        TextButton(onClick = { selectedChannel = null }) { Text(stringResource(R.string.action_change)) }
                    }
                }
            }

            if (isDuplicate) {
                Text(
                    text = stringResource(R.string.rule_duplicate_error),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 12.dp),
                )
            }

            Button(
                onClick = { onSave(selectedPackage!!, selectedChannel!!) },
                enabled = selectedPackage != null && selectedChannel != null && !isDuplicate,
                modifier = Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 16.dp),
            ) {
                Text(stringResource(R.string.action_save))
            }
        }
    }
}

@Composable
private fun SelectedRow(label: String, packageName: String, onChangeClick: () -> Unit) {
    val context = LocalContext.current
    var iconBitmap by remember(packageName) { mutableStateOf(AppIconCache.peekIcon(packageName)) }
    var resolvedLabel by remember(packageName) { mutableStateOf(label) }
    LaunchedEffect(packageName) {
        iconBitmap = AppIconCache.icon(context, packageName)
        resolvedLabel = AppIconCache.label(context, packageName)
    }
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(modifier = Modifier.size(24.dp)) {
            val icon = iconBitmap
            if (icon != null) {
                Image(bitmap = icon, contentDescription = null, modifier = Modifier.size(24.dp))
            } else {
                Icon(Icons.Filled.Apps, contentDescription = null, modifier = Modifier.size(24.dp))
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Text(resolvedLabel, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        TextButton(onClick = onChangeClick) { Text(stringResource(R.string.action_change)) }
    }
}

@Composable
private fun ChannelPicker(channels: List<String>, onSelect: (String) -> Unit) {
    LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 240.dp).padding(vertical = 8.dp)) {
        item(key = "all") {
            Row(
                modifier = Modifier.fillMaxWidth().clickable { onSelect(AppRuleEntity.ALL_CHANNELS_ID) }.padding(vertical = 12.dp),
            ) {
                Text(stringResource(R.string.all_channels), style = MaterialTheme.typography.bodyLarge)
            }
        }
        items(channels, key = { it }) { channelId ->
            Row(
                modifier = Modifier.fillMaxWidth().clickable { onSelect(channelId) }.padding(vertical = 12.dp),
            ) {
                Text(channelId, style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}
