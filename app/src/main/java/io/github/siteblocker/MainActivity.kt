package io.github.siteblocker

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.compose.runtime.mutableStateOf
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import io.github.siteblocker.ui.AppTheme
import io.github.siteblocker.ui.MainScreen
import io.github.siteblocker.ui.UiActions
import io.github.siteblocker.vpn.BlockerVpnService

class MainActivity : ComponentActivity() {

    private val notificationsAllowed = mutableStateOf(true)
    private val privateDnsStrict = mutableStateOf(false)

    /** Created once, so recompositions don't rebuild every callback. */
    private val actions by lazy {
        UiActions(
            onToggle = { enabled -> if (enabled) requestStart() else stopBlocker() },
            onAdd = { raw -> BlocklistStore.add(raw).also { if (it) reloadIfRunning() } },
            onRemove = { domain ->
                BlocklistStore.remove(domain)
                reloadIfRunning()
            },
            onNotifyChanged = ::setNotify,
            onBlockRelatedChanged = {
                BlocklistStore.setBlockRelated(it)
                reloadIfRunning()
            },
            onBlockBypassChanged = {
                BlocklistStore.setBlockBypass(it)
                reloadIfRunning() // routes change, so the VPN is rebuilt
            },
            onOpenPrivateDnsSettings = { PrivateDns.openSettings(this) },
            onOpenVpnSettings = ::openVpnSettings,
            onSetLimit = { rule, minutes ->
                Limits.setLimit(rule, minutes)
                reloadIfRunning()
            },
            onOpenSite = { rule ->
                if (Limits.open(rule)) reloadIfRunning()
            },
            onLockSite = { rule ->
                Limits.lock(rule)
                reloadIfRunning()
            },
            onHoldSecondsChanged = Limits::setHoldSeconds,
            onShowQuotesChanged = BlocklistStore::setShowQuotes,
            onQuoteLangChanged = BlocklistStore::setQuoteLang,
            onShowIconsChanged = BlocklistStore::setShowIcons,
            onAddQuote = QuoteStore::add,
            onRemoveQuote = QuoteStore::remove,
            onBuiltInQuoteShown = QuoteStore::setBuiltInShown,
            onHiddenQuotesChanged = QuoteStore::setHidden,
            onAppExcluded = { pkg, excluded ->
                BlocklistStore.setAppExcluded(pkg, excluded)
                reloadIfRunning() // the VPN's app list is fixed when it is built
            },
            onRestrictedChanged = {
                BlocklistStore.setRestricted(it)
                reloadIfRunning() // DNS servers and routes change
            },
            onBlockAllChanged = {
                BlocklistStore.setBlockAll(it)
                reloadIfRunning()
            },
            onAllow = { raw -> BlocklistStore.allow(raw).also { if (it) reloadIfRunning() } },
            onDisallow = {
                BlocklistStore.disallow(it)
                reloadIfRunning()
            },
        )
    }

    private val vpnPermission =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) {
                startBlocker()
                // Ask for notifications only after the VPN dialog, so the two never overlap.
                if (BlocklistStore.notifyOnBlock.value) askForNotifications()
            }
        }

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            refreshNotificationState()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AppTheme {
                MainScreen(
                    notificationsAllowed = notificationsAllowed.value,
                    privateDnsStrict = privateDnsStrict.value,
                    actions = actions,
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // The user may have changed these in system settings.
        refreshNotificationState()
        privateDnsStrict.value = PrivateDns.isStrict(this)
    }

    private fun requestStart() {
        // Non-null means the user hasn't approved this app as a VPN yet.
        val consent = VpnService.prepare(this)
        if (consent != null) {
            vpnPermission.launch(consent)
        } else {
            startBlocker()
            if (BlocklistStore.notifyOnBlock.value) askForNotifications()
        }
    }

    private fun setNotify(enabled: Boolean) {
        BlocklistStore.setNotifyOnBlock(enabled)
        if (!enabled) return
        if (needsRuntimePermission()) {
            askForNotifications()
        } else if (!NotificationManagerCompat.from(this).areNotificationsEnabled()) {
            // Permission was denied for good, or notifications are off in settings.
            startActivity(
                Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, packageName),
            )
        }
    }

    private fun needsRuntimePermission(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED &&
            !permanentlyDenied()

    /** After two denials Android stops showing the dialog; send the user to settings instead. */
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun permanentlyDenied(): Boolean =
        getSharedPreferences("ui", MODE_PRIVATE).getInt("notif_asks", 0) >= 2 &&
            !shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)

    private fun askForNotifications() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || !needsRuntimePermission()) return
        val prefs = getSharedPreferences("ui", MODE_PRIVATE)
        prefs.edit().putInt("notif_asks", prefs.getInt("notif_asks", 0) + 1).apply()
        notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun refreshNotificationState() {
        notificationsAllowed.value = NotificationManagerCompat.from(this).areNotificationsEnabled()
    }

    private fun openVpnSettings() {
        try {
            startActivity(Intent(android.provider.Settings.ACTION_VPN_SETTINGS))
        } catch (_: ActivityNotFoundException) {
            startActivity(Intent(android.provider.Settings.ACTION_SETTINGS))
        }
    }

    private fun startBlocker() {
        startService(Intent(this, BlockerVpnService::class.java).setAction(BlockerVpnService.ACTION_START))
    }

    private fun stopBlocker() {
        startService(Intent(this, BlockerVpnService::class.java).setAction(BlockerVpnService.ACTION_STOP))
    }

    /** Rebuilding the VPN flushes the system DNS cache, so changes apply immediately. */
    private fun reloadIfRunning() {
        if (BlockerVpnService.running.value) startBlocker()
    }
}
