package io.github.siteblocker.vpn

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import io.github.siteblocker.BlockStat
import io.github.siteblocker.Limits
import io.github.siteblocker.MainActivity
import io.github.siteblocker.R
import io.github.siteblocker.dns.Domains

/**
 * Tells the user that SiteBlocker, not a network problem, is why a site won't open.
 *
 * Browsers only show a generic "site can't be reached" page for a blocked domain,
 * so a heads-up notification names the site and the app that blocked it.
 */
class BlockNotifier(private val context: Context) {

    companion object {
        private const val CHANNEL_ID = "blocked_sites"
        private const val NOTIFICATION_ID = 1001

        /** Pop up at most this often; in between the notification updates quietly. */
        private const val ALERT_INTERVAL_MS = 30_000L
    }

    @Volatile
    private var lastAlertAt = 0L

    init {
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.channel_blocked),
            NotificationManager.IMPORTANCE_HIGH, // heads-up
        ).apply {
            description = context.getString(R.string.channel_blocked_desc)
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
        }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    fun notifyBlocked(stat: BlockStat) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val now = stat.lastAt
        val alert = now - lastAlertAt >= ALERT_INTERVAL_MS
        if (alert) lastAlertAt = now

        val site = Domains.display(stat.rule)
        val open = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val res = context.resources
        val limit = Limits.limits.value[stat.rule]
        val text = when {
            limit == null -> res.getQuantityString(R.plurals.notif_blocked_text, stat.count, stat.count)
            Limits.remainingMs(stat.rule) > 0 -> {
                val left = ((Limits.remainingMs(stat.rule) + 59_999) / 60_000).toInt()
                res.getQuantityString(R.plurals.notif_locked_text, left, left)
            }
            else -> res.getQuantityString(R.plurals.notif_used_up_text, limit, limit)
        }
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_blocked)
            .setColor(ContextCompat.getColor(context, R.color.brand))
            .setContentTitle(context.getString(R.string.notif_blocked_title, site))
            .setContentText(text)
            .setSubText(context.getString(R.string.notif_blocked_by))
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setSilent(!alert)
            .setAutoCancel(true)
            .setTimeoutAfter(60_000)
            .setWhen(now)
            .setShowWhen(true)
            .setContentIntent(open)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
            // Permission revoked between the check and the post.
        }
    }
}
