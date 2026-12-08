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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import io.github.siteblocker.QuoteStore
import io.github.siteblocker.R

/**
 * Every quote in one place: write your own and remove them, and turn each
 * built-in quote on or off (or all at once).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuotesScreen(state: UiState, actions: UiActions, onBack: () -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    var author by rememberSaveable { mutableStateOf("") }
    var duplicate by remember { mutableStateOf(false) }
    val builtIn = rememberBuiltInQuotes(state.quoteLang)
    val shownBuiltIn = builtIn.indices.count { it !in state.hiddenQuotes }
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

            item { SectionTitle(stringResource(R.string.quotes_mine), count = state.customQuotes.size) }
            if (state.customQuotes.isEmpty()) {
                item {
                    Group {
                        Text(
                            text = stringResource(R.string.quotes_custom_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(20.dp),
                        )
                    }
                }
            } else {
                val mine = state.customQuotes.asReversed()
                groupedRows(mine.size, key = { "mine-${mine[it].text}" }) { i ->
                    QuoteRow(mine[i].text, mine[i].author) {
                        IconButton(onClick = { actions.onRemoveQuote(mine[i]) }) {
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = stringResource(R.string.remove),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        SectionTitle(stringResource(R.string.quotes_builtin), count = shownBuiltIn)
                    }
                    TextButton(
                        onClick = {
                            actions.onHiddenQuotesChanged(if (shownBuiltIn == builtIn.size) builtIn.indices.toSet() else emptySet())
                        },
                        modifier = Modifier.padding(top = 8.dp),
                    ) {
                        Text(stringResource(if (shownBuiltIn == builtIn.size) R.string.quotes_all_off else R.string.quotes_all_on))
                    }
                }
            }
            groupedRows(builtIn.size, key = { "built-in-$it" }) { i ->
                val shown = i !in state.hiddenQuotes
                QuoteRow(builtIn[i].text, builtIn[i].author, dimmed = !shown) {
                    Switch(
                        checked = shown,
                        onCheckedChange = { actions.onBuiltInQuoteShown(i, it) },
                        modifier = Modifier.padding(horizontal = 12.dp),
                    )
                }
            }
        }
    }
}

/** [count] rows drawn as one rounded group, each its own lazy item so long lists stay cheap. */
private fun LazyListScope.groupedRows(count: Int, key: (Int) -> Any, row: @Composable (Int) -> Unit) {
    itemsIndexed(List(count) { it }, key = { _, i -> key(i) }) { _, i ->
        val corner = 16.dp
        val shape: Shape = RoundedCornerShape(
            topStart = if (i == 0) corner else 0.dp,
            topEnd = if (i == 0) corner else 0.dp,
            bottomStart = if (i == count - 1) corner else 0.dp,
            bottomEnd = if (i == count - 1) corner else 0.dp,
        )
        Surface(shape = shape, color = MaterialTheme.colorScheme.surfaceContainerLowest, modifier = Modifier.fillMaxWidth()) {
            Column {
                if (i > 0) {
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                    )
                }
                row(i)
            }
        }
    }
}

@Composable
private fun QuoteRow(text: String, author: String, dimmed: Boolean = false, trailing: @Composable () -> Unit) {
    val alpha = if (dimmed) 0.45f else 1f
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha),
            )
            if (author.isNotBlank()) {
                Text(
                    text = "— $author",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = alpha),
                )
            }
        }
        Spacer(Modifier.width(4.dp))
        trailing()
    }
}
