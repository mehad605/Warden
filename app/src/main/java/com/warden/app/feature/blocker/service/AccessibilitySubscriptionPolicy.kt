package com.warden.app.feature.blocker.service

import android.accessibilityservice.AccessibilityServiceInfo
import android.view.accessibility.AccessibilityEvent

/**
 * Pure policy computing the minimal [AccessibilityServiceInfo] event mask and notification
 * timeout needed for Warden's current screen, lock, and rule state.
 *
 * Mirrors the dynamic event subscription pattern from LockedSecure: when the display is off or
 * locked, event delivery is paused (`eventTypes = 0`) to eliminate useless Binder IPC and CPU
 * wakeups; when no content-scanning rules are active, `TYPE_WINDOW_CONTENT_CHANGED` is dropped
 * so only window transitions are observed.
 */
object AccessibilitySubscriptionPolicy {
    /** Event mask while the screen is off or locked on the keyguard (zero Binder IPC). */
    const val IDLE_EVENT_TYPES: Int = 0

    /** Event mask while unlocked with no active keyword or website content-scanning rules. */
    const val PASSIVE_EVENT_TYPES: Int = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED

    /** Event mask while unlocked with keyword or permanent website blocking active. */
    const val ACTIVE_EVENT_TYPES: Int =
        AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED

    /** Coalescing timeout while idle (screen off or locked). */
    const val IDLE_TIMEOUT_MS: Long = 500L

    /** Coalescing timeout while unlocked in passive window-transition mode. */
    const val PASSIVE_TIMEOUT_MS: Long = 250L

    /** Coalescing timeout while unlocked in active content-scanning mode. */
    const val ACTIVE_TIMEOUT_MS: Long = 250L

    /** Minimum interval between `TYPE_WINDOW_CONTENT_CHANGED` scans for the same package. */
    const val CONTENT_BURST_THROTTLE_MS: Long = 350L

    /** Desired accessibility subscription parameters derived from current device and rule state. */
    data class Subscription(
        val eventTypes: Int,
        val notificationTimeoutMs: Long,
    )

    /** Resolves the minimal [Subscription] required for the given runtime state. */
    fun resolve(
        isScreenInteractive: Boolean,
        isDeviceLocked: Boolean,
        hasContentScanRules: Boolean,
    ): Subscription =
        when {
            !isScreenInteractive || isDeviceLocked -> Subscription(IDLE_EVENT_TYPES, IDLE_TIMEOUT_MS)
            !hasContentScanRules -> Subscription(PASSIVE_EVENT_TYPES, PASSIVE_TIMEOUT_MS)
            else -> Subscription(ACTIVE_EVENT_TYPES, ACTIVE_TIMEOUT_MS)
        }

    /**
     * Mutates [info] only when its `eventTypes` or `notificationTimeout` differ from the resolved
     * subscription.
     *
     * @return `true` if [info] was changed and the caller should push it via `serviceInfo = info`.
     */
    fun apply(
        info: AccessibilityServiceInfo,
        isScreenInteractive: Boolean,
        isDeviceLocked: Boolean,
        hasContentScanRules: Boolean,
    ): Boolean {
        val target = resolve(isScreenInteractive, isDeviceLocked, hasContentScanRules)
        if (info.eventTypes == target.eventTypes && info.notificationTimeout == target.notificationTimeoutMs) {
            return false
        }
        info.eventTypes = target.eventTypes
        info.notificationTimeout = target.notificationTimeoutMs
        return true
    }
}
