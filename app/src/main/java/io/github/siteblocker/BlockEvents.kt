package io.github.siteblocker

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** How often a blocklist entry has stopped a visit, and when it last did. */
data class BlockStat(val rule: String, val count: Int, val lastAt: Long)

/**
 * Counts blocked visits per blocklist entry, in memory.
 *
 * Opening one page sends several DNS queries (A, AAAA, HTTPS records, retries,
 * subdomains), so queries for the same entry within [ATTEMPT_WINDOW_MS] count
 * as one attempt.
 */
object BlockEvents {
    const val ATTEMPT_WINDOW_MS = 10_000L

    private val _stats = MutableStateFlow<Map<String, BlockStat>>(emptyMap())
    val stats: StateFlow<Map<String, BlockStat>> = _stats.asStateFlow()

    /** Records a blocked query; returns the stat when it started a new attempt, else null. */
    fun record(rule: String, now: Long = System.currentTimeMillis()): BlockStat? {
        var started: BlockStat? = null
        _stats.update { map ->
            val old = map[rule]
            if (old != null && now - old.lastAt < ATTEMPT_WINDOW_MS) {
                started = null
                map + (rule to old.copy(lastAt = now))
            } else {
                val stat = BlockStat(rule, (old?.count ?: 0) + 1, now)
                started = stat
                map + (rule to stat)
            }
        }
        return started
    }

    fun forget(rule: String) = _stats.update { it - rule }
}
