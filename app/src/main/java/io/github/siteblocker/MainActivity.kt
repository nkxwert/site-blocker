package io.github.siteblocker

import android.content.Intent
import android.net.VpnService
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import io.github.siteblocker.ui.AppTheme
import io.github.siteblocker.ui.MainScreen
import io.github.siteblocker.vpn.BlockerVpnService

class MainActivity : ComponentActivity() {

    private val vpnPermission =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) startBlocker()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AppTheme {
                MainScreen(
                    onToggle = { enabled -> if (enabled) requestStart() else stopBlocker() },
                    onListChanged = ::reloadIfRunning,
                )
            }
        }
    }

    private fun requestStart() {
        // Non-null means the user hasn't approved this app as a VPN yet.
        val consent = VpnService.prepare(this)
        if (consent != null) vpnPermission.launch(consent) else startBlocker()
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
