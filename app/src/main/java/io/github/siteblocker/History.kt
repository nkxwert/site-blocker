package io.github.siteblocker

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** One day of history: blocked attempts and time used on time-limited sites, per entry. */
data class DayRecord(
    val blocks: Map<String, Int> = emptyMap(),
    val usedMs: Map<String, Long> = emptyMap(),
) {
    val totalBlocks: Int get() = blocks.values.sum()
    val totalUsedMs: Long get() = usedMs.values.sum()
    val isEmpty: Boolean get() = blocks.isEmpty() && usedMs.values.all { it <= 0 }
}

/** Pure changes to the history map, kept apart so they can be unit-tested. */
object HistoryMath {
    fun addBlock(days: Map<Long, DayRecord>, day: Long, rule: String): Map<Long, DayRecord> {
        val record = days[day] ?: DayRecord()
        return days + (day to record.copy(blocks = record.blocks + (rule to (record.blocks[rule] ?: 0) + 1)))
    }

    fun setUsed(days: Map<Long, DayRecord>, day: Long, rule: String, ms: Long): Map<Long, DayRecord> {
        val record = days[day] ?: DayRecord()
        if (ms <= 0 && rule !in record.usedMs) return days
        if (record.usedMs[rule] == ms) return days
        return days + (day to record.copy(usedMs = record.usedMs + (rule to ms)))
    }

    /** Drops days older than [keepDays] before [today]. */
    fun prune(days: Map<Long, DayRecord>, today: Long, keepDays: Int): Map<Long, DayRecord> =
        days.filterKeys { it > today - keepDays }
}

/**
 * Per-day history for the calendar: how many visits were blocked (counted like
 * [BlockEvents], one per attempt) and how long time-limited sites were open.
 */
object History {
    private const val PREFS = "history"
    private const val KEY_DAYS = "days"
    const val KEEP_DAYS = 400

    /** Writes are batched: a busy minute of blocks costs one write, off the DNS thread. */
    private const val SAVE_DELAY_MS = 2_000L

    private lateinit var prefs: SharedPreferences
    private val saver = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "history-save").apply { isDaemon = true }
    }
    private val savePending = AtomicBoolean(false)

    private val _days = MutableStateFlow<Map<Long, DayRecord>>(emptyMap())
    /** Epoch day to that day's record. */
    val days: StateFlow<Map<Long, DayRecord>> = _days.asStateFlow()

    fun init(context: Context) {
        if (::prefs.isInitialized) return
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        _days.value = HistoryMath.prune(read(prefs.getString(KEY_DAYS, null)), Limits.today(), KEEP_DAYS)
    }

    fun dayOf(millis: Long): Long = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay()

    /** One blocked attempt for [rule]. */
    fun recordBlock(rule: String, now: Long = System.currentTimeMillis()) {
        if (!::prefs.isInitialized) return
        _days.update { HistoryMath.addBlock(it, dayOf(now), rule) }
        save()
    }

    /** Time used on [rule] on [day], as the time limits count it. */
    fun setUsed(day: Long, rule: String, ms: Long) {
        if (!::prefs.isInitialized) return
        val before = _days.value
        _days.update { HistoryMath.setUsed(it, day, rule, ms) }
        if (_days.value !== before) save()
    }

    private fun save() {
        if (savePending.compareAndSet(false, true)) {
            saver.schedule({
                savePending.set(false)
                write()
            }, SAVE_DELAY_MS, TimeUnit.MILLISECONDS)
        }
    }

    private fun write() {
        val json = JSONObject()
        for ((day, record) in HistoryMath.prune(_days.value, Limits.today(), KEEP_DAYS)) {
            if (record.isEmpty) continue
            json.put(
                day.toString(),
                JSONObject()
                    .put("b", JSONObject(record.blocks as Map<*, *>))
                    .put("u", JSONObject(record.usedMs as Map<*, *>)),
            )
        }
        prefs.edit().putString(KEY_DAYS, json.toString()).apply()
    }

    private fun read(raw: String?): Map<Long, DayRecord> {
        if (raw == null) return emptyMap()
        return runCatching {
            val json = JSONObject(raw)
            json.keys().asSequence().associate { key ->
                val o = json.getJSONObject(key)
                val b = o.optJSONObject("b") ?: JSONObject()
                val u = o.optJSONObject("u") ?: JSONObject()
                key.toLong() to DayRecord(
                    blocks = b.keys().asSequence().associateWith { b.getInt(it) },
                    usedMs = u.keys().asSequence().associateWith { u.getLong(it) },
                )
            }
        }.getOrDefault(emptyMap())
    }
}
