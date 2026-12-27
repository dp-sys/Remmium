package com.remmium

import okhttp3.CacheControl
import okhttp3.Call
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONArray
import java.util.concurrent.TimeUnit

internal object GoogleSuggestions {
    const val NORMAL_KEY = "googleSuggestionsNormal"
    const val INCOGNITO_KEY = "googleSuggestionsIncognito"

    fun enabled(store: BrowserStore, incognito: Boolean) =
        store.flag(if (incognito) INCOGNITO_KEY else NORMAL_KEY, !incognito)

    private val client by lazy {
        OkHttpClient.Builder()
            .callTimeout(4, TimeUnit.SECONDS)
            .cookieJar(CookieJar.NO_COOKIES)
            .followRedirects(false)
            .cache(null)
            .build()
    }

    fun call(query: String): Call {
        val url = HttpUrl.Builder().scheme("https").host("suggestqueries.google.com")
            .addPathSegment("complete").addPathSegment("search")
            .addQueryParameter("client", "firefox")
            .addQueryParameter("q", query).build()
        return client.newCall(Request.Builder().url(url)
            .cacheControl(CacheControl.Builder().noCache().noStore().build())
            .build())
    }

    fun read(response: Response): List<String> {
        if (!response.isSuccessful) return emptyList()
        val source = response.body.source()
        if (source.request(32_769)) return emptyList()
        val suggestions = JSONArray(source.readUtf8()).optJSONArray(1) ?: return emptyList()
        return (0 until minOf(suggestions.length(), 10)).mapNotNull { index ->
            (suggestions.opt(index) as? String)?.trim()?.takeIf {
                it.length in 1..200 && it.none(Char::isISOControl)
            }
        }
    }
}
