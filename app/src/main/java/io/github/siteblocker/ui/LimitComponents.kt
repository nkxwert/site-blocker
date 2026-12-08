package io.github.siteblocker.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import io.github.siteblocker.Ledger
import io.github.siteblocker.Limits
import io.github.siteblocker.R
import io.github.siteblocker.Usage
import io.github.siteblocker.dns.Domains
import kotlinx.coroutines.delay

private const val QUOTE_EVERY_MS = 8_000L

/** An action that loosens protection and so must be confirmed by holding a button. */
class Confirm(val title: String, val message: String, val action: () -> Unit)

/** True when going from [old] to [new] gives the user more time on a site (null = always blocked). */
fun loosensLimit(old: Int?, new: Int?): Boolean = when {
    new == null -> false
    old == null -> true
    else -> new > old
}

/** "12:34" for a running countdown. */
fun clock(ms: Long): String {
    val s = (ms + 999) / 1000
    return "%d:%02d".format(s / 60, s % 60)
}

/** Whole minutes, rounded up, so "0 min left" only shows when nothing is left. */
fun minutesUp(ms: Long): Int = ((ms + 59_999) / 60_000).toInt()

/**
 * A dialog whose button must be held down for [seconds]; letting go starts over.
 * The wait is the point: it gives an impulse time to pass.
 */
@Composable
fun HoldToConfirmDialog(confirm: Confirm, seconds: Int, showQuotes: Boolean, quoteLang: String, onDismiss: () -> Unit) {
    val progress = remember { Animatable(0f) }
    var holding by remember { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current

    val quotes = rememberQuotes(quoteLang)
    var quote by remember { mutableIntStateOf(nextQuote(-1, quotes.size)) }

    LaunchedEffect(holding) {
        if (holding) {
            val left = ((1f - progress.value) * seconds * 1000).toInt()
            progress.animateTo(1f, tween(left, easing = LinearEasing))
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            confirm.action()
            onDismiss()
        } else {
            // Letting go starts over: the circle springs back to full.
            progress.animateTo(0f, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow))
        }
    }
    // A fresh quote every few seconds while holding, something to read during the wait.
    LaunchedEffect(holding) {
        while (holding && showQuotes) {
            delay(QUOTE_EVERY_MS)
            quote = nextQuote(quote, quotes.size)
        }
    }

    val colors = MaterialTheme.colorScheme
    val fill by animateColorAsState(if (holding) colors.primary else colors.primary.copy(alpha = 0.75f), label = "hold")
    val holdLabel = stringResource(R.string.hold_button)

    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = MaterialTheme.shapes.large, color = colors.surfaceContainerHigh) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = confirm.title,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = confirm.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                if (showQuotes) {
                    Spacer(Modifier.height(20.dp))
                    AnimatedQuote(
                        quotes = quotes,
                        index = quote,
                        color = colors.onSurface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 72.dp),
                    )
                }
                Spacer(Modifier.height(20.dp))
                // The whole outlined area takes the touch, so the target doesn't shrink
                // under the finger; only the filled circle inside does.
                Box(
                    modifier = Modifier
                        .size(168.dp)
                        .border(2.dp, colors.outlineVariant, CircleShape)
                        .semantics { contentDescription = holdLabel }
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onPress = {
                                    holding = true
                                    tryAwaitRelease()
                                    holding = false
                                },
                            )
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier
                            .size(152.dp)
                            .graphicsLayer {
                                // Read here, not in composition: each frame only redraws.
                                val scale = 1f - progress.value
                                scaleX = scale
                                scaleY = scale
                            }
                            .background(fill, CircleShape),
                    )
                }
                Spacer(Modifier.height(20.dp))
                Text(
                    text = stringResource(R.string.hold_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
            }
        }
    }
}

/** Picks "always blocked" or a daily allowance for one site. */
@Composable
fun LimitDialog(domain: String, current: Int?, onDismiss: () -> Unit, onPick: (Int?) -> Unit) {
    var selected by remember(current) { mutableStateOf(current) }
    val options: List<Int?> = listOf(null) + Limits.LIMIT_CHOICES
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.limit_dialog_title, Domains.display(domain))) },
        text = {
            Column {
                Text(
                    text = stringResource(R.string.limit_dialog_desc),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                for (option in options) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.small)
                            .clickable { selected = option }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = selected == option, onClick = { selected = option })
                        Text(limitLabel(option), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onPick(selected) }, enabled = selected != current) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
fun limitLabel(minutes: Int?): String =
    if (minutes == null) {
        stringResource(R.string.always_blocked)
    } else {
        pluralStringResource(R.plurals.daily_limit, minutes, minutes)
    }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HoldSecondsPicker(selected: Int, onPick: (Int) -> Unit) {
    FlowRow(
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (s in Limits.HOLD_CHOICES) {
            FilterChip(
                selected = s == selected,
                onClick = { if (s != selected) onPick(s) },
                label = {
                    Text(
                        when {
                            s == 0 -> stringResource(R.string.hold_off)
                            s % 60 == 0 -> pluralStringResource(R.plurals.minutes_short, s / 60, s / 60)
                            else -> pluralStringResource(R.plurals.seconds_short, s, s)
                        },
                    )
                },
            )
        }
    }
}

/** One time-limited site on the home screen: today's use, and open/lock. */
@Composable
fun AllowanceRow(
    rule: String,
    limitMinutes: Int,
    usage: Usage,
    now: Long,
    blockingOn: Boolean,
    onEdit: () -> Unit,
    onOpen: () -> Unit,
    onLock: () -> Unit,
) {
    val limitMs = limitMinutes * 60_000L
    val open = Ledger.isOpen(usage, now)
    val used = usage.usedMs + if (open) now - usage.openedAt else 0
    val left = Ledger.remainingMs(usage, limitMs, now)
    val colors = MaterialTheme.colorScheme

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onEdit)
            .padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SiteAvatar(rule, highlight = open)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = Domains.display(rule),
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = limitLabel(limitMinutes),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(
                progress = { (used.toFloat() / limitMs).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth(),
                color = if (open) colors.primary else colors.tertiary,
                trackColor = colors.surfaceContainerHigh,
                drawStopIndicator = {},
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = when {
                    !blockingOn -> stringResource(R.string.blocking_off_note)
                    open -> stringResource(R.string.open_left, clock(left))
                    left <= 0 -> stringResource(R.string.used_up_today)
                    else -> pluralStringResource(R.plurals.minutes_left, minutesUp(left), minutesUp(left), limitMinutes)
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (open) colors.primary else colors.onSurfaceVariant,
                fontWeight = if (open) FontWeight.SemiBold else FontWeight.Normal,
            )
        }
        Spacer(Modifier.width(12.dp))
        if (open) {
            OutlinedButton(onClick = onLock) { Text(stringResource(R.string.lock)) }
        } else {
            FilledTonalButton(onClick = onOpen, enabled = blockingOn && left > 0) { Text(stringResource(R.string.open)) }
        }
    }
}
