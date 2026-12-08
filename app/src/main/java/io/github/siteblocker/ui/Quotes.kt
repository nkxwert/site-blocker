package io.github.siteblocker.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import android.content.res.Configuration
import io.github.siteblocker.BlocklistStore
import io.github.siteblocker.R
import io.github.siteblocker.UserQuote
import java.util.Locale
import kotlin.random.Random

@Immutable
data class Quote(val text: String, val author: String)

/**
 * The quotes in [lang] ("ko", "en"), or in the device language for [BlocklistStore.QUOTES_AUTO].
 * Read through a locale-overridden context so the choice doesn't depend on the app's language.
 */
@Composable
fun rememberQuotes(
    lang: String,
    custom: List<UserQuote> = emptyList(),
    hidden: Set<Int> = emptySet(),
): List<Quote> {
    val builtIn = rememberBuiltInQuotes(lang)
    return remember(builtIn, custom, hidden) { combineQuotes(builtIn, custom, hidden) }
}

/** Every built-in quote in [lang], in order; their positions match across languages. */
@Composable
fun rememberBuiltInQuotes(lang: String): List<Quote> {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    return remember(lang, configuration) {
        val res = if (lang == BlocklistStore.QUOTES_AUTO) {
            context.resources
        } else {
            val config = Configuration(configuration).apply { setLocale(Locale.forLanguageTag(lang)) }
            context.createConfigurationContext(config).resources
        }
        res.getStringArray(R.array.quote_texts).zip(res.getStringArray(R.array.quote_authors), ::Quote)
    }
}

/** The built-in quotes that weren't turned off, then the user's own. */
fun combineQuotes(builtIn: List<Quote>, custom: List<UserQuote>, hidden: Set<Int>): List<Quote> =
    builtIn.filterIndexed { i, _ -> i !in hidden } + custom.map { Quote(it.text, it.author) }

/** The quotes to show, as chosen in the settings; provided by [AppContent]. */
val LocalQuotes = staticCompositionLocalOf { emptyList<Quote>() }

/** A random index other than [current], so pressing again always shows something new. */
fun nextQuote(current: Int, size: Int, random: Random = Random.Default): Int {
    if (size <= 1) return 0
    val pick = random.nextInt(size - 1)
    return if (current in 0 until size && pick >= current) pick + 1 else pick
}

/** The quote at [index] (or nothing for -1), sliding and fading in whenever it changes. */
@Composable
fun AnimatedQuote(quotes: List<Quote>, index: Int, color: Color, modifier: Modifier = Modifier) {
    AnimatedContent(
        targetState = index,
        transitionSpec = {
            (fadeIn(tween(450, delayMillis = 120)) + slideInVertically(tween(450, delayMillis = 120)) { it / 3 }) togetherWith
                (fadeOut(tween(200)) + slideOutVertically(tween(200)) { -it / 4 })
        },
        contentAlignment = Alignment.Center,
        modifier = modifier,
        label = "quote",
    ) { i ->
        val quote = quotes.getOrNull(i) ?: return@AnimatedContent
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = quote.text,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = color,
                textAlign = TextAlign.Center,
            )
            if (quote.author.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "— ${quote.author}",
                    style = MaterialTheme.typography.labelMedium,
                    color = color.copy(alpha = 0.7f),
                )
            }
        }
    }
}
