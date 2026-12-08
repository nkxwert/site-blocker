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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.siteblocker.R
import io.github.siteblocker.dns.Domains

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(state: UiState, actions: UiActions, onBack: () -> Unit, guard: (Confirm) -> Unit) {
    var input by rememberSaveable { mutableStateOf("") }
    var invalid by remember { mutableStateOf(false) }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }

    val removeTitle = stringResource(R.string.confirm_remove_title)
    val removeMessage = stringResource(R.string.confirm_remove_message)
    val limitTitle = stringResource(R.string.confirm_limit_title)
    val limitMessage = stringResource(R.string.confirm_limit_message)
    val weakenTitle = stringResource(R.string.confirm_weaken_title)
    val weakenMessage = stringResource(R.string.confirm_weaken_message)
    val holdTitle = stringResource(R.string.confirm_hold_title)
    val holdMessage = stringResource(R.string.confirm_hold_message)

    editing?.let { domain ->
        val current = state.limits[domain]
        LimitDialog(
            domain = domain,
            current = current,
            onDismiss = { editing = null },
            onPick = { minutes ->
                editing = null
                if (loosensLimit(current, minutes)) {
                    guard(Confirm(limitTitle.format(Domains.display(domain)), limitMessage) { actions.onSetLimit(domain, minutes) })
                } else {
                    actions.onSetLimit(domain, minutes)
                }
            },
        )
    }
    /** Turning a protection off needs a hold; turning it on doesn't. */
    fun weaken(enabled: Boolean, apply: (Boolean) -> Unit) {
        if (enabled) apply(true) else guard(Confirm(weakenTitle, weakenMessage) { apply(false) })
    }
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
                            limitMinutes = state.limits[domain],
                            onClick = { editing = domain },
                            onRemove = {
                                guard(Confirm(removeTitle.format(Domains.display(it)), removeMessage) { actions.onRemove(it) })
                            },
                        )
                    }
                }
            }

            item { SectionTitle(stringResource(R.string.section_limits)) }
            item {
                Group {
                    Text(
                        text = stringResource(R.string.limits_desc),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    RowDivider()
                    HoldSecondsRow(
                        selected = state.holdSeconds,
                        onPick = { s ->
                            if (s > state.holdSeconds) {
                                actions.onHoldSecondsChanged(s)
                            } else {
                                guard(Confirm(holdTitle, holdMessage) { actions.onHoldSecondsChanged(s) })
                            }
                        },
                    )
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
                        onChange = { weaken(it, actions.onBlockRelatedChanged) },
                    )
                    RowDivider()
                    SwitchRow(
                        icon = Icons.Filled.Lock,
                        title = stringResource(R.string.bypass_title),
                        description = stringResource(R.string.bypass_desc),
                        checked = state.blockBypass,
                        onChange = { weaken(it, actions.onBlockBypassChanged) },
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

@Composable
private fun HoldSecondsRow(selected: Int, onPick: (Int) -> Unit) {
    Column {
        Row(
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                Icon(
                    painterResource(R.drawable.ic_timer),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(16.dp))
            Column {
                Text(stringResource(R.string.hold_setting_title), style = MaterialTheme.typography.bodyLarge)
                Text(
                    text = stringResource(R.string.hold_setting_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        HoldSecondsPicker(selected, onPick)
    }
}
