package io.github.siteblocker

import android.content.Context
import android.content.SharedPreferences
import io.github.siteblocker.dns.Companions
import io.github.siteblocker.dns.Domains
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Blocked domains and settings, kept in memory for fast lookups and persisted to SharedPreferences. */
object BlocklistStore {
    private const val PREFS = "blocklist"
    private const val KEY_DOMAINS = "domains"
    private const val KEY_NOTIFY = "notify_on_block"
    private const val KEY_RELATED = "block_related"
    private const val KEY_BYPASS = "block_bypass"
    private const val KEY_WANT_ON = "want_on"
    private const val KEY_QUOTES = "show_quotes"
    private const val KEY_QUOTE_LANG = "quote_lang"
    private const val KEY_ICONS = "show_icons"

    /** Quote language choices: follow the device, or always Korean / English. */
    const val QUOTES_AUTO = "auto"
    val QUOTE_LANGS = listOf(QUOTES_AUTO, "ko", "en")

    private lateinit var prefs: SharedPreferences

    private val _domains = MutableStateFlow<Set<String>>(emptySet())
    /** The entries the user added. */
    val domains: StateFlow<Set<String>> = _domains.asStateFlow()

    private val _notifyOnBlock = MutableStateFlow(true)
    /** Post a "blocked by SiteBlocker" notification when a site is stopped. */
    val notifyOnBlock: StateFlow<Boolean> = _notifyOnBlock.asStateFlow()

    private val _blockRelated = MutableStateFlow(true)
    /** Also block each entry's companion domains (CDNs, short links); see [Companions]. */
    val blockRelated: StateFlow<Boolean> = _blockRelated.asStateFlow()

    private val _blockBypass = MutableStateFlow(true)
    /** Shut secure-DNS and hard-coded public DNS bypasses; see [io.github.siteblocker.dns.Bypass]. */
    val blockBypass: StateFlow<Boolean> = _blockBypass.asStateFlow()

    private val _showQuotes = MutableStateFlow(true)
    /** Show a quote when the power button or a hold-to-confirm button is pressed. */
    val showQuotes: StateFlow<Boolean> = _showQuotes.asStateFlow()

    private val _showIcons = MutableStateFlow(true)
    /** Fetch and show site icons; see [SiteIcons]. */
    val showIcons: StateFlow<Boolean> = _showIcons.asStateFlow()

    private val _quoteLang = MutableStateFlow(QUOTES_AUTO)
    /** Language of the quotes, independent of the app's language; one of [QUOTE_LANGS]. */
    val quoteLang: StateFlow<String> = _quoteLang.asStateFlow()

    /** Every blocked domain mapped to its entry; rebuilt whenever the list or [blockRelated] changes. */
    @Volatile
    private var effective: Map<String, String> = emptyMap()

    fun init(context: Context) {
        if (::prefs.isInitialized) return
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        _domains.value = prefs.getStringSet(KEY_DOMAINS, emptySet())?.toSet() ?: emptySet()
        _notifyOnBlock.value = prefs.getBoolean(KEY_NOTIFY, true)
        _blockRelated.value = prefs.getBoolean(KEY_RELATED, true)
        _blockBypass.value = prefs.getBoolean(KEY_BYPASS, true)
        _showQuotes.value = prefs.getBoolean(KEY_QUOTES, true)
        _showIcons.value = prefs.getBoolean(KEY_ICONS, true)
        _quoteLang.value = prefs.getString(KEY_QUOTE_LANG, null)?.takeIf { it in QUOTE_LANGS } ?: QUOTES_AUTO
        rebuild()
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
        Limits.remove(domain)
    }

    /** The entry that covers [domain] directly or through a companion, or null if it isn't blocked. */
    fun matchingRule(domain: String): String? = Domains.matchingRule(domain, effective)

    fun setNotifyOnBlock(enabled: Boolean) = save(_notifyOnBlock, KEY_NOTIFY, enabled)

    fun setBlockRelated(enabled: Boolean) {
        save(_blockRelated, KEY_RELATED, enabled)
        rebuild()
    }

    fun setBlockBypass(enabled: Boolean) = save(_blockBypass, KEY_BYPASS, enabled)

    fun setShowQuotes(enabled: Boolean) = save(_showQuotes, KEY_QUOTES, enabled)

    fun setShowIcons(enabled: Boolean) = save(_showIcons, KEY_ICONS, enabled)

    fun setQuoteLang(lang: String) {
        if (lang !in QUOTE_LANGS) return
        _quoteLang.value = lang
        prefs.edit().putString(KEY_QUOTE_LANG, lang).apply()
    }

    /** Whether the user last turned blocking on; used to restart it after a reboot or update. */
    var wantOn: Boolean
        get() = prefs.getBoolean(KEY_WANT_ON, false)
        set(value) = prefs.edit().putBoolean(KEY_WANT_ON, value).apply()

    private fun save(flow: MutableStateFlow<Boolean>, key: String, value: Boolean) {
        flow.value = value
        prefs.edit().putBoolean(key, value).apply()
    }

    private fun update(set: Set<String>) {
        _domains.value = set
        prefs.edit().putStringSet(KEY_DOMAINS, set).apply()
        rebuild()
    }

    private fun rebuild() {
        effective = Companions.expand(_domains.value, _blockRelated.value)
    }
}
