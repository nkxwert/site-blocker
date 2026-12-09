package io.github.siteblocker.ui

import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import io.github.siteblocker.AppEntry
import io.github.siteblocker.Apps
import io.github.siteblocker.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Apps that skip the VPN, for banking apps and games that refuse to run while a
 * VPN is on. Adding one loosens protection, so it waits for a hold; removing
 * one doesn't. Browsers and commonly blocked apps aren't offered at all.
 *
 * [installed] and [labels] stand in for the package manager in previews.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppsScreen(
    state: UiState,
    actions: UiActions,
    onBack: () -> Unit,
    guard: (Confirm) -> Unit,
    installed: List<AppEntry>? = null,
    labels: Map<String, String>? = null,
) {
    val context = LocalContext.current
    var candidates by remember(installed) { mutableStateOf(installed) }
    LaunchedEffect(installed) {
        if (installed == null) candidates = withContext(Dispatchers.IO) { Apps.candidates(context) }
    }
    val excluded = remember(state.excludedApps, labels) {
        state.excludedApps.map { pkg -> AppEntry(pkg, labels?.get(pkg) ?: Apps.label(context, pkg)) }
            .sortedBy { it.label.lowercase() }
    }
    var query by rememberSaveable { mutableStateOf("") }
    val shown = candidates.orEmpty()
        .filter { it.pkg !in state.excludedApps }
        .filter { query.isBlank() || it.label.contains(query.trim(), ignoreCase = true) }
    val confirmTitle = stringResource(R.string.apps_confirm_title)
    val confirmMessage = stringResource(R.string.apps_confirm_message)

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.apps_title), fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
        ) {
            item {
                Text(
                    stringResource(R.string.apps_intro),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                )
            }
            if (state.lockdown && state.excludedApps.isNotEmpty()) {
                item {
                    Spacer(Modifier.height(12.dp))
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        shape = RoundedCornerShape(20.dp),
                    ) {
                        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Warning, contentDescription = null)
                            Spacer(Modifier.width(12.dp))
                            Text(stringResource(R.string.apps_lockdown_warning), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }

            item { SectionTitle(stringResource(R.string.apps_excluded_title), count = excluded.size.takeIf { it > 0 }) }
            if (excluded.isEmpty()) {
                item {
                    Group {
                        Text(
                            stringResource(R.string.apps_excluded_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
            } else {
                item {
                    Group {
                        excluded.forEachIndexed { i, app ->
                            if (i > 0) RowDivider()
                            AppRow(app) {
                                IconButton(onClick = { actions.onAppExcluded(app.pkg, false) }) {
                                    Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.apps_remove))
                                }
                            }
                        }
                    }
                }
            }

            item { SectionTitle(stringResource(R.string.apps_add_title)) }
            item {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it.take(40) },
                    placeholder = { Text(stringResource(R.string.apps_search_hint)) },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(12.dp))
            }
            when {
                candidates == null -> item {
                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                shown.isEmpty() -> item {
                    Text(
                        stringResource(R.string.apps_none_found),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }
                else -> itemsIndexed(shown, key = { _, app -> app.pkg }) { i, app ->
                    val shape = when {
                        shown.size == 1 -> RoundedCornerShape(20.dp)
                        i == 0 -> RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
                        i == shown.lastIndex -> RoundedCornerShape(bottomStart = 20.dp, bottomEnd = 20.dp)
                        else -> RoundedCornerShape(0.dp)
                    }
                    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = shape) {
                        Column {
                            if (i > 0) RowDivider()
                            AppRow(
                                app,
                                modifier = Modifier.clickable {
                                    guard(
                                        Confirm(confirmTitle, confirmMessage.format(app.label)) {
                                            actions.onAppExcluded(app.pkg, true)
                                        },
                                    )
                                },
                            ) {
                                Icon(
                                    Icons.Filled.Add,
                                    contentDescription = stringResource(R.string.apps_add),
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(12.dp),
                                )
                            }
                        }
                    }
                }
            }
            item {
                Text(
                    stringResource(R.string.apps_protected_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 12.dp),
                )
            }
        }
    }
}

@Composable
private fun AppRow(app: AppEntry, modifier: Modifier = Modifier, trailing: @Composable () -> Unit) {
    Row(
        modifier = modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIcon(app)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(app.label, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                app.pkg,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        trailing()
    }
}

private val appIcons = LruCache<String, ImageBitmap>(64)

@Composable
private fun AppIcon(app: AppEntry) {
    val context = LocalContext.current
    var icon by remember(app.pkg) { mutableStateOf(appIcons.get(app.pkg)) }
    LaunchedEffect(app.pkg) {
        if (icon != null) return@LaunchedEffect
        icon = withContext(Dispatchers.IO) {
            runCatching {
                context.packageManager.getApplicationIcon(app.pkg).toBitmap(96, 96).asImageBitmap()
            }.getOrNull()
        }?.also { appIcons.put(app.pkg, it) }
    }
    Box(
        Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        val image = icon
        if (image != null) {
            Image(image, contentDescription = null, modifier = Modifier.size(40.dp))
        } else {
            Text(
                app.label.firstOrNull()?.uppercase() ?: "?",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
