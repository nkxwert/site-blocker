package io.github.siteblocker.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import io.github.siteblocker.QuoteStore
import io.github.siteblocker.R

/** The user's own quotes: write new ones, remove them, and choose whether the built-in ones still show. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuotesScreen(state: UiState, actions: UiActions, onBack: () -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    var author by rememberSaveable { mutableStateOf("") }
    var duplicate by remember { mutableStateOf(false) }
    val submit = {
        if (actions.onAddQuote(text, author)) {
            text = ""
            author = ""
        } else {
            duplicate = text.isNotBlank()
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.quotes_custom_title), fontWeight = FontWeight.SemiBold) },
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
                Group {
                    Column(Modifier.padding(16.dp)) {
                        OutlinedTextField(
                            value = text,
                            onValueChange = {
                                text = it.take(QuoteStore.MAX_LENGTH)
                                duplicate = false
                            },
                            label = { Text(stringResource(R.string.quote_text_hint)) },
                            isError = duplicate,
                            supportingText = {
                                Text(
                                    if (duplicate) stringResource(R.string.quote_duplicate) else "${text.length}/${QuoteStore.MAX_LENGTH}",
                                )
                            },
                            minLines = 2,
                            maxLines = 5,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = author,
                            onValueChange = { author = it.take(60) },
                            label = { Text(stringResource(R.string.quote_author_hint)) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(12.dp))
                        Button(
                            onClick = submit,
                            enabled = text.isNotBlank(),
                            modifier = Modifier.align(Alignment.End),
                        ) {
                            Text(stringResource(R.string.add))
                        }
                    }
                }
            }

            item {
                Group {
                    SwitchRow(
                        icon = rememberVectorPainter(Icons.Filled.Star),
                        title = stringResource(R.string.quotes_builtin_title),
                        description = stringResource(R.string.quotes_builtin_desc),
                        checked = state.includeBuiltInQuotes,
                        onChange = actions.onIncludeBuiltInQuotesChanged,
                    )
                }
            }

            item { SectionTitle(stringResource(R.string.quotes_mine), count = state.customQuotes.size) }
            item {
                Group {
                    if (state.customQuotes.isEmpty()) {
                        Text(
                            text = stringResource(R.string.quotes_custom_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(20.dp),
                        )
                    }
                    state.customQuotes.asReversed().forEachIndexed { i, quote ->
                        if (i > 0) {
                            HorizontalDivider(
                                modifier = Modifier.padding(horizontal = 16.dp),
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                            )
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(quote.text, style = MaterialTheme.typography.bodyLarge)
                                if (quote.author.isNotBlank()) {
                                    Text(
                                        text = "— ${quote.author}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            IconButton(onClick = { actions.onRemoveQuote(quote) }) {
                                Icon(
                                    Icons.Filled.Close,
                                    contentDescription = stringResource(R.string.remove),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
