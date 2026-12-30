package com.warden.app.ui.activity

import android.content.Context
import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.edit
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.warden.app.R
import com.warden.app.feature.blocker.ui.KeywordBlockerFragment
import com.warden.app.ui.legal.LegalConsentDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Single launcher activity hosting the first-launch disclaimer gate and [KeywordBlockerFragment].
 *
 * Component FQCN (`com.warden.app.ui.activity.FragmentActivity`) is preserved verbatim so
 * existing home-screen shortcuts survive upgrades from `baseline-v1`.
 */
class FragmentActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(R.style.Theme_BlockWords)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_fragment)
        applySystemBarInsets()

        val shouldMountFresh = savedInstanceState == null
        lifecycleScope.launch {
            val consentState =
                withContext(Dispatchers.IO) {
                    val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    val agreed = prefs.getBoolean(KEY_AGREED_TO_TERMS, false)
                    val version = prefs.getInt(KEY_LEGAL_VERSION, 0)
                    Pair(agreed, version)
                }
            if (isFinishing || isDestroyed) return@launch
            val (previouslyAgreed, acceptedVersion) = consentState
            if (!previouslyAgreed || acceptedVersion < CURRENT_LEGAL_VERSION) {
                showDisclaimerDialog(shouldMountFresh, showOnboardingOnAccept = !previouslyAgreed)
            } else if (shouldMountFresh) {
                mountMainFragment()
            }
        }
    }

    private fun applySystemBarInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.fragment_holder)) { view, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }
    }

    private fun showDisclaimerDialog(
        shouldMountFresh: Boolean,
        showOnboardingOnAccept: Boolean,
    ) {
        LegalConsentDialog.showMandatoryGate(
            context = this,
            onAccepted = {
                lifecycleScope.launch(Dispatchers.IO) {
                    getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
                        putBoolean(KEY_AGREED_TO_TERMS, true)
                        putInt(KEY_LEGAL_VERSION, CURRENT_LEGAL_VERSION)
                    }
                }
                if (shouldMountFresh) mountMainFragment(showOnboarding = showOnboardingOnAccept)
            },
            onDeclined = { finish() },
        )
    }

    private fun mountMainFragment(showOnboarding: Boolean = false) {
        supportFragmentManager
            .beginTransaction()
            .replace(R.id.fragment_holder, KeywordBlockerFragment.newInstance(showOnboarding))
            .commit()
    }

    companion object {
        private const val PREFS_NAME = "app_prefs"
        private const val KEY_AGREED_TO_TERMS = "agreed_to_terms"
        private const val KEY_LEGAL_VERSION = "legal_consent_version"

        /** Incremented whenever mandatory legal terms or privacy disclosures expand. */
        const val CURRENT_LEGAL_VERSION: Int = 2
    }
}
