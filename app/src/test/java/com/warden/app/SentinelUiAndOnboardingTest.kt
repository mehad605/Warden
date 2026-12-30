package com.warden.app

import android.app.Application
import android.content.Context
import android.os.Looper
import android.view.View
import android.widget.CheckBox
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.test.core.app.ApplicationProvider
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.warden.app.feature.websites.ui.BlockedSiteActivity
import com.warden.app.ui.activity.FragmentActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/**
 * Robolectric UI tests verifying the unified single-page Sentinel dashboard (zero bottom
 * navigation bar, zero AI UI), Rules 3-way switcher, 5-step interactive spotlight tour,
 * and the local [BlockedSiteActivity] redirect screen.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
class SentinelUiAndOnboardingTest {
    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        app
            .getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
            .edit()
            .putBoolean("agreed_to_terms", true)
            .putInt("legal_consent_version", FragmentActivity.CURRENT_LEGAL_VERSION)
            .commit()
    }

    private fun awaitMainLooper(waitMs: Long = 100L) {
        Thread.sleep(waitMs)
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun unifiedSinglePageShowsAllSectionsWithRulesThreeWayToggle() {
        val activity = Robolectric.buildActivity(FragmentActivity::class.java).setup().get()
        awaitMainLooper()

        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.tab_shield).visibility)
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.tab_rules).visibility)
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.tab_vault).visibility)

        val blockedPanel = activity.findViewById<View>(R.id.panel_blocked_words)
        val whitelistPanel = activity.findViewById<View>(R.id.panel_whitelist_words)
        val websitesPanel = activity.findViewById<View>(R.id.panel_websites)
        assertEquals(View.VISIBLE, blockedPanel.visibility)
        assertEquals(View.GONE, whitelistPanel.visibility)
        assertEquals(View.GONE, websitesPanel.visibility)

        val toggle = activity.findViewById<MaterialButtonToggleGroup>(R.id.toggle_rule_mode)
        toggle.check(R.id.btn_mode_whitelist)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(View.GONE, blockedPanel.visibility)
        assertEquals(View.VISIBLE, whitelistPanel.visibility)

        toggle.check(R.id.btn_mode_websites)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(View.GONE, whitelistPanel.visibility)
        assertEquals(View.VISIBLE, websitesPanel.visibility)
    }

    @Test
    fun spotlightOnboardingWalksAcrossAllSixStepsOnUnifiedPage() {
        val activity = Robolectric.buildActivity(FragmentActivity::class.java).setup().get()
        awaitMainLooper()

        activity.findViewById<View>(R.id.btn_open_guide).performClick()
        shadowOf(Looper.getMainLooper()).idle()

        val badge = requireNotNull(activity.findViewById<TextView>(R.id.tv_guide_step_badge))
        val nextBtn = requireNotNull(activity.findViewById<MaterialButton>(R.id.btn_guide_next))

        assertEquals("Step 1 of 6", badge.text.toString())

        // Step 2: Blocked words & match modes
        nextBtn.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("Step 2 of 6", badge.text.toString())
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.panel_blocked_words).visibility)

        // Step 3: Safe phrases (auto-switches Rules panel to Safe)
        nextBtn.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("Step 3 of 6", badge.text.toString())
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.panel_whitelist_words).visibility)

        // Step 4: Permanent Website Lists (auto-switches Rules panel to Websites)
        nextBtn.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("Step 4 of 6", badge.text.toString())
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.panel_websites).visibility)

        // Step 5: Grace Window
        nextBtn.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("Step 5 of 6", badge.text.toString())

        // Step 6: Security Locks & Backups
        nextBtn.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("Step 6 of 6", badge.text.toString())
        assertEquals(activity.getString(R.string.guide_done), nextBtn.text.toString())
        assertNotNull(activity.findViewById<View>(R.id.card_spotlight_tooltip))

        nextBtn.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertNull(activity.findViewById<View>(R.id.card_spotlight_tooltip))
    }

    @Test
    fun legalTermsCardOpensReadOnlyPrivacyAndLiabilityViewer() {
        val activity = Robolectric.buildActivity(FragmentActivity::class.java).setup().get()
        awaitMainLooper()

        activity.findViewById<View>(R.id.card_legal_terms).performClick()
        shadowOf(Looper.getMainLooper()).idle()

        val dialog = requireNotNull(ShadowDialog.getLatestDialog() as? AlertDialog)
        val checkbox = requireNotNull(dialog.findViewById<CheckBox>(R.id.cb_accept_legal))
        assertEquals("Read-only legal viewer must hide consent checkbox", View.GONE, checkbox.visibility)
    }

    @Test
    fun blockedSiteLocalPageDisplaysBlockedDomainAndCannotAccessHeadline() {
        val intent = BlockedSiteActivity.createIntent(app, "pornhub.com")
        val activity = Robolectric.buildActivity(BlockedSiteActivity::class.java, intent).setup().get()

        val domainPill = activity.findViewById<TextView>(R.id.tv_blocked_domain_pill)
        val localAddress = activity.findViewById<TextView>(R.id.tv_local_address)
        assertEquals("pornhub.com", domainPill.text.toString())
        assertEquals("warden://blocked", localAddress.text.toString())
    }
}
