package com.warden.app.feature.blocker.service

import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.view.Gravity
import android.view.WindowInsets
import android.view.WindowManager
import android.view.WindowManager.LayoutParams

/**
 * Builds bottom-anchored `TYPE_ACCESSIBILITY_OVERLAY` window parameters for [BlockAlertPresenter].
 */
internal object BlockAlertOverlayLayout {
    private const val DEFAULT_NAV_BAR_DP = 48
    private const val BOTTOM_EXTRA_MARGIN_DP = 16

    /** Creates bottom-anchored overlay window params positioned above the navigation bar. */
    fun buildLayoutParams(
        context: Context,
        windowManager: WindowManager,
    ): LayoutParams =
        LayoutParams(
            LayoutParams.MATCH_PARENT,
            LayoutParams.WRAP_CONTENT,
            LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_NOT_TOUCH_MODAL or LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = resolveBottomOffsetPx(context, windowManager)
        }

    private fun resolveBottomOffsetPx(
        context: Context,
        windowManager: WindowManager,
    ): Int {
        val density = context.resources.displayMetrics.density
        val navBarPx =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                windowManager.currentWindowMetrics.windowInsets
                    .getInsets(WindowInsets.Type.navigationBars())
                    .bottom
            } else {
                (DEFAULT_NAV_BAR_DP * density).toInt()
            }
        return navBarPx + (BOTTOM_EXTRA_MARGIN_DP * density).toInt()
    }
}
