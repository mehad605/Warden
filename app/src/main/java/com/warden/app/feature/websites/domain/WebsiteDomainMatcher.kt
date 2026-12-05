package com.warden.app.feature.websites.domain

import com.warden.app.data.models.WebsiteBlockerConfig
import java.util.regex.Pattern

/**
 * Result of matching a blocked website domain inside visible UI text or a URL bar.
 *
 * @property matchedDomain The normalized rule domain that triggered the block (e.g. `example.com`).
 * @property rawToken The URL or host token extracted from the text.
 */
data class DomainMatch(
    val matchedDomain: String,
    val rawToken: String,
)

/**
 * Pure Kotlin website domain matcher kept separate from the word/phrase matcher.
 *
 * Performs zero-copy O(labels) suffix lookup against the shared pre-normalized built-in set
 * plus all custom user domains across all website profiles. When created via [fromConfig],
 * website blocking is permanently enabled and cannot be disabled or bypassed.
 */
class WebsiteDomainMatcher private constructor(
    private val isEnabled: Boolean,
    private val builtinEnabled: Boolean,
    private val builtinDomains: Set<String>,
    private val customBlockedDomains: Set<String>,
    private val whitelistedDomains: Set<String>,
) {
    /** Direct constructor for table-driven domain boundary unit tests. */
    constructor(
        isEnabled: Boolean,
        blockedDomains: Set<String>,
        whitelistedDomains: Set<String>,
    ) : this(
        isEnabled = isEnabled,
        builtinEnabled = false,
        builtinDomains = emptySet(),
        customBlockedDomains = blockedDomains.mapNotNull(DomainNormalizer::normalizeHostOrNull).toHashSet(),
        whitelistedDomains = whitelistedDomains.mapNotNull(DomainNormalizer::normalizeHostOrNull).toHashSet(),
    )

    /** Returns `true` when at least one built-in or custom domain rule is active. */
    val hasActiveRules: Boolean
        get() = isEnabled && (customBlockedDomains.isNotEmpty() || (builtinEnabled && builtinDomains.isNotEmpty()))

    /**
     * Checks whether a single URL or hostname [rawHostOrUrl] is blocked.
     *
     * @return The matched blocked domain rule, or `null` if not blocked.
     */
    fun matchHost(rawHostOrUrl: String): String? {
        if (!hasActiveRules) return null
        val host = DomainNormalizer.normalizeHostOrNull(rawHostOrUrl) ?: return null
        if (findMatchingSuffix(host, whitelistedDomains) != null) return null
        return findMatchingBlockedSuffix(host)
    }

    /**
     * Scans visible [text] (such as a browser address bar or link) for a blocked domain.
     *
     * Uses an O(1) dot check fast-path so ordinary prose without dots incurs zero regex overhead.
     */
    fun findMatchInText(text: String): DomainMatch? {
        if (!hasActiveRules || !text.contains('.')) return null
        val matcher = URL_TOKEN_PATTERN.matcher(text)
        while (matcher.find()) {
            val token = matcher.group().trimEnd('.', ',', ';', ')', ']', '>', '"', '\'')
            val blockedRule = matchHost(token)
            if (blockedRule != null) {
                return DomainMatch(matchedDomain = blockedRule, rawToken = token)
            }
        }
        return null
    }

    private fun findMatchingBlockedSuffix(host: String): String? {
        var candidate = host
        while (true) {
            if (candidate in customBlockedDomains) return candidate
            if (builtinEnabled && candidate in builtinDomains) return candidate
            val dotIdx = candidate.indexOf('.')
            if (dotIdx < 0 || dotIdx == candidate.lastIndex) return null
            candidate = candidate.substring(dotIdx + 1)
            if (!candidate.contains('.')) return null
        }
    }

    private fun findMatchingSuffix(
        host: String,
        domainSet: Set<String>,
    ): String? {
        if (domainSet.isEmpty()) return null
        var candidate = host
        while (true) {
            if (candidate in domainSet) return candidate
            val dotIdx = candidate.indexOf('.')
            if (dotIdx < 0 || dotIdx == candidate.lastIndex) return null
            candidate = candidate.substring(dotIdx + 1)
            if (!candidate.contains('.')) return null
        }
    }

    companion object {
        // Omit Pattern.UNICODE_CHARACTER_CLASS: Android ART ICU enables Unicode classes by default
        // and throws IllegalArgumentException("Unsupported flags: 256") when flag 256 is passed.
        private val URL_TOKEN_PATTERN: Pattern =
            Pattern.compile(
                """(?:[a-zA-Z][a-zA-Z0-9+.-]*://)?(?:[\p{L}\p{N}-]+\.)+[\p{L}]{2,63}\.?(?::\d{1,5})?(?:[/?#][^\s]*)?""",
            )

        /**
         * Builds a permanently-enabled [WebsiteDomainMatcher] enforcing all [builtinDomains]
         * (zero-copy shared [Set]) plus every custom domain across all profiles in [config].
         */
        fun fromConfig(
            config: WebsiteBlockerConfig,
            builtinDomains: Collection<String>,
        ): WebsiteDomainMatcher {
            val sharedBuiltins =
                when {
                    builtinDomains.isEmpty() -> emptySet()
                    builtinDomains is Set<String> -> builtinDomains
                    else -> builtinDomains.toHashSet()
                }
            val customBlocked = HashSet<String>()
            config.effectiveProfiles().forEach { profile ->
                profile.domains.mapNotNullTo(customBlocked, DomainNormalizer::normalizeHostOrNull)
            }
            config.userBlockedDomains.mapNotNullTo(customBlocked, DomainNormalizer::normalizeHostOrNull)
            return WebsiteDomainMatcher(
                isEnabled = true,
                builtinEnabled = sharedBuiltins.isNotEmpty(),
                builtinDomains = sharedBuiltins,
                customBlockedDomains = customBlocked,
                whitelistedDomains = emptySet(),
            )
        }
    }
}
