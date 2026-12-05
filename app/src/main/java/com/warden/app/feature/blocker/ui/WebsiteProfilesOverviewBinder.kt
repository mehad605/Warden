package com.warden.app.feature.blocker.ui

import android.content.Context
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import androidx.core.widget.doAfterTextChanged
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.warden.app.R
import com.warden.app.data.models.WebsiteBlockProfile
import com.warden.app.databinding.ItemWebsiteProfileRowBinding
import java.text.NumberFormat
import java.util.Locale

/**
 * Inflates and formats permanently-active profile cards inside the Website Lists overview,
 * wires the domain add input, and builds localized site count summaries.
 */
internal object WebsiteProfilesOverviewBinder {
    /** Populates [container] with locked, always-on profile cards. */
    internal fun renderOverview(
        context: Context,
        container: LinearLayout,
        profiles: List<WebsiteBlockProfile>,
        builtinCount: Int,
        onOpenProfile: (profileId: String) -> Unit,
    ) {
        container.removeAllViews()
        val inflater = LayoutInflater.from(context)
        profiles.forEach { profile ->
            val row = ItemWebsiteProfileRowBinding.inflate(inflater, container, false)
            row.tvProfileName.text = profile.name
            row.tvProfileBuiltinBadge.visibility = if (profile.isBuiltin) View.VISIBLE else View.GONE
            row.tvProfileSummary.text = formatProfileSummary(context, profile, builtinCount)
            row.root.setOnClickListener { onOpenProfile(profile.id) }
            container.addView(row.root)
        }
    }

    /** Wires end-icon, IME Done, and hardware Enter submission on the add-domain text field. */
    internal fun bindDomainInput(
        inputLayout: TextInputLayout,
        editText: TextInputEditText,
        onSubmit: () -> Unit,
    ) {
        inputLayout.setEndIconOnClickListener { onSubmit() }
        editText.doAfterTextChanged { inputLayout.error = null }
        editText.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                onSubmit()
                true
            } else {
                false
            }
        }
        editText.setOnKeyListener { _, keyCode, event ->
            if (keyCode == KeyEvent.KEYCODE_ENTER && (event == null || event.action == KeyEvent.ACTION_UP)) {
                onSubmit()
                true
            } else {
                false
            }
        }
    }

    /** Formats the concise site-count subtitle shown on a profile card. */
    internal fun formatProfileSummary(
        context: Context,
        profile: WebsiteBlockProfile,
        builtinCount: Int,
    ): String {
        val total = (if (profile.isBuiltin) builtinCount else 0) + profile.domains.size
        val formatted = NumberFormat.getIntegerInstance(Locale.getDefault()).format(total)
        return context.resources.getQuantityString(R.plurals.website_profile_summary_fmt, total, formatted)
    }

    /** Formats the stats header shown inside a selected profile's detail view. */
    internal fun formatDetailStats(
        context: Context,
        profile: WebsiteBlockProfile,
        builtinCount: Int,
    ): String {
        val nf = NumberFormat.getIntegerInstance(Locale.getDefault())
        return if (profile.isBuiltin) {
            val total = builtinCount + profile.domains.size
            context.getString(
                R.string.website_builtin_stats_fmt,
                nf.format(total),
                nf.format(builtinCount),
                nf.format(profile.domains.size),
            )
        } else {
            context.resources.getQuantityString(
                R.plurals.website_custom_stats_fmt,
                profile.domains.size,
                nf.format(profile.domains.size),
            )
        }
    }
}
