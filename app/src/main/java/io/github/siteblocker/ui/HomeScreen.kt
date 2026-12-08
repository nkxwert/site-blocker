package io.github.siteblocker.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.siteblocker.Ledger
import io.github.siteblocker.R
import io.github.siteblocker.dns.Domains
import java.time.Instant
import java.time.ZoneId

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    state: UiState,
    actions: UiActions,
    onOpenSettings: () -> Unit,
    guard: (Confirm) -> Unit,
    now: Long,
) {
    val today = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay()
    val limited = state.limits.filterKeys { it in state.domains }.toSortedMap()
    val stopTitle = stringResource(R.string.confirm_stop_title)
    val stopMessage = stringResource(R.string.confirm_stop_message)
    val openTitle = stringResource(R.string.confirm_open_title)
    val res = LocalContext.current.resources
    val recent = state.stats.values
        .filter { it.rule in state.domains }
        .sortedByDescending { it.lastAt }
        .take(3)
    val totalStopped = state.stats.values.sumOf { it.count }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_name), fontWeight = FontWeight.SemiBold) },
                actions = {
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Filled.Settings, contentDescription = stringResource(R.string.settings))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .heightIn(min = maxHeight)
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                // Top: problems that stop blocking from working.
                Column(Modifier.fillMaxWidth()) {
                    if (state.privateDnsStrict) PrivateDnsWarning(actions.onOpenPrivateDnsSettings)
                }

                // Middle: the switch.
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(vertical = 24.dp),
                ) {
                    PowerButton(
                        on = state.running,
                        onClick = {
                            if (state.running) {
                                guard(Confirm(stopTitle, stopMessage) { actions.onToggle(false) })
                            } else {
                                actions.onToggle(true)
                            }
                        },
                    )
                    Spacer(Modifier.height(28.dp))
                    Text(
                        text = stringResource(if (state.running) R.string.status_on else R.string.status_off),
                        style = MaterialTheme.typography.headlineLarge,
                        fontWeight = FontWeight.Bold,
                        color = if (state.running) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = stringResource(if (state.running) R.string.home_desc_on else R.string.home_desc_off),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(16.dp))
                    if (state.domains.isEmpty()) {
                        FilledTonalButton(onClick = onOpenSettings) {
                            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.size(8.dp))
                            Text(stringResource(R.string.add_first_site))
                        }
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            val colors = MaterialTheme.colorScheme
                            Pill(
                                text = pluralStringResource(R.plurals.site_count, state.domains.size, state.domains.size),
                                container = colors.surfaceContainerHigh,
                                content = colors.onSurfaceVariant,
                            )
                            if (totalStopped > 0) {
                                Pill(
                                    text = pluralStringResource(R.plurals.today_total, totalStopped, totalStopped),
                                    container = colors.primaryContainer,
                                    content = colors.onPrimaryContainer,
                                )
                            }
                        }
                    }
                }

                // Bottom: today's allowances, then what was stopped recently.
                Column(Modifier.fillMaxWidth()) {
                    if (limited.isNotEmpty()) {
                        SectionTitle(stringResource(R.string.allowance_title))
                        Group {
                            limited.entries.forEachIndexed { i, (rule, minutes) ->
                                if (i > 0) RowDivider()
                                val usage = Ledger.normalize(state.usage[rule], today, now)
                                AllowanceRow(
                                    rule = rule,
                                    limitMinutes = minutes,
                                    usage = usage,
                                    now = now,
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
                        Spacer(Modifier.height(8.dp))
                    }
                    if (recent.isNotEmpty()) {
                        SectionTitle(stringResource(R.string.recent_title))
                        Group {
                            recent.forEachIndexed { i, stat ->
                                if (i > 0) RowDivider()
                                RecentRow(stat, now)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** The big round on/off switch in the middle of the home screen. */
@Composable
private fun PowerButton(on: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val container by animateColorAsState(if (on) colors.primary else colors.surfaceContainerHighest, label = "power")
    val content by animateColorAsState(if (on) colors.onPrimary else colors.onSurfaceVariant, label = "powerIcon")
    val ring by animateColorAsState(
        if (on) colors.primary.copy(alpha = 0.14f) else colors.surfaceContainer,
        label = "ring",
    )

    // A slow ripple spreading out while blocking is on.
    val pulse = rememberInfiniteTransition(label = "pulse")
    val progress by pulse.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2400, easing = LinearEasing), RepeatMode.Restart),
        label = "pulseProgress",
    )

    val stateText = stringResource(if (on) R.string.status_on else R.string.status_off)
    Box(Modifier.size(260.dp), contentAlignment = Alignment.Center) {
        if (on) {
            Box(
                Modifier
                    .size(196.dp)
                    .graphicsLayer {
                        val scale = 1f + 0.32f * progress
                        scaleX = scale
                        scaleY = scale
                        alpha = 0.35f * (1f - progress)
                    }
                    .background(colors.primary, CircleShape),
            )
        }
        Box(
            Modifier
                .size(224.dp)
                .background(ring, CircleShape),
        )
        Surface(
            onClick = onClick,
            shape = CircleShape,
            color = container,
            contentColor = content,
            shadowElevation = if (on) 10.dp else 2.dp,
            modifier = Modifier
                .size(180.dp)
                .semantics {
                    role = Role.Switch
                    stateDescription = stateText
                },
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    painter = painterResource(R.drawable.ic_power),
                    contentDescription = stringResource(R.string.toggle_blocking),
                    modifier = Modifier.size(76.dp),
                )
            }
        }
    }
}
