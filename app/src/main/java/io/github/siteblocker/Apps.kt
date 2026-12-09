package io.github.siteblocker

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri

/** An installed app the user can open. */
data class AppEntry(val pkg: String, val label: String)

/**
 * Installed apps for the VPN exception list.
 *
 * An excluded app's traffic skips the VPN entirely, so nothing is blocked
 * inside it. Browsers, and apps that are themselves what people block or that
 * open web pages inside them, can never be excluded; see [isProtected].
 */
object Apps {
    /** The services people block most, and apps with a built-in web browser. */
    private val PROTECTED = setOf(
        "com.google.android.youtube", "com.google.android.apps.youtube.music",
        "com.instagram.android", "com.instagram.barcelona", "com.facebook.katana", "com.facebook.lite",
        "com.zhiliaoapp.musically", "com.ss.android.ugc.trill", "com.twitter.android",
        "com.reddit.frontpage", "com.netflix.mediaclient", "tv.twitch.android.app", "com.discord",
        "com.pinterest", "com.afreecatv.mobile", "kr.co.nowcom.mobile.afreeca",
        "com.kakao.talk", "com.nhn.android.search", "com.daum.android.daum", "net.daum.android.daum",
        "com.google.android.googlequicksearchbox", "com.naver.whale", "com.sec.android.app.sbrowser",
        "com.android.chrome",
    )

    /** Apps that open web links: browsers, and anything acting as one. */
    fun browsers(context: Context): Set<String> {
        val pm = context.packageManager
        val view = Intent(Intent.ACTION_VIEW, Uri.parse("http://example.com"))
            .addCategory(Intent.CATEGORY_BROWSABLE)
        return runCatching {
            pm.queryIntentActivities(view, PackageManager.MATCH_ALL).map { it.activityInfo.packageName }.toSet()
        }.getOrDefault(emptySet())
    }

    /** True if [pkg] must stay inside the VPN. */
    fun isProtected(pkg: String, browsers: Set<String>, self: String): Boolean =
        pkg == self || pkg in PROTECTED || pkg in browsers

    /** Apps with a launcher icon that may be excluded, sorted by name. */
    fun candidates(context: Context): List<AppEntry> {
        val pm = context.packageManager
        val browsers = browsers(context)
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return runCatching { pm.queryIntentActivities(launcher, 0) }.getOrDefault(emptyList())
            .map { it.activityInfo }
            .distinctBy { it.packageName }
            .filterNot { isProtected(it.packageName, browsers, context.packageName) }
            .map { AppEntry(it.packageName, it.loadLabel(pm).toString().ifBlank { it.packageName }) }
            .sortedBy { it.label.lowercase() }
    }

    /** The app's name, or its package name if it isn't installed. */
    fun label(context: Context, pkg: String): String = runCatching {
        val pm = context.packageManager
        pm.getApplicationInfo(pkg, 0).loadLabel(pm).toString()
    }.getOrDefault(pkg)
}
