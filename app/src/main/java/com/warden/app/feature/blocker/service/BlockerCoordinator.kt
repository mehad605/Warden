package com.warden.app.feature.blocker.service

import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.warden.app.core.platform.Clock
import com.warden.app.core.platform.SystemClockProvider
import com.warden.app.data.models.Settings
import com.warden.app.feature.blocker.domain.BlockHit
import com.warden.app.feature.blocker.domain.BlockingDecisionEngine
import com.warden.app.feature.blocker.domain.KeywordMatch

/**
 * Coordinates accessibility event processing, self-protection, permanent instant website redirect,
 * and keyword/phrase scanning with a single `rootInActiveWindow` fetch per event and guaranteed
 * node recycling.
 */
class BlockerCoordinator(
    private val rootNodeProvider: () -> AccessibilityNodeInfo?,
    private val pressHome: () -> Unit,
    private val showToast: (String) -> Unit,
    private val dismissToast: () -> Unit = {},
    private val onWebsiteBlocked: (domain: String, sourcePackage: String) -> Unit = { _, _ -> pressHome() },
    private val engine: BlockingDecisionEngine = BlockingDecisionEngine(),
    private val graceController: GracePeriodController = GracePeriodController(),
    private val clock: Clock = SystemClockProvider(),
) {
    private data class InstantCooldown(
        val packageName: String,
        val keyword: String,
        val atMs: Long,
    )

    @Volatile
    private var instantCooldown: InstantCooldown? = null
    private var lastBlockedSiteDomain: String? = null
    private var lastBlockedSiteAtMs: Long = 0L

    /** Updates compiled rules when [Settings] changes. */
    fun onSettingsUpdated(settings: Settings) {
        engine.updateSettings(settings)
    }

    /** Updates the shipped built-in adult domain set used by the permanent website blocker. */
    fun onBuiltinDomainsLoaded(domains: Collection<String>) {
        engine.updateBuiltinDomains(domains)
    }

    /** Returns `true` if at least one active rule currently requires content-change events. */
    fun hasContentScanRules(): Boolean = engine.hasContentScanRules

    /**
     * Fast pre-filter called before copying an [AccessibilityEvent] or waking the worker coroutine.
     *
     * Always accepts `TYPE_WINDOW_STATE_CHANGED`; for `TYPE_WINDOW_CONTENT_CHANGED`, skips packages
     * that are neither inspected by self-protection nor eligible for keyword/website scanning.
     */
    fun shouldAcceptEvent(
        eventType: Int,
        eventPackage: String,
    ): Boolean {
        if (eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return true
        if (eventType != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) return false
        return eventPackage.isEmpty() ||
            engine.shouldInspectSelfProtection(eventPackage) ||
            engine.shouldScanPackage(eventPackage)
    }

    /** Processes one accessibility event using at most one `rootInActiveWindow` IPC call. */
    fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || (event.eventType and TARGET_EVENTS_MASK) == 0) return

        val nowMs = clock.currentTimeMillis()
        val eventPackage = event.packageName?.toString().orEmpty()
        val maybeSelfProtect = eventPackage.isEmpty() || engine.shouldInspectSelfProtection(eventPackage)
        val shouldScanEventPkg = engine.shouldScanPackage(eventPackage)

        if (!maybeSelfProtect && !shouldScanEventPkg) {
            cancelPendingChecks()
            return
        }

        val rootNode = rootNodeProvider() ?: return
        try {
            processRootNode(rootNode, event, nowMs)
        } finally {
            AccessibilityNodeScanner.recycleNodeCompat(rootNode)
        }
    }

    /** Cancels pending grace timers when the device display turns off. */
    fun onScreenOff() {
        cancelPendingChecks()
    }

    /** Cancels pending timers when the hosting service is destroyed. */
    fun shutdown() {
        cancelPendingChecks()
        dismissToast()
    }

    private fun processRootNode(
        rootNode: AccessibilityNodeInfo,
        event: AccessibilityEvent,
        nowMs: Long,
    ) {
        val rootPackage = rootNode.packageName?.toString().orEmpty()
        if (handleSelfProtectionOnNode(rootNode, rootPackage, event, nowMs)) return

        val scanWebsites = engine.shouldScanWebsites(rootPackage)
        val scanKeywords = engine.shouldScanKeywords(rootPackage)
        if (!scanWebsites && !scanKeywords) {
            cancelPendingChecks()
            return
        }
        scanNode(rootNode, rootPackage, scanWebsites, scanKeywords, nowMs)
    }

    private fun handleSelfProtectionOnNode(
        rootNode: AccessibilityNodeInfo,
        activePackage: String,
        event: AccessibilityEvent,
        nowMs: Long,
    ): Boolean {
        if (!engine.shouldInspectSelfProtection(activePackage)) return false
        val screenTexts = mutableListOf<String>()
        AccessibilityNodeScanner.collectScreenTexts(rootNode, screenTexts)
        val className = event.className?.toString().orEmpty()
        val warning = engine.evaluateSelfProtection(activePackage, className, screenTexts, nowMs)
        if (warning != null) {
            cancelPendingChecks()
            pressHome()
            showToast(warning)
            return true
        }
        return false
    }

    private fun scanNode(
        rootNode: AccessibilityNodeInfo,
        rootPackage: String,
        scanWebsites: Boolean,
        scanKeywords: Boolean,
        nowMs: Long,
    ) {
        if (rootPackage != instantCooldown?.packageName) clearInstantBlockCooldown()
        var hit: BlockHit? = null
        AccessibilityNodeScanner.findFirstMatch(rootNode) { text ->
            val found = engine.findBlockHit(text, scanWebsites = scanWebsites, scanKeywords = scanKeywords)
            if (found != null) {
                hit = found
                KeywordMatch(keyword = "", context = "")
            } else {
                null
            }
        }
        when (val resolved = hit) {
            is BlockHit.Website -> handleWebsiteBlock(resolved.domain, rootPackage, nowMs)
            is BlockHit.Keyword -> handleKeywordMatch(rootPackage, resolved.match, nowMs)
            null -> handleClearWindow(rootPackage)
        }
    }

    private fun handleWebsiteBlock(
        domain: String,
        sourcePackage: String,
        nowMs: Long,
    ) {
        val withinRedirectDebounce =
            lastBlockedSiteDomain == domain && (nowMs - lastBlockedSiteAtMs) < WEBSITE_REDIRECT_COOLDOWN_MS
        if (withinRedirectDebounce) return
        lastBlockedSiteDomain = domain
        lastBlockedSiteAtMs = nowMs
        graceController.cancel()
        onWebsiteBlocked(domain, sourcePackage)
    }

    private fun handleClearWindow(rootPackage: String) {
        if (rootPackage == instantCooldown?.packageName) clearInstantBlockCooldown()
        lastBlockedSiteDomain = null
        lastBlockedSiteAtMs = 0L
        if (graceController.cancelForPackage(rootPackage)) dismissToast()
    }

    private fun handleKeywordMatch(
        packageName: String,
        match: KeywordMatch,
        nowMs: Long,
    ) {
        val graceSeconds = engine.gracePeriodSeconds
        if (graceSeconds <= 0) {
            val prev = instantCooldown
            val withinTransitionCooldown =
                prev != null &&
                    prev.packageName == packageName &&
                    prev.keyword == match.keyword &&
                    (nowMs - prev.atMs) < INSTANT_BLOCK_COOLDOWN_MS
            if (withinTransitionCooldown) return

            instantCooldown = InstantCooldown(packageName = packageName, keyword = match.keyword, atMs = nowMs)
            graceController.cancel()
            showToast(engine.formatBlockedMessage(match))
            pressHome()
            return
        }

        val scheduled =
            graceController.scheduleIfNew(packageName, match.keyword, graceSeconds) {
                recheckAndMinimize(packageName, match.keyword)
            }
        if (scheduled) showToast(engine.formatBlockedMessage(match))
    }

    private fun recheckAndMinimize(
        expectedPackage: String,
        expectedKeyword: String,
    ) {
        val rootNode = rootNodeProvider() ?: return
        try {
            if (rootNode.packageName?.toString() != expectedPackage) return
            val match = AccessibilityNodeScanner.findFirstMatch(rootNode, engine::findMatch)
            if (match != null && match.keyword == expectedKeyword) {
                showToast(engine.formatBlockedMessage(match))
                pressHome()
            }
        } finally {
            AccessibilityNodeScanner.recycleNodeCompat(rootNode)
        }
    }

    private fun cancelPendingChecks() {
        graceController.cancel()
        clearInstantBlockCooldown()
    }

    private fun clearInstantBlockCooldown() {
        instantCooldown = null
    }

    companion object {
        private const val INSTANT_BLOCK_COOLDOWN_MS = 1_200L
        private const val WEBSITE_REDIRECT_COOLDOWN_MS = 800L
        private const val TARGET_EVENTS_MASK =
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED or AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
    }
}
