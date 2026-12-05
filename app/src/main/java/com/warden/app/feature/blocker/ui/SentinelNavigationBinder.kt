package com.warden.app.feature.blocker.ui

import android.content.Context
import android.content.res.ColorStateList
import android.view.View
import androidx.core.content.ContextCompat
import com.google.android.material.color.MaterialColors
import com.warden.app.R
import com.warden.app.data.models.Settings
import com.warden.app.databinding.FragmentKeywordBlockerBinding

/**
 * Coordinates the single unified Sentinel dashboard: Rules segmented mode toggle
 * (`Blocked | Safe | Websites`), smooth jump-scrolls from quick-stat tiles, top status pill,
 * Accessibility warning banner, and compact Focus Shield hero state.
 */
internal class SentinelNavigationBinder(
    private val context: Context,
    private val binding: FragmentKeywordBlockerBinding,
    private val onToggleShieldOrb: () -> Unit,
    private val onOpenGuide: () -> Unit,
) {
    /** Wires guide triggers, Focus Shield orb, quick-stat jump scrolls, and Rules 3-way switcher. */
    fun bindListeners() {
        binding.btnOpenGuide.setOnClickListener { onOpenGuide() }
        binding.tabVault.cardReplayGuide.setOnClickListener { onOpenGuide() }
        binding.tabShield.orbShieldButton.setOnClickListener { onToggleShieldOrb() }

        binding.tabShield.tileStatBlocked.setOnClickListener {
            binding.tabRules.toggleRuleMode.check(R.id.btn_mode_blocked)
            scrollToView(binding.tabRules.toggleRuleMode)
        }
        binding.tabShield.tileStatWhitelist.setOnClickListener {
            binding.tabRules.toggleRuleMode.check(R.id.btn_mode_whitelist)
            scrollToView(binding.tabRules.toggleRuleMode)
        }
        binding.tabShield.tileStatGrace.setOnClickListener {
            scrollToView(binding.tabRules.cardGraceWindow)
        }

        binding.tabRules.toggleRuleMode.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            binding.tabRules.panelBlockedWords.visibility = if (checkedId == R.id.btn_mode_blocked) View.VISIBLE else View.GONE
            binding.tabRules.panelWhitelistWords.visibility = if (checkedId == R.id.btn_mode_whitelist) View.VISIBLE else View.GONE
            binding.tabRules.panelWebsites.visibility = if (checkedId == R.id.btn_mode_websites) View.VISIBLE else View.GONE
        }
    }

    /** Scrolls the unified dashboard smoothly back to the top. */
    fun scrollToTop() {
        binding.scrollContent.smoothScrollTo(0, 0)
    }

    /** Updates header Accessibility status subtitle and warning banner. */
    fun renderAccessibilityStatus(enabled: Boolean) {
        binding.tvHeaderStatus.setText(
            if (enabled) R.string.header_status_online else R.string.header_status_offline,
        )
        binding.tabShield.cardAccessibilityWarning.visibility = if (enabled) View.GONE else View.VISIBLE
    }

    /** Updates the compact Focus Shield hero, top status pill, and 3 quick-stat tiles. */
    fun renderSummary(settings: Settings) {
        val config = settings.keywordBlockerConfig
        val graceLabel =
            if (settings.ignoreGracePeriodSeconds == 0) {
                context.getString(R.string.grace_period_off)
            } else {
                context.getString(R.string.grace_period_seconds_fmt, settings.ignoreGracePeriodSeconds)
            }

        renderHeroState(isActive = config.isActive, graceLabel = graceLabel)

        binding.tabShield.tvStatBlockedNum.text = context.getString(R.string.stat_count_fmt, config.blockedKeywords.size)
        binding.tabShield.tvStatWhitelistNum.text = context.getString(R.string.stat_count_fmt, config.whitelistedKeywords.size)
        binding.tabShield.tvStatGraceNum.text = graceLabel
    }

    private fun renderHeroState(
        isActive: Boolean,
        graceLabel: String,
    ) {
        binding.tabShield.orbShieldButton.setBackgroundResource(
            if (isActive) R.drawable.bg_sentinel_orb else R.drawable.bg_sentinel_orb_paused,
        )
        binding.tabShield.tvHeroTitle.setText(
            if (isActive) R.string.hero_shield_armed else R.string.hero_shield_paused,
        )
        binding.tabShield.tvHeroSubtitle.text =
            if (isActive) {
                context.getString(R.string.hero_shield_armed_sub, graceLabel)
            } else {
                context.getString(R.string.hero_shield_paused_sub)
            }

        val pillBg =
            if (isActive) {
                ContextCompat.getColor(context, R.color.status_active_bg)
            } else {
                MaterialColors.getColor(binding.root, com.google.android.material.R.attr.colorSurfaceContainerHigh)
            }
        val pillFg =
            if (isActive) {
                ContextCompat.getColor(context, R.color.status_active)
            } else {
                MaterialColors.getColor(binding.root, com.google.android.material.R.attr.colorOnSurfaceVariant)
            }
        binding.tvHeaderPill.setText(if (isActive) R.string.status_armed_pill else R.string.status_paused_pill)
        binding.tvHeaderPill.backgroundTintList = ColorStateList.valueOf(pillBg)
        binding.tvHeaderPill.setTextColor(pillFg)
    }

    private fun scrollToView(target: View) {
        var y = 0
        var current: View? = target
        while (current != null && current !== binding.scrollContent) {
            y += current.top
            current = current.parent as? View
        }
        binding.scrollContent.smoothScrollTo(0, y)
    }
}
