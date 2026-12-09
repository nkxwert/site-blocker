package io.github.siteblocker

import android.content.Context
import android.content.SharedPreferences
import io.github.siteblocker.dns.Companions
import io.github.siteblocker.dns.Domains
import io.github.siteblocker.dns.Essentials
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
    private const val KEY_BLOCK_ALL = "block_all"
    private const val KEY_ALLOWED = "allowed"
    private const val KEY_RESTRICTED = "block_restricted"
    private const val KEY_EXCLUDED_APPS = "excluded_apps"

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

    private val _blockAll = MutableStateFlow(false)
    /** Block every site except [allowed] (and [Essentials]); listed sites keep their own rules. */
    val blockAll: StateFlow<Boolean> = _blockAll.asStateFlow()

    private val _allowed = MutableStateFlow<Set<String>>(emptySet())
    /** Sites left open in block-all mode. */
    val allowed: StateFlow<Set<String>> = _allowed.asStateFlow()

    /** Every allowed domain (entries, their companions and [Essentials]) mapped to its entry. */
    @Volatile
    private var allowedEffective: Map<String, String> = emptyMap()

    private val _restricted = MutableStateFlow(false)
    /** Always block illegal and adult sites; see [io.github.siteblocker.dns.Restricted]. */
    val restricted: StateFlow<Boolean> = _restricted.asStateFlow()

    /** Bypass protection is on, either by itself or because [restricted] needs it. */
    val shutBypass: Boolean get() = _blockBypass.value || _restricted.value

    fun setRestricted(enabled: Boolean) = save(_restricted, KEY_RESTRICTED, enabled)

    private val _excludedApps = MutableStateFlow<Set<String>>(emptySet())
    /** Packages whose traffic skips the VPN, for apps that refuse to run on one; see [Apps]. */
    val excludedApps: StateFlow<Set<String>> = _excludedApps.asStateFlow()

    fun setAppExcluded(pkg: String, excluded: Boolean) {
        val set = if (excluded) _excludedApps.value + pkg else _excludedApps.value - pkg
        _excludedApps.value = set
        prefs.edit().putStringSet(KEY_EXCLUDED_APPS, set).apply()
    }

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
        _blockAll.value = prefs.getBoolean(KEY_BLOCK_ALL, false)
        _restricted.value = prefs.getBoolean(KEY_RESTRICTED, false)
        _excludedApps.value = prefs.getStringSet(KEY_EXCLUDED_APPS, emptySet())?.toSet() ?: emptySet()
        _allowed.value = prefs.getStringSet(KEY_ALLOWED, emptySet())?.toSet() ?: emptySet()
        rebuild()
        rebuildAllowed()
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

    /** Every entry with its companions, whatever [blockRelated] says; see [relatedRule]. */
    @Volatile
    private var related: Map<String, String> = emptyMap()

    /**
     * The entry [domain] belongs to, counting companions even when they aren't
     * blocked. In block-all mode a site opened with a time limit needs its CDNs too.
     */
    fun relatedRule(domain: String): String? = Domains.matchingRule(domain, related)

    /** True if block-all mode is on and [domain] is neither allowed nor essential. */
    fun blockedByAll(domain: String): Boolean =
        _blockAll.value && Domains.matchingRule(domain, allowedEffective) == null

    fun setBlockAll(enabled: Boolean) {
        // The first time, start from the messenger most people can't do without.
        if (enabled && !prefs.contains(KEY_ALLOWED)) updateAllowed(Essentials.DEFAULT_ALLOWED)
        save(_blockAll, KEY_BLOCK_ALL, enabled)
    }

    /** Returns false if [raw] isn't a valid domain. */
    fun allow(raw: String): Boolean {
        val domain = Domains.normalize(raw) ?: return false
        updateAllowed(_allowed.value + domain)
        return true
    }

    fun disallow(domain: String) = updateAllowed(_allowed.value - domain)

    private fun updateAllowed(set: Set<String>) {
        _allowed.value = set
        prefs.edit().putStringSet(KEY_ALLOWED, set).apply()
        rebuildAllowed()
    }

    private fun rebuildAllowed() {
        allowedEffective = Companions.expand(_allowed.value, true) + Essentials.DOMAINS.associateWith { it }
    }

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
        related = Companions.expand(_domains.value, true)
    }
}
