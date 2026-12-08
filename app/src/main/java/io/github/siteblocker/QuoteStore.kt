package io.github.siteblocker

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/** A quote the user wrote in; [author] may be blank. */
data class UserQuote(val text: String, val author: String = "")

/** The user's own quotes, shown alongside (or instead of) the built-in ones. */
object QuoteStore {
    private const val PREFS = "quotes"
    private const val KEY_CUSTOM = "custom"
    private const val KEY_BUILT_IN = "include_built_in" // before per-quote choice
    private const val KEY_HIDDEN = "hidden_built_in"
    const val MAX_LENGTH = 200
    const val MAX_QUOTES = 500

    private lateinit var prefs: SharedPreferences

    private val _custom = MutableStateFlow<List<UserQuote>>(emptyList())
    val custom: StateFlow<List<UserQuote>> = _custom.asStateFlow()

    private val _hidden = MutableStateFlow<Set<Int>>(emptySet())
    /** Built-in quotes turned off, by position (the same in every language). */
    val hidden: StateFlow<Set<Int>> = _hidden.asStateFlow()

    fun init(context: Context) {
        if (::prefs.isInitialized) return
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        _hidden.value = prefs.getStringSet(KEY_HIDDEN, emptySet())?.mapNotNull { it.toIntOrNull() }?.toSet() ?: emptySet()
        if (!prefs.getBoolean(KEY_BUILT_IN, true)) {
            // "Built-in quotes off" from the previous version: turn each one off instead.
            val count = context.resources.getStringArray(R.array.quote_texts).size
            setHidden((0 until count).toSet())
            prefs.edit().remove(KEY_BUILT_IN).apply()
        }
        _custom.value = runCatching {
            val array = JSONArray(prefs.getString(KEY_CUSTOM, "[]"))
            (0 until array.length()).map {
                val o = array.getJSONObject(it)
                UserQuote(o.getString("text"), o.optString("author"))
            }
        }.getOrDefault(emptyList())
    }

    /** Returns false if [text] is blank or already in the list. */
    fun add(text: String, author: String): Boolean {
        val quote = clean(text, author) ?: return false
        if (_custom.value.size >= MAX_QUOTES || _custom.value.any { it.text == quote.text }) return false
        _custom.value = _custom.value + quote
        save()
        return true
    }

    fun remove(quote: UserQuote) {
        _custom.value = _custom.value - quote
        save()
    }

    fun setBuiltInShown(index: Int, shown: Boolean) =
        setHidden(if (shown) _hidden.value - index else _hidden.value + index)

    fun setHidden(indices: Set<Int>) {
        _hidden.value = indices
        prefs.edit().putStringSet(KEY_HIDDEN, indices.mapTo(HashSet()) { it.toString() }).apply()
    }

    /** Trimmed, whitespace collapsed, cut to [MAX_LENGTH]; null if nothing is left. */
    fun clean(text: String, author: String): UserQuote? {
        fun tidy(s: String, max: Int) = s.trim().replace(Regex("\\s+"), " ").take(max)
        val t = tidy(text, MAX_LENGTH)
        if (t.isEmpty()) return null
        return UserQuote(t, tidy(author, 60))
    }

    private fun save() {
        val array = JSONArray()
        for (q in _custom.value) array.put(JSONObject().put("text", q.text).put("author", q.author))
        prefs.edit().putString(KEY_CUSTOM, array.toString()).apply()
    }
}
