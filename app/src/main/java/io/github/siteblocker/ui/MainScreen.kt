package io.github.siteblocker.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import io.github.siteblocker.BlockEvents
import io.github.siteblocker.BlockStat
import io.github.siteblocker.BlocklistStore
import io.github.siteblocker.DayRecord
import io.github.siteblocker.History
import io.github.siteblocker.QuoteStore
import io.github.siteblocker.UserQuote
import io.github.siteblocker.Limits
import io.github.siteblocker.Usage
import io.github.siteblocker.dns.Companions
import io.github.siteblocker.vpn.BlockerVpnService

/** Snapshot of everything the screens show; kept apart from the stores so it can be faked. */
data class UiState(
    val running: Boolean,
    val domains: Set<String>,
    val stats: Map<String, BlockStat>,
    val notifyOnBlock: Boolean,
    val notificationsAllowed: Boolean,
    val blockRelated: Boolean,
    val blockBypass: Boolean,
    val privateDnsStrict: Boolean,
    /** Number of related domains each entry also blocks; see [Companions]. */
    val companions: Map<String, Int> = emptyMap(),
    /** Daily allowance in minutes for time-limited sites. */
    val limits: Map<String, Int> = emptyMap(),
    val usage: Map<String, Usage> = emptyMap(),
    /** Seconds a button must be held to loosen protection; 0 = no hold. */
    val holdSeconds: Int = Limits.DEFAULT_HOLD_SECONDS,
    val showQuotes: Boolean = true,
    val quoteLang: String = BlocklistStore.QUOTES_AUTO,
    val showIcons: Boolean = false,
    val customQuotes: List<UserQuote> = emptyList(),
    val hiddenQuotes: Set<Int> = emptySet(),
    val blockAll: Boolean = false,
    val restricted: Boolean = false,
    val excludedApps: Set<String> = emptySet(),
    /** "Block connections without VPN" is on in the system settings. */
    val lockdown: Boolean = false,
    val allowed: Set<String> = emptySet(),
    val todayBlocks: Int = 0,
    val history: Map<Long, DayRecord> = emptyMap(),
)

class UiActions(
    val onToggle: (Boolean) -> Unit = {},
    /** Returns false when the input isn't a valid domain. */
    val onAdd: (String) -> Boolean = { true },
    val onRemove: (String) -> Unit = {},
    val onNotifyChanged: (Boolean) -> Unit = {},
    val onBlockRelatedChanged: (Boolean) -> Unit = {},
    val onBlockBypassChanged: (Boolean) -> Unit = {},
    val onOpenPrivateDnsSettings: () -> Unit = {},
    val onOpenVpnSettings: () -> Unit = {},
    val onSetLimit: (String, Int?) -> Unit = { _, _ -> },
    val onOpenSite: (String) -> Unit = {},
    val onLockSite: (String) -> Unit = {},
    val onHoldSecondsChanged: (Int) -> Unit = {},
    val onShowQuotesChanged: (Boolean) -> Unit = {},
    val onQuoteLangChanged: (String) -> Unit = {},
    val onShowIconsChanged: (Boolean) -> Unit = {},
    val onAddQuote: (text: String, author: String) -> Boolean = { _, _ -> false },
    val onRemoveQuote: (UserQuote) -> Unit = {},
    val onBuiltInQuoteShown: (index: Int, shown: Boolean) -> Unit = { _, _ -> },
    val onHiddenQuotesChanged: (Set<Int>) -> Unit = {},
    val onBlockAllChanged: (Boolean) -> Unit = {},
    val onRestrictedChanged: (Boolean) -> Unit = {},
    val onAppExcluded: (pkg: String, excluded: Boolean) -> Unit = { _, _ -> },
    val onAllow: (String) -> Boolean = { false },
    val onDisallow: (String) -> Unit = {},
)

/** Screens in navigation order; going to a higher one slides forward. */
enum class Screen { Home, History, Settings, Limits, Quotes, Apps }

/** Collects the live state from the stores and shows the app. */
@Composable
fun MainScreen(notificationsAllowed: Boolean, privateDnsStrict: Boolean, actions: UiActions) {
    val domains = BlocklistStore.domains.collectAsState().value
    val history = History.days.collectAsState().value
    val companions = remember(domains) { domains.associateWith { Companions.of(it).size } }
    val state = UiState(
        running = BlockerVpnService.running.collectAsState().value,
        domains = domains,
        stats = BlockEvents.stats.collectAsState().value,
        notifyOnBlock = BlocklistStore.notifyOnBlock.collectAsState().value,
        notificationsAllowed = notificationsAllowed,
        blockRelated = BlocklistStore.blockRelated.collectAsState().value,
        blockBypass = BlocklistStore.blockBypass.collectAsState().value,
        privateDnsStrict = privateDnsStrict,
        companions = companions,
        limits = Limits.limits.collectAsState().value,
        usage = Limits.usage.collectAsState().value,
        holdSeconds = Limits.holdSeconds.collectAsState().value,
        showQuotes = BlocklistStore.showQuotes.collectAsState().value,
        quoteLang = BlocklistStore.quoteLang.collectAsState().value,
        showIcons = BlocklistStore.showIcons.collectAsState().value,
        customQuotes = QuoteStore.custom.collectAsState().value,
        hiddenQuotes = QuoteStore.hidden.collectAsState().value,
        blockAll = BlocklistStore.blockAll.collectAsState().value,
        restricted = BlocklistStore.restricted.collectAsState().value,
        excludedApps = BlocklistStore.excludedApps.collectAsState().value,
        lockdown = BlockerVpnService.lockdown.collectAsState().value,
        allowed = BlocklistStore.allowed.collectAsState().value,
        history = history,
        todayBlocks = history[History.dayOf(System.currentTimeMillis())]?.totalBlocks ?: 0,
    )
    AppContent(state, actions)
}

@Composable
fun AppContent(state: UiState, actions: UiActions, start: Screen = Screen.Home, now: Long? = null) {
    var screen by rememberSaveable { mutableStateOf(start) }
    BackHandler(enabled = screen != Screen.Home) {
        screen = when (screen) {
            Screen.Limits, Screen.Quotes, Screen.Apps -> Screen.Settings
            else -> Screen.Home
        }
    }

    // Anything that loosens protection goes through here and waits for a long hold.
    var pending by remember { mutableStateOf<Confirm?>(null) }
    val guard: (Confirm) -> Unit = { if (state.holdSeconds <= 0) it.action() else pending = it }
    val quotes = rememberQuotes(state.quoteLang, state.customQuotes, state.hiddenQuotes)

    CompositionLocalProvider(LocalShowSiteIcons provides state.showIcons, LocalQuotes provides quotes) {
        pending?.let { HoldToConfirmDialog(it, state.holdSeconds, state.showQuotes, onDismiss = { pending = null }) }
        AnimatedContent(
            targetState = screen,
            transitionSpec = {
                val forward = targetState.ordinal > initialState.ordinal
                (slideInHorizontally { w -> if (forward) w / 4 else -w / 4 } + fadeIn()) togetherWith
                    (slideOutHorizontally { w -> if (forward) -w / 4 else w / 4 } + fadeOut())
            },
            label = "screen",
        ) { current ->
            when (current) {
                Screen.Home -> HomeScreen(
                    state = state,
                    actions = actions,
                    onOpenSettings = { screen = Screen.Settings },
                    onOpenHistory = { screen = Screen.History },
                    guard = guard,
                    now = now ?: rememberTickingNow(),
                )
                Screen.Settings -> SettingsScreen(
                    state = state,
                    actions = actions,
                    onBack = { screen = Screen.Home },
                    onOpenLimits = { screen = Screen.Limits },
                    onOpenQuotes = { screen = Screen.Quotes },
                    onOpenApps = { screen = Screen.Apps },
                    guard = guard,
                )
                Screen.History -> HistoryScreen(
                    history = state.history,
                    onBack = { screen = Screen.Home },
                    today = History.dayOf(now ?: System.currentTimeMillis()),
                )
                Screen.Apps -> AppsScreen(
                    state = state,
                    actions = actions,
                    onBack = { screen = Screen.Settings },
                    guard = guard,
                )
                Screen.Quotes -> QuotesScreen(
                    state = state,
                    actions = actions,
                    onBack = { screen = Screen.Settings },
                )
                Screen.Limits -> LimitsScreen(
                    state = state,
                    actions = actions,
                    onBack = { screen = Screen.Settings },
                    guard = guard,
                    // Tick every second only while a countdown is on screen.
                    now = now ?: rememberTickingNow(if (state.usage.values.any { it.openUntil > 0 }) 1_000 else 30_000),
                )
            }
        }
    }
}
