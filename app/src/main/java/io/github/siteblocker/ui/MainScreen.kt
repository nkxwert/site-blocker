package io.github.siteblocker.ui

import android.text.format.DateUtils
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.siteblocker.BlockEvents
import io.github.siteblocker.BlockStat
import io.github.siteblocker.BlocklistStore
import io.github.siteblocker.R
import io.github.siteblocker.dns.Domains
import io.github.siteblocker.vpn.BlockerVpnService
import kotlinx.coroutines.delay

/** Snapshot of everything the screen shows; kept separate so previews can fake it. */
data class MainUiState(
    val running: Boolean,
    val domains: Set<String>,
    val stats: Map<String, BlockStat>,
    val notifyOnBlock: Boolean,
    val notificationsAllowed: Boolean,
)

@Composable
fun MainScreen(
    notificationsAllowed: Boolean,
    onToggle: (Boolean) -> Unit,
    onListChanged: () -> Unit,
    onNotifyChanged: (Boolean) -> Unit,
) {
    val state = MainUiState(
        running = BlockerVpnService.running.collectAsState().value,
        domains = BlocklistStore.domains.collectAsState().value,
        stats = BlockEvents.stats.collectAsState().value,
        notifyOnBlock = BlocklistStore.notifyOnBlock.collectAsState().value,
        notificationsAllowed = notificationsAllowed,
    )
    MainContent(
        state = state,
        onToggle = onToggle,
        onAdd = { raw ->
            BlocklistStore.add(raw).also { if (it) onListChanged() }
        },
        onRemove = { domain ->
            BlocklistStore.remove(domain)
            onListChanged()
        },
        onNotifyChanged = onNotifyChanged,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainContent(
    state: MainUiState,
    onToggle: (Boolean) -> Unit,
    onAdd: (String) -> Boolean,
    onRemove: (String) -> Unit,
    onNotifyChanged: (Boolean) -> Unit,
    now: Long? = null,
) {
    var input by rememberSaveable { mutableStateOf("") }
    var invalid by remember { mutableStateOf(false) }
    val submit: () -> Unit = {
        if (onAdd(input)) input = "" else invalid = true
    }

    val clock = now ?: rememberTickingNow()

    val recent = state.stats.values
        .filter { it.rule in state.domains }
        .sortedByDescending { it.lastAt }
        .take(5)
    val totalStopped = state.stats.values.sumOf { it.count }

    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = { Text(stringResource(R.string.app_name), fontWeight = FontWeight.SemiBold) },
                scrollBehavior = scroll,
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                StatusCard(
                    running = state.running,
                    siteCount = state.domains.size,
                    totalStopped = totalStopped,
                    onToggle = onToggle,
                )
            }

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

            if (recent.isNotEmpty()) {
                item { SectionTitle(stringResource(R.string.recent_title)) }
                item {
                    Group {
                        recent.forEachIndexed { i, stat ->
                            if (i > 0) RowDivider()
                            RecentRow(stat, clock)
                        }
                    }
                }
            }

            item { SectionTitle(stringResource(R.string.list_title), count = state.domains.size) }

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
                        DomainRow(domain, state.stats[domain], onRemove)
                    }
                }
            }

            item {
                Group {
                    NotifyRow(
                        checked = state.notifyOnBlock && state.notificationsAllowed,
                        denied = state.notifyOnBlock && !state.notificationsAllowed,
                        onChange = onNotifyChanged,
                    )
                }
            }

            item { DnsNote() }
        }
    }
}

/** Current time, refreshed every 30 s so relative times ("2 min. ago") stay right. */
@Composable
private fun rememberTickingNow(): Long {
    val time by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(30_000)
            value = System.currentTimeMillis()
        }
    }
    return time
}

@Composable
private fun StatusCard(running: Boolean, siteCount: Int, totalStopped: Int, onToggle: (Boolean) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val container by animateColorAsState(
        if (running) colors.primary else colors.surfaceContainerHigh,
        label = "statusContainer",
    )
    val content = if (running) colors.onPrimary else colors.onSurface
    Surface(
        shape = MaterialTheme.shapes.large,
        color = container,
        contentColor = content,
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .clickable { onToggle(!running) },
    ) {
        Column(Modifier.padding(24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(
                            if (running) colors.onPrimary.copy(alpha = 0.18f) else colors.primaryContainer,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Filled.Lock,
                        contentDescription = null,
                        tint = if (running) colors.onPrimary else colors.onPrimaryContainer,
                        modifier = Modifier.size(28.dp),
                    )
                }
                Spacer(Modifier.weight(1f))
                Switch(
                    checked = running,
                    onCheckedChange = onToggle,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = colors.primary,
                        checkedTrackColor = colors.onPrimary,
                        checkedBorderColor = colors.onPrimary,
                    ),
                )
            }
            Spacer(Modifier.height(20.dp))
            Text(
                text = stringResource(if (running) R.string.status_on else R.string.status_off),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = if (running) {
                    pluralStringResource(R.plurals.status_desc_on, siteCount, siteCount)
                } else {
                    stringResource(R.string.status_desc_off)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = content.copy(alpha = 0.85f),
            )
            if (running && totalStopped > 0) {
                Spacer(Modifier.height(16.dp))
                Surface(
                    shape = CircleShape,
                    color = colors.onPrimary.copy(alpha = 0.18f),
                    contentColor = colors.onPrimary,
                ) {
                    Text(
                        text = pluralStringResource(R.plurals.today_total, totalStopped, totalStopped),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        }
    }
}

@Composable
private fun AddField(value: String, invalid: Boolean, onValueChange: (String) -> Unit, onSubmit: () -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        shape = RoundedCornerShape(percent = 50),
        placeholder = { Text(stringResource(R.string.add_hint)) },
        isError = invalid,
        supportingText = if (invalid) {
            { Text(stringResource(R.string.invalid_domain)) }
        } else {
            null
        },
        trailingIcon = {
            FilledIconButton(
                onClick = onSubmit,
                enabled = value.isNotBlank(),
                modifier = Modifier.padding(end = 6.dp),
            ) {
                Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.add))
            }
        },
        colors = OutlinedTextFieldDefaults.colors(
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        ),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onSubmit() }),
    )
}

@Composable
private fun SectionTitle(text: String, count: Int? = null) {
    Row(
        modifier = Modifier.padding(start = 8.dp, top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.SemiBold,
        )
        if (count != null) {
            Spacer(Modifier.width(8.dp))
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** A rounded white panel that groups rows, like a settings section. */
@Composable
private fun Group(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column { content() }
    }
}

@Composable
private fun RowDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(start = 72.dp),
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
    )
}

@Composable
private fun SiteAvatar(domain: String, highlight: Boolean) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(if (highlight) colors.primaryContainer else colors.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = Domains.display(domain).first().uppercase(),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = if (highlight) colors.onPrimaryContainer else colors.onSurfaceVariant,
        )
    }
}

@Composable
private fun DomainRow(domain: String, stat: BlockStat?, onRemove: (String) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SiteAvatar(domain, highlight = stat != null)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = Domains.display(domain),
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = if (stat != null) {
                    pluralStringResource(R.plurals.blocked_times, stat.count, stat.count)
                } else {
                    stringResource(R.string.includes_subdomains)
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (stat != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconButton(onClick = { onRemove(domain) }) {
            Icon(
                Icons.Filled.Close,
                contentDescription = stringResource(R.string.remove),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun RecentRow(stat: BlockStat, now: Long) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SiteAvatar(stat.rule, highlight = true)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = Domains.display(stat.rule),
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = pluralStringResource(R.plurals.blocked_times, stat.count, stat.count),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            text = DateUtils.getRelativeTimeSpanString(
                stat.lastAt,
                maxOf(now, stat.lastAt),
                DateUtils.MINUTE_IN_MILLIS,
                DateUtils.FORMAT_ABBREV_RELATIVE,
            ).toString(),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun NotifyRow(checked: Boolean, denied: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LeadingIcon(Icons.Filled.Notifications)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.notify_title), style = MaterialTheme.typography.bodyLarge)
            Text(
                text = stringResource(if (denied) R.string.notify_denied else R.string.notify_desc),
                style = MaterialTheme.typography.bodySmall,
                color = if (denied) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun LeadingIcon(icon: ImageVector, tint: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = null, tint = tint)
    }
}

@Composable
private fun DnsNote() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f))
            .padding(16.dp),
    ) {
        Icon(
            Icons.Filled.Info,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onTertiaryContainer,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = stringResource(R.string.dns_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onTertiaryContainer,
        )
    }
}
