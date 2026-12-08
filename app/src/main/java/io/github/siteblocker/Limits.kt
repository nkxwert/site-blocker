package io.github.siteblocker

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONObject
import java.time.LocalDate

/**
 * One site's time use for one day.
 *
 * A site with a daily limit stays blocked until the user opens it. An open
 * session lasts until the day's allowance runs out or the user locks it again;
 * only the time it was actually open is charged.
 */
data class Usage(
    /** Local day ([LocalDate.toEpochDay]) the usage belongs to. */
    val day: Long,
    val usedMs: Long = 0,
    /** When the current session started, or 0 when the site is locked. */
    val openedAt: Long = 0,
    /** When the current session ends on its own, or 0 when the site is locked. */
    val openUntil: Long = 0,
)

/** Pure bookkeeping for [Usage], kept apart from storage so it can be unit tested. */
object Ledger {
    /** Charges a session that has run out, to the day it belongs to. */
    fun charge(u: Usage, now: Long): Usage =
        if (u.openUntil in 1..now) {
            u.copy(usedMs = u.usedMs + (u.openUntil - u.openedAt), openedAt = 0, openUntil = 0)
        } else {
            u
        }

    /** Charges a session that has run out, and starts a new day once no session spans it. */
    fun normalize(u: Usage?, today: Long, now: Long): Usage {
        val x = charge(u ?: Usage(today), now)
        return if (x.day != today && x.openUntil == 0L) Usage(today) else x
    }

    fun isOpen(u: Usage, now: Long): Boolean = u.openUntil > now

    /** Time left today: in the open session, or still unspent when locked. */
    fun remainingMs(u: Usage, limitMs: Long, now: Long): Long =
        if (isOpen(u, now)) u.openUntil - now else maxOf(0, limitMs - u.usedMs)

    /** Opens the site for the rest of today's allowance; null when nothing is left. */
    fun open(u: Usage, limitMs: Long, now: Long): Usage? {
        if (isOpen(u, now)) return u
        val left = limitMs - u.usedMs
        if (left <= 0) return null
        return u.copy(openedAt = now, openUntil = now + left)
    }

    /** Ends the session early, charging only the time it was open. */
    fun lock(u: Usage, now: Long): Usage =
        if (!isOpen(u, now)) u else u.copy(usedMs = u.usedMs + (now - u.openedAt), openedAt = 0, openUntil = 0)
}

/** Per-site daily limits, today's usage, and how long confirmations must be held. */
object Limits {
    private const val PREFS = "limits"
    private const val KEY_LIMITS = "limits"
    private const val KEY_USAGE = "usage"
    private const val KEY_HOLD = "hold_seconds"
    const val DEFAULT_HOLD_SECONDS = 30
    val HOLD_CHOICES = listOf(0, 10, 30, 60, 120)
    val LIMIT_CHOICES = listOf(5, 10, 15, 30, 60, 120)

    private lateinit var prefs: SharedPreferences

    private val _limits = MutableStateFlow<Map<String, Int>>(emptyMap())
    /** Daily allowance in minutes per blocklist entry. Entries without one are always blocked. */
    val limits: StateFlow<Map<String, Int>> = _limits.asStateFlow()

    private val _usage = MutableStateFlow<Map<String, Usage>>(emptyMap())
    val usage: StateFlow<Map<String, Usage>> = _usage.asStateFlow()

    private val _holdSeconds = MutableStateFlow(DEFAULT_HOLD_SECONDS)
    /** How long a button must be held to loosen any protection. 0 means no hold. */
    val holdSeconds: StateFlow<Int> = _holdSeconds.asStateFlow()

    fun init(context: Context) {
        if (::prefs.isInitialized) return
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        _limits.value = readLimits(prefs.getString(KEY_LIMITS, null))
        _usage.value = readUsage(prefs.getString(KEY_USAGE, null))
        _holdSeconds.value = prefs.getInt(KEY_HOLD, DEFAULT_HOLD_SECONDS)
        settle()
    }

    fun today(): Long = LocalDate.now().toEpochDay()

    fun usageOf(rule: String, now: Long = System.currentTimeMillis()): Usage =
        Ledger.normalize(_usage.value[rule], today(), now)

    /** True while [rule] has a limit and an open session; checked for every DNS query. */
    fun isOpen(rule: String, now: Long = System.currentTimeMillis()): Boolean {
        if (rule !in _limits.value) return false
        val u = _usage.value[rule] ?: return false
        return Ledger.isOpen(u, now)
    }

    fun remainingMs(rule: String, now: Long = System.currentTimeMillis()): Long {
        val minutes = _limits.value[rule] ?: return 0
        return Ledger.remainingMs(usageOf(rule, now), minutes * 60_000L, now)
    }

    /** Opens [rule] for what's left of today; false if the allowance is used up. */
    fun open(rule: String, now: Long = System.currentTimeMillis()): Boolean {
        val minutes = _limits.value[rule] ?: return false
        val opened = Ledger.open(usageOf(rule, now), minutes * 60_000L, now) ?: return false
        saveUsage { it + (rule to opened) }
        return true
    }

    fun lock(rule: String, now: Long = System.currentTimeMillis()) {
        saveUsage { it + (rule to Ledger.lock(usageOf(rule, now), now)) }
    }

    /** Sets or clears (null) the daily limit. Any open session is closed first. */
    fun setLimit(rule: String, minutes: Int?) {
        lock(rule)
        _limits.update { if (minutes == null) it - rule else it + (rule to minutes) }
        prefs.edit().putString(KEY_LIMITS, JSONObject(_limits.value as Map<*, *>).toString()).apply()
    }

    /** Forgets everything about a site removed from the blocklist. */
    fun remove(rule: String) {
        setLimit(rule, null)
        saveUsage { it - rule }
    }

    fun setHoldSeconds(seconds: Int) {
        _holdSeconds.value = seconds
        prefs.edit().putInt(KEY_HOLD, seconds).apply()
    }

    /** Charges finished sessions and rolls days over. */
    fun settle(now: Long = System.currentTimeMillis()) {
        val today = today()
        val current = _usage.value
        // Record each day's final total before a new day wipes it.
        for ((rule, u) in current) {
            val charged = Ledger.charge(u, now)
            History.setUsed(charged.day, rule, charged.usedMs)
        }
        val settled = current.mapValues { (_, u) -> Ledger.normalize(u, today, now) }
        if (settled != current) saveUsage { settled }
    }

    /** Sites open right now, with the time each session ends. */
    fun openSessions(now: Long = System.currentTimeMillis()): Map<String, Long> =
        _usage.value.filter { (rule, u) -> rule in _limits.value && Ledger.isOpen(u, now) }
            .mapValues { it.value.openUntil }

    private fun saveUsage(change: (Map<String, Usage>) -> Map<String, Usage>) {
        _usage.update(change)
        for ((rule, u) in _usage.value) History.setUsed(u.day, rule, u.usedMs)
        val json = JSONObject()
        for ((rule, u) in _usage.value) {
            json.put(
                rule,
                JSONObject()
                    .put("day", u.day)
                    .put("used", u.usedMs)
                    .put("openedAt", u.openedAt)
                    .put("openUntil", u.openUntil),
            )
        }
        prefs.edit().putString(KEY_USAGE, json.toString()).apply()
    }

    // Stored data that can't be read is dropped, rather than crashing on every start.
    private fun readLimits(raw: String?): Map<String, Int> {
        if (raw == null) return emptyMap()
        return runCatching {
            val json = JSONObject(raw)
            json.keys().asSequence().associateWith { json.getInt(it) }
        }.getOrDefault(emptyMap())
    }

    private fun readUsage(raw: String?): Map<String, Usage> {
        if (raw == null) return emptyMap()
        return runCatching {
            val json = JSONObject(raw)
            json.keys().asSequence().associateWith {
                val o = json.getJSONObject(it)
                Usage(o.getLong("day"), o.getLong("used"), o.getLong("openedAt"), o.getLong("openUntil"))
            }
        }.getOrDefault(emptyMap())
    }
}
