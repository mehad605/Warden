package com.warden.app.services

import android.accessibilityservice.AccessibilityService
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import com.warden.app.core.di.AppContainerProvider
import com.warden.app.core.platform.CrashLogger
import com.warden.app.feature.blocker.service.AccessibilityNodeScanner
import com.warden.app.feature.blocker.service.BlockAlertPresenter
import com.warden.app.feature.blocker.service.BlockerCoordinator
import com.warden.app.feature.websites.ui.BlockedSiteActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * AccessibilityService entry point that feeds throttled, conflated window events to
 * [BlockerCoordinator] while minimizing background CPU, Binder IPC, and RAM footprint.
 *
 * Package and class name (`com.warden.app.services.WardenService`) are preserved verbatim so
 * upgrading retains the user's Accessibility Service permission grant.
 */
class WardenService : AccessibilityService() {
    private val serviceScope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private val mainHandler = Handler(Looper.getMainLooper())
    private val eventChannel =
        Channel<AccessibilityEvent>(Channel.CONFLATED) { dropped ->
            AccessibilityNodeScanner.recycleEventCompat(dropped)
        }

    private var alertPresenter: BlockAlertPresenter? = null
    private var coordinator: BlockerCoordinator? = null
    private var lastContentEventPackage: String? = null
    private var lastContentEventUptimeMs: Long = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        val container = (application as AppContainerProvider).container
        val presenter = BlockAlertPresenter(this)
        alertPresenter = presenter
        val activeCoordinator =
            BlockerCoordinator(
                rootNodeProvider = { rootInActiveWindow },
                pressHome = { performGlobalAction(GLOBAL_ACTION_HOME) },
                showToast = presenter::show,
                dismissToast = presenter::dismiss,
                onWebsiteBlocked = ::redirectToBlockedSitePage,
            )
        coordinator = activeCoordinator

        // Websites are permanently enforced: load the shared 46k domain set once off the main thread.
        serviceScope.launch {
            val builtinSet = container.pornDomainRepository.loadBuiltinDomainSet()
            activeCoordinator.onBuiltinDomainsLoaded(builtinSet)
        }
        serviceScope.launch {
            container.settingsRepository.settings.collectLatest { settings ->
                activeCoordinator.onSettingsUpdated(settings)
            }
        }
        startEventWorker(activeCoordinator, container.crashLogger)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
        val eventType = event.eventType
        if ((eventType and TARGET_EVENTS_MASK) == 0) return

        val eventPkg = event.packageName?.toString()
        if (eventPkg == packageName) return

        if (eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {
            val nowUptime = SystemClock.uptimeMillis()
            val withinThrottle =
                eventPkg == lastContentEventPackage &&
                    (nowUptime - lastContentEventUptimeMs) < CONTENT_BURST_THROTTLE_MS
            if (withinThrottle) return
            lastContentEventPackage = eventPkg
            lastContentEventUptimeMs = nowUptime
        }

        val copy = AccessibilityNodeScanner.copyEventCompat(event)
        if (eventChannel.trySend(copy).isFailure) {
            AccessibilityNodeScanner.recycleEventCompat(copy)
        }
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        coordinator?.shutdown()
        coordinator = null
        alertPresenter?.shutdown()
        alertPresenter = null
        eventChannel.close()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun redirectToBlockedSitePage(domain: String) {
        mainHandler.post {
            performGlobalAction(GLOBAL_ACTION_BACK)
            mainHandler.postDelayed(
                { launchBlockedSiteActivity(domain) },
                REDIRECT_LAUNCH_DELAY_MS,
            )
        }
    }

    private fun launchBlockedSiteActivity(domain: String) {
        try {
            startActivity(BlockedSiteActivity.createIntent(this, domain))
        } catch (_: SecurityException) {
            performGlobalAction(GLOBAL_ACTION_HOME)
        } catch (_: IllegalStateException) {
            performGlobalAction(GLOBAL_ACTION_HOME)
        }
    }

    private fun startEventWorker(
        activeCoordinator: BlockerCoordinator,
        crashLogger: CrashLogger,
    ) {
        serviceScope.launch {
            for (event in eventChannel) {
                try {
                    activeCoordinator.onAccessibilityEvent(event)
                } catch (c: CancellationException) {
                    throw c
                } catch (e: IllegalStateException) {
                    crashLogger.logNonFatalError(e)
                } catch (e: SecurityException) {
                    crashLogger.logNonFatalError(e)
                } finally {
                    AccessibilityNodeScanner.recycleEventCompat(event)
                }
            }
        }
    }

    companion object {
        private const val CONTENT_BURST_THROTTLE_MS = 200L
        private const val REDIRECT_LAUNCH_DELAY_MS = 80L
        private const val TARGET_EVENTS_MASK =
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED or AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
    }
}
