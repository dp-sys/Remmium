package com.remmium

import android.app.AlertDialog
import android.content.*
import android.net.Uri
import android.view.inputmethod.InputMethodManager
import android.widget.Toast

fun MainActivity.navigate(value: String) {
    val input = value.trim()
    if (input.isEmpty()) return
    val target = when {
        Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:").containsMatchIn(input) -> input
        !input.contains(' ') && (input.contains('.') || input.startsWith("localhost")) -> "http://$input"
        else -> store.text("search", "https://www.google.com/search?q=%s").replace("%s", Uri.encode(input)).also { url ->
            if (!current.privateTab) library.add("search", input.take(1000), url)
        }
    }
    (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(binding.address.windowToken, 0)
    binding.address.clearFocus()
    binding.startSearch.clearFocus()
    binding.startSearch.setText("", false)
    current.go(target)
}

fun MainActivity.notice(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
fun MainActivity.external(url: String) {
    if (!store.flag("external")) { notice("Opening other apps is disabled"); return }
    runCatching {
        val intent = if (url.startsWith("intent:")) Intent.parseUri(url, Intent.URI_INTENT_SCHEME) else Intent(Intent.ACTION_VIEW, Uri.parse(url))
        intent.component = null
        intent.selector = null
        intent.flags = 0
        intent.clipData = null
        intent.action = Intent.ACTION_VIEW
        intent.addCategory(Intent.CATEGORY_BROWSABLE)
        startActivity(intent)
    }.onFailure { notice("No app can open this link") }
}

fun MainActivity.offerHttp(tab: BrowserTab, url: String) {
    if (tab !== current) return
    BrowserAlert(this).setTitle("HTTPS unavailable").setMessage("Open the unencrypted HTTP page?")
        .setNegativeButton("Cancel", null).setPositiveButton("Open HTTP") { _, _ -> tab.go(url, false) }.show()
}
