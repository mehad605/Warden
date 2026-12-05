package com.warden.app.feature.blocker.ui

import com.warden.app.R
import com.warden.app.databinding.FragmentKeywordBlockerBinding
import com.warden.app.feature.onboarding.ui.OnboardingSpotlightController

/**
 * Defines the 5 live spotlight coach-mark steps on Warden's unified single-page Sentinel dashboard.
 */
internal object SentinelSpotlightSteps {
    /** Builds the ordered spotlight steps targeting live views inside [binding]. */
    internal fun build(binding: FragmentKeywordBlockerBinding): List<OnboardingSpotlightController.Step> =
        listOf(
            OnboardingSpotlightController.Step(
                tabIndex = 0,
                targetView = { binding.tabShield.cardShieldHero },
                titleRes = R.string.guide_step1_title,
                bodyRes = R.string.guide_step1_body,
                showAccessibilityCta = true,
            ),
            OnboardingSpotlightController.Step(
                tabIndex = 1,
                targetView = { binding.tabRules.toggleRuleMode },
                titleRes = R.string.guide_step2_title,
                bodyRes = R.string.guide_step2_body,
                onPrepare = { binding.tabRules.toggleRuleMode.check(R.id.btn_mode_blocked) },
            ),
            OnboardingSpotlightController.Step(
                tabIndex = 1,
                targetView = { binding.tabRules.toggleAddMode },
                titleRes = R.string.guide_step3_title,
                bodyRes = R.string.guide_step3_body,
                onPrepare = { binding.tabRules.toggleRuleMode.check(R.id.btn_mode_blocked) },
            ),
            OnboardingSpotlightController.Step(
                tabIndex = 1,
                targetView = { binding.tabRules.panelWebsites },
                titleRes = R.string.guide_step4_title,
                bodyRes = R.string.guide_step4_body,
                onPrepare = { binding.tabRules.toggleRuleMode.check(R.id.btn_mode_websites) },
            ),
            OnboardingSpotlightController.Step(
                tabIndex = 1,
                targetView = { binding.tabVault.cardSecurityLocks },
                titleRes = R.string.guide_step5_title,
                bodyRes = R.string.guide_step5_body,
            ),
        )
}
