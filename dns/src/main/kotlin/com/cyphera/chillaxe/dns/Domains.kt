package com.cyphera.chillaxe.dns

/** Domain-name helpers. Case-insensitive, trailing dot ignored. */
object Domains {
    private val LABEL = Regex("^[a-z0-9_]([a-z0-9_-]{0,61}[a-z0-9_])?$")

    /** Lowercase, strip one trailing dot. Returns null for empty or obviously invalid names. */
    fun normalize(name: String): String? {
        var n = name.trim().lowercase()
        if (n.endsWith('.')) n = n.dropLast(1)
        if (n.isEmpty() || n.length > 253) return null
        return n
    }

    fun isValidHostname(name: String): Boolean {
        val n = normalize(name) ?: return false
        val labels = n.split('.')
        return labels.size >= 2 && labels.all { LABEL.matches(it) } && labels.last().any { it.isLetter() }
    }

    /**
     * Turns what the owner typed in "Add site" into a domain: drops the scheme, path,
     * port, credentials and a leading "www.". Returns null if what's left isn't a hostname.
     */
    fun fromUserInput(input: String): String? {
        var s = input.trim().lowercase()
        s = s.substringAfter("://")
        s = s.substringBefore('/').substringBefore('?').substringBefore('#')
        s = s.substringAfter('@')
        s = s.substringBefore(':')
        s = s.removePrefix("*.").removePrefix("www.")
        val n = normalize(s) ?: return null
        return if (isValidHostname(n)) n else null
    }

    /** `a.b.example.com` → [a.b.example.com, b.example.com, example.com, com]. */
    fun suffixes(name: String): Sequence<String> = generateSequence(name) { cur ->
        val i = cur.indexOf('.')
        if (i < 0) null else cur.substring(i + 1)
    }
}

enum class Verdict { ALLOW, BLOCK_SITE, BLOCK_DOH }

/**
 * Decides one query name. A name matches a rule if it equals the rule's domain or
 * is a subdomain of it. Always-allowed overrides beat every block.
 */
class DomainMatcher(
    userBanned: Set<String>,
    hardBanned: Set<String> = HardBanDomains.DOMAINS,
    allowed: Set<String> = AlwaysAllowedDomains.DOMAINS,
    doh: Set<String> = DohDomains.DOMAINS,
) {
    private val blockedSites: Set<String> = (hardBanned + userBanned).mapNotNullTo(HashSet()) { Domains.normalize(it) }
    private val allowed: Set<String> = allowed.mapNotNullTo(HashSet()) { Domains.normalize(it) }
    private val doh: Set<String> = doh.mapNotNullTo(HashSet()) { Domains.normalize(it) }

    fun decide(name: String): Verdict {
        val n = Domains.normalize(name) ?: return Verdict.ALLOW
        var site = false
        var dohHit = false
        for (s in Domains.suffixes(n)) {
            if (s in allowed) return Verdict.ALLOW
            if (s in blockedSites) site = true
            if (s in doh) dohHit = true
        }
        return when {
            site -> Verdict.BLOCK_SITE
            dohHit -> Verdict.BLOCK_DOH
            else -> Verdict.ALLOW
        }
    }

    companion object {
        fun isHardBanned(domain: String): Boolean {
            val n = Domains.normalize(domain) ?: return false
            return Domains.suffixes(n).any { it in HardBanDomains.DOMAINS }
        }
    }
}
