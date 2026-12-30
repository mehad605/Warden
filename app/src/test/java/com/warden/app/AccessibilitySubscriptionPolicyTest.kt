package com.warden.app

import android.accessibilityservice.AccessibilityServiceInfo
import android.view.accessibility.AccessibilityEvent
import com.warden.app.data.models.KeywordBlocker
import com.warden.app.data.models.Settings
import com.warden.app.data.models.WebsiteBlockerConfig
import com.warden.app.feature.blocker.domain.BlockingDecisionEngine
import com.warden.app.feature.blocker.service.AccessibilitySubscriptionPolicy
import com.warden.app.feature.blocker.service.BlockerCoordinator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Verifies dynamic accessibility subscription throttling (idle/locked/passive/active) and
 * event pre-filtering that avoids unnecessary Binder IPC and coroutine wakeups.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
class AccessibilitySubscriptionPolicyTest {
    private fun activeInfo(): AccessibilityServiceInfo =
        AccessibilityServiceInfo().apply {
            eventTypes = AccessibilitySubscriptionPolicy.ACTIVE_EVENT_TYPES
            notificationTimeout = AccessibilitySubscriptionPolicy.ACTIVE_TIMEOUT_MS
        }

    @Test
    fun pausesAllEventsWhenScreenOffOrLockedAndIsIdempotent() {
        val info = activeInfo()
        assertTrue(AccessibilitySubscriptionPolicy.apply(info, isScreenInteractive = false, isDeviceLocked = false, true))
        assertEquals(AccessibilitySubscriptionPolicy.IDLE_EVENT_TYPES, info.eventTypes)
        assertEquals(AccessibilitySubscriptionPolicy.IDLE_TIMEOUT_MS, info.notificationTimeout)
        assertFalse(AccessibilitySubscriptionPolicy.apply(info, isScreenInteractive = false, isDeviceLocked = false, true))
        assertFalse(AccessibilitySubscriptionPolicy.apply(info, isScreenInteractive = true, isDeviceLocked = true, true))
        assertEquals(AccessibilitySubscriptionPolicy.IDLE_EVENT_TYPES, info.eventTypes)
    }

    @Test
    fun switchesBetweenPassiveAndActiveModesWhenUnlocked() {
        val info = activeInfo()
        assertTrue(AccessibilitySubscriptionPolicy.apply(info, isScreenInteractive = true, isDeviceLocked = false, false))
        assertEquals(AccessibilitySubscriptionPolicy.PASSIVE_EVENT_TYPES, info.eventTypes)
        assertEquals(AccessibilitySubscriptionPolicy.PASSIVE_TIMEOUT_MS, info.notificationTimeout)

        assertTrue(AccessibilitySubscriptionPolicy.apply(info, isScreenInteractive = true, isDeviceLocked = false, true))
        assertEquals(AccessibilitySubscriptionPolicy.ACTIVE_EVENT_TYPES, info.eventTypes)
        assertEquals(AccessibilitySubscriptionPolicy.ACTIVE_TIMEOUT_MS, info.notificationTimeout)
        assertFalse(AccessibilitySubscriptionPolicy.apply(info, isScreenInteractive = true, isDeviceLocked = false, true))
    }

    @Test
    fun coordinatorPreFilterDropsNonScannableContentEventsWhenInactive() {
        val engine = BlockingDecisionEngine()
        engine.updateSettings(
            Settings(
                keywordBlockerConfig = KeywordBlocker(isActive = false, blockedKeywords = emptyList()),
                websiteBlockerConfig = WebsiteBlockerConfig(isEnabled = false, profiles = emptyList()),
            ),
        )
        val coordinator = BlockerCoordinator({ null }, {}, {}, engine = engine)
        assertFalse(coordinator.hasContentScanRules())
        assertTrue(coordinator.shouldAcceptEvent(AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED, "com.whatsapp"))
        assertFalse(coordinator.shouldAcceptEvent(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED, "com.whatsapp"))
        assertTrue(coordinator.shouldAcceptEvent(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED, "com.android.settings"))
        assertFalse(coordinator.shouldAcceptEvent(AccessibilityEvent.TYPE_VIEW_SCROLLED, "com.android.settings"))
    }
}
