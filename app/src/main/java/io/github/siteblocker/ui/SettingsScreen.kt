package io.github.siteblocker.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AccountBox
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.siteblocker.BlocklistStore
import io.github.siteblocker.R
import io.github.siteblocker.Sites
import io.github.siteblocker.dns.Companions
import io.github.siteblocker.dns.Domains
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    state: UiState,
    actions: UiActions,
    onBack: () -> Unit,
    onOpenLimits: () -> Unit,
    onOpenQuotes: () -> Unit,
    guard: (Confirm) -> Unit,
    onOpenApps: () -> Unit = {},
) {
    var input by rememberSaveable { mutableStateOf("") }
    var invalid by remember { mutableStateOf(false) }
    val removeTitle = stringResource(R.string.confirm_remove_title)
    val removeMessage = stringResource(R.string.confirm_remove_message)
    val weakenTitle = stringResource(R.string.confirm_weaken_title)
    val weakenMessage = stringResource(R.string.confirm_weaken_message)
    /** Turning a protection off needs a hold; turning it on doesn't. */
    fun weaken(enabled: Boolean, apply: (Boolean) -> Unit) {
        if (enabled) apply(true) else guard(Confirm(weakenTitle, weakenMessage) { apply(false) })
    }
    val submit: () -> Unit = {
        // A name like "유튜브" isn't a domain, but the best suggestion for it is.
        val added = actions.onAdd(input) ||
            Sites.search(input, state.domains, limit = 1).firstOrNull()?.let { actions.onAdd(it.domain) } == true
        if (added) input = "" else invalid = true
    }

    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val stillBlocked = stringResource(R.string.still_blocked_by)
    /** Removes [domain]; if another entry still covers it, says which, so it isn't a surprise. */
    fun remove(domain: String) {
        actions.onRemove(domain)
        val rest = Companions.expand(state.domains - domain, state.blockRelated)
        val coveredBy = Domains.matchingRule(domain, rest) ?: return
        scope.launch {
            snackbar.showSnackbar(stillBlocked.format(Domains.display(domain), Domains.display(coveredBy)))
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbar) },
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
                SiteSuggestions(input, state.domains) { site ->
                    if (actions.onAdd(site.domain)) {
                        input = ""
                        invalid = false
                    }
                }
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
                            companions = if (state.blockRelated) state.companions[domain] ?: 0 else 0,
                            limitMinutes = state.limits[domain],
                            onRemove = {
                                guard(Confirm(removeTitle.format(Domains.display(it)), removeMessage) { remove(it) })
                            },
                        )
                    }
                }
            }

            item { SectionTitle(stringResource(R.string.section_block_all)) }
            item { BlockAllSection(state, actions, guard) }

            item { SectionTitle(stringResource(R.string.section_limits)) }
            item {
                Group {
                    NavRow(
                        icon = painterResource(R.drawable.ic_timer),
                        title = stringResource(R.string.limits_nav_title),
                        description = if (state.limits.isEmpty()) {
                            stringResource(R.string.limits_nav_desc)
                        } else {
                            pluralStringResource(R.plurals.limits_nav_count, state.limits.size, state.limits.size)
                        },
                        onClick = onOpenLimits,
                    )
                }
            }

            item { SectionTitle(stringResource(R.string.section_strength)) }
            item {
                Group {
                    SwitchRow(
                        icon = rememberVectorPainter(Icons.Filled.Warning),
                        title = stringResource(R.string.restricted_title),
                        description = stringResource(R.string.restricted_desc),
                        checked = state.restricted,
                        onChange = { weaken(it, actions.onRestrictedChanged) },
                    )
                    RowDivider()
                    SwitchRow(
                        icon = rememberVectorPainter(Icons.Filled.Share),
                        title = stringResource(R.string.related_title),
                        description = stringResource(R.string.related_desc),
                        checked = state.blockRelated,
                        onChange = { weaken(it, actions.onBlockRelatedChanged) },
                    )
                    RowDivider()
                    SwitchRow(
                        icon = rememberVectorPainter(Icons.Filled.Lock),
                        title = stringResource(R.string.bypass_title),
                        description = stringResource(
                            if (state.restricted) R.string.bypass_desc_forced else R.string.bypass_desc,
                        ),
                        // Illegal and adult blocking can't work with the bypass open, so it stays on.
                        checked = state.blockBypass || state.restricted,
                        onChange = { if (!state.restricted) weaken(it, actions.onBlockBypassChanged) },
                    )
                    RowDivider()
                    NavRow(
                        icon = rememberVectorPainter(Icons.Filled.AccountBox),
                        title = stringResource(R.string.apps_title),
                        description = if (state.excludedApps.isEmpty()) {
                            stringResource(R.string.apps_nav_desc)
                        } else {
                            pluralStringResource(R.plurals.apps_nav_count, state.excludedApps.size, state.excludedApps.size)
                        },
                        onClick = onOpenApps,
                    )
                    RowDivider()
                    NavRow(
                        icon = rememberVectorPainter(Icons.Filled.Refresh),
                        title = stringResource(R.string.always_on_title),
                        description = stringResource(R.string.always_on_desc),
                        onClick = actions.onOpenVpnSettings,
                    )
                }
            }

            item { SectionTitle(stringResource(R.string.section_display)) }
            item {
                Group {
                    SwitchRow(
                        icon = painterResource(R.drawable.ic_globe),
                        title = stringResource(R.string.icons_title),
                        description = stringResource(R.string.icons_desc),
                        checked = state.showIcons,
                        onChange = actions.onShowIconsChanged,
                    )
                    RowDivider()
                    SwitchRow(
                        icon = rememberVectorPainter(Icons.Filled.Star),
                        title = stringResource(R.string.quotes_title),
                        description = stringResource(R.string.quotes_desc),
                        checked = state.showQuotes,
                        onChange = actions.onShowQuotesChanged,
                    )
                    AnimatedVisibility(state.showQuotes) {
                        Column {
                            RowDivider()
                            Text(
                                text = stringResource(R.string.quotes_lang_title),
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
                            )
                            QuoteLangPicker(state.quoteLang, actions.onQuoteLangChanged)
                            RowDivider()
                            NavRow(
                                icon = rememberVectorPainter(Icons.Filled.Edit),
                                title = stringResource(R.string.quotes_custom_title),
                                description = if (state.customQuotes.isEmpty()) {
                                    stringResource(R.string.quotes_custom_desc)
                                } else {
                                    pluralStringResource(R.plurals.custom_quotes_count, state.customQuotes.size, state.customQuotes.size)
                                },
                                onClick = onOpenQuotes,
                            )
                        }
                    }
                }
            }

            item { SectionTitle(stringResource(R.string.section_notifications)) }
            item {
                Group {
                    SwitchRow(
                        icon = rememberVectorPainter(Icons.Filled.Notifications),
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


@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuoteLangPicker(selected: String, onPick: (String) -> Unit) {
    FlowRow(
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (lang in BlocklistStore.QUOTE_LANGS) {
            FilterChip(
                selected = lang == selected,
                onClick = { if (lang != selected) onPick(lang) },
                label = {
                    Text(
                        stringResource(
                            when (lang) {
                                "ko" -> R.string.lang_ko
                                "en" -> R.string.lang_en
                                else -> R.string.lang_auto
                            },
                        ),
                    )
                },
            )
        }
    }
}
