package com.warden.app

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.provider.Browser
import androidx.test.core.app.ApplicationProvider
import com.warden.app.feature.websites.service.BrowserRedirectHelper
import com.warden.app.feature.websites.service.LocalBlockPageServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.net.Socket
import java.net.URI
import java.nio.charset.StandardCharsets

/**
 * Tests the loopback-only [LocalBlockPageServer] and [BrowserRedirectHelper] so blocked websites
 * render the local block page directly inside the user's browser without switching apps.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
class LocalBlockPageServerTest {
    @Test
    fun localBlockPageServerServesHtmlOnLoopbackAnd204ForFavicon() {
        val server = LocalBlockPageServer(preferredPort = 0)
        try {
            val url = requireNotNull(server.ensureStartedAndGetUrl())
            assertTrue("URL must bind strictly to 127.0.0.1", url.startsWith("http://127.0.0.1:"))
            assertTrue("URL must end with /blocked", url.endsWith("/blocked"))

            val port = URI(url).port
            val htmlResponse = rawHttpGet(port, "/blocked")
            assertTrue("Expected HTTP 200 OK", htmlResponse.startsWith("HTTP/1.1 200 OK"))
            assertTrue("Expected block headline", htmlResponse.contains("You can&#8217;t access this site"))
            assertFalse("Block HTML must not reference external http/https assets", htmlResponse.contains("https://"))

            val faviconResponse = rawHttpGet(port, "/favicon.ico")
            assertTrue("Expected HTTP 204 for favicon", faviconResponse.startsWith("HTTP/1.1 204 No Content"))
        } finally {
            server.stop()
        }
    }

    @Test
    fun browserRedirectHelperTargetsActiveBrowserAndFallsBackForNonBrowsers() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val shadowPm = shadowOf(app.packageManager)
        val chromeComponent = ComponentName("com.android.chrome", "com.google.android.apps.chrome.Main")
        shadowPm.addActivityIfNotPresent(chromeComponent)
        val filter =
            IntentFilter(Intent.ACTION_VIEW).apply {
                addCategory(Intent.CATEGORY_DEFAULT)
                addCategory(Intent.CATEGORY_BROWSABLE)
                addDataScheme("http")
            }
        shadowPm.addIntentFilterForActivity(chromeComponent, filter)

        val browserIntent =
            BrowserRedirectHelper.createInBrowserBlockIntent(
                context = app,
                sourcePackage = "com.android.chrome",
                blockPageUrl = "http://127.0.0.1:47391/blocked",
            )
        assertNotNull("Expected in-browser redirect intent for Chrome", browserIntent)
        assertEquals("com.android.chrome", browserIntent?.`package`)
        assertEquals("http://127.0.0.1:47391/blocked", browserIntent?.dataString)
        assertEquals(app.packageName, browserIntent?.getStringExtra(Browser.EXTRA_APPLICATION_ID))

        val nonBrowserIntent =
            BrowserRedirectHelper.createInBrowserBlockIntent(
                context = app,
                sourcePackage = "com.example.nonbrowser",
                blockPageUrl = "http://127.0.0.1:47391/blocked",
            )
        assertNull("Non-browser package must return null so fallback screen triggers", nonBrowserIntent)
    }

    private fun rawHttpGet(
        port: Int,
        path: String,
    ): String =
        Socket("127.0.0.1", port).use { socket ->
            socket.soTimeout = 2_000
            val out = socket.getOutputStream()
            out.write("GET $path HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n".toByteArray(StandardCharsets.US_ASCII))
            out.flush()
            socket.getInputStream().readBytes().toString(StandardCharsets.UTF_8)
        }
}
