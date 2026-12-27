package com.remmium

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.regex.Pattern

data class DomainConstraint(val include: Set<String> = emptySet(), val exclude: Set<String> = emptySet()) {
    fun applies(host: String): Boolean = exclude.none { domainMatches(host, it) } && (include.isEmpty() || include.any { domainMatches(host, it) })
    companion object {
        fun parse(value: String, delimiter: String): DomainConstraint {
            val split = value.split(delimiter).filter { it.isNotBlank() }
            return DomainConstraint(split.filterNot { it.startsWith('~') }.map { it.lowercase() }.toSet(),
                split.filter { it.startsWith('~') }.map { it.drop(1).lowercase() }.toSet())
        }
    }
}
fun domainMatches(host: String, suffix: String) = host == suffix || host.endsWith(".$suffix")

fun sameSite(first: String, second: String): Boolean {
    if (first.isBlank() || second.isBlank()) return false
    if (domainMatches(first, second) || domainMatches(second, first)) return true
    val a = runCatching { "https://$first".toHttpUrlOrNull()?.topPrivateDomain() }.getOrNull()
    val b = runCatching { "https://$second".toHttpUrlOrNull()?.topPrivateDomain() }.getOrNull()
    return a != null && a == b
}

data class AdRequest(val url: String, val host: String, val site: String, val type: String, val thirdParty: Boolean, val page: String = "")

data class NetworkRule(val exception: Boolean, val expression: String, val caseSensitive: Boolean,
    val domainKey: String, val token: String, val domains: DomainConstraint, val includeTypes: Set<String>, val excludeTypes: Set<String>, val thirdParty: Int) {
    private val pattern by lazy {
        runCatching { Pattern.compile(expression, if (caseSensitive) 0 else Pattern.CASE_INSENSITIVE) }.getOrNull()
    }
    fun matches(request: AdRequest): Boolean {
        if (!domains.applies(request.site) || request.type in excludeTypes) return false
        if (thirdParty != -1 && request.thirdParty != (thirdParty == 1)) return false
        if (includeTypes.isNotEmpty() && request.type !in includeTypes) return false
        if (!exception && request.type == "document" && "document" !in includeTypes) return false
        return pattern?.matcher(request.url)?.find() == true
    }
}
data class CosmeticRule(val selector: String, val domains: DomainConstraint, val exception: Boolean)
data class CompiledRules(val network: List<NetworkRule>, val cosmetic: List<CosmeticRule>)

object AdRuleParser {
    private val types = setOf("script", "image", "stylesheet", "font", "media", "xmlhttprequest", "subdocument", "document", "object", "other", "ping", "websocket")
    fun parse(lines: Sequence<String>): CompiledRules {
        val network = mutableListOf<NetworkRule>()
        val cosmetic = mutableListOf<CosmeticRule>()
        lines.forEach { raw ->
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith('!') || line.startsWith('[') || line.length > 2000) return@forEach
            val separator = if ("#@#" in line) "#@#" else if ("##" in line) "##" else ""
            if (separator.isNotEmpty()) {
                val selector = line.substringAfter(separator).trim()
                if (selector.isNotBlank() && selector.length <= 500 && '{' !in selector && '}' !in selector &&
                    !selector.contains(Regex(":(?:has-text|xpath|contains|matches-css|style|upward)\\b")) && !selector.startsWith("+js(")) {
                    cosmetic += CosmeticRule(selector, DomainConstraint.parse(line.substringBefore(separator), ","), separator == "#@#")
                }
                return@forEach
            }
            if (line.contains("#?#") || line.contains("#$#") || line.contains("#%#")) return@forEach
            runCatching { network(line) }.getOrNull()?.let { network += it }
        }
        return CompiledRules(network, cosmetic)
    }

    private fun network(line: String): NetworkRule? {
        val exception = line.startsWith("@@")
        val raw = if (exception) line.drop(2) else line
        val filter = raw.substringBefore('$')
        if (filter.isBlank() || filter.startsWith('/') && filter.endsWith('/') || filter.count { it == '*' } > 8) return null
        val options = raw.substringAfter('$', "").split(',').filter { it.isNotBlank() }
        var domains = DomainConstraint()
        var thirdParty = -1
        var case = false
        val include = mutableSetOf<String>()
        val exclude = mutableSetOf<String>()
        for (option in options) {
            when {
                option == "third-party" || option == "3p" -> thirdParty = 1
                option == "~third-party" || option == "first-party" || option == "1p" -> thirdParty = 0
                option == "match-case" -> case = true
                option.startsWith("domain=") -> domains = DomainConstraint.parse(option.substringAfter('='), "|")
                option == "xhr" -> include += "xmlhttprequest"
                option == "~xhr" -> exclude += "xmlhttprequest"
                option in types -> include += option
                option.startsWith('~') && option.drop(1) in types -> exclude += option.drop(1)
                else -> return null
            }
        }
        val domainAnchor = filter.startsWith("||")
        val startAnchor = !domainAnchor && filter.startsWith('|')
        val endAnchor = filter.endsWith('|')
        val body = filter.drop(if (domainAnchor) 2 else if (startAnchor) 1 else 0).let { if (endAnchor) it.dropLast(1) else it }
        if (body.isBlank()) return null
        val domain = if (domainAnchor) Regex("^([a-zA-Z0-9.-]+)(?:[\\^/:]|$)").find(body)?.groupValues?.get(1)?.lowercase().orEmpty() else ""
        val token = if (domain.isBlank()) Regex("[A-Za-z0-9_%.-]{4,}").findAll(body).maxByOrNull { it.value.length }?.value?.take(4)?.lowercase().orEmpty() else ""
        val expression = buildString {
            if (domainAnchor) append("^[A-Za-z][A-Za-z0-9+.-]*://(?:[^/?#@]*\\.)?")
            else if (startAnchor) append('^')
            body.forEach {
                when (it) {
                    '*' -> append(".*")
                    '^' -> append("(?:[^A-Za-z0-9_.%\\-]|$)")
                    else -> append(Pattern.quote(it.toString()))
                }
            }
            if (endAnchor) append('$')
        }
        return NetworkRule(exception, expression, case, domain, token, domains, include, exclude, thirdParty)
    }
}

class RuleIndex(compiled: List<CompiledRules>) {
    private val domains = HashMap<String, MutableList<NetworkRule>>()
    private val tokens = HashMap<String, MutableList<NetworkRule>>()
    private val generic = ArrayList<NetworkRule>()
    private val cosmetic = compiled.flatMap { it.cosmetic }
    private val documentExceptions = compiled.flatMap { it.network }.filter { it.exception && "document" in it.includeTypes }

    init {
        compiled.flatMap { it.network }.forEach { rule ->
            when {
                rule.domainKey.isNotEmpty() -> domains.getOrPut(rule.domainKey) { mutableListOf() }.add(rule)
                rule.token.isNotEmpty() -> tokens.getOrPut(rule.token) { mutableListOf() }.add(rule)
                else -> generic.add(rule)
            }
        }
    }
    fun blocked(request: AdRequest): Boolean {
        if (request.page.isNotBlank() && request.type != "document" && documentExceptions.any { it.matches(AdRequest(request.page, request.site, request.site, "document", false)) }) return false
        var blocked = false
        val candidates = LinkedHashSet<NetworkRule>()
        var host = request.host
        while (host.isNotBlank()) {
            domains[host]?.let { candidates.addAll(it) }
            host = host.substringAfter('.', "")
        }
        val url = request.url.lowercase()
        for (index in 0..url.length - 4) tokens[url.substring(index, index + 4)]?.let { candidates.addAll(it) }
        candidates.addAll(generic)
        for (rule in candidates) if (rule.matches(request)) {
            if (rule.exception) return false
            blocked = true
        }
        return blocked
    }
    fun selectors(host: String): List<String> {
        val matching = cosmetic.filter { it.domains.applies(host) }
        val exceptions = matching.filter { it.exception }.map { it.selector }.toHashSet()
        return matching.filterNot { it.exception || it.selector in exceptions }.map { it.selector }.distinct()
    }
}
