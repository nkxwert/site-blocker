package io.github.siteblocker.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.siteblocker.R

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(state: UiState, actions: UiActions, onBack: () -> Unit) {
    var input by rememberSaveable { mutableStateOf("") }
    var invalid by remember { mutableStateOf(false) }
    val submit: () -> Unit = {
        if (actions.onAdd(input)) input = "" else invalid = true
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings), fontWeight = FontWeight.SemiBold) },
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
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (state.privateDnsStrict) {
                item { PrivateDnsWarning(actions.onOpenPrivateDnsSettings) }
            }

            item { SectionTitle(stringResource(R.string.list_title), count = state.domains.size) }
            item {
                AddField(
                    value = input,
                    invalid = invalid,
                    onValueChange = {
                        input = it
                        invalid = false
                    },
                    onSubmit = submit,
                )
            }
            item {
                Group(Modifier.animateContentSize()) {
                    if (state.domains.isEmpty()) {
                        Text(
                            text = stringResource(R.string.empty),
                            modifier = Modifier.padding(20.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    state.domains.sorted().forEachIndexed { i, domain ->
                        if (i > 0) RowDivider()
                        DomainRow(
                            domain = domain,
                            stat = state.stats[domain],
                            companions = if (state.blockRelated) state.companionCount(domain) else 0,
                            onRemove = actions.onRemove,
                        )
                    }
                }
            }

            item { SectionTitle(stringResource(R.string.section_strength)) }
            item {
                Group {
                    SwitchRow(
                        icon = Icons.Filled.Share,
                        title = stringResource(R.string.related_title),
                        description = stringResource(R.string.related_desc),
                        checked = state.blockRelated,
                        onChange = actions.onBlockRelatedChanged,
                    )
                    RowDivider()
                    SwitchRow(
                        icon = Icons.Filled.Lock,
                        title = stringResource(R.string.bypass_title),
                        description = stringResource(R.string.bypass_desc),
                        checked = state.blockBypass,
                        onChange = actions.onBlockBypassChanged,
                    )
                    RowDivider()
                    NavRow(
                        icon = Icons.Filled.Refresh,
                        title = stringResource(R.string.always_on_title),
                        description = stringResource(R.string.always_on_desc),
                        onClick = actions.onOpenVpnSettings,
                    )
                }
            }

            item { SectionTitle(stringResource(R.string.section_notifications)) }
            item {
                Group {
                    SwitchRow(
                        icon = Icons.Filled.Notifications,
                        title = stringResource(R.string.notify_title),
                        description = stringResource(
                            if (state.notifyOnBlock && !state.notificationsAllowed) R.string.notify_denied else R.string.notify_desc,
                        ),
                        checked = state.notifyOnBlock && state.notificationsAllowed,
                        onChange = actions.onNotifyChanged,
                        descriptionIsError = state.notifyOnBlock && !state.notificationsAllowed,
                    )
                }
            }

            item { DnsNote() }
        }
    }
}
