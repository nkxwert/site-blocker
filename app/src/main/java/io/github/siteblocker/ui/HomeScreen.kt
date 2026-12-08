package io.github.siteblocker.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import androidx.compose.material.icons.filled.DateRange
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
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
import io.github.siteblocker.R

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    state: UiState,
    actions: UiActions,
    onOpenSettings: () -> Unit,
    onOpenHistory: () -> Unit,
    guard: (Confirm) -> Unit,
    now: Long,
) {
    val stopTitle = stringResource(R.string.confirm_stop_title)
    val stopMessage = stringResource(R.string.confirm_stop_message)
    val quotes = LocalQuotes.current
    // -1 until the button is first pressed; then a new quote on every press.
    var quote by rememberSaveable { mutableIntStateOf(-1) }
    val recent = state.stats.values
        .filter { it.rule in state.domains }
        .sortedByDescending { it.lastAt }
        .take(3)
    val totalStopped = state.todayBlocks

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_name), fontWeight = FontWeight.SemiBold) },
                actions = {
                    IconButton(onClick = onOpenHistory) {
                        Icon(Icons.Filled.DateRange, contentDescription = stringResource(R.string.history_title))
                    }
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
                            if (state.showQuotes) quote = nextQuote(quote, quotes.size)
                            if (state.running) {
                                guard(Confirm(stopTitle, stopMessage) { actions.onToggle(false) })
                            } else {
                                actions.onToggle(true)
                            }
                        },
                    )
                    Spacer(Modifier.height(28.dp))
                    AnimatedContent(
                        targetState = state.running,
                        transitionSpec = {
                            (fadeIn(tween(300)) + slideInVertically(tween(300)) { it / 2 }) togetherWith
                                (fadeOut(tween(150)) + slideOutVertically(tween(150)) { -it / 2 })
                        },
                        label = "status",
                    ) { running ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = stringResource(if (running) R.string.status_on else R.string.status_off),
                                style = MaterialTheme.typography.headlineLarge,
                                fontWeight = FontWeight.Bold,
                                color = if (running) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = stringResource(
                                    when {
                                        !running -> R.string.home_desc_off
                                        state.blockAll -> R.string.home_desc_block_all
                                        else -> R.string.home_desc_on
                                    },
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    if (state.domains.isEmpty() && !state.blockAll) {
                        FilledTonalButton(onClick = onOpenSettings) {
                            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.size(8.dp))
                            Text(stringResource(R.string.add_first_site))
                        }
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            val colors = MaterialTheme.colorScheme
                            if (state.blockAll) {
                                Pill(
                                    text = stringResource(R.string.block_all_pill),
                                    container = colors.errorContainer,
                                    content = colors.onErrorContainer,
                                )
                            } else {
                                Pill(
                                    text = pluralStringResource(R.plurals.site_count, state.domains.size, state.domains.size),
                                    container = colors.surfaceContainerHigh,
                                    content = colors.onSurfaceVariant,
                                )
                            }
                            AnimatedVisibility(
                                visible = totalStopped > 0,
                                enter = fadeIn() + scaleIn(initialScale = 0.8f),
                                exit = fadeOut() + scaleOut(targetScale = 0.8f),
                            ) {
                                Pill(
                                    text = pluralStringResource(R.plurals.today_total, totalStopped, totalStopped),
                                    container = colors.primaryContainer,
                                    content = colors.onPrimaryContainer,
                                )
                            }
                        }
                    }
                    AnimatedQuote(
                        quotes = quotes,
                        index = if (state.showQuotes) quote else -1,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 24.dp, start = 12.dp, end = 12.dp),
                    )
                }

                // Bottom: what was stopped recently.
                Column(Modifier.fillMaxWidth()) {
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


    // Squeezes while pressed and springs back; the icon turns once on each switch.
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.9f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "press",
    )
    val turn by animateFloatAsState(
        targetValue = if (on) 360f else 0f,
        animationSpec = tween(700, easing = FastOutSlowInEasing),
        label = "turn",
    )

    val stateText = stringResource(if (on) R.string.status_on else R.string.status_off)
    Box(
        Modifier
            .size(260.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            },
        contentAlignment = Alignment.Center,
    ) {
        if (on) Pulse(colors.primary)
        Box(
            Modifier
                .size(224.dp)
                .background(ring, CircleShape),
        )
        Surface(
            onClick = onClick,
            interactionSource = interaction,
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
                    modifier = Modifier
                        .size(76.dp)
                        .graphicsLayer { rotationZ = turn },
                )
            }
        }
    }
}

/**
 * A slow ripple spreading out while blocking is on. It lives in its own composable
 * so the animation only runs while it is shown, and the per-frame value is read
 * in the layer block, so each frame only redraws instead of recomposing.
 */
@Composable
private fun Pulse(color: Color) {
    val pulse = rememberInfiniteTransition(label = "pulse")
    val progress = pulse.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2400, easing = LinearEasing), RepeatMode.Restart),
        label = "pulseProgress",
    )
    Box(
        Modifier
            .size(196.dp)
            .graphicsLayer {
                val p = progress.value
                val scale = 1f + 0.32f * p
                scaleX = scale
                scaleY = scale
                alpha = 0.35f * (1f - p)
            }
            .background(color, CircleShape),
    )
}
