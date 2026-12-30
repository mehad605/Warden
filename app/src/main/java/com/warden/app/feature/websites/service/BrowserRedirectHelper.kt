package com.warden.app.feature.websites.service

import android.content.Context
import android.content.Intent
import android.provider.Browser
import androidx.core.net.toUri

/**
 * Builds an in-browser redirect [Intent] that loads Warden's local loopback block page directly
 * inside the active browser instead of switching away to Warden's app.
 */
object BrowserRedirectHelper {
    /**
     * Returns an `ACTION_VIEW` intent targeting [sourcePackage] when that package can browse
     * `http://` links (Chrome, Brave, Firefox, Edge, Samsung Internet, Opera, etc.), or `null`
     * when the foreground app is not a browser so callers can fall back cleanly.
     */
    fun createInBrowserBlockIntent(
        context: Context,
        sourcePackage: String,
        blockPageUrl: String,
    ): Intent? {
        if (sourcePackage.isBlank() || blockPageUrl.isBlank()) return null
        val intent =
            Intent(Intent.ACTION_VIEW, blockPageUrl.toUri()).apply {
                setPackage(sourcePackage)
                addCategory(Intent.CATEGORY_BROWSABLE)
                putExtra(Browser.EXTRA_APPLICATION_ID, context.packageName)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        return intent.takeIf { it.resolveActivity(context.packageManager) != null }
    }
}
