package com.remmium

import android.net.Uri

/** Trust the origin supplied by WebView, including documents that inherit it. */
object FrameSource {
    fun origin(value: String): String? = Uri.parse(value).let {
        if (value.length > 8192 || it.scheme !in listOf("https", "http") || it.host.isNullOrBlank() || it.userInfo != null) null
        else "${it.scheme}://${it.host}:${if (it.port >= 0) it.port else if (it.scheme == "https") 443 else 80}"
    }
    fun page(reported: String, actual: Uri): String? {
        val source = actual.toString()
        val actualOrigin = origin(source) ?: return null
        return when {
            origin(reported) == actualOrigin -> reported
            reported.substringBefore('#') in listOf("about:blank", "about:srcdoc") -> source
            reported.startsWith("blob:") && origin(reported.removePrefix("blob:")) == actualOrigin -> source
            else -> null
        }
    }
}
