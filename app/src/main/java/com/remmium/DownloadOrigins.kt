package com.remmium

import android.net.Uri
import android.os.SystemClock

data class DownloadOrigin(val url: String, val page: String)

/** Keeps the source of redirects observed in this tab, separately from its current URL. */
class DownloadOrigins {
    private data class Pending(val origin: DownloadOrigin, val time: Long, val confirmed: Boolean)
    private val aliases = LinkedHashMap<String, DownloadOrigin>()
    private var pending: Pending? = null
    private var initialReferrer = ""
    @Volatile var page = "about:blank"
        private set

    private fun valid(url: String): Boolean = url.length in 1..8192 && Uri.parse(url).let { it.scheme in listOf("http", "https") && !it.host.isNullOrBlank() && it.userInfo == null }
    private fun remember(target: String, source: DownloadOrigin) {
        if (!valid(target) || !valid(source.url)) return
        aliases[target] = source
        if (aliases.size > 200) aliases.remove(aliases.keys.first())
    }

    @Synchronized fun begin(target: String, referringPage: String = page, allowAlias: Boolean = false) {
        if (!valid(target)) { pending = null; return }
        if (allowAlias) pending?.takeIf { SystemClock.elapsedRealtime() - it.time < 10_000 && sameFile(target, it.origin.url) }?.let {
            remember(target, it.origin); pending = it.copy(confirmed = true); return
        }
        val hint = pending?.takeIf { it.origin.url == target && SystemClock.elapsedRealtime() - it.time < 10_000 }?.origin?.page.orEmpty()
        val source = DownloadOrigin(target, listOf(hint, referringPage, initialReferrer).firstOrNull { valid(it) && it != target }.orEmpty())
        initialReferrer = ""
        pending = Pending(source, SystemClock.elapsedRealtime(), true)
        remember(target, source)
    }
    @Synchronized fun hint(target: String, referringPage: String) {
        if (!valid(target) || !valid(referringPage)) return
        val source = DownloadOrigin(target, referringPage)
        val confirmed = pending?.let { it.confirmed && it.origin.url == target } == true
        pending = Pending(source, SystemClock.elapsedRealtime(), confirmed)
        remember(target, source)
    }
    @Synchronized fun referrerHint(value: String) { if (valid(value)) initialReferrer = value }
    private fun sameFile(first: String, second: String) = sameSite(AdBlocker.host(first), AdBlocker.host(second)) && Uri.parse(first).lastPathSegment?.let { it.isNotBlank() && it == Uri.parse(second).lastPathSegment } == true

    @Synchronized fun redirect(target: String) {
        pending?.takeIf { SystemClock.elapsedRealtime() - it.time < 120_000 && (it.confirmed || target == it.origin.url || sameFile(target, it.origin.url)) }?.let { remember(target, it.origin) }
    }

    @Synchronized fun started(target: String) {
        if (!valid(target)) return
        val candidate = pending?.takeIf { SystemClock.elapsedRealtime() - it.time < 120_000 }
        if (candidate != null && (candidate.confirmed || target == candidate.origin.url || sameFile(target, candidate.origin.url))) {
            remember(target, candidate.origin)
            pending = candidate.copy(confirmed = true)
        }
        else if (target !in aliases) begin(target)
    }

    @Synchronized fun finished(target: String) {
        if (valid(target)) {
            redirect(target)
            page = target
        } else page = "about:blank"
        pending = null
    }

    @Synchronized fun resource(final: String, original: String, referringPage: String) {
        if (valid(original) && valid(final)) remember(final, DownloadOrigin(original, referringPage.takeIf(::valid).orEmpty()))
    }

    @Synchronized fun source(target: String, fallbackPage: String): DownloadOrigin {
        aliases[target]?.let { return it.copy(page = it.page.ifBlank { fallbackPage.takeIf { valid(it) && it != target }.orEmpty() }) }
        val recent = pending?.takeIf { SystemClock.elapsedRealtime() - it.time < 120_000 }?.origin
        if (recent != null && sameFile(target, recent.url)) return recent
        return DownloadOrigin(target, fallbackPage.takeIf { valid(it) && it != target }.orEmpty())
    }
    companion object {
        fun temporary(url: String): Boolean {
            val path = Uri.parse(url).pathSegments
            return path.indices.any { i -> i > 0 && path[i - 1] == "storage" && path[i].length >= 8 && '.' !in path[i] }
        }
    }
}
