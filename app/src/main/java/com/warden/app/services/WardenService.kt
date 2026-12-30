package com.warden.app.services

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import androidx.core.content.ContextCompat
import com.warden.app.core.di.AppContainerProvider
import com.warden.app.core.platform.CrashLogger
import com.warden.app.feature.blocker.service.AccessibilityNodeScanner
import com.warden.app.feature.blocker.service.AccessibilitySubscriptionPolicy
import com.warden.app.feature.blocker.service.BlockAlertPresenter
import com.warden.app.feature.blocker.service.BlockerCoordinator
import com.warden.app.feature.websites.service.BrowserRedirectHelper
import com.warden.app.feature.websites.service.LocalBlockPageServer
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
    private val localBlockPageServer = LocalBlockPageServer()
    private var pendingRedirectRunnable: Runnable? = null
    private var screenReceiverRegistered = false
    private var lastContentEventPackage: String? = null
    private var lastContentEventUptimeMs: Long = 0L

    @Volatile
    private var isScreenInteractive = true

    @Volatile
    private var isDeviceLocked = false

    @Volatile
    private var isServiceDestroyed = false

    private val screenStateReceiver =
        object : BroadcastReceiver() {
            override fun onReceive(
                context: Context?,
                intent: Intent?,
            ) {
                when (intent?.action) {
                    Intent.ACTION_SCREEN_OFF -> {
                        isScreenInteractive = false
                        syncEventSubscription()
                        coordinator?.onScreenOff()
                        alertPresenter?.dismissImmediately()
                    }
                    Intent.ACTION_SCREEN_ON -> {
                        isScreenInteractive = queryPowerInteractive()
                        isDeviceLocked = queryDeviceLocked()
                        syncEventSubscription()
                        coordinator?.onScreenOff()
                        alertPresenter?.dismissImmediately()
                    }
                    Intent.ACTION_USER_PRESENT -> {
                        isScreenInteractive = queryPowerInteractive()
                        isDeviceLocked = false
                        syncEventSubscription()
                        coordinator?.onScreenOff()
                        alertPresenter?.dismissImmediately()
                    }
                }
            }
        }

    override fun onServiceConnected() {
        super.onServiceConnected()
        teardownActiveComponents(permanent = false)
        isScreenInteractive = queryPowerInteractive()
        isDeviceLocked = queryDeviceLocked()
        val container = (application as AppContainerProvider).container
        val presenter = BlockAlertPresenter(this, isDisplayInteractive = ::isInteractiveNow)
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
        registerScreenStateReceiver()
        syncEventSubscription()
        serviceScope.launch(Dispatchers.IO) { localBlockPageServer.ensureStartedAndGetUrl() }
        serviceScope.launch {
            activeCoordinator.onBuiltinDomainsLoaded(container.pornDomainRepository.loadBuiltinDomainSet())
            syncEventSubscription()
        }
        serviceScope.launch {
            container.settingsRepository.settings.collectLatest { settings ->
                activeCoordinator.onSettingsUpdated(settings)
                syncEventSubscription()
            }
        }
        startEventWorker(activeCoordinator, container.crashLogger)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
        val eventType = event.eventType
        val eventPkg = event.packageName?.toString()
        if (shouldDropEvent(eventType, eventPkg)) return
        val copy = AccessibilityNodeScanner.copyEventCompat(event)
        if (eventChannel.trySend(copy).isFailure) AccessibilityNodeScanner.recycleEventCompat(copy)
    }

    private fun shouldDropEvent(
        eventType: Int,
        eventPkg: String?,
    ): Boolean {
        if (isServiceDestroyed || !isInteractiveNow() || isDeviceLocked) return true
        if ((eventType and TARGET_EVENTS_MASK) == 0 || eventPkg == packageName) return true
        if (coordinator?.shouldAcceptEvent(eventType, eventPkg.orEmpty()) == false) return true
        return isThrottledContentEvent(eventType, eventPkg)
    }

    private fun isThrottledContentEvent(
        eventType: Int,
        eventPkg: String?,
    ): Boolean {
        if (eventType != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) return false
        val nowUptime = SystemClock.uptimeMillis()
        val throttleMs = AccessibilitySubscriptionPolicy.CONTENT_BURST_THROTTLE_MS
        val withinThrottle = eventPkg == lastContentEventPackage && (nowUptime - lastContentEventUptimeMs) < throttleMs
        if (withinThrottle) return true
        lastContentEventPackage = eventPkg
        lastContentEventUptimeMs = nowUptime
        return false
    }

    private fun syncEventSubscription() {
        if (isServiceDestroyed) return
        val hasContentRules = coordinator?.hasContentScanRules() ?: true
        val info = serviceInfo ?: return
        if (AccessibilitySubscriptionPolicy.apply(info, isScreenInteractive, isDeviceLocked, hasContentRules)) {
            serviceInfo = info
        }
    }

    private fun teardownActiveComponents(permanent: Boolean) {
        if (permanent) {
            isServiceDestroyed = true
            eventChannel.close()
            serviceScope.cancel()
        }
        unregisterScreenStateReceiver()
        pendingRedirectRunnable?.let(mainHandler::removeCallbacks)
        pendingRedirectRunnable = null
        if (permanent) localBlockPageServer.stop()
        coordinator?.onScreenOff()
        coordinator = null
        alertPresenter?.shutdown()
        alertPresenter = null
    }

    private fun isInteractiveNow(): Boolean = isScreenInteractive

    private fun queryPowerInteractive(): Boolean = (getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isInteractive ?: true

    private fun queryDeviceLocked(): Boolean = (getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager)?.isKeyguardLocked ?: false

    private fun registerScreenStateReceiver() {
        if (screenReceiverRegistered) return
        val filter =
            IntentFilter(Intent.ACTION_SCREEN_OFF).apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
            }
        // All three are Android <protected-broadcast> system actions; RECEIVER_EXPORTED is required
        // so KeyguardViewMediator (com.android.systemui) can deliver ACTION_USER_PRESENT on API 26-32.
        ContextCompat.registerReceiver(this, screenStateReceiver, filter, ContextCompat.RECEIVER_EXPORTED)
        screenReceiverRegistered = true
    }

    private fun unregisterScreenStateReceiver() {
        if (!screenReceiverRegistered) return
        screenReceiverRegistered = false
        runCatching { unregisterReceiver(screenStateReceiver) }
    }

    private fun redirectToBlockedSitePage(
        domain: String,
        sourcePackage: String,
    ) {
        if (isServiceDestroyed) return
        val localUrl = localBlockPageServer.ensureStartedAndGetUrl()
        val inBrowserIntent =
            localUrl?.let { BrowserRedirectHelper.createInBrowserBlockIntent(this, sourcePackage, it) }
        mainHandler.post {
            if (isServiceDestroyed) return@post
            performGlobalAction(GLOBAL_ACTION_BACK)
            pendingRedirectRunnable?.let(mainHandler::removeCallbacks)
            val launchTask =
                Runnable {
                    pendingRedirectRunnable = null
                    if (!isServiceDestroyed) launchBlockDestination(inBrowserIntent, domain)
                }
            pendingRedirectRunnable = launchTask
            mainHandler.postDelayed(launchTask, REDIRECT_LAUNCH_DELAY_MS)
        }
    }

    private fun launchBlockDestination(
        inBrowserIntent: Intent?,
        domain: String,
    ) {
        if (inBrowserIntent != null && tryStartActivity(inBrowserIntent)) return
        if (tryStartActivity(BlockedSiteActivity.createIntent(this, domain))) return
        performGlobalAction(GLOBAL_ACTION_HOME)
    }

    private fun tryStartActivity(intent: Intent): Boolean =
        try {
            startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        } catch (_: IllegalStateException) {
            false
        }

    private fun startEventWorker(
        activeCoordinator: BlockerCoordinator,
        crashLogger: CrashLogger,
    ) {
        serviceScope.launch {
            for (event in eventChannel) {
                try {
                    if (!isServiceDestroyed && isInteractiveNow()) activeCoordinator.onAccessibilityEvent(event)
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

    override fun onInterrupt() = alertPresenter?.dismissImmediately() ?: Unit

    override fun onUnbind(intent: Intent?): Boolean {
        teardownActiveComponents(permanent = true)
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        teardownActiveComponents(permanent = true)
        super.onDestroy()
    }

    companion object {
        private const val REDIRECT_LAUNCH_DELAY_MS = 80L
        private const val TARGET_EVENTS_MASK =
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED or AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
    }
}
