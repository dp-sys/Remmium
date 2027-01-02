package com.remmium

import android.app.job.*
import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File

data class FilterList(val url: String, val enabled: Boolean = true, val updated: Long = 0L)

object AdBlocker {
    private lateinit var context: Context
    private lateinit var store: BrowserStore
    private lateinit var folder: File
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    @Volatile private var index = RuleIndex(emptyList())
    private const val PERIOD = 24 * 60 * 60 * 1000L
    private const val EASYLIST = "https://easylist.to/easylist/easylist.txt"
    private const val EASYPRIVACY = "https://easylist.to/easylist/easyprivacy.txt"
    private val additionalDefaults = listOf("https://filters.adtidy.org/extension/ublock/filters/2.txt", "https://filters.adtidy.org/extension/ublock/filters/11.txt", "https://ublockorigin.github.io/uAssets/filters/filters.min.txt")

    @Synchronized fun init(value: Context, updates: Boolean = true) {
        if (::context.isInitialized) return
        context = value.applicationContext
        store = BrowserStore(context)
        folder = File(context.filesDir, "filters").apply { mkdirs() }
        scope.launch { lock.withLock { if (updates && store.prefs.getInt("filterDefaultsVersion", 0) < 2) save(lists()); rebuild() }; if (updates) update(false, missingOnly = !autoUpdate()) }
        if (updates) scheduleUpdates()
    }

    fun autoUpdate() = store.flag("filterAutoUpdate", false)

    fun setAutoUpdate(enabled: Boolean) {
        store.put("filterAutoUpdate", enabled)
        scheduleUpdates()
        if (enabled) scope.launch { update(false) }
    }

    private fun scheduleUpdates() {
        val scheduler = context.getSystemService(JobScheduler::class.java)
        if (!autoUpdate()) { scheduler.cancel(813); return }
        val job = JobInfo.Builder(813, ComponentName(context, FilterUpdateJob::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPeriodic(PERIOD)
            .setExtras(android.os.PersistableBundle().apply { putString("profile", ProfileStorage.id(context)) }).build()
        if (scheduler.getPendingJob(813) == null) scheduler.schedule(job)
    }

    fun lists(): List<FilterList> = runCatching {
        val raw = store.text("filters")
        if (raw.isBlank()) return migrateDefaults(emptyList())
        val array = JSONArray(raw)
        val values = List(array.length()) { i -> array.getJSONObject(i).let { FilterList(it.getString("url"), it.optBoolean("enabled", true), it.optLong("updated")) } }
        if (store.prefs.getInt("filterDefaultsVersion", 0) < 2) migrateDefaults(values) else unique(values)
    }.getOrDefault(emptyList())
    @Synchronized fun save(values: List<FilterList>) {
        store.prefs.edit().putString("filters", JSONArray(unique(values).map { JSONObject().put("url", it.url).put("enabled", it.enabled).put("updated", it.updated) }).toString())
            .putInt("filterDefaultsVersion", 2).apply()
    }
    fun unique(values: List<FilterList>): List<FilterList> = values.mapNotNull { value -> runCatching { value.copy(url = normalize(value.url)) }.getOrNull() }
        .groupBy { it.url }.values.map { group -> group.first().copy(enabled = group.any { it.enabled }, updated = group.maxOf { it.updated }) }
    fun migrateDefaults(values: List<FilterList>): List<FilterList> {
        val kept = unique(values).filterNot { it.url == EASYPRIVACY }.map { if (it.url in additionalDefaults) it.copy(enabled = true) else it }.toMutableList()
        (listOf(EASYLIST) + additionalDefaults).filterNot { url -> kept.any { it.url == url } }.forEach { kept.add(FilterList(it)) }
        return kept
    }
    fun normalize(input: String): String {
        val url = input.trim()
        val uri = Uri.parse(url)
        require(uri.scheme in listOf("http", "https") && !uri.host.isNullOrBlank() && uri.userInfo == null)
        val path = uri.pathSegments
        if (uri.host == "github.com" && path.size >= 5 && path[2] == "blob")
            return "https://raw.githubusercontent.com/${path[0]}/${path[1]}/${path.drop(3).joinToString("/")}"
        return url
    }
    private fun cache(url: String) = File(folder, StreamSegments.hash(url) + ".rules")
    private fun rebuild() {
        index = RuleIndex(lists().filter { it.enabled }.mapNotNull { runCatching { RuleCache.read(cache(it.url)) }.getOrNull() })
    }

    fun change(values: List<FilterList>) {
        save(values)
        scope.launch { lock.withLock { rebuild() }; update(false, missingOnly = !autoUpdate()) }
    }
    fun requestUpdate(callback: (Int) -> Unit) {
        scope.launch { val count = update(true); withContext(Dispatchers.Main) { callback(count) } }
    }
    suspend fun update(force: Boolean, missingOnly: Boolean = false): Int = withContext(Dispatchers.IO) {
        lock.withLock {
            var succeeded = 0
            val targets = lists().filter { it.enabled && (force || !cache(it.url).exists() || !missingOnly && autoUpdate() && System.currentTimeMillis() - maxOf(it.updated, cache(it.url).lastModified()) >= PERIOD) }
            targets.forEach { filter ->
                val result = runCatching {
                    val response = MediaHttp.client.newCall(MediaHttp.request(filter.url, emptyMap()).build()).execute()
                    response.use {
                        check(it.isSuccessful)
                        val source = it.body!!.source()
                        check(!source.request(20_000_001)) { "Filter list too large" }
                        val rules = AdRuleParser.parse(source.readUtf8().lineSequence())
                        require(rules.network.isNotEmpty() || rules.cosmetic.isNotEmpty()) { "No supported filter rules" }
                        RuleCache.write(cache(filter.url), rules)
                    }
                }
                if (result.isSuccess) {
                    succeeded++
                    save(lists().map { if (it.url == filter.url) it.copy(updated = System.currentTimeMillis()) else it })
                }
            }
            if (succeeded > 0) rebuild()
            succeeded
        }
    }

    fun host(url: String) = Uri.parse(url).host.orEmpty().lowercase()
    fun blocked(request: WebResourceRequest, page: String, disabled: (String) -> Boolean = { store.flag("site:$it:adOff") }): Boolean {
        if (!store.flag("adblock", true)) return false
        val url = request.url.toString()
        val host = host(url)
        val referer = request.requestHeaders.entries.firstOrNull { it.key.equals("referer", true) }?.value.orEmpty()
        val site = host(page).ifBlank { host(referer) }.ifBlank { host }
        if (host.isBlank() || disabled(site)) return false
        val path = request.url.path.orEmpty().lowercase()
        val accept = request.requestHeaders.entries.firstOrNull { it.key.equals("accept", true) }?.value.orEmpty()
        val destination = request.requestHeaders.entries.firstOrNull { it.key.equals("sec-fetch-dest", true) }?.value.orEmpty()
        val type = when {
            request.isForMainFrame -> "document"
            destination == "iframe" || destination == "frame" -> "subdocument"
            destination == "script" || path.endsWith(".js") -> "script"
            destination == "style" || path.endsWith(".css") -> "stylesheet"
            destination == "image" || accept.startsWith("image/") || path.matches(Regex(".*\\.(png|jpg|jpeg|gif|webp|svg|ico)$")) -> "image"
            destination == "font" || path.matches(Regex(".*\\.(woff2?|ttf|otf)$")) -> "font"
            destination in listOf("video", "audio") || MediaHttp.classify(url) != null -> "media"
            destination == "empty" || accept.contains("json") -> "xmlhttprequest"
            destination == "object" -> "object"
            else -> "other"
        }
        return index.blocked(AdRequest(url, host, site, type, !sameSite(site, host), page.ifBlank { referer }))
    }
    fun empty() = WebResourceResponse("text/plain", "UTF-8", 204, "Blocked", emptyMap(), ByteArrayInputStream(ByteArray(0)))
    fun cosmetic(page: String, disabled: (String) -> Boolean = { store.flag("site:$it:adOff") }): List<String> {
        val host = host(page)
        if (host.isBlank() || !store.flag("adblock", true) || disabled(host)) return emptyList()
        return index.selectors(host)
    }
}

class FilterUpdateJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    override fun onStartJob(params: JobParameters): Boolean {
        if (params.extras.getString("profile", "main") != ProfileStorage.id(this)) return false
        AdBlocker.init(this)
        if (!AdBlocker.autoUpdate()) return false
        scope.launch { AdBlocker.update(false); jobFinished(params, false) }
        return true
    }
    override fun onStopJob(params: JobParameters): Boolean = true
    override fun onDestroy() { scope.cancel(); super.onDestroy() }
}
