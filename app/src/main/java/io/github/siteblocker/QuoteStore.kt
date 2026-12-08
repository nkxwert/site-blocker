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
    private const val KEY_BUILT_IN = "include_built_in"
    const val MAX_LENGTH = 200

    private lateinit var prefs: SharedPreferences

    private val _custom = MutableStateFlow<List<UserQuote>>(emptyList())
    val custom: StateFlow<List<UserQuote>> = _custom.asStateFlow()

    private val _includeBuiltIn = MutableStateFlow(true)
    /** When off (and there are quotes of the user's own), only those are shown. */
    val includeBuiltIn: StateFlow<Boolean> = _includeBuiltIn.asStateFlow()

    fun init(context: Context) {
        if (::prefs.isInitialized) return
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        _includeBuiltIn.value = prefs.getBoolean(KEY_BUILT_IN, true)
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
        if (_custom.value.any { it.text == quote.text }) return false
        _custom.value = _custom.value + quote
        save()
        return true
    }

    fun remove(quote: UserQuote) {
        _custom.value = _custom.value - quote
        save()
    }

    fun setIncludeBuiltIn(include: Boolean) {
        _includeBuiltIn.value = include
        prefs.edit().putBoolean(KEY_BUILT_IN, include).apply()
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
