package io.github.siteblocker.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.siteblocker.R
import io.github.siteblocker.Site
import io.github.siteblocker.Sites

/**
 * Under the add field: popular sites as one-tap chips while it's empty, and matching
 * sites ("유튜" → YouTube) while typing. Sites already in the list are never offered.
 */
@Composable
fun SiteSuggestions(query: String, added: Set<String>, onPick: (Site) -> Unit) {
    val korean = LocalConfiguration.current.locales[0].language == "ko"
    val popular = remember(added) { Sites.popular(added) }
    val matches = remember(query, added) { Sites.search(query, added) }
    val typing = query.isNotBlank()
    AnimatedContent(
        targetState = typing,
        transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(120)) },
        label = "suggestions",
    ) { showMatches ->
        when {
            showMatches && matches.isNotEmpty() -> Group {
                Column {
                    matches.forEachIndexed { i, site ->
                        if (i > 0) RowDivider()
                        SuggestionRow(site, korean, onPick)
                    }
                }
            }
            !showMatches && popular.isNotEmpty() -> PopularChips(popular, korean, onPick)
            else -> Spacer(Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun SuggestionRow(site: Site, korean: Boolean, onPick: (Site) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onPick(site) }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SiteAvatar(site.domain, highlight = false)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = site.name(korean),
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = site.domain,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Icon(
            Icons.Filled.Add,
            contentDescription = stringResource(R.string.add),
            tint = MaterialTheme.colorScheme.primary,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PopularChips(sites: List<Site>, korean: Boolean, onPick: (Site) -> Unit) {
    Column {
        Text(
            text = stringResource(R.string.suggest_popular),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 8.dp, bottom = 4.dp),
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (site in sites) {
                AssistChip(
                    onClick = { onPick(site) },
                    label = { Text(site.name(korean)) },
                    leadingIcon = { SiteAvatar(site.domain, highlight = false, size = AssistChipDefaults.IconSize) },
                )
            }
        }
    }
}
