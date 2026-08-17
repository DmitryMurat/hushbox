package com.hushbox.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.hushbox.app.R

@Composable
fun AppPicker(
    apps: List<String>,
    query: String,
    onQueryChange: (String) -> Unit,
    onSelect: (String) -> Unit,
) {
    val context = LocalContext.current
    val resolvedLabels = remember { mutableStateMapOf<String, String>() }
    LaunchedEffect(apps) {
        apps.forEach { packageName ->
            if (!resolvedLabels.containsKey(packageName)) {
                resolvedLabels[packageName] = AppIconCache.label(context, packageName)
            }
        }
    }
    val filteredApps = remember(apps, query, resolvedLabels.toMap()) {
        fun label(packageName: String) = resolvedLabels[packageName] ?: AppIconCache.peekLabel(packageName) ?: packageName
        val filtered = if (query.isBlank()) {
            apps
        } else {
            apps.filter { label(it).contains(query, ignoreCase = true) }
        }
        filtered.sortedBy { label(it) }
    }
    SearchTextField(
        query = query,
        onQueryChange = onQueryChange,
        placeholder = stringResource(R.string.search_app_placeholder),
        modifier = Modifier.fillMaxWidth().height(40.dp).padding(top = 4.dp),
    )
    LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp).padding(vertical = 8.dp)) {
        items(filteredApps, key = { it }) { packageName ->
            SelectableAppRow(
                packageName = packageName,
                onClick = { onSelect(packageName) },
                modifier = Modifier.animateItem(),
            )
        }
        if (filteredApps.isEmpty()) {
            item(key = "empty") {
                Text(
                    stringResource(R.string.nothing_found),
                    style = MaterialTheme.typography.bodyMedium,
                    color = LocalContentColor.current,
                    modifier = Modifier.padding(vertical = 24.dp),
                )
            }
        }
    }
}

@Composable
private fun SelectableAppRow(packageName: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val (iconBitmap, label) = rememberAppIcon(packageName)
    Row(
        modifier = modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.size(24.dp)) {
            AppIconImage(icon = iconBitmap, size = 24.dp)
        }
        Spacer(modifier = Modifier.width(16.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}
