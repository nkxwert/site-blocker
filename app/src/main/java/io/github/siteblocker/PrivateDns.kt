package io.github.siteblocker

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.os.Build
import android.provider.Settings

/**
 * Private DNS set to a provider hostname ("strict" mode) sends every lookup over
 * DNS-over-TLS to that provider, so the VPN never sees it and nothing is blocked.
 */
object PrivateDns {

    fun isStrict(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return false
        // Some builds restrict reading global settings; fall back to link properties.
        val mode = try {
            Settings.Global.getString(context.contentResolver, "private_dns_mode")
        } catch (_: SecurityException) {
            null
        }
        if (mode == "hostname") return true
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val props = cm.getLinkProperties(cm.activeNetwork) ?: return false
        return props.privateDnsServerName != null
    }

    /** Opens the screen closest to the Private DNS setting that this device has. */
    fun openSettings(context: Context) {
        val intents = listOf(
            Intent("android.settings.PRIVATE_DNS_SETTINGS"),
            Intent(Settings.ACTION_WIRELESS_SETTINGS),
            Intent(Settings.ACTION_SETTINGS),
        )
        for (intent in intents) {
            try {
                context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            } catch (_: ActivityNotFoundException) {
            }
        }
    }
}
