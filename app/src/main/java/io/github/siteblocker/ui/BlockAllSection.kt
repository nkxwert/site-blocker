package io.github.siteblocker.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.siteblocker.R
import io.github.siteblocker.Sites
import io.github.siteblocker.dns.Domains

/**
 * Block-all mode: every site and app connection is refused except the allow list
 * (and what the phone itself needs). Turning it off or allowing a site loosens
 * protection, so both wait for a hold; turning it on asks once, since it's drastic.
 */
@Composable
fun BlockAllSection(state: UiState, actions: UiActions, guard: (Confirm) -> Unit) {
    var input by rememberSaveable { mutableStateOf("") }
    var invalid by remember { mutableStateOf(false) }
    var askEnable by remember { mutableStateOf(false) }
    val offTitle = stringResource(R.string.confirm_block_all_off_title)
    val offMessage = stringResource(R.string.confirm_block_all_off_message)
    val allowTitle = stringResource(R.string.confirm_allow_title)
    val allowMessage = stringResource(R.string.confirm_allow_message)

    fun allow(raw: String) {
        // A name like "카카오톡" isn't a domain, but the best suggestion for it is.
        val domain = Domains.normalize(raw) ?: Sites.search(raw, state.allowed, limit = 1).firstOrNull()?.domain
        if (domain == null) {
            invalid = true
            return
        }
        guard(Confirm(allowTitle.format(Domains.display(domain)), allowMessage) { actions.onAllow(domain) })
        input = ""
        invalid = false
    }

    Group(Modifier.animateContentSize()) {
        SwitchRow(
            icon = painterResource(R.drawable.ic_stat_blocked),
            title = stringResource(R.string.block_all_title),
            description = stringResource(R.string.block_all_desc),
            checked = state.blockAll,
            onChange = { on ->
                if (on) askEnable = true else guard(Confirm(offTitle, offMessage) { actions.onBlockAllChanged(false) })
            },
        )
        if (state.blockAll) {
            RowDivider()
            Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp)) {
                Text(
                    text = stringResource(R.string.allowed_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(8.dp))
                AddField(
                    value = input,
                    invalid = invalid,
                    onValueChange = {
                        input = it
                        invalid = false
                    },
                    onSubmit = { allow(input) },
                    placeholder = stringResource(R.string.allow_hint),
                )
                Spacer(Modifier.height(8.dp))
                SiteSuggestions(input, state.allowed) { allow(it.domain) }
            }
            state.allowed.sorted().forEachIndexed { i, domain ->
                if (i > 0) RowDivider()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SiteAvatar(domain, highlight = false)
                    Spacer(Modifier.width(16.dp))
                    Text(
                        text = Domains.display(domain),
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    // Taking a site off the allow list only tightens, so no hold.
                    IconButton(onClick = { actions.onDisallow(domain) }) {
                        Icon(
                            Icons.Filled.Close,
                            contentDescription = stringResource(R.string.remove),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            Text(
                text = stringResource(R.string.block_all_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp),
            )
        }
    }

    if (askEnable) {
        AlertDialog(
            onDismissRequest = { askEnable = false },
            title = { Text(stringResource(R.string.confirm_block_all_on_title)) },
            text = { Text(stringResource(R.string.confirm_block_all_on_message)) },
            confirmButton = {
                TextButton(onClick = {
                    askEnable = false
                    actions.onBlockAllChanged(true)
                }) { Text(stringResource(R.string.turn_on)) }
            },
            dismissButton = {
                TextButton(onClick = { askEnable = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}
