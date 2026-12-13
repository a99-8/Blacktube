package com.blacktube.app.ui.screens

import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.net.URL

/** Network-level and DOM-level ad blocking for the embedded YouTube WebView. */
data class AdRules(
    val hosts: List<String>,
    val paths: List<String>,
    val selectors: List<String>,
    /** Exact domains; a request host matches if it or any parent domain is in this set. */
    val domains: Set<String> = emptySet(),
) {
    val size get() = hosts.size + paths.size + selectors.size + domains.size

    companion object {
        private val neverBlock = listOf("youtube.com", "googlevideo.com", "ytimg.com", "ggpht.com", "google.com", "gstatic.com", "googleapis.com", "youtube-nocookie.com")
        private val unsupportedSelector = Regex(":-abp-|:has-text|:matches-|:xpath|:contains|:upward|:remove|:style|:min-text|:watch-attr|\\\\")
        private const val MAX_SELECTORS = 3000

        /** Parses either the JSON `{hosts,paths,selectors}` format or an Adblock Plus filter list. */
        fun parse(text: String): AdRules = if (text.trimStart().startsWith("{")) fromJson(text) else fromAbp(text)

        fun fromJson(json: String): AdRules {
            val o = JSONObject(json)
            fun JSONArray?.strings() = if (this == null) emptyList() else (0 until length()).map { getString(it) }
            return AdRules(o.optJSONArray("hosts").strings(), o.optJSONArray("paths").strings(), o.optJSONArray("selectors").strings())
        }

        /** Supports `||domain^` network rules and generic `##selector` cosmetic rules; ignores everything else. */
        fun fromAbp(text: String): AdRules {
            val domains = HashSet<String>()
            val selectors = LinkedHashSet<String>()
            text.lineSequence().forEach { raw ->
                val line = raw.trim()
                if (line.isEmpty() || line[0] == '!' || line[0] == '[' || line.startsWith("@@")) return@forEach
                when {
                    line.startsWith("##") -> {
                        val sel = line.substring(2)
                        if (selectors.size < MAX_SELECTORS && sel.isNotBlank() && !unsupportedSelector.containsMatchIn(sel)) selectors.add(sel)
                    }
                    line.startsWith("||") -> {
                        val body = line.substring(2)
                        val options = body.substringAfter('$', "")
                        if (options.isNotEmpty() && options.split(',').any { it !in setOf("third-party", "3p", "important", "all") }) return@forEach
                        val host = body.substringBefore('$').substringBefore('^')
                        if (host.isNotEmpty() && host.none { it == '/' || it == '*' || it == ':' || it == '?' } && '.' in host && neverBlock.none { host == it || host.endsWith(".$it") }) {
                            domains.add(host.lowercase())
                        }
                    }
                }
            }
            return AdRules(emptyList(), emptyList(), selectors.toList(), domains)
        }
    }
}

object AdBlocker {
    private val defaults = AdRules(YouTubeAdRules.hosts, YouTubeAdRules.paths, YouTubeAdRules.selectors)

    @Volatile private var rules = defaults
    /** Core engine (assets/adblock/youtube_engine.js); registered as a document-start script and re-injected per page. */
    @Volatile var coreScript: String = ""
        private set
    @Volatile var script: String = buildScript(defaults)
        private set

    /** Loads the bundled engine; call once before the WebView is created. */
    fun init(context: Context) {
        if (coreScript.isNotEmpty()) return
        coreScript = runCatching { context.assets.open("adblock/youtube_engine.js").bufferedReader().use { it.readText() } }.getOrDefault("")
        script = buildScript(rules)
    }

    private fun file(context: Context) = File(context.filesDir, "adblock_rules.json")

    /** Loads previously downloaded rules (merged with the built-in ones). */
    suspend fun load(context: Context) = withContext(Dispatchers.IO) {
        runCatching { file(context).takeIf { it.exists() }?.readText()?.let { apply(AdRules.parse(it)) } }
        flushStats(context)
    }

    /** True when no rules were downloaded yet or they are older than [maxAgeDays]. */
    fun isStale(context: Context, maxAgeDays: Int = 7) =
        file(context).let { !it.exists() || System.currentTimeMillis() - it.lastModified() > maxAgeDays * 86_400_000L }

    /** Downloads a rules file (Adblock Plus list or JSON) from [url]; returns the number of rules loaded. */
    suspend fun update(context: Context, url: String): Int = withContext(Dispatchers.IO) {
        val text = URL(url).openConnection().apply { connectTimeout = 10_000; readTimeout = 30_000 }.getInputStream().bufferedReader().use { it.readText() }
        val parsed = AdRules.parse(text)
        check(parsed.size > 0) { "No usable rules found" }
        file(context).writeText(text)
        apply(parsed)
        flushStats(context)
        parsed.size
    }

    private fun apply(extra: AdRules) {
        val merged = AdRules(
            (defaults.hosts + extra.hosts).distinct(), (defaults.paths + extra.paths).distinct(),
            (defaults.selectors + extra.selectors).distinct(), extra.domains,
        )
        rules = merged
        script = buildScript(merged)
    }

    private fun matchesDomain(host: String, domains: Set<String>): Boolean {
        if (domains.isEmpty()) return false
        var h = host
        while (true) {
            if (h in domains) return true
            val dot = h.indexOf('.')
            if (dot < 0 || h.indexOf('.', dot + 1) < 0) return false
            h = h.substring(dot + 1)
        }
    }

    private val empty get() = WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))

    fun intercept(request: WebResourceRequest): WebResourceResponse? {
        val url = request.url
        if (!shouldBlock(url.host.orEmpty(), url.encodedPath.orEmpty(), url.encodedQuery)) return null
        networkBlocked.incrementAndGet()
        return empty
    }

    /** Pure network rule check (no Android types) so it can be unit-tested against saved request lists. */
    fun shouldBlock(host: String, encodedPath: String, encodedQuery: String?, r: AdRules = rules): Boolean {
        if (r.hosts.any { host.contains(it) } || matchesDomain(host, r.domains)) return true
        val pathAndQuery = encodedPath + (encodedQuery?.let { "?$it" } ?: "")
        if (host.endsWith("youtube.com") && r.paths.any { pathAndQuery.contains(it) }) return true
        if ((host == "google.com" || host == "www.google.com") && encodedPath.startsWith("/pagead/")) return true
        if (host.endsWith("googlevideo.com")) {
            val query = encodedQuery.orEmpty()
            val adTier = query.contains("ctier=SA") || query.contains("ctier=SR")
            val adInit = encodedPath == "/initplayback" && query.contains("adformat=")
            if (adTier || adInit) return true
        }
        return false
    }

    /** Built-in rules only; exposed for tests. */
    val builtInRules get() = defaults

    private val networkBlocked = java.util.concurrent.atomic.AtomicLong()
    private val pageBlocked = java.util.concurrent.atomic.AtomicLong()
    private var savedTotal = 0L
    private var prefs: android.content.SharedPreferences? = null

    data class Stats(val blockedTotal: Long = 0, val rulesCount: Int = 0, val updatedAt: Long = 0, val builtInCount: Int = 0)

    private val _stats = kotlinx.coroutines.flow.MutableStateFlow(Stats(builtInCount = defaults.size, rulesCount = defaults.size))
    /** Total blocked requests/ads (persisted), active rule count and when the downloaded rules were last refreshed (0 = never). */
    val stats: kotlinx.coroutines.flow.StateFlow<Stats> = _stats

    /** Adds ads removed inside the page (reported by the in-page engine) to the total. */
    fun addPageBlocked(n: Long) { if (n > 0) pageBlocked.addAndGet(n) }

    /** Folds pending counters into the persisted total and publishes fresh [stats]. */
    fun flushStats(context: Context) {
        val p = prefs ?: context.getSharedPreferences("adblock", Context.MODE_PRIVATE).also { prefs = it; savedTotal = it.getLong("blocked_total", 0) }
        val delta = networkBlocked.getAndSet(0) + pageBlocked.getAndSet(0)
        if (delta > 0) { savedTotal += delta; p.edit().putLong("blocked_total", savedTotal).apply() }
        publish(context)
    }

    private fun publish(context: Context) {
        val f = file(context)
        _stats.value = Stats(savedTotal, rules.size, if (f.exists()) f.lastModified() else 0, defaults.size)
    }

    /** Fit the whole 9:16 frame to the screen width on a black background, like the YouTube app (no cropping). */
    private const val SHORTS_FIT_CSS =
        "shorts-video,shorts-video .html5-video-container,ytd-shorts,#shorts-container{background:#000 !important}" +
        "shorts-video .html5-video-container{width:100% !important;height:100% !important}" +
        "shorts-video video.html5-main-video{width:100% !important;height:100% !important;left:0 !important;top:0 !important;object-fit:contain !important;background:#000 !important}"

    /** Core script plus a (re)injectable style element hiding every known ad container. */
    private fun buildScript(r: AdRules): String {
        val css = JSONObject.quote(r.selectors.joinToString("\n") { "$it{display:none !important}" } + "\n" + SHORTS_FIT_CSS)
        return coreScript + """
(function () {
  var s = document.getElementById('bt-ad-css');
  if (!s) { s = document.createElement('style'); s.id = 'bt-ad-css'; (document.head || document.documentElement).appendChild(s); }
  s.textContent = $css;
})();
"""
    }
}
