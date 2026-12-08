package io.github.siteblocker

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.util.Log
import io.github.siteblocker.vpn.BlockerVpnService

/** Turns blocking back on after a reboot or an app update if it was on before. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            return
        }
        BlocklistStore.init(context)
        History.init(context)
        Limits.init(context)
        // prepare() returns null only while the user's VPN consent is still in place.
        if (!BlocklistStore.wantOn || VpnService.prepare(context) != null) return
        try {
            context.startService(
                Intent(context, BlockerVpnService::class.java).setAction(BlockerVpnService.ACTION_START),
            )
        } catch (e: IllegalStateException) {
            Log.w("BootReceiver", "Could not restart blocking", e)
        }
    }
}
