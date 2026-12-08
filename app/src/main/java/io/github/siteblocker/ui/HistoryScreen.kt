package io.github.siteblocker.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.siteblocker.DayRecord
import io.github.siteblocker.R
import io.github.siteblocker.dns.Domains
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale

/** "1:05" for an hour and five minutes; anything above zero shows at least a minute. */
fun hoursMinutes(ms: Long): String {
    val minutes = if (ms <= 0) 0 else maxOf(1, ms / 60_000)
    return "%d:%02d".format(minutes / 60, minutes % 60)
}

/** A month calendar of how often sites were blocked each day, with a day's breakdown below. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(history: Map<Long, DayRecord>, onBack: () -> Unit, today: Long) {
    val todayDate = LocalDate.ofEpochDay(today)
    val thisMonth = YearMonth.from(todayDate)
    var monthIndex by rememberSaveable { mutableIntStateOf(thisMonth.year * 12 + thisMonth.monthValue - 1) }
    val month = YearMonth.of(monthIndex / 12, monthIndex % 12 + 1)
    var selected by rememberSaveable { mutableLongStateOf(today) }
    val locale = LocalConfiguration.current.locales[0]

    fun goTo(delta: Int) {
        monthIndex += delta
        val m = YearMonth.of(monthIndex / 12, monthIndex % 12 + 1)
        selected = if (m == thisMonth) today else m.atDay(1).toEpochDay()
    }

    val monthRecords = (1..month.lengthOfMonth()).mapNotNull { history[month.atDay(it).toEpochDay()] }
    val monthBlocks = monthRecords.sumOf { it.totalBlocks }
    val monthUsed = monthRecords.sumOf { it.totalUsedMs }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.history_title), fontWeight = FontWeight.SemiBold) },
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
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(
                            R.string.history_month,
                            month.year,
                            month.month.getDisplayName(TextStyle.FULL, locale),
                        ),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 8.dp),
                    )
                    IconButton(onClick = { goTo(-1) }) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = stringResource(R.string.history_prev))
                    }
                    IconButton(onClick = { goTo(1) }, enabled = month < thisMonth) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = stringResource(R.string.history_next))
                    }
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(start = 4.dp)) {
                    val colors = MaterialTheme.colorScheme
                    Pill(pluralStringResource(R.plurals.history_blocks, monthBlocks, monthBlocks), colors.primaryContainer, colors.onPrimaryContainer)
                    if (monthUsed > 0) {
                        Pill(stringResource(R.string.history_used, hoursMinutes(monthUsed)), colors.tertiaryContainer, colors.onTertiaryContainer)
                    }
                }
            }
            item {
                Group {
                    AnimatedContent(
                        targetState = month,
                        transitionSpec = {
                            val forward = targetState > initialState
                            (slideInHorizontally { w -> if (forward) w / 3 else -w / 3 } + fadeIn()) togetherWith
                                (slideOutHorizontally { w -> if (forward) -w / 3 else w / 3 } + fadeOut())
                        },
                        label = "month",
                    ) { m ->
                        MonthGrid(m, history, today, selected, locale) { selected = it }
                    }
                }
            }
            item { DayDetail(LocalDate.ofEpochDay(selected), history[selected], locale) }
            item {
                Text(
                    text = stringResource(R.string.history_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun MonthGrid(
    month: YearMonth,
    history: Map<Long, DayRecord>,
    today: Long,
    selected: Long,
    locale: Locale,
    onSelect: (Long) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val offset = month.atDay(1).dayOfWeek.value - 1 // weeks start on Monday
    val rows = (offset + month.lengthOfMonth() + 6) / 7
    val maxBlocks = (1..month.lengthOfMonth()).maxOf { history[month.atDay(it).toEpochDay()]?.totalBlocks ?: 0 }

    Column(Modifier.padding(horizontal = 4.dp, vertical = 8.dp)) {
        Row {
            for (dow in DayOfWeek.entries) {
                Text(
                    text = dow.getDisplayName(TextStyle.SHORT, locale),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (dow.value >= 6) colors.onSurfaceVariant.copy(alpha = 0.6f) else colors.onSurfaceVariant,
                    modifier = Modifier
                        .weight(1f)
                        .padding(vertical = 6.dp),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
        }
        for (r in 0 until rows) {
            Row {
                for (c in 0 until 7) {
                    val dayOfMonth = r * 7 + c - offset + 1
                    Box(Modifier.weight(1f)) {
                        if (dayOfMonth in 1..month.lengthOfMonth()) {
                            val day = month.atDay(dayOfMonth).toEpochDay()
                            DayCell(
                                dayOfMonth = dayOfMonth,
                                record = history[day],
                                maxBlocks = maxBlocks,
                                isToday = day == today,
                                isSelected = day == selected,
                                isFuture = day > today,
                                isWeekend = c >= 5,
                                onClick = { onSelect(day) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DayCell(
    dayOfMonth: Int,
    record: DayRecord?,
    maxBlocks: Int,
    isToday: Boolean,
    isSelected: Boolean,
    isFuture: Boolean,
    isWeekend: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val blocks = record?.totalBlocks ?: 0
    val used = record?.totalUsedMs ?: 0
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(76.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = !isFuture, onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(if (isSelected) colors.primary else Color.Transparent)
                .then(if (isToday && !isSelected) Modifier.border(1.5.dp, colors.primary, CircleShape) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = dayOfMonth.toString(),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (isToday || isSelected) FontWeight.Bold else FontWeight.Normal,
                color = when {
                    isSelected -> colors.onPrimary
                    isFuture -> colors.onSurfaceVariant.copy(alpha = 0.35f)
                    isWeekend -> colors.onSurfaceVariant
                    else -> colors.onSurface
                },
            )
        }
        Spacer(Modifier.height(4.dp))
        if (blocks > 0) {
            // Busier days get a stronger tint, so the month reads at a glance.
            val strength = 0.12f + 0.38f * blocks / maxBlocks.coerceAtLeast(1)
            Badge(
                icon = R.drawable.ic_stat_blocked,
                text = blocks.toString(),
                container = colors.primary.copy(alpha = strength),
                content = colors.primary,
            )
        }
        if (used > 0) {
            Spacer(Modifier.height(2.dp))
            Badge(
                icon = R.drawable.ic_timer,
                text = hoursMinutes(used),
                container = colors.tertiary.copy(alpha = 0.14f),
                content = colors.tertiary,
            )
        }
    }
}

@Composable
private fun Badge(icon: Int, text: String, container: Color, content: Color) {
    Row(
        modifier = Modifier
            .padding(horizontal = 2.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(container)
            .padding(horizontal = 4.dp, vertical = 1.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = content, modifier = Modifier.size(10.dp))
        Spacer(Modifier.width(2.dp))
        Text(text, style = MaterialTheme.typography.labelSmall, color = content, maxLines = 1)
    }
}

@Composable
private fun DayDetail(date: LocalDate, record: DayRecord?, locale: Locale) {
    val colors = MaterialTheme.colorScheme
    val sites = record?.let { r ->
        (r.blocks.keys + r.usedMs.filterValues { it > 0 }.keys)
            .sortedWith(compareByDescending<String> { r.blocks[it] ?: 0 }.thenByDescending { r.usedMs[it] ?: 0 })
    }.orEmpty()
    Group {
        Column(Modifier.padding(top = 16.dp, bottom = 8.dp)) {
            Text(
                text = date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(locale)),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            if (record != null && !record.isEmpty) {
                val parts = buildList {
                    add(pluralStringResource(R.plurals.history_blocks, record.totalBlocks, record.totalBlocks))
                    if (record.totalUsedMs > 0) add(stringResource(R.string.history_used, hoursMinutes(record.totalUsedMs)))
                }
                Text(
                    text = parts.joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.primary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                )
            }
            Spacer(Modifier.height(8.dp))
            if (sites.isEmpty()) {
                Text(
                    text = stringResource(R.string.history_day_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                )
            }
            sites.forEachIndexed { i, rule ->
                if (i > 0) RowDivider()
                val blocks = record?.blocks?.get(rule) ?: 0
                val used = record?.usedMs?.get(rule) ?: 0
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SiteAvatar(rule, highlight = blocks > 0)
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = Domains.display(rule),
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val parts = buildList {
                            if (blocks > 0) add(pluralStringResource(R.plurals.history_blocks, blocks, blocks))
                            if (used > 0) add(stringResource(R.string.history_used, hoursMinutes(used)))
                        }
                        Text(
                            text = parts.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
