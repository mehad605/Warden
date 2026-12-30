package com.warden.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.warden.app.core.platform.Clock
import com.warden.app.data.models.KeywordBlocker
import com.warden.app.data.models.Settings
import com.warden.app.data.models.WebsiteBlockProfile
import com.warden.app.data.models.WebsiteBlockerConfig
import com.warden.app.feature.blocker.domain.BlockingDecisionEngine
import com.warden.app.feature.blocker.service.BlockAlertPresenter
import com.warden.app.feature.blocker.service.BlockerCoordinator
import com.warden.app.feature.blocker.service.GracePeriodController
import com.warden.app.feature.websites.ui.BlockedSiteActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowWindowManagerImpl
import java.time.Duration

/**
 * Tests locking in non-stacking alert presentation, keyboard/IME backspace coalescing,
 * immediate alert dismissal on clearance, and instant re-triggering upon returning to a blocked app.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
class BlockAlertAndCoalescingTest {
    private class FakeClock(
        var nowMs: Long = 1_000_000L,
    ) : Clock {
        override fun currentTimeMillis(): Long = nowMs

        override fun uptimeMillis(): Long = nowMs
    }

    private lateinit var clock: FakeClock
    private lateinit var coordinator: BlockerCoordinator
    private var rootNodeProvider: (() -> AccessibilityNodeInfo?)? = null
    private var homePressCount = 0
    private var dismissCount = 0
    private val alerts = mutableListOf<String>()

    @Before
    fun setUp() {
        clock = FakeClock()
        homePressCount = 0
        dismissCount = 0
        alerts.clear()
        coordinator =
            BlockerCoordinator(
                rootNodeProvider = { rootNodeProvider?.invoke() },
                pressHome = { homePressCount++ },
                showToast = { alerts.add(it) },
                dismissToast = { dismissCount++ },
                engine = BlockingDecisionEngine(),
                graceController = GracePeriodController(Handler(Looper.getMainLooper())),
                clock = clock,
            )
    }

    private fun configure(
        blocked: List<String>,
        graceSeconds: Int,
    ) {
        coordinator.onSettingsUpdated(
            Settings(
                keywordBlockerConfig = KeywordBlocker(isActive = true, blockedKeywords = blocked),
                ignoreGracePeriodSeconds = graceSeconds,
            ),
        )
    }

    @Suppress("DEPRECATION")
    private fun makeNode(
        pkg: String,
        text: String,
    ): AccessibilityNodeInfo {
        val node = AccessibilityNodeInfo.obtain()
        node.packageName = pkg
        node.text = text
        return node
    }

    @Suppress("DEPRECATION")
    private fun makeEvent(pkg: String): AccessibilityEvent {
        val event = AccessibilityEvent.obtain(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)
        event.packageName = pkg
        return event
    }

    @Test
    fun backspacingWithAlternatingKeyboardEventsDoesNotSpamAlertsAndDismissesWhenCleared() {
        configure(blocked = listOf("anime"), graceSeconds = 2)

        rootNodeProvider = { makeNode("com.android.chrome", "anime heaven") }
        coordinator.onAccessibilityEvent(makeEvent("com.android.chrome"))
        assertEquals(1, alerts.size)

        // Rapid backspaces alternating between keyboard IME and browser events
        rootNodeProvider = { makeNode("com.android.chrome", "anime heave") }
        coordinator.onAccessibilityEvent(makeEvent("com.google.android.inputmethod.latin"))
        rootNodeProvider = { makeNode("com.android.chrome", "anime heav") }
        coordinator.onAccessibilityEvent(makeEvent("com.android.chrome"))
        rootNodeProvider = { makeNode("com.android.chrome", "anime hea") }
        coordinator.onAccessibilityEvent(makeEvent("com.google.android.inputmethod.latin"))

        assertEquals("Backspacing must not emit duplicate alerts while grace timer runs", 1, alerts.size)
        assertEquals(0, homePressCount)

        // User clears the blocked word before grace expires -> alert dismisses immediately
        rootNodeProvider = { makeNode("com.android.chrome", "anim") }
        coordinator.onAccessibilityEvent(makeEvent("com.android.chrome"))
        assertEquals("Clearing blocked word should dismiss the active alert immediately", 1, dismissCount)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3))
        assertEquals("Cleared word must not kick user Home", 0, homePressCount)
    }

    @Test
    fun instantBlockCoalescesHomeTransitionButRetriggersImmediatelyOnReturn() {
        configure(blocked = listOf("anime"), graceSeconds = 0)

        rootNodeProvider = { makeNode("com.android.chrome", "anime heaven") }
        coordinator.onAccessibilityEvent(makeEvent("com.android.chrome"))
        assertEquals(1, homePressCount)
        assertEquals(1, alerts.size)

        // Trailing events during Home animation (150ms later) are coalesced
        clock.nowMs += 150L
        rootNodeProvider = { makeNode("com.android.chrome", "anime heave") }
        coordinator.onAccessibilityEvent(makeEvent("com.android.chrome"))
        assertEquals("Trailing transition events must not spam extra Home/alerts", 1, homePressCount)
        assertEquals(1, alerts.size)

        // Home launcher appears -> clears transition cooldown immediately
        clock.nowMs += 200L
        rootNodeProvider = { makeNode("com.android.launcher", "Search") }
        coordinator.onAccessibilityEvent(makeEvent("com.android.launcher"))

        // Returning to browser while blocked word is still present -> kicks Home & alerts again immediately!
        clock.nowMs += 150L
        rootNodeProvider = { makeNode("com.android.chrome", "anime heave") }
        coordinator.onAccessibilityEvent(makeEvent("com.android.chrome"))
        assertEquals("Returning to blocked screen must kick Home again immediately", 2, homePressCount)
        assertEquals("Returning to blocked screen must show alert again", 2, alerts.size)
    }

    @Test
    fun alertPresenterParsesBlockedAndWarningCopyCleanly() {
        val presenter = BlockAlertPresenter(ApplicationProvider.getApplicationContext())
        val blocked = presenter.parseMessage("""Blocked word anime was found : " anime heaven """")
        assertTrue(blocked.title.contains("anime"))
        assertTrue(blocked.detail.contains("anime heaven"))

        val warning = presenter.parseMessage("Anti-uninstall protection is active.")
        assertEquals("Warden Shield", warning.title)
        assertEquals("Anti-uninstall protection is active.", warning.detail)
        presenter.shutdown()
    }

    @Test
    fun coordinatorFetchesRootNodeAtMostOncePerEventAndEngineSkipsUnrelatedRecompile() {
        var rootFetchCount = 0
        val engine = BlockingDecisionEngine()
        val initialSettings =
            Settings(
                keywordBlockerConfig = KeywordBlocker(isActive = true, blockedKeywords = listOf("anime")),
                ignoreGracePeriodSeconds = 2,
            )
        engine.updateSettings(initialSettings)
        val matcherBefore = engine.matcher
        val webMatcherBefore = engine.websiteMatcher

        // Updating only Grace window must NOT recompile KeywordMatcher or WebsiteDomainMatcher
        engine.updateSettings(initialSettings.copy(ignoreGracePeriodSeconds = 5))
        assertTrue("Grace change must reuse KeywordMatcher instance", matcherBefore === engine.matcher)
        assertTrue("Grace change must reuse WebsiteDomainMatcher instance", webMatcherBefore === engine.websiteMatcher)

        val singleFetchCoordinator =
            BlockerCoordinator(
                rootNodeProvider = {
                    rootFetchCount++
                    makeNode("com.android.settings", "Display Brightness")
                },
                pressHome = {},
                showToast = {},
                engine = engine,
                graceController = GracePeriodController(Handler(Looper.getMainLooper())),
                clock = clock,
            )
        singleFetchCoordinator.onAccessibilityEvent(makeEvent("com.android.settings"))
        assertEquals("Each event must perform at most 1 rootInActiveWindow Binder IPC", 1, rootFetchCount)
    }

    @Test
    fun websiteHitRedirectsImmediatelyEvenWhenKeywordShieldPausedAndGraceNonZero() {
        val redirectedHits = mutableListOf<Pair<String, String>>()
        val engine = BlockingDecisionEngine(initialBuiltinDomains = setOf("pornhub.com"))
        val webCoordinator =
            BlockerCoordinator(
                rootNodeProvider = { rootNodeProvider?.invoke() },
                pressHome = { homePressCount++ },
                onWebsiteBlocked = { domain, pkg -> redirectedHits.add(domain to pkg) },
                showToast = { alerts.add(it) },
                dismissToast = { dismissCount++ },
                engine = engine,
                graceController = GracePeriodController(Handler(Looper.getMainLooper())),
                clock = clock,
            )
        val profile = WebsiteBlockProfile(id = "social", name = "Social", isEnabled = false, domains = listOf("tiktok.com"))
        webCoordinator.onSettingsUpdated(
            Settings(
                keywordBlockerConfig = KeywordBlocker(isActive = false, blockedKeywords = listOf("anime")),
                ignoreGracePeriodSeconds = 5,
                websiteBlockerConfig = WebsiteBlockerConfig(isEnabled = false, profiles = listOf(profile)),
            ),
        )

        rootNodeProvider = { makeNode("com.android.chrome", "https://www.pornhub.com/video") }
        webCoordinator.onAccessibilityEvent(makeEvent("com.android.chrome"))
        assertEquals(listOf("pornhub.com" to "com.android.chrome"), redirectedHits)
        assertEquals("Website redirect must not wait on keyword pressHome", 0, homePressCount)

        // Burst within 800ms debounce window does not spam duplicate launches
        clock.nowMs += 300L
        webCoordinator.onAccessibilityEvent(makeEvent("com.android.chrome"))
        assertEquals(listOf("pornhub.com" to "com.android.chrome"), redirectedHits)

        // Custom domain redirects immediately even though legacy config had isEnabled = false
        clock.nowMs += 300L
        rootNodeProvider = { makeNode("com.android.chrome", "https://m.tiktok.com/@user") }
        webCoordinator.onAccessibilityEvent(makeEvent("com.android.chrome"))
        assertEquals(
            listOf("pornhub.com" to "com.android.chrome", "tiktok.com" to "com.android.chrome"),
            redirectedHits,
        )
    }

    @Test
    fun blockedSiteActivityRendersLocalBlockPageAndHandlesOnNewIntent() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val initialIntent = BlockedSiteActivity.createIntent(app, "pornhub.com")
        val controller = Robolectric.buildActivity(BlockedSiteActivity::class.java, initialIntent).setup()
        val activity = controller.get()

        val addressView = activity.findViewById<TextView>(R.id.tv_local_address)
        val domainPill = activity.findViewById<TextView>(R.id.tv_blocked_domain_pill)
        assertEquals("warden://blocked", addressView.text.toString())
        assertEquals("pornhub.com", domainPill.text.toString())

        controller.newIntent(BlockedSiteActivity.createIntent(app, "tiktok.com"))
        assertEquals("tiktok.com", domainPill.text.toString())
        controller.destroy()
    }

    @Test
    fun tappingBottomAlertBannerDismissesItWithoutBlockingOutsideTouches() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val presenter = BlockAlertPresenter(app, displayDurationMs = 10_000L)
        presenter.show("""Blocked word anime was found : " anime heaven """")
        shadowOf(Looper.getMainLooper()).idle()

        val wm = app.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val shadowWm = shadowOf(wm) as ShadowWindowManagerImpl
        val bannerView = requireNotNull(shadowWm.views.singleOrNull()) { "Overlay banner must be attached" }
        val params = requireNotNull(bannerView.layoutParams as? WindowManager.LayoutParams)
        assertEquals(0, params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
        assertTrue((params.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) != 0)
        assertTrue((params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL) != 0)

        assertTrue("Tapping banner must be handled", bannerView.performClick())
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(300))
        assertFalse("Banner must detach after tap dismissal", shadowWm.views.contains(bannerView))
        presenter.shutdown()
    }

    @Test
    fun rapidShowAndDismissNeverOrphansZombieOverlayAndScreenOffDetachesImmediately() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val presenter = BlockAlertPresenter(app, displayDurationMs = 2_000L)
        val wm = app.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val shadowWm = shadowOf(wm) as ShadowWindowManagerImpl

        // Two rapid shows back-to-back must reuse the same overlay view (never orphan a duplicate)
        presenter.show("""Blocked word anime was found : " anime 1 """")
        presenter.show("""Blocked word anime was found : " anime 2 """")
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("Rapid shows must never create duplicate WindowManager overlays", 1, shadowWm.views.size)

        // Screen off -> dismissImmediately() detaches synchronously without waiting for animations
        presenter.dismissImmediately()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue("Screen-off dismissImmediately must leave zero views in WindowManager", shadowWm.views.isEmpty())

        // Auto-dismiss + hard-detach fallback removes the overlay reliably even if animation is cancelled
        presenter.show("""Blocked word anime was found : " anime 3 """")
        shadowOf(Looper.getMainLooper()).idle()
        val view = requireNotNull(shadowWm.views.singleOrNull())
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(2_050))
        view.animate().cancel()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(350))
        assertTrue("Hard-detach fallback must remove banner even if exit animation is cancelled", shadowWm.views.isEmpty())
        presenter.shutdown()
    }

    @Test
    fun screenOffCancelsPendingGraceTimerSoStaleBlockNeverFiresAfterWake() {
        configure(blocked = listOf("anime"), graceSeconds = 2)
        rootNodeProvider = { makeNode("com.android.chrome", "anime") }
        coordinator.onAccessibilityEvent(makeEvent("com.android.chrome"))
        assertEquals(1, alerts.size)

        coordinator.onScreenOff()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3))
        assertEquals("Pending grace timer must not kick user Home after screen-off", 0, homePressCount)
    }

    @Test
    fun queuedShowBeforeScreenOffIsDiscardedAndNonInteractiveDisplayBlocksAttach() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        var interactive = true
        val presenter = BlockAlertPresenter(app, displayDurationMs = 2_000L, isDisplayInteractive = { interactive })
        val wm = app.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val shadowWm = shadowOf(wm) as ShadowWindowManagerImpl

        // Enqueue show(), then immediately fire screen-off before main looper drains
        presenter.show("""Blocked word anime was found : " anime stale """")
        presenter.dismissImmediately()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue("Stale queued show() must be discarded after dismissImmediately()", shadowWm.views.isEmpty())

        // While display is off, show() must never attach an overlay
        interactive = false
        presenter.show("""Blocked word anime was found : " anime off """")
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue("Non-interactive display must never attach overlay", shadowWm.views.isEmpty())

        // Synchronous detach on main thread happens immediately without waiting for Looper drain
        interactive = true
        presenter.show("""Blocked word anime was found : " anime live """")
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, shadowWm.views.size)
        presenter.dismissImmediately()
        assertTrue("dismissImmediately() on main thread must detach synchronously", shadowWm.views.isEmpty())
        presenter.shutdown()
    }
}
