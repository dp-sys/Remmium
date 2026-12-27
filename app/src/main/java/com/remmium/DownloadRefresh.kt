package com.remmium

import android.net.Uri

private fun TransferSpec.referrer() = page.takeUnless { it.isBlank() || it == resource.url || it == resource.originalUrl }
    ?: resource.headers.entries.firstOrNull { it.key.equals("referer", true) }?.value.orEmpty()
private fun TransferSpec.needsOriginal() = resource.originalUrl == resource.url && DownloadOrigins.temporary(resource.url)

private fun MainActivity.sourceTab(record: DownloadRecord): BrowserTab? {
    val page = record.spec.referrer()
    return tabs.filter { it.privateTab == record.spec.privateDownload }.mapNotNull { tab ->
        val rank = tab.downloadFrameRank(record.spec) + if (tab.url == page || tab.origins.page == page || tab.url == record.spec.topPage) 10 else 0
        if (rank > 0) tab to rank else null
    }.maxByOrNull { it.second }?.first
}

/** Retry from the retained original link, using the current source profile when available. */
fun MainActivity.retryOriginalFile(record: DownloadRecord, tab: BrowserTab? = sourceTab(record)) {
    val spec = record.spec
    if (tab?.liveWeb == null || tab.privateTab != spec.privateDownload) { Downloads.resume(record.id); return }
    val target = spec.resource.originalUrl
    val headers = tab.originalDownloadHeaders(DownloadOrigin(target, spec.referrer()), spec.resource.headers, tab.web.settings.userAgentString).toMutableMap()
    headers["user-agent"] = tab.web.settings.userAgentString
    Downloads.enqueue(spec.copy(resource = spec.resource.copy(headers = headers), page = if (spec.privateDownload) "" else spec.referrer()), record.id)
}

fun MainActivity.refreshOriginalFile(record: DownloadRecord) {
    val spec = record.spec
    val page = spec.referrer()
    val existing = sourceTab(record)
    if (existing?.awaitingReload == true) {
        pendingFileRefresh = record.id to existing
        select(existing)
        notice("Refreshing original link from page")
        return
    }
    if (spec.needsOriginal()) {
        if (existing != null) { recoverOriginalFile(record, existing); return }
        if (page.isBlank() || page == spec.resource.originalUrl || page == spec.resource.url || spec.privateDownload || privateWindow || Uri.parse(page).scheme !in listOf("http", "https")) {
            notice("Original link was not saved. Open the source page and select the file again."); refreshDownload = record.id; return
        }
    }
    if (existing != null || spec.privateDownload || privateWindow || page.isBlank() || Uri.parse(page).scheme !in listOf("http", "https") || page == spec.resource.originalUrl || page == spec.resource.url) {
        retryOriginalFile(record, existing)
        notice("Retrying original link")
        return
    }
    // Reload the referring page for a new session, then issue the original GET with its cookies.
    val navigationPage = spec.topPage.takeIf { Uri.parse(it).scheme in listOf("http", "https") } ?: page
    val tab = newTab(privateTab = false, load = false)
    pendingFileRefresh = record.id to tab
    tab.go(navigationPage)
    notice("Refreshing original link from page")
}

private fun MainActivity.recoverOriginalFile(record: DownloadRecord, tab: BrowserTab) {
    val spec = record.spec
    val filename = Uri.parse(spec.resource.url).lastPathSegment.orEmpty()
    if (filename.isBlank()) { notice("Select the original link from the page"); refreshDownload = record.id; return }
    val quoted = org.json.JSONObject.quote(filename)
    tab.web.evaluateJavascript("(()=>{const filename=$quoted;return [...new Set([...document.querySelectorAll('a[href],source[src],video[src]')].map(e=>e.href||e.src).filter(u=>{try{return decodeURIComponent(new URL(u).pathname.split('/').pop())===filename}catch(_){return false}}))]})()") { result ->
        val matches = runCatching { org.json.JSONArray(result).let { array -> List(array.length()) { array.getString(it) } } }.getOrDefault(emptyList()).filter {
            Uri.parse(it).scheme in listOf("http", "https") && it != spec.resource.url && !DownloadOrigins.temporary(it) && sameSite(AdBlocker.host(it), AdBlocker.host(spec.resource.url))
        }.distinct()
        val original = matches.singleOrNull()
        if (original == null) { refreshDownload = record.id; notice("Select the original file link from the page"); return@evaluateJavascript }
        val page = spec.referrer().ifBlank { tab.url }
        val resource = spec.resource.forUrl(original).copy(url = spec.resource.url, originalUrl = original)
        retryOriginalFile(record.copy(spec = spec.copy(resource = resource, page = if (spec.privateDownload) "" else page)), tab)
    }
}

fun MainActivity.completeFileRefresh(tab: BrowserTab) {
    val pending = pendingFileRefresh ?: return
    if (pending.second !== tab) return
    pendingFileRefresh = null
    val record = Downloads.db.get(pending.first) ?: return
    if (record.state in listOf("failed", "expired", "paused", "canceled")) {
        if (record.spec.needsOriginal()) recoverOriginalFile(record, tab)
        else retryOriginalFile(record, tab)
    }
}

fun MainActivity.cancelFileRefresh(tab: BrowserTab) {
    if (pendingFileRefresh?.second === tab) pendingFileRefresh = null
}
