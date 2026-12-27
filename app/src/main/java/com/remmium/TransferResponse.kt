package com.remmium

import okhttp3.Response
import java.io.IOException

open class HttpTransferFailure(val code: Int, reason: String) : IOException("HTTP $code${if (reason.isBlank()) "" else " $reason"}")
class ExpiredLink(code: Int, reason: String) : HttpTransferFailure(code, reason)
class RegionRestricted(code: Int, reason: String) : HttpTransferFailure(code, "$reason (server reports region restriction)")
class InvalidMediaResponse(message: String) : IOException(message)

object TransferResponse {
    private val expiryCodes = setOf("ExpiredToken", "RequestExpired", "SignatureExpired", "ExpiredAuthenticationToken")
    private val reasons = mapOf(400 to "Bad Request", 401 to "Unauthorized", 403 to "Forbidden", 404 to "Not Found", 405 to "Method Not Allowed", 408 to "Request Timeout", 410 to "Gone", 416 to "Range Not Satisfiable", 429 to "Too Many Requests", 451 to "Unavailable For Legal Reasons", 500 to "Internal Server Error", 502 to "Bad Gateway", 503 to "Service Unavailable", 504 to "Gateway Timeout")
    fun reason(code: Int) = reasons[code].orEmpty()

    fun verify(response: Response, detectExpiry: Boolean = true) {
        if (response.isSuccessful) return
        val reason = reasons[response.code] ?: response.message.takeIf { it.matches(Regex("[A-Za-z0-9 ._-]{1,80}")) }.orEmpty()
        if (response.code in listOf(403, 451) && regionRestriction(runCatching { response.peekBody(4096).string() }.getOrDefault(""))) throw RegionRestricted(response.code, reason)
        if (detectExpiry && response.code in listOf(400, 401, 403, 410) && explicitExpiry(response)) throw ExpiredLink(response.code, reason)
        throw HttpTransferFailure(response.code, reason)
    }

    private fun regionRestriction(prefix: String) = Regex("geo[-_ ]?block(?:ed|ing)?|geographic(?:al)? restriction|countryblocked|regionblocked|not (?:available|allowed) in (?:your|this) (?:country|region)", RegexOption.IGNORE_CASE).containsMatchIn(prefix)

    private fun explicitExpiry(response: Response): Boolean {
        val signed = response.request.url.queryParameterNames.any { it.lowercase() in setOf("x-amz-signature", "x-goog-signature", "signature", "sig", "token", "expires", "access_token") }
        val codes = if (signed) expiryCodes else setOf("RequestExpired", "SignatureExpired")
        if (response.header("x-amz-error-code") in codes) return true
        val prefix = runCatching { response.peekBody(4096).string() }.getOrDefault("")
        return codes.any { code ->
            Regex("<Code>\\s*$code\\s*</Code>|\"(?:code|error)\"\\s*:\\s*\"$code\"", RegexOption.IGNORE_CASE).containsMatchIn(prefix)
        } || Regex("(?:signed (?:url|link)|download (?:url|link)) (?:has )?expired", RegexOption.IGNORE_CASE).containsMatchIn(prefix)
    }

    fun html(mime: String) = mime.substringBefore(';').trim().lowercase() in setOf("text/html", "application/xhtml+xml")
    fun htmlPrefix(bytes: ByteArray): Boolean {
        val text = bytes.toString(Charsets.UTF_8).trimStart('\uFEFF', ' ', '\t', '\r', '\n').lowercase()
        return text.startsWith("<!doctype html") || Regex("^<(?:html|head|body|title|meta|script|div|p|h[1-6]|style|iframe|form|link|center|table)(?:\\s|>|/)").containsMatchIn(text) ||
            (text.startsWith("<!--") || text.startsWith("<?xml")) && ("<html" in text || "<!doctype html" in text)
    }

    fun validateMedia(response: Response, fromBeginning: Boolean) {
        if (html(response.header("Content-Type").orEmpty()) || fromBeginning && htmlPrefix(response.peekBody(2048).bytes()))
            throw InvalidMediaResponse("HTTP ${response.code}: server returned an HTML page instead of media.")
    }
}
