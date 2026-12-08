package io.github.siteblocker.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import io.github.siteblocker.BlockEvents
import io.github.siteblocker.BlockStat
import io.github.siteblocker.BlocklistStore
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
    val companionCount: (String) -> Int = { 0 },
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
)

enum class Screen { Home, Settings }

/** Collects the live state from the stores and shows the app. */
@Composable
fun MainScreen(notificationsAllowed: Boolean, privateDnsStrict: Boolean, actions: UiActions) {
    val state = UiState(
        running = BlockerVpnService.running.collectAsState().value,
        domains = BlocklistStore.domains.collectAsState().value,
        stats = BlockEvents.stats.collectAsState().value,
        notifyOnBlock = BlocklistStore.notifyOnBlock.collectAsState().value,
        notificationsAllowed = notificationsAllowed,
        blockRelated = BlocklistStore.blockRelated.collectAsState().value,
        blockBypass = BlocklistStore.blockBypass.collectAsState().value,
        privateDnsStrict = privateDnsStrict,
        companionCount = BlocklistStore::companionCount,
    )
    AppContent(state, actions)
}

@Composable
fun AppContent(state: UiState, actions: UiActions, start: Screen = Screen.Home, now: Long? = null) {
    var screen by rememberSaveable { mutableStateOf(start) }
    BackHandler(enabled = screen != Screen.Home) { screen = Screen.Home }

    AnimatedContent(
        targetState = screen,
        transitionSpec = {
            val forward = targetState == Screen.Settings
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
                now = now ?: rememberTickingNow(),
            )
            Screen.Settings -> SettingsScreen(
                state = state,
                actions = actions,
                onBack = { screen = Screen.Home },
            )
        }
    }
}
