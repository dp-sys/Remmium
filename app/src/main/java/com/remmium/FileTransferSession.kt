package com.remmium

import android.util.Log
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request

/** A download's cookies are isolated from unrelated transfers and matched to each redirect URL. */
class DownloadCookies(original: HttpUrl, captured: String, private val shared: DownloadCookies? = null) : CookieJar {
    private val values = mutableListOf<Cookie>()
    init {
        captured.split(';').forEach { pair ->
            if ('=' in pair) Cookie.parse(original, pair.trim() + "; Path=/" + if (original.isHttps) "; Secure" else "")?.let { values.add(it) }
        }
    }
    @Synchronized override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        cookies.forEach { cookie ->
            values.removeAll { it.name == cookie.name && it.domain == cookie.domain && it.path == cookie.path }
            if (cookie.expiresAt > System.currentTimeMillis()) values.add(cookie)
        }
        // Share only actual response cookies, whose original domain/path attributes are known.
        shared?.saveFromResponse(url, cookies)
    }
    @Synchronized override fun loadForRequest(url: HttpUrl): List<Cookie> {
        values.removeAll { it.expiresAt <= System.currentTimeMillis() }
        val inherited = shared?.loadForRequest(url).orEmpty()
        return values.filter { cookie -> cookie.matches(url) && inherited.none { it.name == cookie.name } } + inherited
    }
}

data class TransferTrace(val id: Long, val phase: String) {
    fun response(status: Int, url: HttpUrl, location: String?) {
        val next = location?.let { url.resolve(it) }?.let { " -> ${safe(it)}" }.orEmpty()
        Log.i("RemmiumTransfer", "$id $phase HTTP $status ${safe(url)}$next")
    }
    fun webStart(url: HttpUrl) = Log.i("RemmiumTransfer", "$id WebView GET ${safe(url)}")
    companion object {
        fun safe(url: HttpUrl): String {
            val path = url.encodedPathSegments.mapIndexed { index, item ->
                val storageToken = index > 0 && url.encodedPathSegments[index - 1] == "storage" && item.length >= 8 && '.' !in item
                if (storageToken || item.matches(Regex("[A-Za-z0-9_-]{16,}"))) "<redacted>" else item
            }.joinToString("/")
            val defaultPort = if (url.isHttps) 443 else 80
            return "${url.scheme}://${url.host}${if (url.port == defaultPort) "" else ":${url.port}"}/$path${if (url.query != null) "?<redacted>" else ""}"
        }
    }
}

class FileTransferSession(spec: TransferSpec, private val id: Long, sharedCookies: DownloadCookies? = null) {
    val original = spec.resource.originalUrl.toHttpUrl()
    private val headers = spec.resource.headers.toMutableMap().apply {
        val page = spec.page.toHttpUrlOrNull()?.takeIf { it != original && it.username.isEmpty() && it.password.isEmpty() }
        if (page != null && keys.none { it.equals("referer", true) } && !(page.isHttps && !original.isHttps)) {
            val sameOrigin = page.scheme == original.scheme && page.host == original.host && page.port == original.port
            val referrer = if (sameOrigin) page.newBuilder().fragment(null).build() else page.newBuilder().encodedPath("/").query(null).fragment(null).build()
            put("referer", referrer.toString())
        }
    }
    private val capturedCookies = headers.entries.firstOrNull { it.key.equals("cookie", true) }?.value.orEmpty()
    val cookies = DownloadCookies(original, capturedCookies, sharedCookies)
    val client = MediaHttp.transferClient.newBuilder().cookieJar(cookies).build()
    fun request(phase: String): Request.Builder = MediaHttp.request(original.toString(), headers)
        .tag(DownloadCookies::class.java, cookies).tag(TransferTrace::class.java, TransferTrace(id, phase))
}
