package com.warden.app

import android.app.Application
import android.content.Context
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.textfield.TextInputLayout
import com.warden.app.core.data.SettingsJsonCodec
import com.warden.app.data.models.Settings
import com.warden.app.data.models.WebsiteBlockProfile
import com.warden.app.data.models.WebsiteBlockerConfig
import com.warden.app.feature.blocker.domain.RuleItemSpec
import com.warden.app.feature.blocker.domain.RuleListFormatter
import com.warden.app.feature.blocker.domain.RuleListRow
import com.warden.app.feature.blocker.ui.AddDomainToProfile
import com.warden.app.feature.blocker.ui.CreateWebsiteProfile
import com.warden.app.feature.blocker.ui.WebsiteListBuilder
import com.warden.app.feature.websites.data.PornDomainRepository
import com.warden.app.feature.websites.domain.DomainNormalizer
import com.warden.app.feature.websites.domain.DomainValidationResult
import com.warden.app.feature.websites.domain.WebsiteDomainMatcher
import com.warden.app.ui.activity.FragmentActivity
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * UI & scale checklist tests covering mode selection, dictionary sorting + letter grouping,
 * live search, inline mode switching, phrase support, 5-second undo delete, permanent 46k
 * website blocking, custom website profiles, and domain validation on the unified dashboard.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
class RulesUiAndWebsiteBlockerTest {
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
    fun rulesUiSupportsModeAtAddTimePhrasesSearchAndCounts() {
        val activity = openDashboard()
        addBlockedWord(activity, "  Robert   DeNero  ", R.id.btn_add_mode_exact)
        addBlockedWord(activity, "porn", R.id.btn_add_mode_contains)

        val countTv = activity.findViewById<TextView>(R.id.tv_keyword_count)
        val rvBlocked = activity.findViewById<RecyclerView>(R.id.rv_blocked_words)
        assertTrue("Expected total/exact/anywhere counts, got: ${countTv.text}", countTv.text.toString().contains("2 total"))
        assertTrue(countTv.text.toString().contains("1 Exact"))
        assertTrue(countTv.text.toString().contains("1 Anywhere"))

        // Dictionary order: P ("porn") before R ("robert denero") -> 2 headers + 2 entries = 4 rows
        assertEquals(4, rvBlocked.adapter?.itemCount)

        activity.findViewById<EditText>(R.id.et_search_blocked).setText("por")
        awaitMainLooper()
        assertEquals(2, rvBlocked.adapter?.itemCount)
    }

    @Test
    fun rulesUiSupportsInlineModeSwitchAndUndoDelete() {
        val activity = openDashboard()
        addBlockedWord(activity, "porn", R.id.btn_add_mode_contains)

        val countTv = activity.findViewById<TextView>(R.id.tv_keyword_count)
        val rvBlocked = activity.findViewById<RecyclerView>(R.id.rv_blocked_words)
        rvBlocked.measure(
            View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
        )
        rvBlocked.layout(0, 0, 400, 400)

        val badgeView = requireNotNull(rvBlocked.findViewHolderForAdapterPosition(1)).itemView.findViewById<TextView>(R.id.btn_rule_badge)
        assertEquals("Anywhere", badgeView.text.toString())
        badgeView.performClick()
        awaitMainLooper()
        assertTrue("Inline click must switch Anywhere -> Exact, got: ${countTv.text}", countTv.text.toString().contains("1 Exact"))

        val deleteBtn = requireNotNull(rvBlocked.findViewHolderForAdapterPosition(1)).itemView.findViewById<View>(R.id.btn_rule_action)
        deleteBtn.performClick()
        awaitMainLooper()
        assertTrue("Delete must decrement count, got: ${countTv.text}", countTv.text.toString().contains("0 total"))
        val undoBtn = activity.findViewById<View>(com.google.android.material.R.id.snackbar_action)
        assertNotNull("5-second Undo Snackbar action must be visible", undoBtn)
        undoBtn.performClick()
        awaitMainLooper()
        assertTrue("Undo must restore deleted term, got: ${countTv.text}", countTv.text.toString().contains("1 total"))
    }

    private fun openDashboard(): FragmentActivity {
        val activity = Robolectric.buildActivity(FragmentActivity::class.java).setup().get()
        awaitMainLooper()
        return activity
    }

    private fun addBlockedWord(
        activity: FragmentActivity,
        text: String,
        modeButtonId: Int,
    ) {
        activity.findViewById<MaterialButtonToggleGroup>(R.id.toggle_add_mode).check(modeButtonId)
        val etKeyword = activity.findViewById<EditText>(R.id.et_keyword)
        etKeyword.setText(text)
        etKeyword.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
        awaitMainLooper()
    }

    @Test
    fun dictionarySortingCollatorIsCaseAndAccentInsensitiveAndHandles1200EntriesQuickly() {
        val items =
            mutableListOf(
                RuleItemSpec(id = "1", label = "éclair"),
                RuleItemSpec(id = "2", label = "apple"),
                RuleItemSpec(id = "3", label = "9gag"),
                RuleItemSpec(id = "4", label = "Egg"),
            )
        repeat(1_200) { i ->
            val letter = ('a' + (i % 26))
            items.add(RuleItemSpec(id = "bulk-$i", label = "${letter}term$i"))
        }

        RuleListFormatter.buildGroupedList(items.take(4))
        val startNs = System.nanoTime()
        val grouped = RuleListFormatter.buildGroupedList(items)
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000.0

        assertTrue("Sorting & grouping 1,204 items must be fast, took ${elapsedMs}ms", elapsedMs < 250.0)
        assertTrue("Must group digits/symbols under # bucket", grouped.letterPositions.containsKey("#"))
        assertTrue("Must group accented e under E bucket", grouped.letterPositions.containsKey("E"))
        val headers = grouped.rows.filterIsInstance<RuleListRow.Header>().map { it.letter }
        assertEquals("#", headers.last())

        val siteGrouped =
            WebsiteListBuilder.buildForProfile(
                context = app,
                profile =
                    WebsiteBlockProfile(
                        id = WebsiteBlockProfile.BUILTIN_ADULT_ID,
                        name = "Adult Sites",
                        isEnabled = true,
                        isBuiltin = true,
                        domains = listOf("9custom.com"),
                    ),
                builtins = listOf("2pornhub.com", "anotherpornhub.com", "pornhub.com"),
                lowerQuery = "",
            )
        val siteHeaders = siteGrouped.rows.filterIsInstance<RuleListRow.Header>().map { it.letter }
        assertEquals(listOf("A", "P", "#"), siteHeaders)
    }

    @Test
    fun shippedPornDomainListIsPermanentlyEnabledAndCannotBeDisabled() =
        runTest {
            val repo = PornDomainRepository(app)
            val builtins = repo.loadBuiltinDomainSet()
            assertTrue("Expected 10,000+ shipped domains, got ${builtins.size}", builtins.size > 10_000)
            assertTrue("Expected pornhub.com in shipped list", "pornhub.com" in builtins)

            // Even if legacy config had isEnabled=false, disabledBuiltinDomains, or whitelistedDomains,
            // permanent website blocking STILL blocks pornhub.com and subdomains!
            val matcher =
                WebsiteDomainMatcher.fromConfig(
                    WebsiteBlockerConfig(
                        isEnabled = false,
                        disabledBuiltinDomains = listOf("pornhub.com"),
                        whitelistedDomains = listOf("pornhub.com"),
                    ),
                    builtins,
                )
            assertEquals("pornhub.com", matcher.matchHost("https://www.pornhub.com/video?id=1"))
            assertEquals("pornhub.com", matcher.matchHost("cdn.pornhub.com"))
            assertNull(matcher.matchHost("notpornhub.com"))
            assertNull(matcher.matchHost("pornhub.com.evil.org"))
        }

    @Test
    fun websiteTabValidatesGarbageDomainsAndAcceptsPastedUrls() {
        assertTrue(DomainNormalizer.validateUserInput("notadomain") is DomainValidationResult.Invalid)
        assertTrue(DomainNormalizer.validateUserInput("bad domain.com") is DomainValidationResult.Invalid)
        assertTrue(DomainNormalizer.validateUserInput("http://bad!host.com") is DomainValidationResult.Invalid)
        val valid = DomainNormalizer.validateUserInput("https://www.Example.COM:8080/path?q=1#frag")
        assertEquals(DomainValidationResult.Valid("example.com"), valid)

        val activity = openDashboard()
        activity.findViewById<MaterialButtonToggleGroup>(R.id.toggle_rule_mode).check(R.id.btn_mode_websites)
        awaitMainLooper()

        val profilesContainer = activity.findViewById<LinearLayout>(R.id.layout_profiles_container)
        assertTrue("Expected default Adult Sites profile row", profilesContainer.childCount >= 1)
        profilesContainer.getChildAt(0).performClick()
        awaitMainLooper()

        val tilDomain = activity.findViewById<TextInputLayout>(R.id.til_add_domain)
        val etDomain = activity.findViewById<EditText>(R.id.et_domain_input)
        etDomain.setText("garbage")
        etDomain.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
        awaitMainLooper()
        assertNotNull("Invalid domain input must display inline validation error", tilDomain.error)
    }

    @Test
    fun customWebsiteProfilesArePermanentlyActiveAndRoundTripJson() {
        val created = CreateWebsiteProfile("custom_social", "Social Media").applyTo(Settings(), 1_000L)
        val withSite = AddDomainToProfile("custom_social", "https://www.TikTok.com/feed").applyTo(created, 2_000L)

        val matcher = WebsiteDomainMatcher.fromConfig(withSite.websiteBlockerConfig, setOf("pornhub.com"))
        assertEquals("tiktok.com", matcher.matchHost("https://m.tiktok.com/video/1"))
        assertEquals("pornhub.com", matcher.matchHost("https://pornhub.com"))

        val json = SettingsJsonCodec.encode(withSite)
        val decoded = requireNotNull(SettingsJsonCodec.decodeOrNull(json))
        assertEquals(2, decoded.websiteBlockerConfig.effectiveProfiles().size)
        assertEquals("Social Media", decoded.websiteBlockerConfig.effectiveProfiles()[1].name)
        assertEquals(listOf("tiktok.com"), decoded.websiteBlockerConfig.effectiveProfiles()[1].domains)
    }
}
