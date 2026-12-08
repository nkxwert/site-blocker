package io.github.siteblocker

import android.content.Context
import android.content.SharedPreferences
import io.github.siteblocker.dns.Domains
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Blocked domains, kept in memory for fast lookups and persisted to SharedPreferences. */
object BlocklistStore {
    private const val PREFS = "blocklist"
    private const val KEY_DOMAINS = "domains"
    private const val KEY_NOTIFY = "notify_on_block"

    private lateinit var prefs: SharedPreferences
    private val _domains = MutableStateFlow<Set<String>>(emptySet())
    val domains: StateFlow<Set<String>> = _domains.asStateFlow()

    private val _notifyOnBlock = MutableStateFlow(true)
    /** Whether to post a "blocked by SiteBlocker" notification when a site is stopped. */
    val notifyOnBlock: StateFlow<Boolean> = _notifyOnBlock.asStateFlow()

    fun init(context: Context) {
        if (::prefs.isInitialized) return
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        _domains.value = prefs.getStringSet(KEY_DOMAINS, emptySet())?.toSet() ?: emptySet()
        _notifyOnBlock.value = prefs.getBoolean(KEY_NOTIFY, true)
    }

    fun setNotifyOnBlock(enabled: Boolean) {
        _notifyOnBlock.value = enabled
        prefs.edit().putBoolean(KEY_NOTIFY, enabled).apply()
    }

    /** Returns false if [raw] isn't a valid domain. */
    fun add(raw: String): Boolean {
        val domain = Domains.normalize(raw) ?: return false
        update(_domains.value + domain)
        return true
    }

    fun remove(domain: String) {
        update(_domains.value - domain)
        BlockEvents.forget(domain)
    }

    fun isBlocked(domain: String): Boolean = Domains.isBlocked(domain, _domains.value)

    /** The blocklist entry that covers [domain], or null if it isn't blocked. */
    fun matchingRule(domain: String): String? = Domains.matchingRule(domain, _domains.value)

    private fun update(set: Set<String>) {
        _domains.value = set
        prefs.edit().putStringSet(KEY_DOMAINS, set).apply()
    }
}
