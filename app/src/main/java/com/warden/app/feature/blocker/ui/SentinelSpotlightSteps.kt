package com.warden.app.feature.blocker.ui

import com.warden.app.R
import com.warden.app.databinding.FragmentKeywordBlockerBinding
import com.warden.app.feature.onboarding.ui.OnboardingSpotlightController

/**
 * Defines the 6 live spotlight guide steps on Warden's unified single-page dashboard.
 */
internal object SentinelSpotlightSteps {
    /** Builds the ordered spotlight steps targeting live views inside [binding]. */
    internal fun build(binding: FragmentKeywordBlockerBinding): List<OnboardingSpotlightController.Step> =
        listOf(
            OnboardingSpotlightController.Step(
                targetView = { binding.tabShield.cardShieldHero },
                titleRes = R.string.guide_step1_title,
                bodyRes = R.string.guide_step1_body,
                showAccessibilityCta = true,
            ),
            OnboardingSpotlightController.Step(
                targetView = { binding.tabRules.toggleAddMode },
                titleRes = R.string.guide_step2_title,
                bodyRes = R.string.guide_step2_body,
                onPrepare = { binding.tabRules.toggleRuleMode.check(R.id.btn_mode_blocked) },
            ),
            OnboardingSpotlightController.Step(
                targetView = { binding.tabRules.panelWhitelistWords },
                titleRes = R.string.guide_step3_title,
                bodyRes = R.string.guide_step3_body,
                onPrepare = { binding.tabRules.toggleRuleMode.check(R.id.btn_mode_whitelist) },
            ),
            OnboardingSpotlightController.Step(
                targetView = { binding.tabRules.panelWebsites },
                titleRes = R.string.guide_step4_title,
                bodyRes = R.string.guide_step4_body,
                onPrepare = { binding.tabRules.toggleRuleMode.check(R.id.btn_mode_websites) },
            ),
            OnboardingSpotlightController.Step(
                targetView = { binding.tabRules.cardGraceWindow },
                titleRes = R.string.guide_step5_title,
                bodyRes = R.string.guide_step5_body,
            ),
            OnboardingSpotlightController.Step(
                targetView = { binding.tabVault.cardSecurityLocks },
                titleRes = R.string.guide_step6_title,
                bodyRes = R.string.guide_step6_body,
            ),
        )
}
