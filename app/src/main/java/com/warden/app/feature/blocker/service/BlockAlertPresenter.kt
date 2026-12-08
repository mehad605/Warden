package com.warden.app.feature.blocker.service

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.widget.Toast
import com.warden.app.R
import com.warden.app.databinding.ViewBlockAlertBannerBinding
import java.util.concurrent.atomic.AtomicLong

/**
 * Displays a single, non-stacking, bottom-anchored glass-pill overlay banner using
 * `TYPE_ACCESSIBILITY_OVERLAY` with tap-to-dismiss and guaranteed deterministic cleanup.
 *
 * Explicitly tracks every [View] added to [WindowManager], gates attachment on display
 * interactivity, discards stale queued `show()` calls across screen-off/shutdown epochs, and
 * backs exit animations with a hard-detach fallback timer so overlays can never orphan or stick.
 */
class BlockAlertPresenter(
    private val context: Context,
    private val mainHandler: Handler = Handler(Looper.getMainLooper()),
    private val displayDurationMs: Long = DEFAULT_DISPLAY_DURATION_MS,
    private val isDisplayInteractive: () -> Boolean = { defaultIsInteractive(context) },
) {
    /** Structured title and detail extracted from a raw blocker alert message. */
    data class AlertCopy(
        val title: String,
        val detail: String,
    )

    private var overlayBinding: ViewBlockAlertBannerBinding? = null
    private val trackedOverlayViews = LinkedHashSet<View>()
    private var fallbackToast: Toast? = null
    private var isAnimatingOut = false
    private var overlayGeneration = 0L

    @Volatile
    private var isShutDown = false
    private val dismissEpoch = AtomicLong(0L)

    private val autoDismissRunnable = Runnable { animateOutAndDetach() }
    private val forceDetachRunnable = Runnable { detachAllOverlaysImmediately() }

    /** Shows or updates the floating alert pill for [message] and resets the dismiss timer. */
    fun show(message: String) {
        if (isShutDown || !isDisplayInteractive()) return
        val epochAtCall = dismissEpoch.get()
        mainHandler.post {
            if (isShutDown || dismissEpoch.get() != epochAtCall || !isDisplayInteractive()) return@post
            val copy = parseMessage(message)
            if (showOverlay(copy)) {
                fallbackToast?.cancel()
                fallbackToast = null
            } else {
                showFallbackToast(message)
            }
        }
    }

    /** Hides any visible alert banner with a short exit animation and guaranteed hard detach. */
    fun dismiss() {
        runOnMain {
            mainHandler.removeCallbacks(autoDismissRunnable)
            fallbackToast?.cancel()
            fallbackToast = null
            animateOutAndDetach()
        }
    }

    /** Immediately detaches any visible overlay synchronously on the main thread (no animation). */
    fun dismissImmediately() {
        dismissEpoch.incrementAndGet()
        runOnMain { clearTimersAndDetachImmediately() }
    }

    /** Permanently stops the presenter and synchronously detaches all overlays on the main thread. */
    fun shutdown() {
        isShutDown = true
        dismissEpoch.incrementAndGet()
        runOnMain { clearTimersAndDetachImmediately() }
    }

    private fun runOnMain(action: () -> Unit) {
        if (Looper.myLooper() == mainHandler.looper) action() else mainHandler.post(action)
    }

    private fun clearTimersAndDetachImmediately() {
        mainHandler.removeCallbacks(autoDismissRunnable)
        mainHandler.removeCallbacks(forceDetachRunnable)
        fallbackToast?.cancel()
        fallbackToast = null
        detachAllOverlaysImmediately()
    }

    private fun showOverlay(copy: AlertCopy): Boolean {
        val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return false
        mainHandler.removeCallbacks(forceDetachRunnable)
        isAnimatingOut = false

        val existing = overlayBinding
        if (existing != null && trackedOverlayViews.contains(existing.root)) {
            overlayGeneration++
            existing.root.animate().setListener(null).cancel()
            bindVisibleState(existing, copy)
            existing.root.alpha = 1f
            existing.root.translationY = 0f
            scheduleAutoDismiss()
            return true
        }
        detachAllOverlaysImmediately()

        val themedContext = ContextThemeWrapper(context, R.style.Theme_BlockWords)
        val banner = ViewBlockAlertBannerBinding.inflate(LayoutInflater.from(themedContext))
        bindVisibleState(banner, copy)
        banner.root.alpha = 0f
        banner.root.translationY = SLIDE_OFFSET_DP * context.resources.displayMetrics.density
        return attachBanner(windowManager, banner)
    }

    private fun attachBanner(
        windowManager: WindowManager,
        banner: ViewBlockAlertBannerBinding,
    ): Boolean =
        try {
            windowManager.addView(banner.root, buildLayoutParams(windowManager))
            overlayGeneration++
            trackedOverlayViews.add(banner.root)
            overlayBinding = banner
            banner.root.addOnAttachStateChangeListener(createDetachCleanupListener())
            banner.root.animate().setListener(null).alpha(1f).translationY(0f)
                .setDuration(ENTER_ANIM_MS).setInterpolator(DecelerateInterpolator()).start()
            scheduleAutoDismiss()
            true
        } catch (_: WindowManager.BadTokenException) {
            false
        } catch (_: SecurityException) {
            false
        } catch (_: IllegalStateException) {
            false
        }

    private fun createDetachCleanupListener(): View.OnAttachStateChangeListener =
        object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit

            override fun onViewDetachedFromWindow(v: View) {
                trackedOverlayViews.remove(v)
                if (overlayBinding?.root === v) overlayBinding = null
            }
        }

    private fun bindVisibleState(
        banner: ViewBlockAlertBannerBinding,
        copy: AlertCopy,
    ) {
        banner.tvAlertTitle.text = copy.title
        banner.tvAlertDetail.text = copy.detail
        banner.root.setOnClickListener { dismiss() }
    }

    private fun buildLayoutParams(windowManager: WindowManager): WindowManager.LayoutParams =
        WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = resolveBottomOffsetPx(windowManager)
        }

    private fun resolveBottomOffsetPx(windowManager: WindowManager): Int {
        val density = context.resources.displayMetrics.density
        val navBarPx =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                windowManager.currentWindowMetrics.windowInsets.getInsets(WindowInsets.Type.navigationBars()).bottom
            } else {
                (DEFAULT_NAV_BAR_DP * density).toInt()
            }
        return navBarPx + (BOTTOM_EXTRA_MARGIN_DP * density).toInt()
    }

    private fun scheduleAutoDismiss() {
        mainHandler.removeCallbacks(autoDismissRunnable)
        mainHandler.postDelayed(autoDismissRunnable, displayDurationMs)
    }

    private fun animateOutAndDetach() {
        val banner = overlayBinding
        if (banner == null) {
            detachAllOverlaysImmediately()
            return
        }
        if (isAnimatingOut) return
        banner.root.setOnClickListener(null)
        if (!banner.root.isAttachedToWindow) {
            detachAllOverlaysImmediately()
            return
        }
        isAnimatingOut = true
        val dismissGen = ++overlayGeneration
        banner.root.animate().setListener(null).cancel()
        mainHandler.removeCallbacks(forceDetachRunnable)
        mainHandler.postDelayed(forceDetachRunnable, EXIT_ANIM_MS + FORCE_DETACH_GRACE_MS)
        banner.root.animate()
            .alpha(0f)
            .translationY(SLIDE_EXIT_DP * context.resources.displayMetrics.density)
            .setDuration(EXIT_ANIM_MS)
            .setInterpolator(AccelerateInterpolator())
            .setListener(
                object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) = finishIfCurrent(banner, dismissGen)

                    override fun onAnimationCancel(animation: Animator) = finishIfCurrent(banner, dismissGen)
                },
            )
            .start()
    }

    private fun finishIfCurrent(
        banner: ViewBlockAlertBannerBinding,
        expectedGen: Long,
    ) {
        if (overlayBinding === banner && overlayGeneration == expectedGen) {
            detachAllOverlaysImmediately()
        }
    }

    private fun detachAllOverlaysImmediately() {
        overlayGeneration++
        isAnimatingOut = false
        mainHandler.removeCallbacks(forceDetachRunnable)
        overlayBinding?.root?.let { trackedOverlayViews.add(it) }
        overlayBinding = null
        if (trackedOverlayViews.isEmpty()) return
        val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        val snapshot = trackedOverlayViews.toList()
        trackedOverlayViews.clear()
        snapshot.forEach { removeOverlayViewSafely(windowManager, it) }
    }

    private fun removeOverlayViewSafely(
        windowManager: WindowManager?,
        view: View,
    ) {
        view.setOnClickListener(null)
        view.animate().setListener(null).cancel()
        try {
            windowManager?.removeViewImmediate(view)
        } catch (_: IllegalArgumentException) {
            // Already detached.
        } catch (_: IllegalStateException) {
            // Token invalidated.
        }
    }

    private fun showFallbackToast(message: String) {
        fallbackToast?.cancel()
        fallbackToast = Toast.makeText(context, message, Toast.LENGTH_SHORT).also { it.show() }
    }

    /** Formats [message] into a concise banner headline and detail line. */
    fun parseMessage(message: String): AlertCopy = BlockAlertMessageParser.parse(context, message)

    companion object {
        private const val DEFAULT_DISPLAY_DURATION_MS = 2_000L
        private const val ENTER_ANIM_MS = 220L
        private const val EXIT_ANIM_MS = 180L
        private const val FORCE_DETACH_GRACE_MS = 120L
        private const val SLIDE_OFFSET_DP = 28f
        private const val SLIDE_EXIT_DP = 20f
        private const val DEFAULT_NAV_BAR_DP = 48
        private const val BOTTOM_EXTRA_MARGIN_DP = 16

        private fun defaultIsInteractive(context: Context): Boolean {
            val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return true
            return powerManager.isInteractive
        }
    }
}
