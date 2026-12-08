package io.github.siteblocker

import android.Manifest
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
import io.github.siteblocker.vpn.BlockerVpnService

class MainActivity : ComponentActivity() {

    private val notificationsAllowed = mutableStateOf(true)

    private val vpnPermission =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) startBlocker()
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
                    onToggle = { enabled -> if (enabled) requestStart() else stopBlocker() },
                    onListChanged = ::reloadIfRunning,
                    onNotifyChanged = ::setNotify,
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // The user may have changed notification access in system settings.
        refreshNotificationState()
    }

    private fun requestStart() {
        if (BlocklistStore.notifyOnBlock.value) askForNotifications()
        // Non-null means the user hasn't approved this app as a VPN yet.
        val consent = VpnService.prepare(this)
        if (consent != null) vpnPermission.launch(consent) else startBlocker()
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
