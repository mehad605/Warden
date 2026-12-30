package com.warden.app.feature.blocker.domain

import com.warden.app.data.models.Settings
import com.warden.app.feature.websites.domain.WebsiteDomainMatcher

/**
 * Discriminated result of scanning visible text: either a permanently-blocked website domain
 * (which redirects immediately to the local block page) or a blocked keyword/phrase match.
 */
sealed class BlockHit {
    /** A permanently-blocked website [domain] detected in [rawToken]. */
    data class Website(
        val domain: String,
        val rawToken: String,
    ) : BlockHit()

    /** A blocked word or phrase [match] subject to the configured grace window. */
    data class Keyword(
        val match: KeywordMatch,
    ) : BlockHit()
}

/**
 * Thread-safe pure domain engine that holds the latest compiled [Settings] snapshot and
 * evaluates self-protection, always-on website domain blocking, and keyword/phrase matching.
 *
 * Uses differential recompilation so unrelated settings updates never recompile regexes or
 * rebuild the website matcher.
 */
class BlockingDecisionEngine(
    initialSettings: Settings = Settings(),
    initialBuiltinDomains: Collection<String> = emptyList(),
) {
    private data class CompiledState(
        val settings: Settings,
        val matcher: KeywordMatcher,
        val websiteMatcher: WebsiteDomainMatcher,
        val ignoredApps: Set<String>,
        val builtinDomains: Set<String>,
    )

    @Volatile
    private var state: CompiledState = compileInitial(initialSettings, toSharedSet(initialBuiltinDomains))

    /** Atomically updates active rules, recompiling only the matchers whose inputs changed. */
    fun updateSettings(settings: Settings) {
        val prev = state
        if (prev.settings == settings) return
        val prevBlocker = prev.settings.keywordBlockerConfig
        val nextBlocker = settings.keywordBlockerConfig
        val keywordsChanged =
            prevBlocker.effectiveBlockedEntries() != nextBlocker.effectiveBlockedEntries() ||
                prevBlocker.whitelistedKeywords != nextBlocker.whitelistedKeywords
        val websitesChanged = prev.settings.websiteBlockerConfig != settings.websiteBlockerConfig
        val ignoredChanged = prevBlocker.ignoredApps != nextBlocker.ignoredApps

        state =
            prev.copy(
                settings = settings,
                matcher =
                    if (keywordsChanged) {
                        KeywordMatcher(
                            blockedEntries = nextBlocker.effectiveBlockedEntries(),
                            whitelistedKeywords = nextBlocker.whitelistedKeywords,
                        )
                    } else {
                        prev.matcher
                    },
                websiteMatcher =
                    if (websitesChanged) {
                        WebsiteDomainMatcher.fromConfig(settings.websiteBlockerConfig, prev.builtinDomains)
                    } else {
                        prev.websiteMatcher
                    },
                ignoredApps = if (ignoredChanged) nextBlocker.ignoredApps.toHashSet() else prev.ignoredApps,
            )
    }

    /** Supplies the shipped built-in adult domain set (zero-copy when already a [Set]). */
    fun updateBuiltinDomains(domains: Collection<String>) {
        val prev = state
        val sharedSet = toSharedSet(domains)
        if (prev.builtinDomains === sharedSet) return
        state =
            prev.copy(
                builtinDomains = sharedSet,
                websiteMatcher = WebsiteDomainMatcher.fromConfig(prev.settings.websiteBlockerConfig, sharedSet),
            )
    }

    /** Current configured grace period in seconds for word/phrase matches (`0` means instant). */
    val gracePeriodSeconds: Int get() = state.settings.ignoreGracePeriodSeconds

    /** Current precompiled [KeywordMatcher]. */
    val matcher: KeywordMatcher get() = state.matcher

    /** Current precompiled [WebsiteDomainMatcher]. */
    val websiteMatcher: WebsiteDomainMatcher get() = state.websiteMatcher

    /** Evaluates whether [packageName] should be inspected for self-protection. */
    fun shouldInspectSelfProtection(packageName: String): Boolean = SelfProtectionEvaluator.shouldInspectPackage(packageName)

    /** Returns a self-protection warning message if the screen must be closed, or `null`. */
    fun evaluateSelfProtection(
        packageName: String,
        eventClassName: String,
        screenTexts: List<String>,
        nowMs: Long,
    ): String? {
        val current = state.settings
        return SelfProtectionEvaluator.evaluate(
            packageName = packageName,
            eventClassName = eventClassName,
            screenTexts = screenTexts,
            antiUninstallEnabled = current.antiUninstallEnabled,
            deviceAdminActivationRequestedAt = current.deviceAdminActivationRequestedAt,
            nowMs = nowMs,
        )
    }

    /** Returns `true` if permanent website domain blocking should scan [packageName]. */
    fun shouldScanWebsites(packageName: String): Boolean =
        when {
            packageName.isEmpty() || packageName == WARDEN_PACKAGE -> false
            else -> state.websiteMatcher.hasActiveRules
        }

    /** Returns `true` if keyword/phrase blocking is armed and should scan [packageName]. */
    fun shouldScanKeywords(packageName: String): Boolean {
        val current = state
        return current.settings.keywordBlockerConfig.isActive &&
            current.matcher.hasBlockedKeywords &&
            packageName.isNotEmpty() &&
            packageName != WARDEN_PACKAGE &&
            !current.ignoredApps.contains(packageName)
    }

    /** Returns `true` if either permanent website blocking or keyword blocking should scan [packageName]. */
    fun shouldScanPackage(packageName: String): Boolean = shouldScanWebsites(packageName) || shouldScanKeywords(packageName)

    /** Returns `true` if at least one keyword or permanent website rule currently requires content scanning. */
    val hasContentScanRules: Boolean
        get() {
            val current = state
            return current.websiteMatcher.hasActiveRules ||
                (current.settings.keywordBlockerConfig.isActive && current.matcher.hasBlockedKeywords)
        }

    /** Evaluates permanent website blocking first, then keyword/phrase blocking against [text]. */
    fun findBlockHit(
        text: String,
        scanWebsites: Boolean,
        scanKeywords: Boolean,
    ): BlockHit? {
        val current = state
        if (scanWebsites) {
            current.websiteMatcher.findMatchInText(text)?.let {
                return BlockHit.Website(domain = it.matchedDomain, rawToken = it.rawToken)
            }
        }
        if (scanKeywords) {
            current.matcher.findMatch(text)?.let { return BlockHit.Keyword(it) }
        }
        return null
    }

    /** Convenience matcher checking both websites and keywords against [text]. */
    fun findMatch(text: String): KeywordMatch? =
        when (val hit = findBlockHit(text, scanWebsites = true, scanKeywords = true)) {
            is BlockHit.Website -> KeywordMatch(keyword = hit.domain, context = hit.rawToken)
            is BlockHit.Keyword -> hit.match
            null -> null
        }

    /** Formats the standard user-facing alert message for a [KeywordMatch]. */
    fun formatBlockedMessage(match: KeywordMatch): String = "Blocked word ${match.keyword} was found : \" ${match.context} \""

    private fun compileInitial(
        settings: Settings,
        builtinDomains: Set<String>,
    ): CompiledState =
        CompiledState(
            settings = settings,
            matcher =
                KeywordMatcher(
                    blockedEntries = settings.keywordBlockerConfig.effectiveBlockedEntries(),
                    whitelistedKeywords = settings.keywordBlockerConfig.whitelistedKeywords,
                ),
            websiteMatcher = WebsiteDomainMatcher.fromConfig(settings.websiteBlockerConfig, builtinDomains),
            ignoredApps = settings.keywordBlockerConfig.ignoredApps.toHashSet(),
            builtinDomains = builtinDomains,
        )

    private fun toSharedSet(domains: Collection<String>): Set<String> =
        when {
            domains.isEmpty() -> emptySet()
            domains is Set<String> -> domains
            else -> domains.toHashSet()
        }

    companion object {
        private const val WARDEN_PACKAGE = "com.warden.app"
    }
}
