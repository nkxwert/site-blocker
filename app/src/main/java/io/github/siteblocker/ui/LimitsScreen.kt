package io.github.siteblocker.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.siteblocker.Ledger
import io.github.siteblocker.R
import io.github.siteblocker.dns.Domains
import java.time.Instant
import java.time.ZoneId

/** Settings → Time limits: each site's daily allowance, opening/locking, and the hold time. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LimitsScreen(state: UiState, actions: UiActions, onBack: () -> Unit, guard: (Confirm) -> Unit, now: Long) {
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    val today = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay()
    val res = LocalContext.current.resources

    val limitTitle = stringResource(R.string.confirm_limit_title)
    val limitMessage = stringResource(R.string.confirm_limit_message)
    val openTitle = stringResource(R.string.confirm_open_title)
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

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.section_limits), fontWeight = FontWeight.SemiBold) },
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
            item {
                Text(
                    text = stringResource(R.string.limit_dialog_desc),
                    modifier = Modifier.padding(horizontal = 8.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            item { SectionTitle(stringResource(R.string.limits_sites_title)) }
            item {
                Group {
                    if (state.domains.isEmpty()) {
                        Text(
                            text = stringResource(R.string.empty),
                            modifier = Modifier.padding(20.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    state.domains.sorted().forEachIndexed { i, rule ->
                        if (i > 0) RowDivider()
                        val minutes = state.limits[rule]
                        if (minutes == null) {
                            UnlimitedRow(rule) { editing = rule }
                        } else {
                            val usage = Ledger.normalize(state.usage[rule], today, now)
                            AllowanceRow(
                                rule = rule,
                                limitMinutes = minutes,
                                usage = usage,
                                now = now,
                                blockingOn = state.running,
                                onEdit = { editing = rule },
                                onOpen = {
                                    val left = minutesUp(Ledger.remainingMs(usage, minutes * 60_000L, now))
                                    guard(
                                        Confirm(
                                            openTitle.format(Domains.display(rule)),
                                            res.getQuantityString(R.plurals.confirm_open_message, left, left),
                                        ) { actions.onOpenSite(rule) },
                                    )
                                },
                                onLock = { actions.onLockSite(rule) },
                            )
                        }
                    }
                }
            }

            item { SectionTitle(stringResource(R.string.section_lock)) }
            item {
                Group {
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
                    HoldSecondsPicker(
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
        }
    }
}

/** A site with no allowance: always blocked; tap to give it one. */
@Composable
private fun UnlimitedRow(rule: String, onEdit: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onEdit)
            .padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SiteAvatar(rule, highlight = false)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = Domains.display(rule),
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = stringResource(R.string.always_blocked),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = stringResource(R.string.set_limit),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
