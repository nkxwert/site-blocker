package io.github.siteblocker.vpn

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.text.format.DateFormat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import io.github.siteblocker.MainActivity
import io.github.siteblocker.R
import io.github.siteblocker.dns.Domains
import java.util.Date

/** An ongoing countdown for each site the user has opened, with a "Lock now" button. */
class SessionNotifier(private val context: Context) {

    companion object {
        private const val CHANNEL_ID = "open_sites"
    }

    private val shown = mutableSetOf<String>()

    init {
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.channel_open),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = context.getString(R.string.channel_open_desc)
            setShowBadge(false)
        }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    /** Shows a notification for every open session in [sessions] (rule to end time) and removes the rest. */
    fun sync(sessions: Map<String, Long>) {
        val manager = NotificationManagerCompat.from(context)
        for (rule in shown - sessions.keys) manager.cancel(idFor(rule))
        shown.retainAll(sessions.keys)
        if (!allowed()) return
        for ((rule, until) in sessions) {
            try {
                manager.notify(idFor(rule), build(rule, until))
                shown += rule
            } catch (_: SecurityException) {
            }
        }
    }

    fun clear() = sync(emptyMap())

    private fun build(rule: String, until: Long) = NotificationCompat.Builder(context, CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_stat_blocked)
        .setColor(ContextCompat.getColor(context, R.color.brand))
        .setContentTitle(context.getString(R.string.notif_open_title, Domains.display(rule)))
        .setContentText(
            context.getString(R.string.notif_open_text, DateFormat.getTimeFormat(context).format(Date(until))),
        )
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setSilent(true)
        .setCategory(NotificationCompat.CATEGORY_STOPWATCH)
        .setWhen(until)
        .setShowWhen(true)
        .setUsesChronometer(true)
        .setChronometerCountDown(true)
        .setTimeoutAfter(maxOf(1, until - System.currentTimeMillis()))
        .setContentIntent(
            PendingIntent.getActivity(
                context,
                0,
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            ),
        )
        .addAction(
            0,
            context.getString(R.string.lock_now),
            PendingIntent.getService(
                context,
                idFor(rule),
                Intent(context, BlockerVpnService::class.java)
                    .setAction(BlockerVpnService.ACTION_LOCK)
                    .putExtra(BlockerVpnService.EXTRA_RULE, rule),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            ),
        )
        .build()

    private fun allowed(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    private fun idFor(rule: String) = 2000 + (rule.hashCode() and 0xFFFF)
}
