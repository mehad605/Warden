package com.warden.app.feature.blocker.service

import android.os.Handler
import android.os.Looper

/**
 * Coordinates delayed re-verification and cancellation for the keyword-blocker grace period.
 *
 * Ensures at most one pending minimization timer exists at a time and prevents duplicate timers
 * when the same `(packageName, keyword)` remains visible across rapid events.
 */
class GracePeriodController(
    private val handler: Handler = Handler(Looper.getMainLooper()),
) {
    private val lock = Any()
    private var pendingRunnable: Runnable? = null
    private var pendingKeyword: String? = null
    private var pendingPackage: String? = null

    /**
     * Schedules [onElapsed] after [graceSeconds] unless an identical `(packageName, keyword)`
     * grace timer is already pending.
     *
     * @return `true` if a new timer was scheduled (caller should show the initial toast),
     *   `false` if an identical timer was already running.
     */
    fun scheduleIfNew(
        packageName: String,
        keyword: String,
        graceSeconds: Int,
        onElapsed: () -> Unit,
    ): Boolean =
        synchronized(lock) {
            if (pendingKeyword == keyword && pendingPackage == packageName) {
                return false
            }
            cancelLocked()
            pendingKeyword = keyword
            pendingPackage = packageName
            val runnable = createGuardedRunnable(onElapsed)
            handler.postDelayed(runnable, graceSeconds * 1_000L)
            true
        }

    private fun createGuardedRunnable(onElapsed: () -> Unit): Runnable {
        val holder = arrayOfNulls<Runnable>(1)
        val runnable =
            Runnable {
                val shouldRun =
                    synchronized(lock) {
                        if (pendingRunnable === holder[0]) {
                            pendingRunnable = null
                            pendingKeyword = null
                            pendingPackage = null
                            true
                        } else {
                            false
                        }
                    }
                if (shouldRun) onElapsed()
            }
        holder[0] = runnable
        pendingRunnable = runnable
        return runnable
    }

    /**
     * Cancels any pending grace timer if it belongs to [packageName].
     *
     * @return `true` if a pending timer for [packageName] was cancelled.
     */
    fun cancelForPackage(packageName: String): Boolean =
        synchronized(lock) {
            if (pendingPackage == packageName) {
                cancelLocked()
                true
            } else {
                false
            }
        }

    /** Immediately cancels any pending grace timer. */
    fun cancel() {
        synchronized(lock) { cancelLocked() }
    }

    private fun cancelLocked() {
        pendingRunnable?.let { handler.removeCallbacks(it) }
        pendingRunnable = null
        pendingKeyword = null
        pendingPackage = null
    }
}
